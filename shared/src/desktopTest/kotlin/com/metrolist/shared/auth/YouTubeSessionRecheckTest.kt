package com.metrolist.shared.auth

import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.InnerTubeHttpException
import com.metrolist.innertubex.models.AccountInfo
import com.metrolist.shared.api.YouTubeRepository
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.state.GlobalInnerTube
import com.russhwolf.settings.MapSettings
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headers
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private const val STORED = "SID=sid; __Secure-3PSIDTS=old; SIDCC=cc; SAPISID=secret"
private const val ACCOUNT = """{"activeAccountHeaderRenderer":{"accountName":{"runs":[{"text":"Account"}]}}}"""
private const val GOOGLE_REFUSAL =
    """{"error":{"code":403,"message":"mail@example.com","status":"PERMISSION_DENIED","details":[{"reason":"SESSION_COOKIE_EXPIRED"}]}}"""
private const val LOGGED_OUT = """{"responseContext":{"mainAppWebResponseContext":{"loggedOut":true}}}"""

@OptIn(ExperimentalCoroutinesApi::class)
class YouTubeSessionRecheckTest {
    private lateinit var previous: InnerTube.SessionSnapshot
    private val innerTube get() = GlobalInnerTube.instance
    private val noticeShown get() = YouTubeSessionState.showExpiredSessionNotice.value

    @BeforeTest
    fun setUp() {
        previous = innerTube.sessionSnapshot()
        innerTube.replaceSession(null, null, null, "0", false)
        Settings.replaceSharedForTest(Settings(MapSettings()))
        Settings.shared.applyStringBatch(
            mapOf("innerTubeCookie" to STORED, "dataSyncId" to "account", "innerTubeAuthUser" to "0", "visitorData" to "visitor"),
        )
        AuthManager().restorePersistedSession()
        YouTubeSessionState.dismissExpiredSessionNotice()
    }

    @AfterTest
    fun tearDown() {
        YouTubeSessionState.dismissExpiredSessionNotice()
        innerTube.replaceSession(
            previous.cookie,
            previous.visitorData,
            previous.dataSyncId,
            previous.authUser,
            previous.useLoginForBrowse,
            previous.delegatedSessionId,
        )
        Settings.replaceSharedForTest(null)
    }

    private class Checks(
        vararg answers: SignInCheck,
    ) {
        private val answers = ArrayDeque(answers.toList())
        val times = mutableListOf<Long>()

        fun next(now: Long): SignInCheck {
            times += now / 1000
            return if (answers.size > 1) answers.removeFirst() else answers.first()
        }
    }

    private var refreshes = 0
    private var onRefresh: () -> Unit = {}

    private fun TestScope.recheck(
        live: Checks,
        stored: Checks = Checks(SignInCheck.REJECTED),
        renewSignIn: suspend () -> Boolean = { false },
    ) = YouTubeSessionRecheck(
        scope = backgroundScope,
        innerTube = innerTube,
        checkLive = { live.next(currentTime) },
        checkStored = { stored.next(currentTime) },
        hasRenewedCookies = YouTubeCookieUpdates::isPending,
        restoreStored = { AuthManager().restorePersistedSession() },
        onSignedOut = YouTubeSessionState::notifyExpiredSession,
        refresh = {
            refreshes++
            onRefresh()
        },
        renewSignIn = renewSignIn,
        offerPrevious = YouTubeCookieUpdates::offerPrevious,
        timeSource = testScheduler.timeSource,
    )

    private fun TestScope.pass(duration: kotlin.time.Duration) {
        advanceTimeBy(duration)
        runCurrent()
    }

    @Test
    fun oneRefusalKeepsTheSessionAndRefreshesOnce() =
        runTest {
            val live = Checks(SignInCheck.REJECTED, SignInCheck.ACCEPTED)
            val recheck = recheck(live)
            val session = innerTube.sessionSnapshot()
            repeat(3) { recheck.suspect(session) }
            pass(2.hours)

            assertEquals(listOf(3L, 13L), live.times)
            assertEquals(session, innerTube.sessionSnapshot())
            assertFalse(noticeShown)
            assertEquals(1, refreshes)
        }

