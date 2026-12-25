package com.metrolist.desktop.auth

import com.metrolist.shared.BuildConfig
import com.metrolist.shared.auth.YouTubeSignInRenewal
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.utils.XdgUtils
import com.metrolist.shared.utils.deleteWebViewProfileDirectory
import com.metrolist.shared.youtube.logging.YtLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * The browser of the last sign-in. metro-wv2-helper opens it again without a window to read the cookies YouTube has given
 * it since then. Signing out erases the folder, see clearWebCookies.
 */
internal class WindowsSignInProfile(
    private val home: File = XdgUtils.windowsAppHome(),
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val runHelper: suspend (List<String>) -> String = ::runWindowsLoginHelper,
) {
    private val root = File(home, "login-helper")
    private val signingIn = mutableSetOf<File>()
    private val renewing = Mutex()
    private var pausedUntil: TimeMark? = null

    /** Every sign-in gets a folder of its own: an old one would sign in to its old account without asking. */
    fun create(): File =
        synchronized(this) {
            File(root, UUID.randomUUID().toString()).also(signingIn::add)
        }

    /** Remembers which sign-in the browser in [profile] belongs to; null when nobody signed in. */
    fun finish(
        profile: File,
        cookie: String?,
    ) = synchronized(this) {
        signingIn -= profile
        val id = cookie?.let(YouTubeSignInRenewal::signInId)
        if (id != null && profile.isDirectory) {
            File(profile, OWNERS).appendText("$id\n")
        } else {
            erase(profile)
        }
    }

    /** Leaves only the browser of the stored sign-in. */
    fun removeOthers(storedCookie: String) =
        synchronized(this) {
            val kept = find(storedCookie)
            root.listFiles().orEmpty().filter { it != kept && it !in signingIn }.forEach(::erase)
        }

    fun hasBrowser(storedCookie: String): Boolean = synchronized(this) { find(storedCookie) } != null

    suspend fun renew(storedCookie: String): String? {
        if (!renewing.tryLock()) return null
        try {
            val profile = synchronized(this) { find(storedCookie) }
            if (profile == null || pausedUntil?.hasPassedNow() == false) {
                YtLogger.w(TAG, "Sign-in not renewed hasBrowser=${profile != null}")
                return null
            }
            pausedUntil = timeSource.markNow() + PAUSE_AFTER_FAILURE
            val output = withTimeoutOrNull(RENEWAL_TIMEOUT) { runHelper(listOf("--renew", "--profile", profile.absolutePath)) }
            val cookie =
                output
                    ?.takeIf(String::isNotBlank)
                    ?.let {
                        Json
                            .parseToJsonElement(it)
                            .jsonObject["cookie"]
                            ?.jsonPrimitive
                            ?.content
                    }
            YtLogger.w(TAG, "Sign-in read from its browser found=${cookie != null} timedOut=${output == null}")
            val id = cookie?.let(YouTubeSignInRenewal::signInId) ?: return null
            pausedUntil = timeSource.markNow() + PAUSE_AFTER_SUCCESS
            // Google can replace the cookie that names the sign-in, so the folder answers to both names.
            synchronized(this) {
                if (profile.isDirectory && id !in owners(profile)) File(profile, OWNERS).appendText("$id\n")
            }
            return cookie
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            YtLogger.w(TAG, "Sign-in renewal failed type=${error::class.simpleName}")
            return null
        } finally {
            renewing.unlock()
        }
    }

    private fun find(cookie: String): File? {
        val id = YouTubeSignInRenewal.signInId(cookie) ?: return null
        return root.listFiles().orEmpty().filter { it.isDirectory && id in owners(it) }.maxByOrNull(File::lastModified)
    }

    private fun owners(profile: File): List<String> =
        File(profile, OWNERS).takeIf(File::isFile)?.let { file -> runCatching { file.readLines() }.getOrNull() }.orEmpty()

    private fun erase(profile: File) {
        runCatching { deleteWebViewProfileDirectory(profile, home) }
            .onFailure { YtLogger.w(TAG, "Old sign-in browser was not removed type=${it::class.simpleName}") }
    }

    companion object {
        private const val TAG = "WindowsSignInProfile"
        private const val OWNERS = "owner"
        // Shorter than the first late recheck, which would otherwise find the browser paused.
        private val PAUSE_AFTER_FAILURE = 4.minutes

        // A copy taken from a browser that Google bound to this computer can be refused again within minutes.
        private val PAUSE_AFTER_SUCCESS = 2.minutes
        private val RENEWAL_TIMEOUT = 60.seconds

        val instance by lazy { WindowsSignInProfile() }

        fun install(scope: CoroutineScope) {
            YouTubeSignInRenewal.provider = instance::renew
            // Unreadable credentials look like a missing sign-in, and its browser must survive that.
            if (Settings.shared.credentialsPending) return
            val stored = Settings.shared.innerTubeCookie
            scope.launch(Dispatchers.IO) {
                instance.removeOthers(stored)
                YtLogger.w(TAG, "Start version=${BuildConfig.APP_VERSION} signedIn=${stored.isNotBlank()} hasBrowser=${instance.hasBrowser(stored)}")
            }
        }
    }
}

private suspend fun runWindowsLoginHelper(arguments: List<String>): String {
    val helper = windowsLoginHelperExecutable()
    check(withContext(Dispatchers.IO) { helper.exists() }) { "Login helper is missing" }
    return readWindowsLoginHelperOutput(ProcessBuilder(listOf(helper.absolutePath) + arguments))
}
