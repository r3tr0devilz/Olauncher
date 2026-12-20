package app.olauncher.widget

import kotlin.math.ceil

/**
 * A widget on a page's grid: top-left cell and how many cells it covers.
 * [row] is -1 for a widget saved by an older version that only stored a height;
 * it gets a place on the grid the next time its page is shown.
 *
 * A stack holds more widgets in the same place, swiped through sideways: [extraIds]
 * are the widgets after the first. [appWidgetId] names the stack on the grid.
 */
data class GridWidget(
    val appWidgetId: Int,
    val col: Int,
    val row: Int,
    val colSpan: Int,
    val rowSpan: Int,
    val extraIds: List<Int> = emptyList(),
) {
    val needsPlacement get() = row < 0
    val isStack get() = extraIds.isNotEmpty()
    val allIds get() = listOf(appWidgetId) + extraIds
    fun overlaps(o: GridWidget): Boolean =
        col < o.col + o.colSpan && o.col < col + colSpan && row < o.row + o.rowSpan && o.row < row + rowSpan
}

/** Size of a page's grid: [columns] x [rows] cells, each [cellWidthDp] x [cellHeightDp]. */
data class GridSpec(val columns: Int, val rows: Int, val cellWidthDp: Float, val cellHeightDp: Float) {
    /** Size a widget covering the given cells is drawn at, without the gap around it. */
    fun widthDp(colSpan: Int) = colSpan * cellWidthDp - 2 * WidgetLayout.CELL_GAP_DP
    fun heightDp(rowSpan: Int) = rowSpan * cellHeightDp - 2 * WidgetLayout.CELL_GAP_DP
}

/** Smallest and largest number of cells a widget allows, from what its app declares. */
data class SpanLimits(val minCols: Int, val minRows: Int, val maxCols: Int, val maxRows: Int)

enum class Edge { LEFT, TOP, RIGHT, BOTTOM }

/**
 * Pure rules for widget pages: page names, storage format and the cell grid
 * (placing, moving and resizing without overlaps). Free of Android classes so it can
 * be unit tested.
 *
 * Pages are named by side and distance from the main home page: L1 is the first page on
 * the left, R2 the second page on the right.
 */
object WidgetLayout {

    const val COLUMNS = 4
    const val MIN_ROWS = 3
    const val MAX_ROWS = 9
    const val CELL_GAP_DP = 6 // space kept free on each side of a widget inside its cells

    // Cells a little shorter than wide, matching One UI's home screen grid
    private const val CELL_ASPECT = 0.92f

    fun pageKey(offset: Int): String? = when {
        offset < 0 -> "L${-offset}"
        offset > 0 -> "R$offset"
        else -> null
    }

    fun pageOffset(key: String): Int? {
        val n = key.drop(1).toIntOrNull() ?: return null
        if (n <= 0) return null
        return when (key.firstOrNull()) {
            'L' -> -n
            'R' -> n
            else -> null
        }
    }

    /** Grid for a page area of the given size. */
    fun spec(pageWidthDp: Float, pageHeightDp: Float): GridSpec {
        val cellWidth = pageWidthDp / COLUMNS
        val rows = (pageHeightDp / (cellWidth * CELL_ASPECT)).toInt().coerceIn(MIN_ROWS, MAX_ROWS)
        return GridSpec(COLUMNS, rows, cellWidth, pageHeightDp / rows)
    }

    // Format: "id:col:row:colSpan:rowSpan,..." where a stack's id is "id|id|id".
    // Older "id:height" entries decode with row -1.
    fun encode(widgets: List<GridWidget>): String =
        widgets.joinToString(",") { "${it.allIds.joinToString("|")}:${it.col}:${it.row}:${it.colSpan}:${it.rowSpan}" }

    fun decode(text: String?): List<GridWidget> {
        if (text.isNullOrBlank()) return emptyList()
        return text.split(",").mapNotNull { part ->
            val fields = part.split(":")
            val ids = fields[0].split("|").map { it.trim().toIntOrNull() ?: return@mapNotNull null }
            val id = ids.first()
            val bits = listOf(id) + fields.drop(1).map { it.trim().toIntOrNull() }
            when (bits.size) {
                5 -> {
                    val (col, row, w, h) = bits.drop(1).map { it ?: return@mapNotNull null }
                    if (col < 0 || row < 0 || w < 1 || h < 1) null
                    else GridWidget(id, col, row, w, h, ids.drop(1).distinct().filter { it != id })
                }

                2 -> GridWidget(id, 0, -1, COLUMNS, legacyRows(bits[1] ?: return@mapNotNull null))
                else -> null
            }
        }
    }

