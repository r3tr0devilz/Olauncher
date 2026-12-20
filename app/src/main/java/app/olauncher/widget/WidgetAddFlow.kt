package app.olauncher.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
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

    fun start(provider: AppWidgetProviderInfo, pageKey: String) {
        cancel() // drop any earlier attempt that never finished
        val fits = WidgetLayout.heightForNewWidget(
            naturalHeightDp(activity, provider), store.get(pageKey), WidgetStore.pageHeightDp(activity)
        )
        if (fits == null) {
            activity.showToast(activity.getString(R.string.widget_page_full))
            return
        }
        val id = try {
            host.allocateAppWidgetId()
        } catch (e: Exception) {
            e.printStackTrace()
            activity.showToast(activity.getString(R.string.widget_add_failed))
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
        val height = WidgetLayout.heightForNewWidget(
            naturalHeightDp(activity, info), store.get(page), WidgetStore.pageHeightDp(activity)
        ) ?: WidgetLayout.MIN_HEIGHT_DP
        store.add(page, PlacedWidget(id, height))
        store.clearPending()
        onAdded(page)
    }

    private fun fail() {
        cancel()
        activity.showToast(activity.getString(R.string.widget_add_failed))
    }

    /** Releases a widget id that was reserved but never placed. */
    fun cancel() {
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
        /** The height the widget asks for by default, in dp. */
        fun naturalHeightDp(context: Context, info: AppWidgetProviderInfo): Int =
            (info.minHeight / context.resources.displayMetrics.density).toInt()

        private fun needsConfigure(info: AppWidgetProviderInfo): Boolean {
            if (info.configure == null) return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
            ) return false
            return true
        }
    }
}
