package app.olauncher.helper

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.util.Log
import app.olauncher.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Debug builds only: when the launcher crashes, the error is saved, and the next time
 * it opens it shows the error with a Copy button, so it can be sent along. Without
 * this, a crash on a phone leaves nothing to go on.
 */
object CrashLog {

    private const val FILE = "last_crash.txt"

    fun install(context: Context) {
        if (!BuildConfig.DEBUG) return
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous is Handler) return
        Thread.setDefaultUncaughtExceptionHandler(Handler(app, previous))
    }

    private class Handler(
        private val app: Context,
        private val previous: Thread.UncaughtExceptionHandler?,
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, error: Throwable) {
            try {
                val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
                val header = "Olauncher ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), " +
                    "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}\n\n"
                File(app.filesDir, FILE).writeText(header + trace)
            } catch (e: Exception) {
                Log.e("CrashLog", "Couldn't save crash", e)
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Shows the last crash, if there was one since the last time this was shown. */
    fun showIfAny(activity: Activity) {
        if (!BuildConfig.DEBUG) return
        val file = File(activity.filesDir, FILE)
        if (!file.exists()) return
        val text = try { file.readText() } catch (e: Exception) { "" }
        file.delete()
        if (text.isBlank()) return
        try {
            AlertDialog.Builder(activity)
                .setTitle("Olauncher crashed last time")
                .setMessage(text.take(4000))
                .setPositiveButton("Copy") { _, _ ->
                    val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Olauncher crash", text))
                    activity.showToast("Copied")
                }
                .setNegativeButton("Close", null)
                .show()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
