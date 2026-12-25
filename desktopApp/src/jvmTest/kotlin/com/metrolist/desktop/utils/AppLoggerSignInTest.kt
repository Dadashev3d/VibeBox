package com.metrolist.desktop.utils

import com.metrolist.shared.utils.LogBridge
import com.metrolist.shared.youtube.logging.YtLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppLoggerSignInTest {
    @Test
    fun reasonsForARefusedSignInAreKeptWithoutDetailedLogging() {
        val directory = Files.createTempDirectory("vibebox-log").toFile()
        val scope = CoroutineScope(Dispatchers.IO + Job())
        val out = System.out
        val err = System.err
        try {
            AppLogger.initialize(scope, directory)
            AppLogger.setEnabled(false)
            YtLogger.w("YouTubeSession", "Sign-in check account_menu status=401 reason=(UNAUTHENTICATED, SESSION_COOKIE_EXPIRED) clock=right")
            YtLogger.w("YouTubeSession", "cookie: SAPISID=hidden; SID=hidden")
            YtLogger.w("StreamResolver", "ordinary line")
            AppLogger.flush()
            val log = File(directory, "app.log").readText()
            assertTrue("status=401 reason=(UNAUTHENTICATED, SESSION_COOKIE_EXPIRED) clock=right" in log, log)
            assertFalse("hidden" in log)
            assertFalse("ordinary line" in log)
        } finally {
            AppLogger.shutdown()
            LogBridge.sink = null
            LogBridge.signInSink = null
            System.setOut(out)
            System.setErr(err)
            scope.cancel()
            directory.deleteRecursively()
        }
    }
}
