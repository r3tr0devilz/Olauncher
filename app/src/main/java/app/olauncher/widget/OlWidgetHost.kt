package app.olauncher.widget

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.Context

/** The launcher's widget host: runs other apps' widgets inside Olauncher. */
class OlWidgetHost private constructor(context: Context) : AppWidgetHost(context, HOST_ID) {

    override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
        OlWidgetHostView(context)

    fun startListeningSafely() {
        try {
            startListening()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun stopListeningSafely() {
        try {
            stopListening()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    companion object {
        const val HOST_ID = 1024

        @Volatile
        private var instance: OlWidgetHost? = null

        fun get(context: Context): OlWidgetHost =
            instance ?: synchronized(this) {
                instance ?: OlWidgetHost(context.applicationContext).also { instance = it }
            }
    }
}
