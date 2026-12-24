package com.metrolist.desktop.auth

import com.metrolist.desktop.state.content.waitingForSignIn
import com.metrolist.shared.model.YouTubeRequestError
import com.metrolist.shared.viewmodels.HomeViewModel
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource

private const val MINE = "SAPISID=mine; SID=1"

class WindowsSignInProfileTest {
    private val home = Files.createTempDirectory("vibebox-profile").toFile()
    private val time = TestTimeSource()
    private val calls = mutableListOf<List<String>>()
    private var answer = """{"cookie":"SAPISID=mine; SID=2"}"""
    private val profiles =
        WindowsSignInProfile(home, time) {
            calls += it
            answer
        }

    @AfterTest
    fun tearDown() {
        home.deleteRecursively()
    }

    private fun signIn(cookie: String?): File {
        val profile = profiles.create()
        File(profile, "EBWebView").mkdirs()
        profiles.finish(profile, cookie)
        return profile
    }

    @Test
    fun onlyTheBrowserOfTheStoredSignInIsOpened() =
        runBlocking {
            assertNull(profiles.renew(MINE))
            signIn("SAPISID=other")
            assertNull(profiles.renew(MINE))
            assertTrue(calls.isEmpty())
            val mine = signIn(MINE)
            assertEquals("SAPISID=mine; SID=2", profiles.renew("SID=3; SAPISID=mine"))
            assertEquals(listOf(listOf("--renew", "--profile", mine.absolutePath)), calls)
        }

    @Test
    fun browserThatDidNotHelpIsOpenedOnceInTenMinutes() =
        runBlocking {
            signIn(MINE)
            answer = ""
            assertNull(profiles.renew(MINE))
            assertNull(profiles.renew(MINE))
            time += 9.minutes
            assertNull(profiles.renew(MINE))
            assertEquals(1, calls.size)
            time += 1.minutes
            answer = "not json"
            assertNull(profiles.renew(MINE))
            assertEquals(2, calls.size)
        }

    @Test
    fun browserThatHelpedIsOpenedAgainSoon() =
        runBlocking {
            signIn(MINE)
            assertEquals("SAPISID=mine; SID=2", profiles.renew(MINE))
            time += 1.minutes
            assertNull(profiles.renew(MINE))
            time += 1.minutes
            assertEquals("SAPISID=mine; SID=2", profiles.renew(MINE))
            assertEquals(2, calls.size)
        }

    @Test
    fun folderAnswersToTheCredentialGoogleReplaced() =
        runBlocking {
            signIn(MINE)
            answer = """{"cookie":"SAPISID=replaced"}"""
            assertEquals("SAPISID=replaced", profiles.renew(MINE))
            time += 10.minutes
            assertEquals("SAPISID=replaced", profiles.renew("SAPISID=replaced"))
        }

    @Test
    fun unfinishedAndForeignBrowsersAreErased() {
        assertFalse(signIn(null).exists())
        val old = signIn("SAPISID=old")
        val mine = signIn(MINE)
        val open = profiles.create().also(File::mkdirs)
        profiles.removeOthers(MINE)
        assertFalse(old.exists())
        assertTrue(mine.exists() && open.exists())
        assertFalse(File(mine, "owner").readText().contains("mine"))
        profiles.finish(open, null)
        profiles.removeOthers("")
        assertFalse(mine.exists())
    }

    @Test
    fun homeWaitsOnlyForARefusedSignIn() {
        val refused = HomeViewModel.HomeUiState(isLoading = false, error = YouTubeRequestError.Http(401)).waitingForSignIn()
        assertNull(refused.error)
        assertTrue(refused.showLoadingPlaceholder)
        val offline = HomeViewModel.HomeUiState(isLoading = false, error = YouTubeRequestError.Network)
        assertEquals(offline, offline.waitingForSignIn())
    }
}
