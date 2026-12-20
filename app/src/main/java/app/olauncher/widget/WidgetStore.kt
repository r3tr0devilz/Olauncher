package app.olauncher.widget

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** Saves which widgets sit on which home page, in their own preferences file. */
class WidgetStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("app.olauncher.widgets", Context.MODE_PRIVATE)

    /** Bumped on every change, so the home screen knows when to redraw. */
    val version: Int get() = prefs.getInt(VERSION, 0)

    fun get(pageKey: String): List<GridWidget> = WidgetLayout.decode(prefs.getString(PAGE_PREFIX + pageKey, null))

    fun set(pageKey: String, widgets: List<GridWidget>) = prefs.edit {
        putString(PAGE_PREFIX + pageKey, WidgetLayout.encode(widgets))
        putInt(VERSION, version + 1)
    }

    fun add(pageKey: String, widget: GridWidget) = set(pageKey, get(pageKey) + widget)

    fun remove(pageKey: String, appWidgetId: Int) = set(pageKey, get(pageKey).filterNot { it.appWidgetId == appWidgetId })

    /** Every widget id on any page, including pages that are currently switched off. */
    fun allIds(): Set<Int> = prefs.all.keys
        .filter { it.startsWith(PAGE_PREFIX) }
        .flatMap { key -> WidgetLayout.decode(prefs.getString(key, null)).flatMap { it.allIds } }
        .toSet()

    /** Every saved page key with its widgets, including pages that are switched off. */
    fun allPages(): Map<String, List<GridWidget>> = prefs.all.keys
        .filter { it.startsWith(PAGE_PREFIX) }
        .associate { it.removePrefix(PAGE_PREFIX) to WidgetLayout.decode(prefs.getString(it, null)) }
        .filterValues { it.isNotEmpty() }

    /** Forgets every page's widgets (their ids must be released separately). */
    fun clearAll() = prefs.edit {
        prefs.all.keys.filter { it.startsWith(PAGE_PREFIX) || it.startsWith(STACK_PREFIX) }.forEach { remove(it) }
        putInt(VERSION, version + 1)
    }

    /** Which widget of a stack was showing last, so it comes back the same way. */
    fun stackIndex(stackId: Int): Int = prefs.getInt(STACK_PREFIX + stackId, 0)
    fun setStackIndex(stackId: Int, index: Int) = prefs.edit { putInt(STACK_PREFIX + stackId, index) }

    // A widget being added: kept here so the flow survives the launcher restarting meanwhile
    var pendingId: Int
        get() = prefs.getInt(PENDING_ID, -1)
        set(value) = prefs.edit { putInt(PENDING_ID, value) }

    var pendingPage: String
        get() = prefs.getString(PENDING_PAGE, "") ?: ""
        set(value) = prefs.edit { putString(PENDING_PAGE, value) }

    fun clearPending() = prefs.edit {
        remove(PENDING_ID)
        remove(PENDING_PAGE)
    }

    companion object {
        private const val PAGE_PREFIX = "PAGE_"
        private const val STACK_PREFIX = "STACK_"
        private const val VERSION = "VERSION"
        private const val PENDING_ID = "PENDING_ID"
        private const val PENDING_PAGE = "PENDING_PAGE"

        // Space kept free above and below the widgets on a page (status bar, clock gap, page dots)
        const val PAGE_PADDING_TOP_DP = 60
        const val PAGE_PADDING_BOTTOM_DP = 100
        const val PAGE_PADDING_HORIZONTAL_DP = 6 // plus the gap inside each cell

        /** Height available for widgets on a page, in dp. */
        fun pageHeightDp(context: Context): Int {
            val metrics = context.resources.displayMetrics
            val screenDp = (metrics.heightPixels / metrics.density).toInt()
            return (screenDp - PAGE_PADDING_TOP_DP - PAGE_PADDING_BOTTOM_DP).coerceAtLeast(120)
        }

        fun pageWidthDp(context: Context): Int {
            val metrics = context.resources.displayMetrics
            return (metrics.widthPixels / metrics.density).toInt() - 2 * PAGE_PADDING_HORIZONTAL_DP
        }
    }
}
