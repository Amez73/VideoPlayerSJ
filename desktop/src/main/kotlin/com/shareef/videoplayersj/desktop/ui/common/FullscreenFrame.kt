package com.shareef.videoplayersj.desktop.ui.common

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinUser
import java.awt.Frame
import java.awt.Rectangle
import java.awt.Window

private const val WS_CAPTION = 0x00C00000
private const val WS_THICKFRAME = 0x00040000
private const val FRAME_STYLES = WS_CAPTION or WS_THICKFRAME
private const val SWP_FLAGS = WinUser.SWP_NOMOVE or WinUser.SWP_NOSIZE or WinUser.SWP_NOZORDER or
    WinUser.SWP_NOACTIVATE or WinUser.SWP_FRAMECHANGED

private val onWindows = System.getProperty("os.name").startsWith("Windows")

/**
 * Whether fullscreen is done as a borderless window covering the monitor. On Windows, Compose's
 * own fullscreen is AWT's exclusive full-screen mode: file choosers open behind it, switching to
 * another app minimises it, and restoring it snaps straight back to fullscreen. Video players
 * and browsers use a borderless window instead, which behaves like any other window.
 */
val useBorderlessFullscreen = onWindows

/** The windowed size and position to return to when leaving fullscreen. */
class WindowedBounds {
    internal var bounds: Rectangle? = null
    internal var maximized = false
}

/** Makes [window] a borderless window covering its monitor, or puts it back how it was. */
fun applyBorderlessFullscreen(window: Frame, fullscreen: Boolean, saved: WindowedBounds) {
    if (fullscreen) {
        if (saved.bounds == null) {
            saved.maximized = window.extendedState and Frame.MAXIMIZED_BOTH != 0
            // Un-maximising first, so the bounds saved are the ones to restore to.
            if (saved.maximized) window.extendedState = Frame.NORMAL
            saved.bounds = window.bounds
        }
        setTitleBarHidden(window, true)
        window.bounds = window.graphicsConfiguration.bounds
    } else {
        val bounds = saved.bounds ?: return
        setTitleBarHidden(window, false)
        window.bounds = bounds
        if (saved.maximized) window.extendedState = Frame.MAXIMIZED_BOTH
        saved.bounds = null
    }
}

/** Hides or restores the title bar and resize border on Windows; does nothing elsewhere. */
private fun setTitleBarHidden(window: Window, hidden: Boolean) {
    if (!onWindows || !window.isDisplayable) return
    runCatching {
        val hwnd = HWND(Native.getComponentPointer(window) ?: Pointer.NULL)
        val style = User32.INSTANCE.GetWindowLong(hwnd, WinUser.GWL_STYLE)
        val updated = if (hidden) style and FRAME_STYLES.inv() else style or FRAME_STYLES
        if (updated == style) return
        User32.INSTANCE.SetWindowLong(hwnd, WinUser.GWL_STYLE, updated)
        User32.INSTANCE.SetWindowPos(hwnd, null, 0, 0, 0, 0, SWP_FLAGS)
    }
}
