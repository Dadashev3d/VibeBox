package com.metrolist.shared.auth

import com.metrolist.shared.youtube.logging.YtLogger
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.fromHttpToGmtDate
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.math.abs
import kotlin.time.Clock

/** What YouTube said about the sign-in in one answer. Holds nothing that identifies the account. */
internal data class SignInAnswer(
    val status: Int,
    /** Null when the answer does not tell. */
    val signedIn: Boolean?,
    /** Google's own words for a refusal, for example UNAUTHENTICATED, SESSION_COOKIE_EXPIRED. */
    val reason: String?,
    val fromYouTube: Boolean,
) {
    /** A 403 is also what a proxy, a VPN or a region block answers, so it needs the word of Google. */
    val refusesSignIn: Boolean
        get() =
            signedIn == false || status == 401 ||
                (status == 403 && reason != null && ("UNAUTHENTICATED" in reason || "SESSION_COOKIE" in reason || "CREDENTIALS" in reason))

    // Without the brackets the log takes a long reason for a secret and hides it.
    override fun toString() = "status=$status signedIn=${signedIn ?: "unknown"} reason=(${reason ?: "none"}) fromYouTube=$fromYouTube"
}

internal fun signInAnswer(
    status: Int,
    body: JsonObject?,
): SignInAnswer {
    val error = body?.get("error") as? JsonObject
    val reasons =
        listOf(error?.get("status")) + (error?.get("details") as? JsonArray).orEmpty().map { (it as? JsonObject)?.get("reason") }
    return SignInAnswer(
        status = status,
        signedIn = body?.signedInMark(),
        reason = reasons.mapNotNull { it.enumText() }.distinct().joinToString(", ").ifEmpty { null },
        fromYouTube = body != null,
    )
}

/** Null when the answer carries neither of the two marks. */
private fun JsonObject.signedInMark(): Boolean? {
    val context = this["responseContext"] as? JsonObject ?: return null
    val loggedOut = ((context["mainAppWebResponseContext"] as? JsonObject)?.get("loggedOut") as? JsonPrimitive)?.contentOrNull
    if (loggedOut != null) return loggedOut != "true"
    val marks =
        (context["serviceTrackingParams"] as? JsonArray)
            .orEmpty()
            .mapNotNull { it as? JsonObject }
            .filter { (it["service"] as? JsonPrimitive)?.contentOrNull == "GFEEDBACK" }
            .flatMap { (it["params"] as? JsonArray).orEmpty() }
            .mapNotNull { it as? JsonObject }
            .filter { (it["key"] as? JsonPrimitive)?.contentOrNull == "logged_in" }
            .mapNotNull { (it["value"] as? JsonPrimitive)?.contentOrNull }
    return if (marks.isEmpty()) null else "0" !in marks
}

// Only a name such as SESSION_COOKIE_EXPIRED may reach the log, never free text of an answer.
private fun Any?.enumText(): String? =
    (this as? JsonPrimitive)?.contentOrNull?.takeIf { text -> text.length in 1..39 && text.all { it in 'A'..'Z' || it == '_' } }

/** Lines about the sign-in. The desktop log keeps them even without detailed logging, so they never name an account. */
internal object SignInLog {
    const val TAG = "YouTubeSession"

    fun write(message: String) = YtLogger.w(TAG, message)
}

/** A wrong clock makes YouTube refuse a good sign-in, because the signature of a request contains the time. */
internal fun HttpResponse.clockDifferenceSeconds(now: Long = Clock.System.now().toEpochMilliseconds()): Long? =
    headers[HttpHeaders.Date]?.let { runCatching { (now - it.fromHttpToGmtDate().timestamp) / 1000 }.getOrNull() }

internal fun clockNote(seconds: Long?): String =
    when {
        seconds == null -> "clock=unknown"
        abs(seconds) < 60 -> "clock=right"
        else -> "clock=${seconds}s"
    }