    @Test
    fun acceptedSessionIsNotRefreshedAgainWithinTenMinutes() =
        runTest {
            val recheck = recheck(Checks(SignInCheck.ACCEPTED))
            repeat(3) {
                recheck.suspect(innerTube.sessionSnapshot())
                pass(1.minutes)
            }
            assertEquals(1, refreshes)
            pass(10.minutes)
            recheck.suspect(innerTube.sessionSnapshot())
            pass(1.minutes)
            assertEquals(2, refreshes)
        }

    @Test
    fun refusalEveryTimeAsksToSignInButKeepsTheStoredSession() =
        runTest {
            val live = Checks(SignInCheck.REJECTED)
            val stored = Checks(SignInCheck.REJECTED)
            recheck(live, stored).suspect(innerTube.sessionSnapshot())
            pass(42.seconds)
            assertFalse(noticeShown)
            assertNotNull(innerTube.cookie)
            pass(2.seconds)

            assertEquals(listOf(3L, 13L, 43L), live.times)
            assertTrue(noticeShown)
            assertNull(innerTube.cookie)
            assertEquals(STORED, Settings.shared.innerTubeCookie)
            assertEquals("account", Settings.shared.dataSyncId)
            pass(5.hours)
            assertEquals(listOf(5L, 15L, 60L, 120L, 180L, 240L, 300L).map { it * 60 + 43 }, stored.times)
            assertNull(innerTube.cookie)
            assertEquals(0, refreshes)
        }

    @Test
    fun missingConnectionIsNotARefusal() =
        runTest {
            val live = Checks(SignInCheck.UNKNOWN)
            recheck(live).suspect(innerTube.sessionSnapshot())
            pass(24.hours)
            assertFalse(noticeShown)
            assertNotNull(innerTube.cookie)
            assertTrue(live.times.size in 100..160, "checks=${live.times.size}")
        }

    @Test
    fun connectionLossDoesNotUseUpTheChecks() =
        runTest {
            val live = Checks(SignInCheck.REJECTED, SignInCheck.UNKNOWN, SignInCheck.UNKNOWN, SignInCheck.REJECTED, SignInCheck.ACCEPTED)
            recheck(live).suspect(innerTube.sessionSnapshot())
            pass(1.hours)
            assertEquals(5, live.times.size)
            assertFalse(noticeShown)
            assertEquals(1, refreshes)
        }

    @Test
    fun signOutDuringTheRecheckErasesEverythingAndStopsIt() =
        runTest {
            val live = Checks(SignInCheck.REJECTED)
            val stored = Checks(SignInCheck.ACCEPTED)
            recheck(live, stored).suspect(innerTube.sessionSnapshot())
            Settings.shared.youTubeCookieUpdates = "owner SID=new"
            pass(5.seconds)
            invalidateYouTubeSession(innerTube)
            pass(5.hours)

            assertEquals(listOf(3L), live.times)
            assertTrue(stored.times.isEmpty())
            assertFalse(noticeShown)
            assertNull(innerTube.cookie)
            assertEquals("", Settings.shared.innerTubeCookie)
            assertEquals("", Settings.shared.youTubeCookieUpdates)
            assertEquals(0, refreshes)
        }

    @Test
    fun cancelStopsWaitingForTheStoredSession() =
        runTest {
            val stored = Checks(SignInCheck.ACCEPTED)
            val recheck = recheck(Checks(SignInCheck.REJECTED), stored)
            recheck.suspect(innerTube.sessionSnapshot())
            pass(1.minutes)
            assertTrue(noticeShown)
            recheck.cancel()
            pass(5.hours)
            assertTrue(stored.times.isEmpty())
            assertNull(innerTube.cookie)
        }

    @Test
    fun anotherLoginDuringTheRecheckIsLeftAlone() =
        runTest {
            val live = Checks(SignInCheck.REJECTED)
            val recheck = recheck(live)
            val old = innerTube.sessionSnapshot()
            recheck.suspect(old)
            pass(5.seconds)
            AuthManager().saveCredentials("SAPISID=other", "visitor", "other", AccountInfo("Other", null, null, null))
            recheck.suspect(old)
            pass(5.hours)
            assertEquals(listOf(3L), live.times)
            assertEquals("SAPISID=other", innerTube.cookie)
            assertFalse(noticeShown)
        }

