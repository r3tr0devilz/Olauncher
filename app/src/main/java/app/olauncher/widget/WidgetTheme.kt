package app.olauncher.widget

import android.content.Context
import android.os.Build
import android.view.ContextThemeWrapper

/**
 * Context for showing other apps' widgets. Widgets resolve theme attributes against the
 * launcher's theme; Olauncher's own theme lacks some the standard device theme has, which
 * makes some widgets fail to load. Stock launchers give widgets the device default theme.
 */
fun Context.widgetContext(): Context = ContextThemeWrapper(
    this,
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) android.R.style.Theme_DeviceDefault_DayNight
    else android.R.style.Theme_DeviceDefault
)
