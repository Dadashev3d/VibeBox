package com.metrolist.desktop.window

import com.metrolist.desktop.window.jna.User32Extend
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.GDI32
import com.sun.jna.platform.win32.WinDef.DWORD
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.POINT
import com.sun.jna.platform.win32.WinDef.RECT
import com.sun.jna.platform.win32.WinUser
import java.awt.Point
import java.awt.Rectangle
import kotlin.math.abs
import kotlin.math.roundToInt

/** The taskbar of the main screen, in physical pixels. */
internal data class WindowsTaskbar(
    val handle: HWND,
    val bounds: Rectangle,
    val screen: Rectangle,
    /** Where the icons near the clock begin. */
    val trayLeft: Int?,
    val scale: Float,
) {
    val isHorizontal: Boolean get() = bounds.width > bounds.height

    /** An auto-hidden taskbar slides out and leaves a line of a few pixels. */
    val isOnScreen: Boolean get() = bounds.intersection(screen).height > bounds.height / 2
}

/** What VibeBox needs from Windows to keep a small window of its own over the taskbar. */
internal object WindowsTaskbarPlacement {
    private const val GW_HWNDPREV = 3L
    private const val GW_OWNER = 4L
    private const val GWLP_HWNDPARENT = -8
    private const val WS_EX_TOOLWINDOW = 0x00000080
    private const val WS_EX_APPWINDOW = 0x00040000
    private const val WS_EX_NOACTIVATE = 0x08000000
    private const val MAX_WINDOWS_ABOVE = 400
    private const val KEEP_IN_PLACE = WinUser.SWP_NOMOVE or WinUser.SWP_NOSIZE or WinUser.SWP_NOACTIVATE
    private val topmost = HWND(Pointer.createConstant(-1L))

    /** The desktop itself, Start, search and the task switcher: they fill the screen but are not a film or a game. */
    private val desktopClasses =
        setOf(
            "Progman",
            "WorkerW",
            "Shell_TrayWnd",
            "Shell_SecondaryTrayWnd",
            "Windows.UI.Core.CoreWindow",
            "XamlExplorerHostIslandWindow",
            "MultitaskingViewFrame",
            "ForegroundStaging",
        )

    private val user32 get() = User32Extend.instance

    fun taskbar(): WindowsTaskbar? {
        val api = user32 ?: return null
        val handle = api.FindWindow("Shell_TrayWnd", null) ?: return null
        val bounds = bounds(handle)?.takeIf { it.width > 0 && it.height > 0 } ?: return null
        val tray = api.FindWindowEx(handle, null, "TrayNotifyWnd", null)?.let(::bounds)
        return WindowsTaskbar(
            handle = handle,
            bounds = bounds,
            screen = screenOf(handle) ?: return null,
            trayLeft = tray?.x?.takeIf { it > bounds.x + bounds.width / 2 },
            scale = scaleOf(handle),
        )
    }

    fun bounds(handle: HWND): Rectangle? {
        val rect = RECT()
        if (user32?.GetWindowRect(handle, rect) != true) return null
        return rect.toRectangle()
    }

    fun scaleOf(handle: HWND): Float = (user32?.GetDpiForWindow(handle)?.toInt()?.takeIf { it > 0 } ?: 96) / 96f

    fun screenOf(handle: HWND): Rectangle? = monitorArea(user32?.MonitorFromWindow(handle, WinUser.MONITOR_DEFAULTTONEAREST), work = false)

    /** The part of the screen under [area] that is not covered by the taskbar. */
    fun workAreaAt(area: Rectangle): Rectangle? {
        val rect =
            RECT().apply {
                left = area.x
                top = area.y
                right = area.x + area.width
                bottom = area.y + area.height
            }
        return monitorArea(user32?.MonitorFromRect(rect, WinUser.MONITOR_DEFAULTTONEAREST), work = true)
    }

    fun cursor(): Point? {
        val point = POINT()
        return if (user32?.GetCursorPos(point) == true) Point(point.x, point.y) else null
    }

    /** A game, a film or a presentation that takes the whole [screen]. */
    fun isScreenTaken(screen: Rectangle): Boolean {
        val api = user32 ?: return false
        val active = api.GetForegroundWindow() ?: return false
        val area = bounds(active) ?: return false
        if (!area.contains(screen)) return false
        val name = CharArray(64)
        val length = api.GetClassName(active, name, name.size)
        return String(name, 0, length.coerceAtLeast(0)) !in desktopClasses
    }

    /** No button on the taskbar, no place in Alt+Tab, no focus taken from other programs. */
    fun prepare(handle: HWND) {
        val api = user32 ?: return
        val style = api.GetWindowLong(handle, WinUser.GWL_EXSTYLE)
        api.SetWindowLong(handle, WinUser.GWL_EXSTYLE, (style or WS_EX_TOOLWINDOW or WS_EX_NOACTIVATE) and WS_EX_APPWINDOW.inv())
        api.SetWindowPos(handle, topmost, 0, 0, 0, 0, KEEP_IN_PLACE or WinUser.SWP_FRAMECHANGED)
    }