    // Old full-width widgets: about one row per 120dp of height
    private fun legacyRows(heightDp: Int) = ((heightDp + 60) / 120).coerceAtLeast(1)

    /** Cells needed for [sizeDp] when a cell is [cellDp] wide or tall. */
    fun cellsFor(sizeDp: Float, cellDp: Float): Int =
        ceil((sizeDp + 2 * CELL_GAP_DP - 0.5f) / cellDp).toInt().coerceAtLeast(1)

    fun inBounds(w: GridWidget, spec: GridSpec): Boolean =
        w.col >= 0 && w.row >= 0 && w.colSpan >= 1 && w.rowSpan >= 1 &&
                w.col + w.colSpan <= spec.columns && w.row + w.rowSpan <= spec.rows

    /** True when [candidate] fits on the grid without covering another widget. */
    fun isFree(widgets: List<GridWidget>, candidate: GridWidget, spec: GridSpec): Boolean =
        inBounds(candidate, spec) && widgets.none {
            it.appWidgetId != candidate.appWidgetId && !it.needsPlacement && it.overlaps(candidate)
        }

    /** First free spot for a widget of this size, scanning rows top to bottom. */
    fun findSpot(widgets: List<GridWidget>, id: Int, colSpan: Int, rowSpan: Int, spec: GridSpec): GridWidget? {
        if (colSpan > spec.columns || rowSpan > spec.rows) return null
        for (row in 0..spec.rows - rowSpan) for (col in 0..spec.columns - colSpan) {
            val candidate = GridWidget(id, col, row, colSpan, rowSpan)
            if (isFree(widgets, candidate, spec)) return candidate
        }
        return null
    }

    /**
     * Places a widget at its wanted size, or the largest smaller size its limits allow
     * when the page is too full. Null when it doesn't fit at all.
     */
    fun place(
        widgets: List<GridWidget>, id: Int, wantCols: Int, wantRows: Int, limits: SpanLimits, spec: GridSpec,
    ): GridWidget? {
        val cols = wantCols.coerceIn(1, spec.columns)
        val rows = wantRows.coerceIn(1, spec.rows)
        val minCols = limits.minCols.coerceIn(1, cols)
        val minRows = limits.minRows.coerceIn(1, rows)
        // Largest area first, so a widget shrinks as little as it has to
        val sizes = (minCols..cols).flatMap { c -> (minRows..rows).map { r -> c to r } }
            .sortedWith(compareByDescending<Pair<Int, Int>> { it.first * it.second }.thenByDescending { it.second })
        for ((c, r) in sizes) findSpot(widgets, id, c, r, spec)?.let { return it }
        return null
    }

    /**
     * Gives every widget saved by an older version, or no longer fitting this grid
     * (the screen turned, or its size changed), a free place. Widgets with no room are
     * returned separately: the caller keeps them saved, they just aren't shown on this grid.
     */
    fun settle(
        widgets: List<GridWidget>, spec: GridSpec, limitsFor: (Int) -> SpanLimits,
    ): Pair<List<GridWidget>, List<GridWidget>> {
        val placed = widgets.filter { !it.needsPlacement && inBounds(it, spec) }
            .fold(listOf<GridWidget>()) { acc, w -> if (isFree(acc, w, spec)) acc + w else acc }
            .toMutableList()
        val unplaced = mutableListOf<GridWidget>()
        for (w in widgets) {
            if (placed.any { it.appWidgetId == w.appWidgetId }) continue
            val spot = place(placed, w.appWidgetId, w.colSpan, w.rowSpan, limitsFor(w.appWidgetId), spec)
            if (spot != null) placed += spot else unplaced += w
        }
        // Keep the original order so storage doesn't churn
        val order = widgets.map { it.appWidgetId }
        return placed.sortedBy { order.indexOf(it.appWidgetId) } to unplaced
    }