    @Test
    fun storedSessionReturnsWhenYouTubeAcceptsItLater() =
        runTest {
            val stored = Checks(SignInCheck.REJECTED, SignInCheck.UNKNOWN, SignInCheck.ACCEPTED)
            recheck(Checks(SignInCheck.REJECTED), stored).suspect(innerTube.sessionSnapshot())
            pass(1.minutes)
            assertTrue(noticeShown)
            pass(1.hours)

            assertEquals(3, stored.times.size)
            assertFalse(noticeShown)
            assertEquals(STORED, innerTube.cookie)
            assertEquals("account", innerTube.dataSyncId)
            assertEquals(1, refreshes)
        }

    @Test
    fun visitorDataPublishedDuringTheRecheckDoesNotHideTheVerdict() =
        runTest {
            recheck(Checks(SignInCheck.REJECTED)).suspect(innerTube.sessionSnapshot())
            pass(5.seconds)
            innerTube.visitorData = "another-visitor"
            pass(1.minutes)
            assertTrue(noticeShown)
            assertNull(innerTube.cookie)
        }

    @Test
    fun renewedCookiesAreTriedBeforeAskingToSignIn() =
        runTest {
            accept("__Secure-3PSIDTS=new; Domain=.youtube.com; Path=/; Secure")
            recheck(Checks(SignInCheck.REJECTED), Checks(SignInCheck.ACCEPTED)).suspect(innerTube.sessionSnapshot())
            pass(1.minutes)
            assertFalse(noticeShown)
            assertEquals(STORED.replace("old", "new"), innerTube.cookie)
            assertEquals(innerTube.cookie, Settings.shared.innerTubeCookie)
            assertFalse(YouTubeCookieUpdates.isPending())
            assertEquals(1, refreshes)
        }

    private val rechecking get() = YouTubeSessionState.isRechecking.value

    private fun offerNew() = YouTubeCookieUpdates.offer(STORED, STORED.replace("old", "new"))

    @Test
    fun refusedCopyIsReplacedByTheOneFromTheBrowserWithoutAsking() =
        runTest {
            val live = Checks(SignInCheck.REJECTED)
            recheck(live, Checks(SignInCheck.ACCEPTED), ::offerNew).suspect(innerTube.sessionSnapshot())
            assertTrue(rechecking)
            pass(4.seconds)

            assertEquals(listOf(3L), live.times)
            assertEquals(STORED.replace("old", "new"), innerTube.cookie)
            assertEquals(innerTube.cookie, Settings.shared.innerTubeCookie)
            assertEquals("account", innerTube.dataSyncId)
            assertFalse(noticeShown)
            assertFalse(rechecking)
            assertEquals(1, refreshes)
        }

    @Test
    fun refusedBrowserCopyAsksToSignInAndIsReadAgainLater() =
        runTest {
            var reads = 0
            val stored = Checks(SignInCheck.REJECTED, SignInCheck.REJECTED, SignInCheck.REJECTED, SignInCheck.ACCEPTED)
            val recheck =
                recheck(Checks(SignInCheck.REJECTED), stored) {
                    reads++
                    YouTubeCookieUpdates.offer(STORED, STORED.replace("old", "new$reads"))
                }
            recheck.suspect(innerTube.sessionSnapshot())
            pass(30.seconds)
            assertTrue(rechecking)
            pass(20.seconds)
            assertTrue(noticeShown)
            assertFalse(rechecking)
            assertEquals(1, reads)
            pass(6.minutes)
            assertEquals(2, reads)
            assertFalse(noticeShown)
            assertEquals(STORED.replace("old", "new2"), innerTube.cookie)
            assertEquals(1, refreshes)
        }

