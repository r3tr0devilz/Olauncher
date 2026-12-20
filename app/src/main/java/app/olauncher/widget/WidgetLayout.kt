package app.olauncher.widget

/** A widget placed on a home page, stacked at full width with its own height. */
data class PlacedWidget(val appWidgetId: Int, val heightDp: Int)

/**
 * Pure layout rules for widget pages: storage format, ordering, resizing and how much
 * fits on a page. Kept free of Android classes so it can be unit tested.
 *
 * Pages are named by side and distance from the main home page: L1 is the first page on
 * the left, R2 the second page on the right.
 */
object WidgetLayout {

    const val MIN_HEIGHT_DP = 60
    const val MAX_DEFAULT_HEIGHT_DP = 400
    const val RESIZE_STEP_DP = 40
    const val GAP_DP = 12 // vertical space between stacked widgets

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

    // Format: "id:height,id:height"
    fun encode(widgets: List<PlacedWidget>): String =
        widgets.joinToString(",") { "${it.appWidgetId}:${it.heightDp}" }

    fun decode(text: String?): List<PlacedWidget> {
        if (text.isNullOrBlank()) return emptyList()
        return text.split(",").mapNotNull { part ->
            val bits = part.split(":")
            val id = bits.getOrNull(0)?.trim()?.toIntOrNull() ?: return@mapNotNull null
            val height = bits.getOrNull(1)?.trim()?.toIntOrNull() ?: return@mapNotNull null
            PlacedWidget(id, height.coerceAtLeast(MIN_HEIGHT_DP))
        }
    }

    /** Height taken by the widgets on a page, gaps included. */
    fun usedHeightDp(widgets: List<PlacedWidget>): Int =
        widgets.sumOf { it.heightDp } + GAP_DP * (widgets.size - 1).coerceAtLeast(0)

    /** Height still free for one more widget (gap before it already subtracted). */
    fun freeHeightDp(widgets: List<PlacedWidget>, pageHeightDp: Int): Int {
        if (widgets.isEmpty()) return pageHeightDp
        return pageHeightDp - usedHeightDp(widgets) - GAP_DP
    }

    /** Height a new widget gets: its natural height, shrunk to what's free. Null when it doesn't fit. */
    fun heightForNewWidget(naturalHeightDp: Int, widgets: List<PlacedWidget>, pageHeightDp: Int): Int? {
        val free = freeHeightDp(widgets, pageHeightDp)
        if (free < MIN_HEIGHT_DP) return null
        return naturalHeightDp.coerceIn(MIN_HEIGHT_DP, MAX_DEFAULT_HEIGHT_DP).coerceAtMost(free)
    }

    fun move(widgets: List<PlacedWidget>, appWidgetId: Int, by: Int): List<PlacedWidget> {
        val from = widgets.indexOfFirst { it.appWidgetId == appWidgetId }
        if (from < 0) return widgets
        val to = (from + by).coerceIn(0, widgets.size - 1)
        if (to == from) return widgets
        return widgets.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** Changes a widget's height by [deltaDp], keeping it within the minimum and the page. */
    fun resize(widgets: List<PlacedWidget>, appWidgetId: Int, deltaDp: Int, pageHeightDp: Int): List<PlacedWidget> {
        val index = widgets.indexOfFirst { it.appWidgetId == appWidgetId }
        if (index < 0) return widgets
        val current = widgets[index]
        val others = widgets.filterIndexed { i, _ -> i != index }
        val maxHeight = (pageHeightDp - usedHeightDp(others) - if (others.isEmpty()) 0 else GAP_DP)
            .coerceAtLeast(MIN_HEIGHT_DP)
        val newHeight = (current.heightDp + deltaDp).coerceIn(MIN_HEIGHT_DP, maxHeight)
        if (newHeight == current.heightDp) return widgets
        return widgets.toMutableList().apply { set(index, current.copy(heightDp = newHeight)) }
    }

    /**
     * Home screen grid cells a widget of [sizeDp] covers, for the "4 × 2" size labels.
     * Same rule Android used for widget sizes before apps could declare their cell count.
     */
    fun cellSpan(sizeDp: Int): Int = ((sizeDp + 30) / 70).coerceAtLeast(1)

    fun canGrow(widgets: List<PlacedWidget>, appWidgetId: Int, pageHeightDp: Int): Boolean =
        resize(widgets, appWidgetId, 1, pageHeightDp) != widgets

    fun canShrink(widgets: List<PlacedWidget>, appWidgetId: Int): Boolean =
        widgets.firstOrNull { it.appWidgetId == appWidgetId }?.let { it.heightDp > MIN_HEIGHT_DP } ?: false
}