    /** Returns false when the window already stands there. */
    fun move(
        handle: HWND,
        area: Rectangle,
    ): Boolean {
        // Java may cut a pixel off the size of a see-through window, pulling it back would never end.
        val now = bounds(handle)
        if (now != null && now.location == area.location && abs(now.width - area.width) <= 1 && abs(now.height - area.height) <= 1) return false
        user32?.SetWindowPos(handle, topmost, area.x, area.y, area.width, area.height, WinUser.SWP_NOACTIVATE)
        return true
    }

    /** Leaves only [part] of the window, counted from its corner: the rest is neither drawn nor clicked. Null brings all of it back. */
    fun clip(
        handle: HWND,
        part: Rectangle?,
    ) {
        // Windows takes the region over, it is not ours to delete.
        val region = part?.let { GDI32.INSTANCE.CreateRectRgn(it.x, it.y, it.x + it.width, it.y + it.height) }
        user32?.SetWindowRgn(handle, region, true)
    }

    /**
     * Makes the player a window of the taskbar, or its own again when [taskbar] is null. Windows keeps such a window above the
     * taskbar in the same step that lifts the taskbar. Coming back on top afterwards is always late, and the icons blink through.
     */
    fun belongTo(
        handle: HWND,
        taskbar: HWND?,
    ) {
        val api = user32 ?: return
        if (api.GetWindow(handle, DWORD(GW_OWNER)) == taskbar) return
        api.SetWindowLongPtr(handle, GWLP_HWNDPARENT, taskbar?.pointer)
        api.SetWindowPos(handle, topmost, 0, 0, 0, 0, KEEP_IN_PLACE)
    }

    /** Explorer takes the windows of its taskbar along when it closes or starts anew. */
    fun exists(handle: HWND): Boolean = user32?.IsWindow(handle) != false

    fun isVisible(handle: HWND): Boolean = user32?.IsWindowVisible(handle) == true

    /** A click on the taskbar lifts it over every other window, so the player has to come back on top. */
    fun keepAbove(
        handle: HWND,
        taskbar: HWND,
    ): Boolean {
        val api = user32 ?: return false
        var above = api.GetWindow(handle, DWORD(GW_HWNDPREV))
        repeat(MAX_WINDOWS_ABOVE) {
            val current = above ?: return false
            if (current == taskbar) {
                api.SetWindowPos(handle, topmost, 0, 0, 0, 0, KEEP_IN_PLACE)
                return true
            }
            above = api.GetWindow(current, DWORD(GW_HWNDPREV))
        }
        return false
    }

    private fun monitorArea(
        monitor: WinUser.HMONITOR?,
        work: Boolean,
    ): Rectangle? {
        val info = WinUser.MONITORINFO()
        if (monitor == null || user32?.GetMonitorInfo(monitor, info)?.booleanValue() != true) return null
        return (if (work) info.rcWork else info.rcMonitor).toRectangle()
    }
}

/** What the small player is fastened to. */
internal enum class PlayerDock {
    TASKBAR,
    TOP,
    LEFT,
    RIGHT,
    FREE,
    ;

    /** At these edges the player hides and leaves a small tail. */
    val isEdge: Boolean get() = this == TOP || this == LEFT || this == RIGHT
}

/** Where the small player stands: on the taskbar, at an edge of the screen or free on the desktop. All numbers are physical pixels. */
internal object TaskbarPlayerLayout {
    private const val DOCK_WIDTH = 290
    private const val DOCK_HEIGHT = 40
    private const val SIDE_WIDTH = 48
    private const val SIDE_HEIGHT = 206
    private const val FREE_WIDTH = 300
    private const val FREE_HEIGHT = 132
    private const val EDGE = 10

    /** Between the player and the edge of the screen. */
    const val GAP = 4

    /** What is left of the hidden player: how far it sticks out and how long it is along the edge. */
    const val TAIL_DEPTH = 16
    const val TAIL_LENGTH = 48

    /** The pointer this close to an edge, or this much of the player pushed over it, fastens the player there. */
    private const val POINTER_SNAP = 20
    private const val BODY_SNAP = 56

    /** Sizes are rounded down, as Java does it. */
    private fun size(
        dp: Int,
        scale: Float,
    ): Int = (dp * scale).toInt()

    /** [offset] is the distance from the left end of the taskbar in dp, or null for the usual place before the clock. */
    fun docked(
        taskbar: WindowsTaskbar,
        offset: Int?,
    ): Rectangle {
        val scale = taskbar.scale
        val bar = taskbar.bounds
        val width = size(DOCK_WIDTH, scale)
        val height = minOf(size(DOCK_HEIGHT, scale), bar.height - (GAP * scale).roundToInt())
        val edge = (EDGE * scale).roundToInt()
        val end = taskbar.trayLeft ?: (bar.x + bar.width)
        val wanted = if (offset == null) end - width - edge else bar.x + (offset * scale).roundToInt()
        // Right before the clock is a usual place, the player does not lie on the icons there by a few pixels.
        val fitted = if (wanted < end - width / 2 && wanted + width > end) end - width else wanted
        val left = fitted.coerceIn(bar.x, maxOf(bar.x, bar.x + bar.width - width))
        return Rectangle(left, bar.y + (bar.height - height) / 2, width, height)
    }

