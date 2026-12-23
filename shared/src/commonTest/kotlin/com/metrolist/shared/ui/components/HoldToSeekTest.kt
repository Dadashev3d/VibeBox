package com.metrolist.shared.ui.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HoldToSeekTest {
    @Test
    fun windsFasterTheLongerItIsHeld() {
        assertEquals(63_000L, holdSeekTarget(60_000L, 300_000L, 0, forward = true))
        assertEquals(66_000L, holdSeekTarget(60_000L, 300_000L, 6, forward = true))
        assertEquals(48_000L, holdSeekTarget(60_000L, 300_000L, 14, forward = false))
    }

    @Test
    fun stopsAtBothEndsOfTheSong() {
        var position = 0L
        var step = 0
        while (true) position = holdSeekTarget(position, 200_000L, step++, forward = true) ?: break
        assertEquals(197_000L, position)
        step = 0
        while (true) position = holdSeekTarget(position, 200_000L, step++, forward = false) ?: break
        assertEquals(0L, position)
        assertTrue(step < 40)
    }

    @Test
    fun neverJumpsBackWhenWindingForwardAtTheEnd() {
        assertNull(holdSeekTarget(199_000L, 200_000L, 0, forward = true))
        assertNull(holdSeekTarget(0L, 0L, 0, forward = true))
        assertNull(holdSeekTarget(500L, 2_000L, 0, forward = true))
    }
}
