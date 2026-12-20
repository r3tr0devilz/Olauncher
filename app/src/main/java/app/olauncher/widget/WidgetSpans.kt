package app.olauncher.widget

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.os.Build

/** Grid sizes for a widget, worked out from what its app declares. */
object WidgetSpans {

    /** The grid of a widget page on this screen. */
    fun spec(context: Context): GridSpec = WidgetLayout.spec(
        WidgetStore.pageWidthDp(context).toFloat(), WidgetStore.pageHeightDp(context).toFloat()
    )

    /** Cells the widget is designed for: its declared cell size (Android 12+), else its minimum size. */
    fun defaultSpans(context: Context, info: AppWidgetProviderInfo, spec: GridSpec): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.targetCellWidth > 0 && info.targetCellHeight > 0)
            return info.targetCellWidth.coerceIn(1, spec.columns) to info.targetCellHeight.coerceIn(1, spec.rows)
        val d = context.resources.displayMetrics.density
        return WidgetLayout.cellsFor(info.minWidth / d, spec.cellWidthDp).coerceAtMost(spec.columns) to
                WidgetLayout.cellsFor(info.minHeight / d, spec.cellHeightDp).coerceAtMost(spec.rows)
    }

    /** How small and large the widget may be resized, per direction it allows. */
    fun limits(context: Context, info: AppWidgetProviderInfo?, spec: GridSpec): SpanLimits {
        if (info == null) return SpanLimits(1, 1, spec.columns, spec.rows)
        val d = context.resources.displayMetrics.density
        val (defCols, defRows) = defaultSpans(context, info, spec)
        val horizontal = info.resizeMode and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0
        val vertical = info.resizeMode and AppWidgetProviderInfo.RESIZE_VERTICAL != 0

        fun minCells(minResize: Int, min: Int, cell: Float, default: Int): Int {
            val px = if (minResize in 1 until min) minResize else min
            return WidgetLayout.cellsFor(px / d, cell).coerceAtMost(default)
        }

        var maxCols = spec.columns
        var maxRows = spec.rows
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (info.maxResizeWidth > 0) maxCols = WidgetLayout.cellsFor(info.maxResizeWidth / d, spec.cellWidthDp)
            if (info.maxResizeHeight > 0) maxRows = WidgetLayout.cellsFor(info.maxResizeHeight / d, spec.cellHeightDp)
        }
        val minCols = if (horizontal) minCells(info.minResizeWidth, info.minWidth, spec.cellWidthDp, defCols) else defCols
        val minRows = if (vertical) minCells(info.minResizeHeight, info.minHeight, spec.cellHeightDp, defRows) else defRows
        return SpanLimits(
            minCols = minCols,
            minRows = minRows,
            maxCols = if (horizontal) maxOf(maxCols, defCols, minCols) else defCols,
            maxRows = if (vertical) maxOf(maxRows, defRows, minRows) else defRows,
        )
    }

    /** Places a new widget on [widgets] at its designed size, shrinking it if the page is too full. */
    fun place(context: Context, info: AppWidgetProviderInfo, id: Int, widgets: List<GridWidget>): GridWidget? {
        val spec = spec(context)
        val (cols, rows) = defaultSpans(context, info, spec)
        return WidgetLayout.place(widgets, id, cols, rows, limits(context, info, spec), spec)
    }
}
