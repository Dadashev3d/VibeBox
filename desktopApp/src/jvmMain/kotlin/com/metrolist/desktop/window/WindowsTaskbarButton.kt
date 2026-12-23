package com.metrolist.desktop.window

import com.metrolist.desktop.utils.AppLogger
import com.sun.jna.platform.win32.COM.COMUtils
import com.sun.jna.platform.win32.COM.Unknown
import com.sun.jna.platform.win32.Guid.CLSID
import com.sun.jna.platform.win32.Guid.IID
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WTypes
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinNT.HRESULT
import com.sun.jna.ptr.PointerByReference

/** Takes the button of a window off the Windows taskbar and puts it back. The window stays in Alt+Tab. */
internal object WindowsTaskbarButton {
    private const val INITIALIZE = 3
    private const val ADD = 4
    private const val DELETE = 5

    // Used only on the taskbar thread, which has created it.
    private var taskbarList: TaskbarList? = null
    private var failureLogged = false

    private class TaskbarList(
        address: PointerByReference,
    ) : Unknown(address.value) {
        fun call(
            method: Int,
            vararg arguments: Any,
        ) {
            val result = _invokeNativeObject(method, arrayOf(pointer, *arguments), HRESULT::class.java) as HRESULT
            check(!COMUtils.FAILED(result)) { "ITaskbarList call $method failed: 0x%08x".format(result.toInt()) }
        }
    }

    fun hide(window: HWND) = change(DELETE, window)

    /** A window hidden to the tray has no button, Windows makes one when it shows the window again. */
    fun restore(window: HWND) = change(ADD, window)

    private fun change(
        method: Int,
        window: HWND,
    ) {
        windowsTaskbarExecutor.execute {
            try {
                if (method == DELETE || User32.INSTANCE.IsWindowVisible(window)) open().call(method, window)
            } catch (error: Exception) {
                // The player asks again every two seconds.
                if (!failureLogged) AppLogger.warning("WindowsTaskbar", "The taskbar button did not change", error)
                failureLogged = true
            }
        }
    }

    private fun open(): TaskbarList =
        taskbarList ?: run {
            val address = PointerByReference()
            val result =
                Ole32.INSTANCE.CoCreateInstance(
                    CLSID("{56FDF344-FD6D-11D0-958A-006097C9A090}"),
                    null,
                    WTypes.CLSCTX_INPROC_SERVER,
                    IID("{56FDF342-FD6D-11D0-958A-006097C9A090}"),
                    address,
                )
            check(!COMUtils.FAILED(result)) { "No ITaskbarList: 0x%08x".format(result.toInt()) }
            TaskbarList(address).also {
                it.call(INITIALIZE)
                taskbarList = it
            }
        }
}
