package com.metrolist.desktop.utils

import java.net.URLEncoder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopUrlHandlerTest {
    private val pages = listOf("watch?v=pxwm3sqAytE&t=75s", "playlist?list=PLabc", "browse/MPREb_1", "channel/UC1", "browse/MPSPP1")

    @Test
    fun everyLinkOfThePageIsUnderstood() {
        pages.forEach { path ->
            val address = "https://music.youtube.com/$path"
            val encoded = URLEncoder.encode(address, "UTF-8")
            // As the page writes it, as Windows hands it over, and the short kind for Windows.
            listOf("vibebox://open?url=$encoded", "vibebox://open/?url=$encoded", "vibebox://music.youtube.com/$path").forEach { link ->
                assertEquals(address, DesktopUrlHandler.normalizeUrl(link), link)
                assertTrue(DesktopUrlHandler.canHandle(link), link)
                assertTrue(DesktopUrlHandler.canHandle("\"$link\""), link)
            }
        }
    }

    @Test
    fun otherAddressesAreRefused() {
        listOf("vibebox://open/?url=https%3A%2F%2Fexample.com%2Fwatch%3Fv%3Dpxwm3sqAytE", "vibebox://open/", "vibebox://open/?url=", "12345").forEach {
            assertFalse(DesktopUrlHandler.canHandle(it), it)
        }
    }
}
