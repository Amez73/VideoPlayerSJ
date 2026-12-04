package com.shareef.videoplayersj.desktop

import com.shareef.videoplayersj.desktop.data.AppDirs
import com.shareef.videoplayersj.desktop.data.LibraryRepository
import com.shareef.videoplayersj.desktop.data.LibraryStore
import com.shareef.videoplayersj.desktop.data.SettingsStore
import com.shareef.videoplayersj.desktop.input.Gamepad
import com.shareef.videoplayersj.desktop.playback.PlayerController
import com.shareef.videoplayersj.desktop.playback.VlcSetup
import com.shareef.videoplayersj.desktop.thumbnails.ThumbnailLoader
import com.shareef.videoplayersj.desktop.torrent.TorrentNative
import com.shareef.videoplayersj.torrent.TorrentEngine
import com.shareef.videoplayersj.transfer.LocalTransfer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import java.io.File
import java.net.InetAddress
import java.util.UUID

/** App-wide singletons, created once at startup. */
class AppContainer {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing)

    val libraryRepository = LibraryRepository(LibraryStore(), scope)

    val settingsStore = SettingsStore()

    val gamepad = Gamepad(scope)

    // Loading libVLC is the slowest part of starting up, so it happens on a background thread
    // and the window opens without waiting for it.
    private val vlcFactory: Deferred<MediaPlayerFactory?> = scope.async(Dispatchers.IO) { VlcSetup.factory }

    private val _player = MutableStateFlow<PlayerController?>(null)
    /** Null while libVLC loads, and for good if it couldn't be found. */
    val player: StateFlow<PlayerController?> = _player.asStateFlow()

    private val _vlcLoaded = MutableStateFlow(false)
    /** True once libVLC has loaded or failed to; with [player] still null, the UI explains how to fix it. */
    val vlcLoaded: StateFlow<Boolean> = _vlcLoaded.asStateFlow()

    val thumbnailLoader = ThumbnailLoader({ vlcFactory.await() }) { videoId, durationMs ->
        libraryRepository.recordDuration(videoId, durationMs)
    }

    val torrentEngine = TorrentEngine(File(AppDirs.dataDir, "torrents"), scope, beforeStart = TorrentNative::prepare)

    /** How this computer appears to the phone when sending files. */
    val deviceName: String = System.getenv("COMPUTERNAME")
        ?: runCatching { InetAddress.getLocalHost().hostName }.getOrNull()
        ?: "Computer"

    /** Sends files to and from the Android app on the same Wi-Fi. */
    val localTransfer = LocalTransfer(
        deviceId = settingsStore.settings.deviceId ?: UUID.randomUUID().toString().also { id ->
            settingsStore.update { it.copy(deviceId = id) }
        },
        deviceName = deviceName,
        platform = System.getProperty("os.name").lowercase().let {
            when {
                it.startsWith("windows") -> "windows"
                it.contains("mac") -> "mac"
                else -> "linux"
            }
        },
        scope = scope,
    )

    init {
        scope.launch {
            _player.value = vlcFactory.await()?.let { PlayerController(it, libraryRepository, scope) }
            _vlcLoaded.value = true
        }
        localTransfer.start()
        scope.launch {
            localTransfer.received.collect { received -> rescanIfInLibrary(received.dir) }
        }
        // Unfinished downloads carry on at launch; otherwise libtorrent isn't loaded until it's needed.
        if (torrentEngine.hasActiveDownloads) scope.launch(Dispatchers.IO) { torrentEngine.start() }
        scope.launch {
            torrentEngine.completions.collect { done -> rescanIfInLibrary(done.savePath) }
        }
    }

    /** Finished downloads and received files inside a library folder show up in the library straight away. */
    private suspend fun rescanIfInLibrary(path: String) {
        val saved = File(path).absoluteFile.normalize()
        if (libraryRepository.folderPaths().any { saved.startsWith(File(it)) }) libraryRepository.rescanAll()
    }

    /** The player once libVLC has loaded, or null if it couldn't be. */
    suspend fun awaitPlayer(): PlayerController? {
        vlcLoaded.first { it }
        return player.value
    }

    suspend fun shutdown() {
        localTransfer.stop()
        withContext(Dispatchers.IO) { torrentEngine.stop() }
        player.value?.release()
        thumbnailLoader.release()
        withTimeoutOrNull(5_000) { vlcFactory.await() }?.release()
        scope.cancel()
    }
}
