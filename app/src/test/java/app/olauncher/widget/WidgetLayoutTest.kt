package app.olauncher.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLayoutTest {

    private val a = PlacedWidget(11, 120)
    private val b = PlacedWidget(22, 200)
    private val c = PlacedWidget(33, 80)

    @Test
    fun pageKeysRoundTrip() {
        assertEquals("L1", WidgetLayout.pageKey(-1))
        assertEquals("R3", WidgetLayout.pageKey(3))
        assertNull(WidgetLayout.pageKey(0))
        assertEquals(-2, WidgetLayout.pageOffset("L2"))
        assertEquals(1, WidgetLayout.pageOffset("R1"))
        assertNull(WidgetLayout.pageOffset("X1"))
        assertNull(WidgetLayout.pageOffset("R0"))
        assertNull(WidgetLayout.pageOffset("R"))
    }

    @Test
    fun encodeDecodeRoundTrip() {
        val list = listOf(a, b, c)
        assertEquals("11:120,22:200,33:80", WidgetLayout.encode(list))
        assertEquals(list, WidgetLayout.decode(WidgetLayout.encode(list)))
    }

    @Test
    fun decodeSkipsBrokenEntriesAndRaisesTinyHeights() {
        assertEquals(emptyList<PlacedWidget>(), WidgetLayout.decode(null))
        assertEquals(emptyList<PlacedWidget>(), WidgetLayout.decode(""))
        assertEquals(listOf(PlacedWidget(5, 60), PlacedWidget(7, 90)), WidgetLayout.decode("5:10,junk,6:,7:90"))
    }

    @Test
    fun usedAndFreeHeightCountGaps() {
        assertEquals(0, WidgetLayout.usedHeightDp(emptyList()))
        assertEquals(120 + 12 + 200, WidgetLayout.usedHeightDp(listOf(a, b)))
        assertEquals(600, WidgetLayout.freeHeightDp(emptyList(), 600))
        assertEquals(600 - 332 - 12, WidgetLayout.freeHeightDp(listOf(a, b), 600))
    }

    @Test
    fun newWidgetGetsNaturalHeightOrShrinksToFit() {
        assertEquals(150, WidgetLayout.heightForNewWidget(150, emptyList(), 600))
        assertEquals(WidgetLayout.MAX_DEFAULT_HEIGHT_DP, WidgetLayout.heightForNewWidget(900, emptyList(), 600))
        assertEquals(WidgetLayout.MIN_HEIGHT_DP, WidgetLayout.heightForNewWidget(20, emptyList(), 600))
        // 600 - 332 - 12 = 256 free
        assertEquals(256, WidgetLayout.heightForNewWidget(300, listOf(a, b), 600))
    }

    @Test
    fun fullPageRejectsNewWidget() {
        assertNull(WidgetLayout.heightForNewWidget(100, listOf(PlacedWidget(1, 550)), 600))
    }

    @Test
    fun moveReordersAndClamps() {
        val list = listOf(a, b, c)
        assertEquals(listOf(b, a, c), WidgetLayout.move(list, 11, 1))
        assertEquals(listOf(a, c, b), WidgetLayout.move(list, 22, 1))
        assertEquals(list, WidgetLayout.move(list, 11, -1))
        assertEquals(list, WidgetLayout.move(list, 33, 1))
        assertEquals(list, WidgetLayout.move(list, 99, 1))
    }

    @Test
    fun resizeStaysWithinMinimumAndPage() {
        val list = listOf(a, b)
        assertEquals(160, WidgetLayout.resize(list, 11, 40, 600)[0].heightDp)
        assertEquals(WidgetLayout.MIN_HEIGHT_DP, WidgetLayout.resize(list, 11, -400, 600)[0].heightDp)
        // Others take 200 + gap 12, so at most 388
        assertEquals(388, WidgetLayout.resize(list, 11, 1000, 600)[0].heightDp)
        assertEquals(list, WidgetLayout.resize(list, 99, 40, 600))
    }

    @Test
    fun growAndShrinkChecks() {
        assertTrue(WidgetLayout.canGrow(listOf(a), 11, 600))
        assertFalse(WidgetLayout.canGrow(listOf(PlacedWidget(1, 600)), 1, 600))
        assertTrue(WidgetLayout.canShrink(listOf(a), 11))
        assertFalse(WidgetLayout.canShrink(listOf(PlacedWidget(1, 60)), 1))
        assertFalse(WidgetLayout.canShrink(listOf(a), 99))
    }

    @Test
    fun cellSpanFollowsAndroidSizingRule() {
        assertEquals(1, WidgetLayout.cellSpan(0))
        assertEquals(1, WidgetLayout.cellSpan(40))
        assertEquals(2, WidgetLayout.cellSpan(110))
        assertEquals(4, WidgetLayout.cellSpan(250))
        assertEquals(5, WidgetLayout.cellSpan(320))
    }
}
