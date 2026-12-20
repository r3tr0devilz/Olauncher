package app.olauncher.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import app.olauncher.R
import app.olauncher.data.Constants
import app.olauncher.helper.showToast

/**
 * Adds a widget to a home page:
 * 1. reserve a widget id
 * 2. bind it to the chosen widget (Android may ask the user to allow this)
 * 3. open the widget's own setup screen, if it has one
 * 4. save it on the page
 *
 * The id and page in progress are saved, so the flow still completes if the launcher
 * is recreated while the permission or setup screen is open.
 */
class WidgetAddFlow(
    private val activity: AppCompatActivity,
    private val onAdded: (pageKey: String) -> Unit,
) {
    private val host = OlWidgetHost.get(activity)
    private val manager = AppWidgetManager.getInstance(activity)
    private val store = WidgetStore(activity)

    private val bindLauncher = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) afterBind() else cancel()
    }

    /** Where a new widget goes on its page. */
    sealed class Placement {
        /** First free spot, at its designed size. */
        object Auto : Placement()

        /** This spot and size if it is free, else like [Auto]. */
        class At(val place: GridWidget) : Placement()

        /** Onto the stack (or widget) named [stackId], else like [Auto]. */
        class Stack(val stackId: Int) : Placement()
    }

    // Kept in memory only: used by restores, which start again if the launcher restarts
    private var placement: Placement = Placement.Auto
    private var onDone: ((Int?) -> Unit)? = null

    /**
     * Adds [provider] to [pageKey]. With [onDone], it is called with the new widget id
     * (null if it wasn't added) instead of returning to the home screen.
     */
    fun start(
        provider: AppWidgetProviderInfo,
        pageKey: String,
        placement: Placement = Placement.Auto,
        onDone: ((Int?) -> Unit)? = null,
    ) {
        release() // drop any earlier attempt that never finished
        this.placement = placement
        this.onDone = onDone
        if (placement is Placement.Auto && WidgetSpans.place(activity, provider, -1, store.get(pageKey)) == null) {
            activity.showToast(activity.getString(R.string.widget_no_room))
            cancel()
            return
        }
        val id = try {
            host.allocateAppWidgetId()
        } catch (e: Exception) {
            e.printStackTrace()
            activity.showToast(activity.getString(R.string.widget_add_failed))
            cancel()
            return
        }
        store.pendingId = id
        store.pendingPage = pageKey

        val bound = try {
            manager.bindAppWidgetIdIfAllowed(id, provider.profile, provider.provider, null)
        } catch (e: Exception) {
            false
        }
        if (bound) {
            afterBind()
            return
        }
        // Ask the user to allow Olauncher to show this widget
        val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider.provider)
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, provider.profile)
        }
        try {
            bindLauncher.launch(intent)
        } catch (e: Exception) {
            e.printStackTrace()
            fail()
        }
    }

    private fun afterBind() {
        val id = store.pendingId
        if (id == -1) return
        val info = manager.getAppWidgetInfo(id) ?: return fail()
        if (!needsConfigure(info)) return finish()
        try {
            host.startAppWidgetConfigureActivityForResult(
                activity, id, 0, Constants.REQUEST_CODE_CONFIGURE_WIDGET, null
            )
        } catch (e: Exception) {
            e.printStackTrace()
            // Setup screen couldn't open; most widgets still work with their defaults
            finish()
        }
    }

    /** Result of the widget's setup screen, forwarded from MainActivity.onActivityResult. */
    fun onConfigureResult(resultCode: Int) {
        if (resultCode == Activity.RESULT_OK) finish() else cancel()
    }

    private fun finish() {
        val id = store.pendingId
        val page = store.pendingPage
        if (id == -1 || page.isEmpty()) return
        val info = manager.getAppWidgetInfo(id) ?: return fail()
        val widgets = store.get(page)
        val where = placement
        val stackOnto = (where as? Placement.Stack)?.let { p -> widgets.firstOrNull { it.appWidgetId == p.stackId } }
        if (stackOnto != null) {
            store.set(page, widgets.map { if (it === stackOnto) it.copy(extraIds = it.extraIds + id) else it })
        } else {
            val exact = (where as? Placement.At)?.place?.copy(appWidgetId = id)
                ?.takeIf { WidgetLayout.isFree(widgets, it, WidgetSpans.spec(activity)) }
            val spot = exact ?: WidgetSpans.place(activity, info, id, widgets) ?: run {
                activity.showToast(activity.getString(R.string.widget_no_room))
                cancel()
                return
            }
            store.add(page, spot)
        }
        store.clearPending()
        val done = onDone
        onDone = null
        placement = Placement.Auto
        if (done != null) done(id) else onAdded(page)
    }

    private fun fail() {
        cancel()
        activity.showToast(activity.getString(R.string.widget_add_failed))
    }

    /** Gives up on the widget being added. */
    fun cancel() {
        release()
        val done = onDone
        onDone = null
        placement = Placement.Auto
        done?.invoke(null)
    }

    /** Releases a widget id that was reserved but never placed. */
    private fun release() {
        val id = store.pendingId
        if (id != -1) {
            try {
                host.deleteAppWidgetId(id)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        store.clearPending()
    }

    /** Deletes widget ids the host holds but no page uses (left over from interrupted adds). */
    fun cleanUpOrphans() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val used = store.allIds() + store.pendingId
        try {
            host.appWidgetIds.filterNot { it in used }.forEach { host.deleteAppWidgetId(it) }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    companion object {
        private fun needsConfigure(info: AppWidgetProviderInfo): Boolean {
            if (info.configure == null) return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
            ) return false
            return true
        }
    }
}