    /**
     * The widget with one [edge] dragged by [cells] (positive is right or down), kept
     * inside its limits and the grid. The opposite edge stays put.
     */
    fun resizeEdge(w: GridWidget, edge: Edge, cells: Int, limits: SpanLimits, spec: GridSpec): GridWidget {
        val minC = limits.minCols.coerceIn(1, spec.columns)
        val maxC = limits.maxCols.coerceIn(minC, spec.columns)
        val minR = limits.minRows.coerceIn(1, spec.rows)
        val maxR = limits.maxRows.coerceIn(minR, spec.rows)
        return when (edge) {
            Edge.RIGHT -> w.copy(colSpan = (w.colSpan + cells).coerceIn(minC, minOf(maxC, spec.columns - w.col)))
            Edge.BOTTOM -> w.copy(rowSpan = (w.rowSpan + cells).coerceIn(minR, minOf(maxR, spec.rows - w.row)))
            Edge.LEFT -> {
                val right = w.col + w.colSpan
                val span = (w.colSpan - cells).coerceIn(minC, minOf(maxC, right))
                w.copy(col = right - span, colSpan = span)
            }

            Edge.TOP -> {
                val bottom = w.row + w.rowSpan
                val span = (w.rowSpan - cells).coerceIn(minR, minOf(maxR, bottom))
                w.copy(row = bottom - span, rowSpan = span)
            }
        }
    }

    /** The widget moved to a new top-left cell, kept inside the grid. */
    fun moveTo(w: GridWidget, col: Int, row: Int, spec: GridSpec): GridWidget = w.copy(
        col = col.coerceIn(0, (spec.columns - w.colSpan).coerceAtLeast(0)),
        row = row.coerceIn(0, (spec.rows - w.rowSpan).coerceAtLeast(0)),
    )

    fun replace(widgets: List<GridWidget>, updated: GridWidget): List<GridWidget> =
        widgets.map { if (it.appWidgetId == updated.appWidgetId) updated else it }

    /** Limits that suit every widget in a stack. */
    fun intersect(limits: List<SpanLimits>): SpanLimits {
        if (limits.isEmpty()) return SpanLimits(1, 1, COLUMNS, MAX_ROWS)
        val minCols = limits.maxOf { it.minCols }
        val minRows = limits.maxOf { it.minRows }
        return SpanLimits(
            minCols, minRows,
            maxOf(minCols, limits.minOf { it.maxCols }), maxOf(minRows, limits.minOf { it.maxRows }),
        )
    }

    /** [movingId]'s widget (or stack) dropped onto [targetId]: joins its stack, at the end. */
    fun stack(widgets: List<GridWidget>, movingId: Int, targetId: Int): List<GridWidget> {
        if (movingId == targetId) return widgets
        val moving = widgets.firstOrNull { it.appWidgetId == movingId } ?: return widgets
        val target = widgets.firstOrNull { it.appWidgetId == targetId } ?: return widgets
        val merged = target.copy(extraIds = target.extraIds + moving.allIds)
        return widgets.filter { it.appWidgetId != movingId }.map { if (it.appWidgetId == targetId) merged else it }
    }

    /**
     * Takes widget [id] out of the stack named [stackId]. When the first widget leaves,
     * the next one names the stack. A stack left with one widget is a plain widget again.
     */
    fun removeFromStack(widgets: List<GridWidget>, stackId: Int, id: Int): List<GridWidget> = widgets.map { w ->
        if (w.appWidgetId != stackId || id !in w.allIds) w
        else {
            val rest = w.allIds - id
            if (rest.isEmpty()) w else w.copy(appWidgetId = rest.first(), extraIds = rest.drop(1))
        }
    }

    /**
     * Takes widget [id] out of its stack and puts it in the first free spot, at the
     * stack's size or as small as [limits] allow. Null when there is no room.
     */
    fun unstack(widgets: List<GridWidget>, stackId: Int, id: Int, limits: SpanLimits, spec: GridSpec): List<GridWidget>? {
        val stack = widgets.firstOrNull { it.appWidgetId == stackId && id in it.allIds && it.isStack } ?: return null
        val rest = removeFromStack(widgets, stackId, id)
        val spot = place(rest, id, stack.colSpan, stack.rowSpan, limits, spec) ?: return null
        return rest + spot
    }

    /** True when at least one more 1 x 1 widget fits. */
    fun hasRoom(widgets: List<GridWidget>, spec: GridSpec): Boolean = findSpot(widgets, -1, 1, 1, spec) != null
}