    @Test
    fun acceptedAccountWithARefusedHomePageOpensItWithoutTheAccount() =
        runTest {
            val recheck = recheck(Checks(SignInCheck.ACCEPTED))
            // The home page is refused again while everything is loaded anew, which must not get lost.
            onRefresh = { recheck.suspect(innerTube.sessionSnapshot()) }
            var reloads = 0
            backgroundScope.launch { YouTubeSessionState.sessionConfirmed.collect { reloads++ } }
            runCurrent()
            recheck.suspect(innerTube.sessionSnapshot())
            pass(4.seconds)
            assertFalse(YouTubeSessionState.isFeedRefused.value)
            pass(4.seconds)
            assertTrue(YouTubeSessionState.isFeedRefused.value)
            recheck.suspect(innerTube.sessionSnapshot())
            pass(5.minutes)
            assertEquals(1, reloads)
            assertEquals(1, refreshes)
            assertFalse(noticeShown)
            assertFalse(rechecking)
            recheck.cancel()
            assertFalse(YouTubeSessionState.isFeedRefused.value)
        }

    @Test
    fun refusedHomePageOfAnAcceptedAccountIsAskedWithoutIt() =
        runBlocking {
            val client =
                HttpClient(
                    MockEngine { request ->
                        val signedIn = "SAPISID" in request.headers[HttpHeaders.Cookie].orEmpty()
                        respond(
                            "{}",
                            if (signedIn) HttpStatusCode.Unauthorized else HttpStatusCode.OK,
                            headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    },
                ) { install(ContentNegotiation) { json() } }
            val tube = InnerTube(client, retryDelay = {}).apply { replaceSession(STORED, "visitor", "account", "0", true) }
            val rejected = mutableListOf<InnerTube.SessionSnapshot>()
            val repository = YouTubeRepository(tube, onSessionRejected = { rejected += it })
            assertTrue(runCatching { repository.getHomePageData() }.isFailure)
            YouTubeSessionState.setFeedRefused(true)
            assertEquals(emptyList(), repository.getHomePageData().sections)
            assertEquals(2, rejected.size)
            tube.close()
            client.close()
        }

    @Test
    fun anotherRefusalRightAfterAnAcceptedCheckReadsTheBrowser() =
        runTest {
            var reads = 0
            val recheck =
                recheck(Checks(SignInCheck.ACCEPTED), Checks(SignInCheck.ACCEPTED)) {
                    reads++
                    offerNew()
                }
            recheck.suspect(innerTube.sessionSnapshot())
            pass(5.seconds)
            assertEquals(0, reads)
            assertEquals(STORED, innerTube.cookie)
            recheck.suspect(innerTube.sessionSnapshot())
            pass(5.seconds)
            assertEquals(1, reads)
            assertEquals(STORED.replace("old", "new"), innerTube.cookie)
            assertEquals(2, refreshes)
            assertFalse(noticeShown)
        }

    @Test
    fun signOutWhileTheBrowserIsReadStaysSignedOut() =
        runTest {
            recheck(Checks(SignInCheck.REJECTED), Checks(SignInCheck.ACCEPTED)) {
                invalidateYouTubeSession(innerTube)
                offerNew()
            }.suspect(innerTube.sessionSnapshot())
            pass(5.hours)
            assertNull(innerTube.cookie)
            assertEquals("", Settings.shared.innerTubeCookie)
            assertEquals("", Settings.shared.youTubeCookieUpdates)
            assertFalse(rechecking)
            assertEquals(0, refreshes)
        }

    @Test
    fun pagesStopWaitingWithoutAConnectionAndAfterCancel() =
        runTest {
            val recheck = recheck(Checks(SignInCheck.UNKNOWN))
            recheck.suspect(innerTube.sessionSnapshot())
            assertTrue(rechecking)
            pass(4.seconds)
            assertFalse(rechecking)
            recheck.cancel()
            recheck.suspect(innerTube.sessionSnapshot())
            assertTrue(rechecking)
            recheck.cancel()
            pass(1.seconds)
            assertFalse(rechecking)
        }

    @Test
    fun onlyANewerCopyOfTheStoredSignInIsTaken() {
        assertFalse(YouTubeCookieUpdates.offer("SAPISID=other", "SAPISID=other; SID=new"))
        assertFalse(YouTubeCookieUpdates.offer(STORED, "SID=new"))
        assertFalse(YouTubeCookieUpdates.offer(STORED, STORED))
        assertFalse(YouTubeCookieUpdates.isPending())
        assertTrue(YouTubeCookieUpdates.offer(STORED, "$STORED; VISITOR_INFO1_LIVE=x".replace("cc", "dd")))
        assertEquals("SID=sid; __Secure-3PSIDTS=old; SIDCC=dd; SAPISID=secret; VISITOR_INFO1_LIVE=x", YouTubeCookieUpdates.renewedCookie())
    }

    @Test
    fun renewalNeedsAProviderAndASignIn() =
        runBlocking {
            try {
                assertFalse(YouTubeSignInRenewal.renew())
                YouTubeSignInRenewal.provider = { error("no browser") }
                assertFalse(YouTubeSignInRenewal.renew())
                YouTubeSignInRenewal.provider = { it.replace("old", "new") }
                assertTrue(YouTubeSignInRenewal.renew())
                assertTrue(YouTubeCookieUpdates.isPending())
                Settings.shared.innerTubeCookie = ""
                assertFalse(YouTubeSignInRenewal.renew())
            } finally {
                YouTubeSignInRenewal.provider = null
            }
        }

    @Test
    fun refusedHomePageReportsTheSession() =
        runBlocking {
            val client =
                HttpClient(
                    MockEngine {
                        respond("{}", HttpStatusCode.Unauthorized, headersOf(HttpHeaders.ContentType, "application/json"))
                    },
                ) { install(ContentNegotiation) { json() } }
            val tube = InnerTube(client, retryDelay = {}).apply { replaceSession(STORED, "visitor", "account", "0", true) }
            val rejected = mutableListOf<InnerTube.SessionSnapshot>()
            val repository = YouTubeRepository(tube, onSessionRejected = { rejected += it })
            val error = runCatching { repository.getHomePageData() }.exceptionOrNull()
            assertEquals(HttpStatusCode.Unauthorized, (error as? InnerTubeHttpException)?.status)
            assertEquals(listOf(tube.sessionSnapshot()), rejected)
            assertTrue(runCatching { repository.getHomePageData(setLogin = false) }.isFailure)
            tube.replaceSession(null, "visitor", null, "0", false)
            assertTrue(runCatching { repository.getHomePageData() }.isFailure)
            assertEquals(1, rejected.size)
            tube.close()
            client.close()
        }

    private fun accept(
        vararg headers: String,
        host: String = "music.youtube.com",
        sent: String = "$STORED; PREF=hl=en",
    ) = YouTubeCookieUpdates.accept(host, sent, headers.toList())

    @Test
    fun renewedCookiesAreStoredAndUsedFromTheNextStart() {
        val session = innerTube.sessionSnapshot()
        accept(
            "__Secure-3PSIDTS=new; Domain=.youtube.com; Path=/; Expires=Fri, 24-Dec-2100 10:00:00 GMT; Secure; HttpOnly",
            "LOGIN_INFO=AFm:QUQ==; Domain=.youtube.com; Path=/",
        )
        assertEquals(session, innerTube.sessionSnapshot())
        assertEquals(STORED, Settings.shared.innerTubeCookie)
        AuthManager().restorePersistedSession()
        assertEquals(session, innerTube.sessionSnapshot())

        innerTube.replaceSession(null, null, null, "0", false)
        AuthManager().restorePersistedSession()
        assertEquals("SID=sid; __Secure-3PSIDTS=new; SIDCC=cc; SAPISID=secret; LOGIN_INFO=AFm:QUQ==", innerTube.cookie)
        assertEquals(innerTube.cookie, Settings.shared.innerTubeCookie)
        assertFalse(YouTubeCookieUpdates.isPending())

        // The new values were never tried, so the replaced ones can come back.
        assertTrue(YouTubeCookieUpdates.offerPrevious())
        assertFalse(YouTubeCookieUpdates.offerPrevious())
        assertTrue("__Secure-3PSIDTS=old" in YouTubeCookieUpdates.renewedCookie())
        innerTube.replaceSession(null, null, null, "0", false)
        AuthManager().restorePersistedSession()
        assertTrue("__Secure-3PSIDTS=old" in innerTube.cookie.orEmpty())
    }

    @Test
    fun cookiesReplacedAtTheStartAreTriedBeforeTheBrowserAndWithoutAsking() =
        runTest {
            accept("__Secure-3PSIDTS=bad; Domain=.youtube.com; Path=/")
            innerTube.replaceSession(null, null, null, "0", false)
            AuthManager().restorePersistedSession()
            var reads = 0
            val recheck =
                recheck(Checks(SignInCheck.REJECTED), Checks(SignInCheck.ACCEPTED)) {
                    reads++
                    false
                }
            recheck.suspect(innerTube.sessionSnapshot())
            pass(5.seconds)
            assertEquals(STORED, innerTube.cookie)
            assertEquals(0, reads)
            assertFalse(noticeShown)
        }

    @Test
    fun unrelatedAndRemovedCookiesAreIgnored() {
        accept("SIDCC=new; Domain=.youtube.com", "PREF=x; Domain=.youtube.com", "__Secure-3PSIDTS=old; Domain=.youtube.com")
        accept("SID=; Domain=.youtube.com", "SAPISID=x; Max-Age=0; Domain=.youtube.com")
        accept("SID=EXPIRED; Domain=.youtube.com; Expires=Mon, 01-Jan-1990 00:00:00 GMT")
        accept("SID=new; Domain=.google.com", "nonsense")
        accept("SID=new; Domain=.youtube.com", host = "accounts.google.com")
        accept("SID=new; Domain=.youtube.com", host = "notyoutube.com")
        accept("SID=new; Domain=.youtube.com", sent = "SID=other; SAPISID=other")
        accept("SID=new; Domain=.youtube.com", sent = "PREF=hl=en")
        assertEquals("", Settings.shared.youTubeCookieUpdates)
    }

    @Test
    fun renewalsOfAnotherSignInAreNotMixedIn() {
        accept("SID=new; Domain=.youtube.com")
        assertTrue(YouTubeCookieUpdates.isPending())
        // For example a restored backup, which writes the settings directly.
        Settings.shared.innerTubeCookie = "SID=backup; SAPISID=backup"
        assertFalse(YouTubeCookieUpdates.isPending())
        AuthManager().saveCredentials("SAPISID=other", "visitor", "other", AccountInfo("Other", null, null, null))
        assertEquals("", Settings.shared.youTubeCookieUpdates)
    }

    @Test
    fun credentialThatIdentifiesTheAccountIsNotReplaced() {
        accept("SAPISID=changed; Domain=.youtube.com")
        assertTrue(YouTubeCookieUpdates.isPending())
        Settings.shared.dataSyncId = ""
        assertFalse(YouTubeCookieUpdates.isPending())
    }

    @Test
    fun renewedCookiesStayOutOfBackups() {
        accept("SID=new; Domain=.youtube.com")
        val keys = Settings.shared.exportBackupSettings().entries.map { it.key }
        assertTrue("innerTubeCookie" in keys)
        assertFalse("youTubeCookieUpdates" in keys)
    }

    @Test
    fun httpClientHandsOverRenewedCookies() =
        runBlocking {
            val client =
                HttpClient(
                    MockEngine { request ->
                        respond(
                            "",
                            status = if (request.url.encodedPath == "/refused") HttpStatusCode.Unauthorized else HttpStatusCode.OK,
                            headers =
                                headers {
                                    append(HttpHeaders.SetCookie, "SIDCC=x; Domain=.youtube.com")
                                    append(HttpHeaders.SetCookie, "SID=new; Domain=.youtube.com; Secure")
                                },
                        )
                    },
                ) { install(YouTubeCookieRenewal) }
            client.get("https://music.youtube.com/refused") { header(HttpHeaders.Cookie, STORED) }
            client.get("https://example.com/") { header(HttpHeaders.Cookie, STORED) }
            assertEquals("", Settings.shared.youTubeCookieUpdates)
            // The library derives its account client from the configured one.
            client.config { followRedirects = false }.get("https://music.youtube.com/") { header(HttpHeaders.Cookie, STORED) }
            assertEquals(STORED.replace("SID=sid", "SID=new"), YouTubeCookieUpdates.renewedCookie())
            client.close()
        }

    @Test
    fun repositoryReportsRefusalsWithoutForgettingTheSession() =
        runBlocking {
            var answer: Pair<HttpStatusCode, String>? = HttpStatusCode.OK to LOGGED_OUT
            val client =
                HttpClient(
                    MockEngine {
                        val (status, body) = answer ?: throw IOException("offline")
                        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
                    },
                ) { install(ContentNegotiation) { json() } }
            val tube = InnerTube(client, retryDelay = {}).apply { replaceSession(STORED, "visitor", "account", "0", true) }
            val session = tube.sessionSnapshot()
            val rejected = mutableListOf<InnerTube.SessionSnapshot>()
            val repository = YouTubeRepository(tube, onSessionRejected = { rejected += it })

            assertNull(repository.getAccountInfo())
            assertEquals(SignInCheck.REJECTED, repository.checkSignIn())
            answer = HttpStatusCode.Forbidden to ""
            assertNull(repository.getAccountInfo())
            assertEquals(SignInCheck.UNKNOWN, repository.checkSignIn())
            answer = HttpStatusCode.Forbidden to GOOGLE_REFUSAL
            assertEquals(SignInCheck.REJECTED, repository.checkSignIn())
            answer = HttpStatusCode.Unauthorized to "{}"
            assertEquals(SignInCheck.REJECTED, repository.checkSignIn())
            assertEquals(listOf(session, session), rejected)
            answer = HttpStatusCode.ServiceUnavailable to ""
            assertEquals(SignInCheck.UNKNOWN, repository.checkSignIn())
            answer = null
            assertEquals(SignInCheck.UNKNOWN, repository.checkSignIn())
            answer = HttpStatusCode.OK to ACCOUNT
            assertEquals(SignInCheck.ACCEPTED, repository.checkSignIn())
            assertEquals(session, tube.sessionSnapshot())
            assertEquals(2, rejected.size)
            tube.close()
            client.close()
        }

    @Test
    fun signInThatWorksElsewhereIsKeptWhenTheAccountMenuIsRefused() =
        runBlocking {
            var menu = HttpStatusCode.Forbidden
            var history = """{"responseContext":{"mainAppWebResponseContext":{"loggedOut":false}}}"""
            val client =
                HttpClient(
                    MockEngine { request ->
                        val isMenu = "account_menu" in request.url.encodedPath
                        respond(
                            if (isMenu) "<html>blocked</html>" else history,
                            if (isMenu) menu else HttpStatusCode.OK,
                            headersOf(HttpHeaders.ContentType, if (isMenu) "text/html" else "application/json"),
                        )
                    },
                ) { install(ContentNegotiation) { json() } }
            val tube = InnerTube(client, retryDelay = {}).apply { replaceSession(STORED, "visitor", "account", "0", true) }
            val repository = YouTubeRepository(tube)
            assertEquals(SignInCheck.ACCEPTED, repository.checkSignIn())
            menu = HttpStatusCode.Unauthorized
            assertEquals(SignInCheck.ACCEPTED, repository.checkSignIn())
            history = "{}"
            assertEquals(SignInCheck.REJECTED, repository.checkSignIn())
            menu = HttpStatusCode.Forbidden
            assertEquals(SignInCheck.UNKNOWN, repository.checkSignIn())
            history = LOGGED_OUT
            assertEquals(SignInCheck.REJECTED, repository.checkSignIn())
            tube.close()
            client.close()
        }

    @Test
    fun refusalIsDescribedWithoutTheTextOfTheAnswer() {
        val answer = signInAnswer(403, Json.parseToJsonElement(GOOGLE_REFUSAL).jsonObject)
        assertEquals("status=403 signedIn=unknown reason=(PERMISSION_DENIED, SESSION_COOKIE_EXPIRED) fromYouTube=true", answer.toString())
        assertTrue(answer.refusesSignIn)
        assertFalse(signInAnswer(403, null).refusesSignIn)
        assertEquals("clock=right", clockNote(5))
        assertEquals("clock=-7200s", clockNote(-7200))
    }
}
