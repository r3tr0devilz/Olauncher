package app.olauncher.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLayoutTest {

    // 4 x 6 grid of 100 x 120dp cells, about a large phone
    private val spec = GridSpec(4, 6, 100f, 120f)
    private val free = SpanLimits(1, 1, 4, 6)

    @Test
    fun pageKeysRoundTrip() {
        assertEquals("L2", WidgetLayout.pageKey(-2))
        assertEquals("R1", WidgetLayout.pageKey(1))
        assertNull(WidgetLayout.pageKey(0))
        assertEquals(-2, WidgetLayout.pageOffset("L2"))
        assertEquals(3, WidgetLayout.pageOffset("R3"))
        assertNull(WidgetLayout.pageOffset("X1"))
        assertNull(WidgetLayout.pageOffset("R0"))
    }

    @Test
    fun specFitsRowsToHeight() {
        // 372dp wide page: 93dp cells, 672dp tall fits 7 rows of 96dp
        val s = WidgetLayout.spec(372f, 672f)
        assertEquals(4, s.columns)
        assertEquals(7, s.rows)
        assertEquals(93f, s.cellWidthDp, 0.01f)
        assertEquals(96f, s.cellHeightDp, 0.01f)
        // Very short page still gets the minimum rows
        assertEquals(WidgetLayout.MIN_ROWS, WidgetLayout.spec(800f, 200f).rows)
    }

    @Test
    fun encodeDecodeRoundTrip() {
        val list = listOf(GridWidget(5, 0, 0, 4, 2), GridWidget(9, 1, 2, 2, 3))
        assertEquals(list, WidgetLayout.decode(WidgetLayout.encode(list)))
        assertEquals(emptyList<GridWidget>(), WidgetLayout.decode(null))
        assertEquals(emptyList<GridWidget>(), WidgetLayout.decode(""))
    }

    @Test
    fun decodeSkipsJunkAndReadsLegacyHeights() {
        val decoded = WidgetLayout.decode("junk,3:0:0:2:2,4:1:-1:1:1,6:,7:240")
        assertEquals(GridWidget(3, 0, 0, 2, 2), decoded[0])
        // Old "id:height" entry: full width, waiting for a place
        assertEquals(7, decoded[1].appWidgetId)
        assertTrue(decoded[1].needsPlacement)
        assertEquals(4, decoded[1].colSpan)
        assertEquals(2, decoded[1].rowSpan)
        assertEquals(2, decoded.size)
    }

    @Test
    fun cellsForRoundsUpIncludingGap() {
        assertEquals(1, WidgetLayout.cellsFor(40f, 100f))
        assertEquals(1, WidgetLayout.cellsFor(88f, 100f))
        assertEquals(2, WidgetLayout.cellsFor(110f, 100f))
        assertEquals(4, WidgetLayout.cellsFor(388f, 100f))
        assertEquals(1, WidgetLayout.cellsFor(0f, 100f))
    }

    @Test
    fun overlapAndFree() {
        val a = GridWidget(1, 0, 0, 2, 2)
        assertTrue(a.overlaps(GridWidget(2, 1, 1, 2, 2)))
        assertFalse(a.overlaps(GridWidget(2, 2, 0, 2, 2)))
        assertFalse(a.overlaps(GridWidget(2, 0, 2, 4, 1)))
        assertFalse(WidgetLayout.isFree(listOf(a), GridWidget(2, 1, 0, 1, 1), spec))
        assertTrue(WidgetLayout.isFree(listOf(a), GridWidget(2, 2, 0, 2, 2), spec))
        // Its own old place doesn't block a widget
        assertTrue(WidgetLayout.isFree(listOf(a), a.copy(col = 1), spec))
        // Off the grid
        assertFalse(WidgetLayout.isFree(emptyList(), GridWidget(2, 3, 0, 2, 1), spec))
        assertFalse(WidgetLayout.isFree(emptyList(), GridWidget(2, 0, 5, 1, 2), spec))
    }

    @Test
    fun findSpotScansRowByRow() {
        val a = GridWidget(1, 0, 0, 4, 2)
        assertEquals(GridWidget(2, 0, 2, 2, 2), WidgetLayout.findSpot(listOf(a), 2, 2, 2, spec))
        val b = GridWidget(2, 0, 2, 2, 2)
        assertEquals(GridWidget(3, 2, 2, 2, 2), WidgetLayout.findSpot(listOf(a, b), 3, 2, 2, spec))
        assertNull(WidgetLayout.findSpot(emptyList(), 3, 5, 1, spec))
    }

    @Test
    fun placeShrinksWhenFull() {
        val top = GridWidget(1, 0, 0, 4, 5) // one row left
        val placed = WidgetLayout.place(listOf(top), 2, 4, 3, SpanLimits(2, 1, 4, 6), spec)
        assertEquals(GridWidget(2, 0, 5, 4, 1), placed)
        // Can't go below its minimum height
        assertNull(WidgetLayout.place(listOf(top), 2, 4, 3, SpanLimits(2, 2, 4, 6), spec))
        // Fits at full size on an empty page
        assertEquals(GridWidget(2, 0, 0, 4, 3), WidgetLayout.place(emptyList(), 2, 4, 3, free, spec))
        // Wanted size bigger than the grid is capped
        assertEquals(GridWidget(2, 0, 0, 4, 6), WidgetLayout.place(emptyList(), 2, 9, 9, free, spec))
    }

    @Test
    fun settlePlacesLegacyWidgetsAndKeepsOthers() {
        val placed = GridWidget(1, 0, 0, 4, 2)
        val legacy = WidgetLayout.decode("2:240,3:240").map { it }
        val (shown, unplaced) = WidgetLayout.settle(listOf(placed) + legacy, spec) { free }
        assertEquals(listOf(1, 2, 3), shown.map { it.appWidgetId })
        assertEquals(GridWidget(2, 0, 2, 4, 2), shown[1])
        assertEquals(GridWidget(3, 0, 4, 4, 2), shown[2])
        assertTrue(unplaced.isEmpty())
    }

    @Test
    fun settleKeepsWidgetsThatDontFitAside() {
        val small = GridSpec(4, 3, 100f, 100f)
        val a = GridWidget(1, 0, 0, 4, 3)
        val b = GridWidget(2, 0, 3, 4, 3) // below the shorter grid
        val (shown, unplaced) = WidgetLayout.settle(listOf(a, b), small) { SpanLimits(4, 3, 4, 3) }
        assertEquals(listOf(a), shown)
        assertEquals(listOf(b), unplaced)
    }

    @Test
    fun resizeEdges() {
        val w = GridWidget(1, 1, 1, 2, 2)
        assertEquals(GridWidget(1, 1, 1, 3, 2), WidgetLayout.resizeEdge(w, Edge.RIGHT, 1, free, spec))
        assertEquals(GridWidget(1, 1, 1, 3, 2), WidgetLayout.resizeEdge(w, Edge.RIGHT, 9, free, spec))
        assertEquals(GridWidget(1, 0, 1, 3, 2), WidgetLayout.resizeEdge(w, Edge.LEFT, -1, free, spec))
        assertEquals(GridWidget(1, 0, 1, 3, 2), WidgetLayout.resizeEdge(w, Edge.LEFT, -5, free, spec))
        assertEquals(GridWidget(1, 2, 1, 1, 2), WidgetLayout.resizeEdge(w, Edge.LEFT, 1, free, spec))
        assertEquals(GridWidget(1, 1, 0, 2, 3), WidgetLayout.resizeEdge(w, Edge.TOP, -3, free, spec))
        assertEquals(GridWidget(1, 1, 1, 2, 5), WidgetLayout.resizeEdge(w, Edge.BOTTOM, 9, free, spec))
        // Limits: never smaller than 2 x 2 or larger than 3 wide
        val limits = SpanLimits(2, 2, 3, 6)
        assertEquals(w, WidgetLayout.resizeEdge(w, Edge.BOTTOM, -1, limits, spec))
        assertEquals(w, WidgetLayout.resizeEdge(w, Edge.LEFT, 1, limits, spec))
        assertEquals(GridWidget(1, 1, 1, 3, 2), WidgetLayout.resizeEdge(w, Edge.RIGHT, 2, limits, spec))
    }

    @Test
    fun moveStaysOnGrid() {
        val w = GridWidget(1, 0, 0, 2, 2)
        assertEquals(GridWidget(1, 2, 3, 2, 2), WidgetLayout.moveTo(w, 2, 3, spec))
        assertEquals(GridWidget(1, 2, 4, 2, 2), WidgetLayout.moveTo(w, 7, 9, spec))
        assertEquals(GridWidget(1, 0, 0, 2, 2), WidgetLayout.moveTo(w, -3, -1, spec))
    }

    @Test
    fun roomAndReplace() {
        assertTrue(WidgetLayout.hasRoom(emptyList(), spec))
        assertFalse(WidgetLayout.hasRoom(listOf(GridWidget(1, 0, 0, 4, 6)), spec))
        val list = listOf(GridWidget(1, 0, 0, 1, 1), GridWidget(2, 1, 0, 1, 1))
        assertEquals(GridWidget(2, 3, 3, 1, 1), WidgetLayout.replace(list, GridWidget(2, 3, 3, 1, 1))[1])
    }

    @Test
    fun drawnSizeLeavesGap() {
        assertEquals(4 * 100f - 12, spec.widthDp(4), 0.01f)
        assertEquals(3 * 120f - 12, spec.heightDp(3), 0.01f)
    }

    @Test
    fun stacksEncodeAndDecode() {
        val stack = GridWidget(5, 0, 1, 4, 2, listOf(8, 9))
        assertEquals("5|8|9:0:1:4:2", WidgetLayout.encode(listOf(stack)))
        assertEquals(listOf(stack), WidgetLayout.decode("5|8|9:0:1:4:2"))
        assertEquals(listOf(5, 8, 9), stack.allIds)
        // Repeated ids are dropped, a bad id drops the entry
        assertEquals(listOf(8), WidgetLayout.decode("5|8|5|8:0:0:1:1")[0].extraIds)
        assertTrue(WidgetLayout.decode("5|x:0:0:1:1").isEmpty())
    }

    @Test
    fun droppingOntoAWidgetMakesAStack() {
        val a = GridWidget(1, 0, 0, 4, 2)
        val b = GridWidget(2, 0, 2, 2, 2, listOf(3))
        val result = WidgetLayout.stack(listOf(a, b), 2, 1)
        assertEquals(listOf(GridWidget(1, 0, 0, 4, 2, listOf(2, 3))), result)
        assertEquals(listOf(a, b), WidgetLayout.stack(listOf(a, b), 1, 1))
    }

    @Test
    fun leavingAStack() {
        val stack = GridWidget(1, 0, 0, 4, 2, listOf(2, 3))
        // First widget leaves: the next one names the stack
        assertEquals(GridWidget(2, 0, 0, 4, 2, listOf(3)), WidgetLayout.removeFromStack(listOf(stack), 1, 1)[0])
        assertEquals(GridWidget(1, 0, 0, 4, 2, listOf(3)), WidgetLayout.removeFromStack(listOf(stack), 1, 2)[0])
        // Unstack puts it in the first free spot at the stack's size
        val out = WidgetLayout.unstack(listOf(stack), 1, 3, free, spec)!!
        assertEquals(GridWidget(1, 0, 0, 4, 2, listOf(2)), out[0])
        assertEquals(GridWidget(3, 0, 2, 4, 2), out[1])
        // No room
        val full = GridWidget(1, 0, 0, 4, 6, listOf(2))
        assertNull(WidgetLayout.unstack(listOf(full), 1, 2, free, spec))
        // Not a stack
        assertNull(WidgetLayout.unstack(listOf(GridWidget(1, 0, 0, 1, 1)), 1, 1, free, spec))
    }

    @Test
    fun stackLimitsSuitEveryWidget() {
        val l = WidgetLayout.intersect(listOf(SpanLimits(2, 1, 4, 3), SpanLimits(3, 2, 4, 6)))
        assertEquals(SpanLimits(3, 2, 4, 3), l)
        // Clashing limits never give a max below the min
        assertEquals(SpanLimits(4, 2, 4, 2), WidgetLayout.intersect(listOf(SpanLimits(4, 2, 4, 2), SpanLimits(1, 1, 2, 1))))
    }
}
