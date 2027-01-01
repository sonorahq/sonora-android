package org.sonorahq.sonora.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShapesTest {
    private fun playing(width: Int, height: Int) = PlayingShape.entries.fitting(width, height)
    private fun picks(width: Int, height: Int) = PicksShape.entries.fitting(width, height)

    @Test
    fun thePlayingWidgetFollowsTheRoom() {
        assertEquals(PlayingShape.Chip, playing(160, 80))
        assertEquals(PlayingShape.Bar, playing(340, 80))
        assertEquals(PlayingShape.Square, playing(130, 180))
        assertEquals(PlayingShape.Poster, playing(160, 180))
        assertEquals(PlayingShape.Tower, playing(160, 280))
        assertEquals(PlayingShape.Broad, playing(340, 180))
        assertEquals(PlayingShape.Page2, playing(340, 285))
        assertEquals(PlayingShape.Page4, playing(340, 390))
    }

    @Test
    fun thePicksFollowTheRoom() {
        assertEquals(PicksShape.Low, picks(340, 60))
        assertEquals(PicksShape.Tall, picks(340, 80))
        assertEquals(PicksShape.Tall, picks(340, 139))
        assertEquals(PicksShape.Shelf, picks(250, 150))
        assertEquals(PicksShape.Broad, picks(340, 180))
        assertEquals(PicksShape.Narrow, picks(160, 180))
        assertEquals(PicksShape.Narrow, picks(160, 390))
        for (height in listOf(240, 285, 390)) assertEquals(PicksShape.List, picks(340, height))
    }

    @Test
    fun sizesNoWidgetHasGiveTheSmallest() {
        for ((width, height) in listOf(0 to 0, -1 to 200, 60 to 30)) {
            assertEquals(PlayingShape.Chip, playing(width, height))
            assertEquals(PicksShape.Low, picks(width, height))
        }
        assertTrue(playing(Int.MAX_VALUE, Int.MAX_VALUE).width > 0)
    }

    @Test
    fun aShapeIsChosenForItsOwnSizeAndTheSystemTakesThemAll() {
        for (shapes in listOf(PlayingShape.entries, PicksShape.entries)) {
            assertTrue(shapes.size <= 16)
            for (shape in shapes) assertEquals(shape, shapes.fitting(shape.width, shape.height))
        }
    }
}
