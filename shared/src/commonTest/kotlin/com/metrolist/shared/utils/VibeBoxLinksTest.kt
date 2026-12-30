package com.metrolist.shared.utils

import com.metrolist.innertubex.utils.YouTubeUrlParser
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.SongShareLink
import com.russhwolf.settings.MapSettings
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VibeBoxLinksTest {
    private var previousSettings: Settings? = null

    @BeforeTest
    fun setUp() {
        previousSettings = Settings.sharedOverrideForTest()
        Settings.replaceSharedForTest(Settings(MapSettings()))
    }

    @AfterTest
    fun tearDown() = Settings.replaceSharedForTest(previousSettings)

    @Test
    fun sharedLinksLeadToThePageByDefault() {
        assertEquals("https://dadashev3d.github.io/VibeBox/?v=pxwm3sqAytE", ShareUrls.song("pxwm3sqAytE"))
        assertEquals("https://dadashev3d.github.io/VibeBox/?v=pxwm3sqAytE&t=75", ShareUrls.song("pxwm3sqAytE", 75))
        assertEquals("https://dadashev3d.github.io/VibeBox/?list=PLabc", ShareUrls.playlist("VLPLabc"))
    }

    @Test
    fun theOtherKindsOfLinksStay() {
        Settings.shared.songShareLink = SongShareLink.YOUTUBE_MUSIC.name
        assertEquals("https://music.youtube.com/watch?v=pxwm3sqAytE&t=75s", ShareUrls.song("pxwm3sqAytE", 75))
        assertEquals("https://music.youtube.com/playlist?list=PLabc", ShareUrls.playlist("PLabc"))
        assertEquals("https://music.youtube.com/browse/MPREb_1", ShareUrls.album("MPREb_1"))
    }

    @Test
    fun everySharedLinkIsUnderstood() {
        assertEquals("https://music.youtube.com/watch?v=pxwm3sqAytE&t=75s", normalizeMetrolistShareUrl(ShareUrls.song("pxwm3sqAytE", 75)))
        assertEquals("https://music.youtube.com/playlist?list=PLabc", normalizeMetrolistShareUrl(ShareUrls.playlist("PLabc")))
        assertEquals("https://music.youtube.com/browse/MPREb_1", normalizeMetrolistShareUrl(ShareUrls.album("MPREb_1")))
        assertEquals("https://music.youtube.com/channel/UC1", normalizeMetrolistShareUrl(ShareUrls.artist("UC1")))
        assertEquals("https://music.youtube.com/browse/MPSPP1", normalizeMetrolistShareUrl(ShareUrls.podcast("MPSPP1")))
    }

    @Test
    fun theButtonOfThePageOpensTheSong() {
        val link = "vibebox://open?url=https%3A%2F%2Fmusic.youtube.com%2Fwatch%3Fv%3Dpxwm3sqAytE%26t%3D75s"
        assertEquals("https://music.youtube.com/watch?v=pxwm3sqAytE&t=75s", normalizeMetrolistShareUrl(link))
        assertEquals(75_000L, parseYouTubeStartPositionMs(link))
        assertEquals("pxwm3sqAytE", (parseYouTubeUrl(link) as YouTubeUrlParser.ParsedUrl.Video).id)
    }

    @Test
    fun theSlashAddedByWindowsChangesNothing() {
        val link = "vibebox://open/?url=https%3A%2F%2Fmusic.youtube.com%2Fwatch%3Fv%3Dpxwm3sqAytE%26t%3D75s"
        assertEquals("https://music.youtube.com/watch?v=pxwm3sqAytE&t=75s", normalizeMetrolistShareUrl(link))
        assertEquals("pxwm3sqAytE", (parseYouTubeUrl(link) as YouTubeUrlParser.ParsedUrl.Video).id)
        listOf("playlist?list=PLabc", "browse/MPREb_1", "channel/UC1").forEach { path ->
            val encoded = path.replace("/", "%2F").replace("?", "%3F").replace("=", "%3D")
            assertEquals("https://music.youtube.com/$path", normalizeMetrolistShareUrl("vibebox://open/?url=https%3A%2F%2Fmusic.youtube.com%2F$encoded"))
        }
        assertEquals("ABCD1234", extractListenTogetherRoomCode("metrolist://open/?url=https%3A%2F%2Fmetrolist.cc%2Flisten%2FABCD1234"))
    }

    @Test
    fun strangeAddressesAreRefused() {
        assertNull(parseYouTubeUrl("https://dadashev3d.github.io/Other/?v=pxwm3sqAytE"))
        assertNull(parseYouTubeUrl("https://dadashev3d.github.io.example.com/VibeBox/?v=pxwm3sqAytE"))
        assertNull(parseYouTubeUrl("https://dadashev3d.github.io/VibeBox/?v=a%22%26b"))
    }
}
