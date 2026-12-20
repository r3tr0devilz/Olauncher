package app.olauncher.helper

import app.olauncher.helper.EdgeZones.Zone
import org.junit.Assert.assertEquals
import org.junit.Test

class EdgeZonesTest {

    private val width = 1080
    private val inset = 60
    private val strip = 160

    private fun zone(x: Float, stripPx: Int = strip, w: Int = width) =
        EdgeZones.classify(x, w, inset, inset, stripPx)

    @Test
    fun touchInsideBackGestureAreaCountsAsEdge() {
        assertEquals(Zone.LEFT_EDGE, zone(10f))
        assertEquals(Zone.RIGHT_EDGE, zone(1075f))
    }

    @Test
    fun touchInsideStripIsEdge() {
        assertEquals(Zone.LEFT_EDGE, zone(200f))
        assertEquals(Zone.RIGHT_EDGE, zone(900f))
    }

    @Test
    fun touchJustPastStripIsCenter() {
        assertEquals(Zone.CENTER, zone(221f))
        assertEquals(Zone.CENTER, zone(859f))
        assertEquals(Zone.CENTER, zone(540f))
    }

    @Test
    fun stripOffMeansEverythingIsCenter() {
        assertEquals(Zone.CENTER, zone(5f, stripPx = 0))
        assertEquals(Zone.CENTER, zone(1075f, stripPx = 0))
    }

    @Test
    fun oversizedStripsSplitScreenInHalf() {
        assertEquals(Zone.LEFT_EDGE, zone(300f, stripPx = 600))
        assertEquals(Zone.RIGHT_EDGE, zone(700f, stripPx = 600))
    }

    @Test
    fun zeroWidthIsCenter() {
        assertEquals(Zone.CENTER, zone(10f, w = 0))
    }

    @Test
    fun slowDragSettlesOnNearestPage() {
        assertEquals(1, EdgeZones.targetPage(1, 1080 + 400, 1080, 3, 0f, 500f))
        assertEquals(2, EdgeZones.targetPage(1, 1080 + 600, 1080, 3, 0f, 500f))
        assertEquals(0, EdgeZones.targetPage(1, 1080 - 600, 1080, 3, 0f, 500f))
    }

    @Test
    fun flingMovesOnePageInFlingDirection() {
        assertEquals(2, EdgeZones.targetPage(1, 1100, 1080, 3, -800f, 500f))
        assertEquals(0, EdgeZones.targetPage(1, 1060, 1080, 3, 800f, 500f))
    }

    @Test
    fun targetIsClampedToExistingPages() {
        assertEquals(2, EdgeZones.targetPage(2, 2160, 1080, 3, -800f, 500f))
        assertEquals(0, EdgeZones.targetPage(0, -50, 1080, 3, 800f, 500f))
        assertEquals(0, EdgeZones.targetPage(0, 0, 1080, 1, -800f, 500f))
    }
}
