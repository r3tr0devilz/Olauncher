package app.olauncher.widget

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.abs

/**
 * A widget on the home screen. Taps and scrolls go to the widget as usual; holding a
 * finger still on it opens the widget menu (resize, move, remove).
 */
class OlWidgetHostView(context: Context) : AppWidgetHostView(context) {

    var onLongPress: (() -> Unit)? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var longPressed = false
    private var lastDownTime = -1L

    private val longPressRunnable = Runnable {
        if (!isAttachedToWindow) return@Runnable
        longPressed = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onLongPress?.invoke()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        trackLongPress(ev)
        // After a long press, take the rest of the touch so the widget doesn't also see a tap
        return longPressed
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        trackLongPress(ev)
        if (longPressed) return true
        // Keep receiving this touch even over parts of the widget that ignore it,
        // so a lifted finger always cancels the pending long press
        return super.onTouchEvent(ev) || ev.actionMasked == MotionEvent.ACTION_DOWN
    }

    private fun trackLongPress(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // The same DOWN can arrive twice (intercept, then onTouchEvent): handle it once
                if (ev.downTime != lastDownTime) {
                    lastDownTime = ev.downTime
                    longPressed = false
                    downX = ev.x
                    downY = ev.y
                    removeCallbacks(longPressRunnable)
                    postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                }
            }

            MotionEvent.ACTION_MOVE ->
                if (abs(ev.x - downX) > touchSlop || abs(ev.y - downY) > touchSlop)
                    removeCallbacks(longPressRunnable)

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(longPressRunnable)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPressRunnable)
        super.onDetachedFromWindow()
    }
}
