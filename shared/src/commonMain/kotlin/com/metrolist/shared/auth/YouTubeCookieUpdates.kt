package com.metrolist.shared.auth

import com.metrolist.innertubex.utils.parseCookieString
import com.metrolist.shared.constants.YouTubeCookieUpdatesKey
import com.metrolist.shared.deviceconnect.DeviceCrypto
import com.metrolist.shared.deviceconnect.toBase64
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.state.GlobalInnerTube
import com.metrolist.shared.youtube.logging.YtLogger
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.statement.request
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import io.ktor.http.parseServerSetCookieHeader
import io.ktor.util.date.GMTDate
import kotlinx.atomicfu.locks.ReentrantLock
import kotlinx.atomicfu.locks.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

private val renewableCookieNames =
    setOf(
        "__Secure-1PSIDTS",
        "__Secure-3PSIDTS",
        "LOGIN_INFO",
        "SID",
        "HSID",
        "SSID",
        "APISID",
        "SAPISID",
        "__Secure-1PSID",
        "__Secure-3PSID",
        "__Secure-1PAPISID",
        "__Secure-3PAPISID",
    )

/**
 * Sign-in cookies that YouTube renewed. They are stored next to the original ones and take over only while no session
 * is live, because replacing the cookies of a live session cancels its requests and looks like an account switch.
 */
internal object YouTubeCookieUpdates {
    // Also held when the stored sign-in is replaced or erased, so a late answer cannot bring it back.
    val lock = ReentrantLock()

    fun isPending(): Boolean = renewedCookie() != Settings.shared.innerTubeCookie

    /** The stored sign-in with the renewed values in place. */
    fun renewedCookie(): String {
        val stored = Settings.shared.innerTubeCookie
        val renewed = stored.withCookies(pendingFor(stored))
        // Without a data sync id the account is recognised by this credential alone.
        val sameAccount =
            Settings.shared.dataSyncId.isNotBlank() ||
                supportedYouTubeAuthCredential(renewed) == supportedYouTubeAuthCredential(stored)
        return if (sameAccount) renewed else stored
    }

    fun applyIfSignedOut() =
        lock.withLock {
            if (Settings.shared.credentialsPending || Settings.shared.youTubeCookieUpdates.isEmpty() ||
                !GlobalInnerTube.instance.cookie.isNullOrBlank()
            ) {
                return@withLock
            }
            // The original sign-in still works when the secret store cannot be written now.
            try {
                val stored = Settings.shared.innerTubeCookie
                val renewed = renewedCookie()
                if (renewed == stored) return@withLock
                // Nobody has asked YouTube about the new values yet, so the replaced ones stay within reach.
                val known = parseCookieString(renewed)
                val previous = parseCookieString(stored).filter { (name, value) -> known[name] != value }
                Settings.shared.applyStringBatch(
                    mapOf(
                        "innerTubeCookie" to renewed,
                        YouTubeCookieUpdatesKey to "$PREVIOUS${owner(renewed)} ${"".withCookies(previous)}",
                    ),
                )
                YtLogger.w("YouTubeAuth", "Renewed cookies are in use count=${previous.size}")
            } catch (error: Exception) {
                YtLogger.w("YouTubeAuth", "Renewed cookies were not applied type=${error::class.simpleName}")
            }
        }

    /** Offers the values that the last [applyIfSignedOut] replaced. Returns whether there are any. */
    fun offerPrevious(): Boolean =
        lock.withLock {
            val updates = Settings.shared.youTubeCookieUpdates
            if (!updates.startsWith(PREVIOUS)) return@withLock false
            Settings.shared.youTubeCookieUpdates = updates.removePrefix(PREVIOUS)
            isPending()
        }

