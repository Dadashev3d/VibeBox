package com.metrolist.shared.auth

import com.metrolist.innertubex.InnerTube
import com.metrolist.shared.youtube.logging.YtLogger
import kotlinx.atomicfu.locks.ReentrantLock
import kotlinx.atomicfu.locks.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal enum class SignInCheck {
    ACCEPTED,
    REJECTED,

    /** No connection, a server error or an unreadable answer: says nothing about the sign-in. */
    UNKNOWN,
}

/**
 * Keeps the user signed in through a single refusal: the session is forgotten only when every recheck is refused too.
 * The stored sign-in is never erased here, and it is tried again later in case YouTube accepts it once more.
 */
internal class YouTubeSessionRecheck(
    private val scope: CoroutineScope,
    private val innerTube: InnerTube,
    private val checkLive: suspend () -> SignInCheck,
    private val checkStored: suspend () -> SignInCheck,
    private val hasRenewedCookies: () -> Boolean,
    private val restoreStored: () -> Unit,
    private val onSignedOut: () -> Unit,
    private val refresh: suspend () -> Unit,
    private val renewSignIn: suspend () -> Boolean = { false },
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    // Held while a verdict is applied, so a sign-out or an account switch is never overwritten by it.
    private val lock = ReentrantLock()
    private var job: Job? = null
    private var checkedLogin: List<String?>? = null
    private var refreshedAt: TimeMark? = null

    fun suspect(rejected: InnerTube.SessionSnapshot) {
        val login = rejected.login()
        lock.withLock {
            if (innerTube.sessionSnapshot().login() != login || (checkedLogin == login && job?.isActive == true)) return
            job?.cancel()
            checkedLogin = login
            YouTubeSessionState.setRechecking(true)
            job =
                scope.launch {
                    try {
                        recheck(login)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (error: Exception) {
                        YtLogger.e(TAG, "Session recheck failed type=${error::class.simpleName}")
                    } finally {
                        val finished = currentCoroutineContext()[Job]
                        lock.withLock { if (job === finished) YouTubeSessionState.setRechecking(false) }
                    }
                }
        }
    }

    fun cancel() =
        lock.withLock {
            job?.cancel()
            job = null
            YouTubeSessionState.setRechecking(false)
        }

    private suspend fun recheck(login: List<String?>) {
        val isLive = { innerTube.sessionSnapshot().login() == login }
        if (isAccepted(FIRST_PAUSE, checkLive, isLive)) {
            keep(login)
            return
        }
        // A copy that is out of date stays refused, so waiting longer does not help it. A newer one can.
        if (replaceWithRenewed(login)) return
        if (isAccepted(NEXT_PAUSES, checkLive, isLive)) {
            keep(login)
            return
        }
        // The running session does not use the renewed cookies yet, so try them before asking to sign in.
        val renewed = hasRenewedCookies() && checkStored() == SignInCheck.ACCEPTED
        applyVerdict {
            forget(login)
            checkedLogin = null
            YouTubeSessionState.setRechecking(renewed)
            if (renewed) restoreStored() else onSignedOut()
        }
        YtLogger.w(TAG, "YouTube refused the session every time renewed=$renewed")
        if (!renewed) {
            if (!isAccepted(RESTORE_PAUSES, ::checkStoredOrRenewed, ::isForgotten)) return
            applyVerdict {
                requireUnchanged(isForgotten())
                YouTubeSessionState.dismissExpiredSessionNotice()
                restoreStored()
            }
            YtLogger.w(TAG, "YouTube accepts the stored session again")
        }
        refreshData()
    }

    private suspend fun keep(login: List<String?>) {
        val last = refreshedAt
        val refusedAgain = last != null && last.elapsedNow() < REFRESH_INTERVAL
        // The account answers, yet something else was refused again right after everything was loaded anew.
        if (refusedAgain && replaceWithRenewed(login)) return
        YtLogger.w(TAG, "YouTube still accepts the session")
        YouTubeSessionState.dismissExpiredSessionNotice()
        if (!refusedAgain) refreshData()
    }

    private suspend fun replaceWithRenewed(login: List<String?>): Boolean {
        val renewed =
            (hasRenewedCookies() && checkStored() == SignInCheck.ACCEPTED) ||
                (renewSignIn() && checkStored() == SignInCheck.ACCEPTED)
        if (!renewed) return false
        applyVerdict {
            forget(login)
            checkedLogin = null
            YouTubeSessionState.dismissExpiredSessionNotice()
            // These requests failed with the old cookies, and the refresh repeats them.
            YouTubeSyncState.clear()
            restoreStored()
        }
        YtLogger.w(TAG, "The session goes on with renewed cookies")
        refreshData()
        return true
    }

    private suspend fun checkStoredOrRenewed(): SignInCheck {
        val result = checkStored()
        return if (result == SignInCheck.REJECTED && renewSignIn()) checkStored() else result
    }

    private suspend fun isAccepted(
        pauses: List<Duration>,
        check: suspend () -> SignInCheck,
        isCurrent: () -> Boolean,
    ): Boolean {
        for (pause in pauses) {
            var wait = pause
            while (true) {
                delay(wait)
                requireUnchanged(isCurrent())
                val result = check()
                requireUnchanged(isCurrent())
                when (result) {
                    SignInCheck.ACCEPTED -> return true
                    SignInCheck.REJECTED -> break
                    SignInCheck.UNKNOWN -> {
                        // Without a connection this can take hours, and the pages have their own message for it.
                        applyVerdict { YouTubeSessionState.setRechecking(false) }
                        wait = (wait * 2).coerceAtMost(MAX_UNKNOWN_PAUSE)
                    }
                }
            }
        }
        return false
    }

    private suspend fun refreshData() {
        applyVerdict { refreshedAt = timeSource.markNow() }
        refresh()
    }

    private suspend fun applyVerdict(action: () -> Unit) {
        val context = currentCoroutineContext()
        lock.withLock {
            context.ensureActive()
            action()
        }
    }

    private fun forget(login: List<String?>) {
        // Visitor data can be published in between, which changes the snapshot but not the login.
        do {
            val live = innerTube.sessionSnapshot()
            requireUnchanged(live.login() == login)
        } while (!invalidateYouTubeSessionIfCurrent(innerTube, live))
    }

    private fun isForgotten() = innerTube.cookie.isNullOrBlank()

    private fun requireUnchanged(unchanged: Boolean) {
        if (!unchanged) throw CancellationException("YouTube session changed")
    }

    private fun InnerTube.SessionSnapshot.login() = listOf(cookie, authUser, dataSyncId)

    private companion object {
        const val TAG = "YouTubeSession"
        val FIRST_PAUSE = listOf(3.seconds)
        val NEXT_PAUSES = listOf(10.seconds, 30.seconds)

        // 5, 15 and 60 minutes after the session was forgotten.
        val RESTORE_PAUSES = listOf(5.minutes, 10.minutes, 45.minutes)
        val MAX_UNKNOWN_PAUSE = 10.minutes
        val REFRESH_INTERVAL = 10.minutes
    }
}
