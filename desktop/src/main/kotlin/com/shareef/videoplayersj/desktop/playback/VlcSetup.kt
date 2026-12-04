package com.shareef.videoplayersj.desktop.playback

import com.sun.jna.NativeLibrary
import uk.co.caprica.vlcj.binding.support.runtime.RuntimeUtil
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import java.io.File

/**
 * Locates libVLC and creates the app-wide [MediaPlayerFactory].
 *
 * The packaged Windows app ships libVLC in its resources folder (see desktop/build.gradle.kts),
 * which is tried first; otherwise vlcj's standard discovery looks for an installed VLC.
 */
object VlcSetup {

    val factory: MediaPlayerFactory? by lazy { createFactory() }

    val isAvailable: Boolean get() = factory != null

    private fun createFactory(): MediaPlayerFactory? {
        val bundled = bundledVlcDir()
        val found = if (bundled != null) {
            // On Windows libVLC finds its plugins relative to its own DLL, so pointing JNA at the
            // folder is all that's needed.
            NativeLibrary.addSearchPath(RuntimeUtil.getLibVlcCoreLibraryName(), bundled.path)
            NativeLibrary.addSearchPath(RuntimeUtil.getLibVlcLibraryName(), bundled.path)
            true
        } else {
            NativeDiscovery().discover()
        }
        if (!found) return null

        val args = listOf("--quiet", "--no-video-title-show", "--no-snapshot-preview", "--no-stats")
        if (bundled != null && needsPluginCache(bundled)) {
            createFactory(args + "--reset-plugins-cache")?.let { factory ->
                runCatching { cacheMarker(bundled).writeText(installSignature(bundled)) }
                return factory
            }
            // Fall through: better a slow start than no playback if the cache can't be built.
        }
        return createFactory(args)
    }

    private fun createFactory(args: List<String>): MediaPlayerFactory? = runCatching {
        // A null discovery stops the factory running its own search: it would repeat the work
        // above and, without a hit in the usual places, recursively crawl every folder on PATH.
        MediaPlayerFactory(null as NativeDiscovery?, args)
    }.getOrNull()

    /**
     * Without plugins.dat, libVLC opens all of its several hundred plugins on every start to see
     * what each one does, which is most of the app's launch time. Starting once with
     * --reset-plugins-cache has it write that file, so later starts only load the plugins they use.
     *
     * A marker records which install the cache was built for, so it's rebuilt after an update or
     * reinstall rather than trusted with file dates that may not match.
     */
    private fun needsPluginCache(vlcDir: File): Boolean {
        val plugins = File(vlcDir, "plugins")
        if (!plugins.canWrite()) return false
        val marker = cacheMarker(vlcDir)
        return !File(plugins, "plugins.dat").isFile ||
            !marker.isFile ||
            runCatching { marker.readText() }.getOrNull() != installSignature(vlcDir)
    }

    private fun cacheMarker(vlcDir: File) = File(vlcDir, "plugins/videoplayersj-cache.txt")

    private fun installSignature(vlcDir: File): String {
        val core = File(vlcDir, "libvlccore.dll")
        return "${core.length()}:${core.lastModified()}"
    }

    private fun bundledVlcDir(): File? {
        val resources = System.getProperty("compose.application.resources.dir") ?: return null
        val dir = File(resources, "vlc")
        return dir.takeIf { File(it, "libvlc.dll").exists() }
    }
}
