package app.olauncher.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.os.Process
import androidx.appcompat.app.AppCompatActivity

/**
 * Puts a backed-up home screen back: settings first, then each widget is added again
 * where it was, one after another. Android may ask once to allow Olauncher to add
 * widgets, and widgets with a setup screen (like Gmail's account choice) show it again.
 */
class LayoutRestore(
    private val activity: AppCompatActivity,
    private val addFlow: WidgetAddFlow,
    /** Called when every widget was tried, with how many couldn't be added. */
    private val onFinished: (missing: Int) -> Unit,
) {
    private class Step(val pageKey: String, val entry: Int, val place: GridWidget, val provider: AppWidgetProviderInfo?)

    private val steps = ArrayDeque<Step>()
    private val stackIds = HashMap<Int, Int>() // entry -> id of its first added widget
    private var missing = 0

    fun run(backup: LayoutBackup.Backup) {
        // Clear the current widgets
        val store = WidgetStore(activity)
        val host = OlWidgetHost.get(activity)
        store.allIds().forEach { id -> runCatching { host.deleteAppWidgetId(id) } }
        store.clearAll()
        LayoutBackup.applySettings(activity, backup.settings)

        val installed = try {
            AppWidgetManager.getInstance(activity).getInstalledProvidersForProfile(Process.myUserHandle())
        } catch (e: Exception) {
            emptyList()
        }.associateBy { it.provider }

        var entry = 0
        for ((pageKey, widgets) in backup.pages) for (saved in widgets) {
            for (component in saved.providers) steps += Step(pageKey, entry, saved.place, installed[component])
            entry++
        }
        next()
    }

    private fun next() {
        val step = steps.removeFirstOrNull() ?: return onFinished(missing)
        val info = step.provider ?: run {
            missing++ // its app isn't installed
            return next()
        }
        val stackId = stackIds[step.entry]
        val placement = if (stackId != null) WidgetAddFlow.Placement.Stack(stackId)
        else WidgetAddFlow.Placement.At(step.place)
        addFlow.start(info, step.pageKey, placement) { id ->
            if (id == null) missing++
            else if (stackId == null) stackIds[step.entry] = id
            // Let the finished step's screens close before the next one opens
            activity.window.decorView.post { next() }
        }
    }
}
