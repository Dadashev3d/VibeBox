package com.metrolist.shared.auth

import com.metrolist.innertubex.utils.sanitizeCookieString
import com.metrolist.shared.deviceconnect.DeviceCrypto
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.youtube.logging.YtLogger
import kotlinx.coroutines.CancellationException
import kotlin.concurrent.Volatile

/**
 * YouTube replaces the cookies of a sign-in all the time, and a copy that is not replaced with them is refused sooner or
 * later. The browser that signed in keeps up with it, so a platform that still has this browser takes a new copy from it.
 */
object YouTubeSignInRenewal {
    /** Gets the stored cookies and returns the ones the browser has now, or null when it has none for this sign-in. */
    @Volatile
    var provider: (suspend (storedCookie: String) -> String?)? = null

    /** The same for every copy of one sign-in, and tells nothing about the cookies. */
    @OptIn(ExperimentalStdlibApi::class)
    fun signInId(cookie: String): String? =
        supportedYouTubeAuthCredential(cookie)?.let { DeviceCrypto.sha256(it.encodeToByteArray()).toHexString() }

    /** Puts newer cookies next to the stored ones. The caller still has to ask YouTube about them. */
    internal suspend fun renew(): Boolean {
        val read = provider ?: return false
        val stored = Settings.shared.innerTubeCookie
        if (Settings.shared.credentialsPending || !hasSupportedYouTubeAuthCookie(stored)) return false
        return try {
            val fresh = read(stored) ?: return false
            YouTubeCookieUpdates.offer(stored, sanitizeCookieString(fresh))
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            YtLogger.w("YouTubeAuth", "Sign-in renewal failed type=${error::class.simpleName}")
            false
        }
    }
}