    fun offset(
        taskbar: WindowsTaskbar,
        area: Rectangle,
    ): Int = ((area.x - taskbar.bounds.x) / taskbar.scale).roundToInt()

    /** The player at the [dock] edge of the screen. [left] and [top] choose the place along the edge. */
    fun atEdge(
        dock: PlayerDock,
        left: Int,
        top: Int,
        scale: Float,
        workArea: Rectangle,
    ): Rectangle {
        val upright = dock != PlayerDock.TOP
        val width = size(if (upright) SIDE_WIDTH else DOCK_WIDTH, scale)
        val height = size(if (upright) SIDE_HEIGHT else DOCK_HEIGHT, scale)
        val gap = (GAP * scale).roundToInt()
        val lastLeft = workArea.x + workArea.width - width - gap
        val x =
            when (dock) {
                PlayerDock.LEFT -> workArea.x + gap
                PlayerDock.RIGHT -> lastLeft
                else -> left.coerceIn(workArea.x + gap, maxOf(workArea.x + gap, lastLeft))
            }
        val y = if (upright) top.coerceIn(workArea.y + gap, maxOf(workArea.y + gap, workArea.y + workArea.height - height - gap)) else workArea.y + gap
        return Rectangle(x, y, width, height)
    }

    /**
     * The window of the [player] at an edge reaches the edge itself. The pointer mostly rests on the last pixel of the screen, and the
     * tail has to be inside too, otherwise the player would come and go under a still pointer.
     */
    fun edgeWindow(
        dock: PlayerDock,
        player: Rectangle,
        scale: Float,
    ): Rectangle = grown(dock, player, (GAP * scale).roundToInt())

    /** The player inside its [window], the reverse of [edgeWindow]. */
    fun playerIn(
        dock: PlayerDock,
        window: Rectangle,
        scale: Float,
    ): Rectangle = grown(dock, window, -(GAP * scale).roundToInt())

    private fun grown(
        dock: PlayerDock,
        area: Rectangle,
        by: Int,
    ) = when (dock) {
        PlayerDock.LEFT -> Rectangle(area.x - by, area.y, area.width + by, area.height)
        PlayerDock.RIGHT -> Rectangle(area.x, area.y, area.width + by, area.height)
        PlayerDock.TOP -> Rectangle(area.x, area.y - by, area.width, area.height + by)
        else -> Rectangle(area)
    }

    /** The tail at the edge of the screen, in the middle of the [window] it belongs to. */
    fun tail(
        dock: PlayerDock,
        window: Rectangle,
        scale: Float,
    ): Rectangle {
        val depth = (TAIL_DEPTH * scale).roundToInt()
        val length = (TAIL_LENGTH * scale).roundToInt()
        val middle = window.y + (window.height - length) / 2
        return when (dock) {
            PlayerDock.LEFT -> Rectangle(window.x, middle, depth, length)
            PlayerDock.RIGHT -> Rectangle(window.x + window.width - depth, middle, depth, length)
            PlayerDock.TOP -> Rectangle(window.x + (window.width - length) / 2, window.y, length, depth)
            else -> Rectangle(window)
        }
    }

    /** The edge the player is pulled to while its free form would stand at [left], [top] with the pointer at [cursor]. */
    fun edgeAt(
        cursor: Point,
        left: Int,
        top: Int,
        scale: Float,
        workArea: Rectangle,
    ): PlayerDock {
        val size = free(0, 0, scale, null)
        val right = workArea.x + workArea.width
        val pointer = POINTER_SNAP * scale
        val body = BODY_SNAP * scale

        fun pull(
            distance: Int,
            outside: Int,
        ) = maxOf(1 - distance / pointer, outside / body - 1)
        return listOf(
            PlayerDock.LEFT to pull(cursor.x - workArea.x, workArea.x - left),
            PlayerDock.RIGHT to pull(right - 1 - cursor.x, left + size.width - right),
            PlayerDock.TOP to pull(cursor.y - workArea.y, workArea.y - top),
        ).filter { it.second > 0f }.maxByOrNull { it.second }?.first ?: PlayerDock.FREE
    }

    fun free(
        left: Int,
        top: Int,
        scale: Float,
        workArea: Rectangle?,
    ): Rectangle {
        val area = Rectangle(left, top, size(FREE_WIDTH, scale), size(FREE_HEIGHT, scale))
        if (workArea == null) return area
        val gap = (GAP * scale).roundToInt()
        area.x = left.coerceIn(workArea.x + gap, maxOf(workArea.x + gap, workArea.x + workArea.width - area.width - gap))
        area.y = top.coerceIn(workArea.y + gap, maxOf(workArea.y + gap, workArea.y + workArea.height - area.height - gap))
        return area
    }
}
