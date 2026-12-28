package com.metrolist.shared.ui.tv

import kotlin.test.Test
import kotlin.test.assertEquals

class TvShelfScrollTest {
    @Test
    fun aVisibleItemStaysWhereItIs() {
        assertEquals(0f, tvShelfScrollDistance(offset = 48f, size = 300f, containerSize = 1000f, inset = 48f))
        assertEquals(0f, tvShelfScrollDistance(offset = 652f, size = 300f, containerSize = 1000f, inset = 48f))
    }

    @Test
    fun anItemOutsideMovesToTheStartOfTheShelf() {
        assertEquals(-348f, tvShelfScrollDistance(offset = -300f, size = 300f, containerSize = 1000f, inset = 48f))
        assertEquals(752f, tvShelfScrollDistance(offset = 800f, size = 300f, containerSize = 1000f, inset = 48f))
    }
}
