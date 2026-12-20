package app.olauncher.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/**
 * Saves the whole home screen to a file and reads it back: Olauncher's settings
 * (home apps, swipe apps, pages, look) and every widget page.
 *
 * Widgets are saved by which app and widget they are, not by their id, because ids
 * only mean something to this one install. Restoring adds them again (see LayoutRestore).
 */
object LayoutBackup {

    private const val FORMAT = "olauncher-layout"
    private const val VERSION = 1
    private const val SETTINGS_FILE = "app.olauncher"

    /** A grid place and the widgets in it (more than one for a stack). */
    data class SavedWidget(val place: GridWidget, val providers: List<ComponentName>)

    class Backup(val settings: JSONObject, val pages: Map<String, List<SavedWidget>>)

    fun export(context: Context): String {
        val settings = JSONObject()
        for ((key, value) in context.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE).all) {
            val (type, json) = when (value) {
                is Boolean -> "bool" to value
                is Int -> "int" to value
                is Long -> "long" to value
                is Float -> "float" to value.toDouble()
                is String -> "string" to value
                is Set<*> -> "set" to JSONArray(value.map { it.toString() })
                else -> continue
            }
            settings.put(key, JSONObject().put("type", type).put("value", json))
        }

        val manager = AppWidgetManager.getInstance(context)
        val pages = JSONObject()
        for ((pageKey, widgets) in WidgetStore(context).allPages()) {
            val list = JSONArray()
            for (w in widgets) {
                val providers = w.allIds.mapNotNull { manager.getAppWidgetInfo(it)?.provider?.flattenToString() }
                if (providers.isEmpty()) continue
                list.put(
                    JSONObject()
                        .put("col", w.col).put("row", w.row)
                        .put("colSpan", w.colSpan).put("rowSpan", w.rowSpan)
                        .put("widgets", JSONArray(providers))
                )
            }
            if (list.length() > 0) pages.put(pageKey, list)
        }

        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("settings", settings)
            .put("widgetPages", pages)
            .toString(2)
    }

    /** Reads a backup file. Null when it isn't one. */
    fun parse(text: String): Backup? = try {
        val root = JSONObject(text)
        if (root.optString("format") != FORMAT) null
        else {
            val pagesJson = root.optJSONObject("widgetPages") ?: JSONObject()
            val pages = pagesJson.keys().asSequence().filter { WidgetLayout.pageOffset(it) != null }.associateWith { key ->
                val list = pagesJson.getJSONArray(key)
                (0 until list.length()).mapNotNull { i ->
                    val o = list.getJSONObject(i)
                    val arr = o.optJSONArray("widgets") ?: return@mapNotNull null
                    val providers = (0 until arr.length()).mapNotNull { ComponentName.unflattenFromString(arr.getString(it)) }
                    if (providers.isEmpty()) return@mapNotNull null
                    val place = GridWidget(-1, o.optInt("col"), o.optInt("row"), o.optInt("colSpan", 1), o.optInt("rowSpan", 1))
                    SavedWidget(place, providers)
                }
            }
            Backup(root.optJSONObject("settings") ?: JSONObject(), pages)
        }
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }

    /**
     * Settings that belong to this phone, not to the layout: lock mode needs device admin
     * granted here, and the timestamps drive this install's own restarts and messages.
     * A restore keeps the current values of these.
     */
    private val DEVICE_KEYS = setOf(
        "LOCK_MODE", "LAUNCHER_RECREATE_TIMESTAMP", "FIRST_OPEN", "FIRST_OPEN_TIME",
        "SCREEN_TIME_LAST_UPDATED", "SHARE_SHOWN_TIME",
    )

    /** Replaces Olauncher's settings with the backed-up ones (see [DEVICE_KEYS]). */
    fun applySettings(context: Context, settings: JSONObject) {
        val prefs = context.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)
        val kept = prefs.all.filterKeys { it in DEVICE_KEYS }
        prefs.edit(commit = true) {
            clear()
            for ((key, value) in kept) when (value) {
                is Boolean -> putBoolean(key, value)
                is Int -> putInt(key, value)
                is Long -> putLong(key, value)
                is Float -> putFloat(key, value)
                is String -> putString(key, value)
            }
            for (key in settings.keys()) {
                if (key in DEVICE_KEYS) continue
                val o = settings.optJSONObject(key) ?: continue
                when (o.optString("type")) {
                    "bool" -> putBoolean(key, o.optBoolean("value"))
                    "int" -> putInt(key, o.optInt("value"))
                    "long" -> putLong(key, o.optLong("value"))
                    "float" -> putFloat(key, o.optDouble("value").toFloat())
                    "string" -> putString(key, o.optString("value"))
                    "set" -> {
                        val arr = o.optJSONArray("value") ?: continue
                        putStringSet(key, (0 until arr.length()).map { arr.getString(it) }.toSet())
                    }
                }
            }
        }
    }
}