    fun accept(
        host: String,
        sentCookie: String,
        setCookieHeaders: List<String>,
        now: GMTDate = GMTDate(),
    ) {
        if (!isYouTubeHost(host)) return
        val received = setCookieHeaders.mapNotNull { renewedValue(it, now) }.toMap()
        if (received.isEmpty()) return
        lock.withLock {
            val stored = Settings.shared.innerTubeCookie
            if (!hasSupportedYouTubeAuthCookie(stored)) return
            val sent = renewableValues(sentCookie)
            val known = renewableValues(renewedCookie())
            if (sent != renewableValues(stored) && sent != known) return
            val pending = pendingFor(stored)
            val updated = pending + received.filter { (name, value) -> known[name] != value }
            if (updated == pending) return
            Settings.shared.youTubeCookieUpdates = "${owner(stored)} ${"".withCookies(updated)}"
            YtLogger.w("YouTubeAuth", "Sign-in cookies renewed count=${updated.size}")
        }
    }

    /** Takes a whole newer copy of the sign-in that [stored] belongs to. Returns whether there is something new to try. */
    fun offer(
        stored: String,
        fresh: String,
    ): Boolean =
        lock.withLock {
            if (Settings.shared.innerTubeCookie != stored || !hasSupportedYouTubeAuthCookie(fresh)) return@withLock false
            val known = parseCookieString(stored)
            val updated = parseCookieString(fresh).filter { (name, value) -> known[name] != value }
            if (updated.isEmpty()) return@withLock false
            Settings.shared.youTubeCookieUpdates = "${owner(stored)} ${"".withCookies(updated)}"
            YtLogger.w("YouTubeAuth", "Sign-in cookies read from the browser count=${updated.size}")
            isPending()
        }

    private const val PREVIOUS = "previous:"

    // A restored backup can replace the stored cookies, so the renewals name the ones they belong to.
    private fun owner(cookie: String) = DeviceCrypto.sha256(cookie.encodeToByteArray()).toBase64()

    private fun pendingFor(cookie: String): Map<String, String> {
        val updates = Settings.shared.youTubeCookieUpdates
        if (updates.isEmpty() || updates.substringBefore(' ') != owner(cookie)) return emptyMap()
        return parseCookieString(updates.substringAfter(' '))
    }

    private fun renewableValues(cookie: String) = parseCookieString(cookie).filterKeys { it in renewableCookieNames }

    private fun renewedValue(
        header: String,
        now: GMTDate,
    ): Pair<String, String>? {
        val cookie = runCatching { parseServerSetCookieHeader(header) }.getOrNull() ?: return null
        val maxAge = cookie.maxAge
        val expires = cookie.expires
        val removed = if (maxAge != null) maxAge <= 0 else expires != null && expires <= now
        val domain = cookie.domain?.removePrefix(".")
        return (cookie.name to cookie.value).takeIf { (name, value) ->
            name in renewableCookieNames && !removed && (domain.isNullOrEmpty() || domain.equals("youtube.com", ignoreCase = true)) &&
                value.isNotEmpty() && value.all { it in '!'..'~' && it != ';' }
        }
    }

    private fun String.withCookies(updates: Map<String, String>): String {
        if (updates.isEmpty()) return this
        val added = updates.toMutableMap()
        val parts =
            split(';').map(String::trim).filter(String::isNotEmpty).map { part ->
                val name = part.substringBefore('=').trim()
                val value = updates[name] ?: return@map part
                added.remove(name)
                "$name=$value"
            }
        return (parts + added.map { (name, value) -> "$name=$value" }).joinToString("; ")
    }
}

private fun isYouTubeHost(host: String) = host == "youtube.com" || host.endsWith(".youtube.com")

/** Hands the cookies YouTube renews to [YouTubeCookieUpdates]. */
internal val YouTubeCookieRenewal =
    createClientPlugin("YouTubeCookieRenewal") {
        onResponse { response ->
            val url = response.request.url
            if (!isYouTubeHost(url.host) || !response.status.isSuccess()) return@onResponse
            val renewed = response.headers.getAll(HttpHeaders.SetCookie) ?: return@onResponse
            val sent = response.request.headers[HttpHeaders.Cookie] ?: return@onResponse
            try {
                withContext(Dispatchers.IO) { YouTubeCookieUpdates.accept(url.host, sent, renewed) }
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                YtLogger.w("YouTubeAuth", "Renewed cookies were not stored type=${error::class.simpleName}")
            }
        }
    }
