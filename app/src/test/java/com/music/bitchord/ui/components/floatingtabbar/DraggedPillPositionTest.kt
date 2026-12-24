package com.music.bitchord.ui.components.floatingtabbar

import org.junit.Assert.assertEquals
import org.junit.Test

/** A bar of three tabs: positions 0, 1 and 2. */
class DraggedPillPositionTest {

    @Test
    fun thePillIsUnderTheFingerBetweenTheEnds() {
        for (position in listOf(0f, 0.4f, 1f, 1.7f, 2f)) {
            assertEquals(position, draggedPillPosition(position, lastIndex = 2), 0f)
        }
    }

    @Test
    fun aDragFromTheFirstTabStopsJustPastTheLast() {
        // Issue 241: from Home, on past Library and over Search.
        assertEquals(2.1f, draggedPillPosition(2.4f, lastIndex = 2), 0.001f)
        assertEquals(2f + PILL_END_LIMIT, draggedPillPosition(5f, lastIndex = 2), 0.001f)
    }

    @Test
    fun aDragFromTheLastTabStopsJustPastTheFirst() {
        assertEquals(-0.1f, draggedPillPosition(-0.4f, lastIndex = 2), 0.001f)
        assertEquals(-PILL_END_LIMIT, draggedPillPosition(-4f, lastIndex = 2), 0.001f)
    }
}
