package app.olauncher.helper

import android.appwidget.AppWidgetManager
import android.content.pm.LauncherApps
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import app.olauncher.R
import app.olauncher.data.Constants
import app.olauncher.data.Prefs
import app.olauncher.widget.OlWidgetHost
import app.olauncher.widget.PlacedWidget
import app.olauncher.widget.WidgetAddFlow
import app.olauncher.widget.WidgetLayout
import app.olauncher.widget.WidgetStore

class PinItemActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        window.setBackgroundDrawable(null)

        val launcherApps = getSystemService(LauncherApps::class.java)
        val pinItemRequest = launcherApps.getPinItemRequest(intent)

        when (pinItemRequest != null) {
            true -> handleRequestType(pinItemRequest)
            false -> showToast(R.string.invalid_pin_request)
        }

        finish()
    }

    private fun handleRequestType(pinItemRequest: LauncherApps.PinItemRequest) {
        when (pinItemRequest.requestType) {
            LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT ->
                handleShortcutRequest(pinItemRequest)

            LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET ->
                handleWidgetRequest(pinItemRequest)

            else -> showToast(R.string.pin_action_not_supported)
        }
    }

    // Another app asked to put one of its widgets on the home screen: place it on the
    // first widget page with room, right side first
    private fun handleWidgetRequest(pinItemRequest: LauncherApps.PinItemRequest) {
        val info = pinItemRequest.getAppWidgetProviderInfo(this) ?: return showToast(R.string.widget_add_failed)
        val prefs = Prefs(this)
        val store = WidgetStore(this)
        val pageKeys = (1..prefs.homePagesRight.coerceAtMost(Constants.MAX_PAGES_PER_SIDE)).map { it }
            .plus((1..prefs.homePagesLeft.coerceAtMost(Constants.MAX_PAGES_PER_SIDE)).map { -it })
            .mapNotNull { WidgetLayout.pageKey(it) }
        if (pageKeys.isEmpty()) return showToast(R.string.no_widget_pages)

        val pageHeight = WidgetStore.pageHeightDp(this)
        val natural = WidgetAddFlow.naturalHeightDp(this, info)
        val (pageKey, height) = pageKeys.firstNotNullOfOrNull { key ->
            WidgetLayout.heightForNewWidget(natural, store.get(key), pageHeight)?.let { key to it }
        } ?: return showToast(R.string.widget_pages_full)

        val host = OlWidgetHost.get(this)
        val id = try {
            host.allocateAppWidgetId()
        } catch (e: Exception) {
            return showToast(R.string.widget_add_failed)
        }
        val accepted = runCatching {
            pinItemRequest.accept(Bundle().apply { putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, id) })
        }.getOrDefault(false)
        if (!accepted) {
            runCatching { host.deleteAppWidgetId(id) }
            return showToast(R.string.widget_add_failed)
        }
        store.add(pageKey, PlacedWidget(id, height))
        val offset = WidgetLayout.pageOffset(pageKey) ?: 0
        val pageName = if (offset < 0) getString(R.string.left_page_n, -offset) else getString(R.string.right_page_n, offset)
        showToast(getString(R.string.widget_added_to, pageName))
    }

    private fun handleShortcutRequest(pinItemRequest: LauncherApps.PinItemRequest) {
        val shortcutInfo = pinItemRequest.shortcutInfo
        if (shortcutInfo != null) {
            val success = runCatching { pinItemRequest.accept() }.getOrDefault(false)
            val message = when (success) {
                true -> R.string.shortcut_pinned
                false -> R.string.shortcut_pin_failed
            }
            showToast(message)
        } else {
            showToast(R.string.invalid_shortcut)
        }
    }
}
