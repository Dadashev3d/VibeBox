package com.metrolist.desktop.ui.taskbar

import com.metrolist.desktop.window.PlayerDock
import com.metrolist.desktop.window.TaskbarPlayerLayout
import java.awt.Point
import java.awt.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EdgePeekTest {
    /** Runs the clock by 10 ms and returns the moments when the player came out or hid. */
    private fun changes(
        from: EdgePeek,
        until: Long,
        held: (Long) -> Boolean = { false },
        inside: (Long) -> Boolean,
    ): List<Long> {
        var peek = from
        return (0L..until step 10).filter { now ->
            val before = peek.out
            peek = peek.next(now, inside(now), held(now))
            peek.out != before
        }
    }

    @Test
    fun hidesAfterTheFirstLookWhenNobodyPoints() {
        assertEquals(listOf(EdgePeek.FIRST_LOOK), changes(EdgePeek.arrived(0), 10_000) { false })
    }

    @Test
    fun comesOutUnderThePointerAndHidesAfterIt() {
        val hidden = EdgePeek(out = false)
        val moments = changes(hidden, 10_000) { it in 1_000L..3_000L }
        assertEquals(listOf(1_000 + EdgePeek.ENTER_DELAY, 3_010 + EdgePeek.LEAVE_DELAY), moments)
    }

    @Test
    fun shortVisitsChangeNothing() {
        assertEquals(emptyList(), changes(EdgePeek(out = false), 2_000) { it % 500 < 50 })
        assertEquals(emptyList(), changes(EdgePeek(out = true), 5_000) { it % 500 < 50 })
    }

    @Test
    fun staysWhileHeldAndAClickCallsIt() {
        assertEquals(listOf(4_010 + EdgePeek.LEAVE_DELAY), changes(EdgePeek(out = true), 10_000, held = { it <= 4_000 }) { false })
        assertTrue(EdgePeek(out = false).next(0, inside = true, held = true).out)
    }

    private val screen = Rectangle(1920, 0, 1920, 1140)

    @Test
    fun aPointerOnTheTailIsAlsoOnThePlayer() {
        for (scale in listOf(1f, 1.25f, 1.5f, 1.75f)) {
            for (dock in PlayerDock.entries.filter { it.isEdge }) {
                val player = TaskbarPlayerLayout.atEdge(dock, 2_500, 300, scale, screen)
                val window = TaskbarPlayerLayout.edgeWindow(dock, player, scale)
                val tail = TaskbarPlayerLayout.tail(dock, window, scale)
                assertTrue(window.contains(tail), "$dock $scale")
                assertTrue(screen.contains(window), "$dock $scale reaches another screen")
                assertEquals(player, TaskbarPlayerLayout.playerIn(dock, window, scale))
            }
        }
    }

    @Test
    fun theTailTouchesTheEdge() {
        fun tail(dock: PlayerDock): Rectangle {
            val player = TaskbarPlayerLayout.atEdge(dock, 2_500, 300, 1.25f, screen)
            return TaskbarPlayerLayout.tail(dock, TaskbarPlayerLayout.edgeWindow(dock, player, 1.25f), 1.25f)
        }
        assertEquals(Rectangle(1920, 398, 20, 60), tail(PlayerDock.LEFT))
        assertEquals(Rectangle(3820, 398, 20, 60), tail(PlayerDock.RIGHT))
        assertTrue(tail(PlayerDock.TOP).contains(Point(2_500 + 363 / 2, 0)))
        assertFalse(PlayerDock.FREE.isEdge || PlayerDock.TASKBAR.isEdge)
    }
}
