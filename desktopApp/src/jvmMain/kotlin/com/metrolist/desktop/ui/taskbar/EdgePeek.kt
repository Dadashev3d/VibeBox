package com.metrolist.desktop.ui.taskbar

/**
 * Whether the player at an edge of the screen is [out] or hidden behind the edge. Only events and time decide, nothing here knows
 * about windows. All times are milliseconds of one steady clock.
 */
internal data class EdgePeek(
    val out: Boolean,
    /** When the player comes out or hides, null while it stays as it is. */
    val due: Long? = null,
    /** A player that has just come to the edge stays in sight until then, so that one sees where it went. */
    val seenUntil: Long = 0,
) {
    /** [inside]: the pointer is on the part in sight. [held]: a mouse button is down or the player is being dragged. */
    fun next(
        now: Long,
        inside: Boolean,
        held: Boolean,
    ): EdgePeek =
        when {
            held -> copy(out = true, due = null)
            inside == out -> copy(due = null)
            due == null -> copy(due = if (out) maxOf(now + LEAVE_DELAY, seenUntil) else now + ENTER_DELAY)
            now < due -> this
            else -> copy(out = !out, due = null)
        }

    companion object {
        /** Long enough to miss the edge of the player for a moment and come back. */
        const val LEAVE_DELAY = 700L

        /** A pointer that only flies over the tail does not call the player. */
        const val ENTER_DELAY = 60L
        const val FIRST_LOOK = 1_800L

        fun arrived(now: Long) = EdgePeek(out = true, seenUntil = now + FIRST_LOOK)
    }
}
