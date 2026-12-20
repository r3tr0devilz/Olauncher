package app.olauncher.widget

import android.content.Context
import android.os.Build
import android.view.ContextThemeWrapper
import android.view.LayoutInflater

/**
 * Context for showing other apps' widgets.
 *
 * - Theme: widgets resolve theme attributes against the launcher's theme. Olauncher's AppCompat
 *   theme lacks some the device default theme has, so widgets get the device default theme,
 *   as on stock launchers.
 * - Inflater: AppCompat swaps standard views for its own (ImageView becomes AppCompatImageView)
 *   when inflating with an activity's inflater. Widgets may only use standard views, so a
 *   swapped view makes them fail ("can't use method with RemoteViews"). Widgets are inflated
 *   with the application's plain inflater instead.
 */
fun Context.widgetContext(): Context = WidgetContext(
    this,
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) android.R.style.Theme_DeviceDefault_DayNight
    else android.R.style.Theme_DeviceDefault
)

private class WidgetContext(base: Context, themeRes: Int) : ContextThemeWrapper(base, themeRes) {
    private var plainInflater: LayoutInflater? = null

    override fun getSystemService(name: String): Any? {
        if (name == Context.LAYOUT_INFLATER_SERVICE) {
            return plainInflater ?: LayoutInflater.from(baseContext.applicationContext)
                .cloneInContext(this)
                .also { plainInflater = it }
        }
        return super.getSystemService(name)
    }
}
