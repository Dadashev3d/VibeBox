package com.metrolist.shared.youtube.logging

import com.metrolist.shared.utils.LogBridge
import com.metrolist.shared.youtube.playback.PlaybackEventLevel
import com.metrolist.shared.youtube.playback.PlaybackEventLog

private val signInTags = setOf("YouTubeSession", "YouTubeAuth", "WindowsSignInProfile", "WindowsLoginHelper", "DesktopAuth")

/** The log of the app drops ordinary output unless detailed logging is on, and lost every reason for a refused sign-in. */
private fun keepSignInLine(
    tag: String,
    message: String,
): Boolean {
    val sink = LogBridge.signInSink
    if (tag !in signInTags || sink == null) return false
    sink(tag, message)
    return true
}

actual object YtLogger {
    actual fun d(
        tag: String,
        message: String,
    ) {
        PlaybackEventLog.captureYtLogger(PlaybackEventLevel.DEBUG, tag, message)
    }

    actual fun w(
        tag: String,
        message: String,
    ) {
        PlaybackEventLog.captureYtLogger(PlaybackEventLevel.WARN, tag, message)
        if (!keepSignInLine(tag, message)) println("W/$tag: $message")
    }

    actual fun e(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        PlaybackEventLog.captureYtLogger(PlaybackEventLevel.ERROR, tag, message, throwable)
        if (!keepSignInLine(tag, message)) println("E/$tag: $message")
        throwable?.printStackTrace()
    }
}
