package com.homebase.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How much the home pages shrink (towards their bottom centre) while drag and drop's bars show:
 * their top comes down below the bars, by the clearance asked for.
 */
class DragRoomTest {

    private val height = 1680f
    private val clearance = 178.5f

    @Test
    fun thePagesTopComesDownByTheClearance() {
        val scale = dragRoomScale(height, clearance, editProgress = 0f)
        assertTrue(scale < 1f)
        // Scaled about the bottom: the top moves down by (1 - scale) x the height.
        assertEquals(clearance, height - scale * height, 0.01f)
    }

    @Test
    fun inEditMode_theMiniaturePagesShrinkOnlyByWhatIsStillMissing() {
        val scale = dragRoomScale(height, clearance, editProgress = 1f)
        // Edit mode's page is 80 % of the page around its middle: its top is 10 % of the height down.
        val editTop = height * 0.1f
        assertEquals(clearance, height - scale * (height - editTop), 0.01f)
        assertTrue(scale > dragRoomScale(height, clearance, editProgress = 0f))
    }

    @Test
    fun neverGrows_norShrinksPastHalf() {
        // Edit mode's pages already sit lower than the bars reach.
        assertEquals(1f, dragRoomScale(1000f, 50f, editProgress = 1f))
        assertEquals(0.5f, dragRoomScale(200f, clearance, editProgress = 0f))
        assertEquals(1f, dragRoomScale(0f, clearance, editProgress = 0f))
    }
}
