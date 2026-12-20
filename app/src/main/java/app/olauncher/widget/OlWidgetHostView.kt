package app.olauncher.widget

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Rect
import android.os.Build
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.TextView
import app.olauncher.BuildConfig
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

    private var lastRemoteViews: RemoteViews? = null

    override fun updateAppWidget(remoteViews: RemoteViews?) {
        lastRemoteViews = remoteViews
        super.updateAppWidget(remoteViews)
    }

    /** Shown when the widget's layout can't be loaded. The test build adds the reason. */
    override fun getErrorView(): View {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(Color.argb(110, 0, 0, 0))
            }
            addView(TextView(context).apply {
                text = context.getString(app.olauncher.R.string.widget_load_failed)
                setTextColor(Color.WHITE)
                textSize = 15f
                gravity = Gravity.CENTER
            })
            if (BuildConfig.DEBUG) failureReason()?.let { reason ->
                addView(TextView(context).apply {
                    text = reason
                    setTextColor(Color.argb(190, 255, 255, 255))
                    textSize = 11f
                    gravity = Gravity.CENTER
                    maxLines = 6
                    setPadding(0, dp(6), 0, 0)
                    setTextIsSelectable(false)
                })
            }
        }
    }

    // Loads the layout again just to catch the error Android swallowed, for diagnosis
    private fun failureReason(): String? {
        val views = lastRemoteViews ?: return null
        return try {
            views.apply(context, this)
            null
        } catch (e: Throwable) {
            var root: Throwable = e
            while (root.cause != null && root.cause !== root) root = root.cause!!
            if (root === e) e.toString() else "${e.javaClass.simpleName}: ${root}"
        }
    }

    // --- Rounded corners ---
    // Android 12+ launchers round every widget's corners: the view with id
    // android:id/background (or the whole widget when it has none) is clipped to the
    // system widget corner radius. Without this some widgets, like Samsung Weather,
    // show square corners.

    private val cornerRect = Rect()
    private var cornerRadius = 0f

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        enforceRoundedCorners()
    }

    private fun enforceRoundedCorners() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || width == 0) return
        val background = findBackground(this)
        // The widget already clips its own background: leave it as designed
        if (background != null && background.clipToOutline) {
            if (clipToOutline) {
                clipToOutline = false
                outlineProvider = ViewOutlineProvider.BACKGROUND
            }
            return
        }
        if (background != null) {
            cornerRect.set(0, 0, background.width, background.height)
            offsetDescendantRectToMyCoords(background, cornerRect)
        } else {
            cornerRect.set(paddingLeft, paddingTop, width - paddingRight, height - paddingBottom)
        }
        cornerRadius = try {
            resources.getDimension(android.R.dimen.system_app_widget_background_radius)
        } catch (e: Exception) {
            16 * resources.displayMetrics.density
        }
        // Never round more than half the shorter side
        cornerRadius = minOf(cornerRadius, cornerRect.width() / 2f, cornerRect.height() / 2f)
        outlineProvider = roundedOutline
        clipToOutline = true
        invalidateOutline()
    }

    private val roundedOutline = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            if (cornerRect.isEmpty) return
            outline.setRoundRect(cornerRect, cornerRadius)
        }
    }

    private fun findBackground(view: View): View? {
        if (view !== this && view.id == android.R.id.background) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findBackground(view.getChildAt(i))?.let { return it }
        return null
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPressRunnable)
        super.onDetachedFromWindow()
    }
}
