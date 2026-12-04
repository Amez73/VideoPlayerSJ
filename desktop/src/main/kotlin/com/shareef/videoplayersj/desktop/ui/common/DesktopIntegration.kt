package com.shareef.videoplayersj.desktop.ui.common

import java.awt.Component
import java.awt.Desktop
import java.awt.Window
import java.io.File
import java.net.URI
import javax.swing.JDialog
import javax.swing.JFileChooser

private val isWindows = System.getProperty("os.name").startsWith("Windows")

/**
 * The app's window, which file choosers open over. Without an owner, Windows can put the chooser
 * behind the app while it still blocks the app's window, so neither can be reached.
 */
object DialogOwner {
    var window: Window? = null
}

/** A file chooser whose dialog stays above everything, including a fullscreen app window. */
private fun onTopChooser(startIn: File? = null): JFileChooser = object : JFileChooser(startIn) {
    override fun createDialog(parent: Component?): JDialog = super.createDialog(parent).apply {
        isAlwaysOnTop = true
    }
}

/** Shows the native-looking folder chooser and returns the picked folder, or null if cancelled. */
fun chooseFolder(title: String = "Choose a folder of videos", startIn: File? = null): File? {
    val chooser = onTopChooser(startIn).apply {
        dialogTitle = title
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        isAcceptAllFileFilterUsed = false
    }
    return if (chooser.showOpenDialog(DialogOwner.window) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

/** Shows the file chooser allowing several files, or an empty list if cancelled. */
fun chooseFiles(title: String): List<File> {
    val chooser = onTopChooser().apply {
        dialogTitle = title
        fileSelectionMode = JFileChooser.FILES_ONLY
        isMultiSelectionEnabled = true
    }
    return if (chooser.showOpenDialog(DialogOwner.window) == JFileChooser.APPROVE_OPTION) chooser.selectedFiles.toList() else emptyList()
}

/** Opens the file's folder in Explorer/Finder with the file selected where the OS supports it. */
fun revealInFileManager(path: String) {
    val file = File(path)
    runCatching {
        when {
            isWindows -> ProcessBuilder("explorer.exe", "/select,", file.absolutePath).start()
            Desktop.getDesktop().isSupported(Desktop.Action.BROWSE_FILE_DIR) -> Desktop.getDesktop().browseFileDirectory(file)
            else -> Desktop.getDesktop().open(file.parentFile)
        }
    }
}

fun openInBrowser(url: String) {
    runCatching { Desktop.getDesktop().browse(URI(url)) }
}
