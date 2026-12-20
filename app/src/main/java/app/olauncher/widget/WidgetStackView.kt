package app.olauncher.widget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Several widgets in one place on the grid, one shown at a time. Swipe sideways to see
 * the next one; it wraps around. Small dots at the bottom show the position for a moment
 * after each change.
 */
class WidgetStackView(context: Context) : FrameLayout(context) {

    /** Called when the shown widget changes, with its position. */
    var onIndexChanged: ((Int) -> Unit)? = null

    /**
     * Whether a touch that just started may be kept from the page swipe. The home
     * screen says no when the touch began in an edge strip (those open apps).
     */
    var claimTouch: () -> Boolean = { true }

    var index = 0
        private set

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val flingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 4f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var dragX = 0f
    private var velocity: VelocityTracker? = null
    private var animator: ValueAnimator? = null
    private var dotsAlpha = 0f

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val dotShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(80, 0, 0, 0) }

    private val hideDots = Runnable { fadeDots(0f) }

    init {
        setWillNotDraw(false)
        clipChildren = true
    }

    val count get() = childCount

    fun addWidget(view: View) = addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

    fun widgetAt(i: Int): View? = getChildAt(i)

    fun showIndex(i: Int) {
        if (childCount == 0) return
        index = Math.floorMod(i, childCount)
        dragX = 0f
        arrange()
    }

    // Shown widget in place, the neighbour on the side the finger pulls from next to it
    private fun arrange() {
        val w = width.toFloat()
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val offset = when {
                i == index -> 0f
                dragX < 0 && i == Math.floorMod(index + 1, childCount) -> w
                dragX > 0 && i == Math.floorMod(index - 1, childCount) -> -w
                else -> null
            }
            child.visibility = if (offset == null) INVISIBLE else VISIBLE
            child.translationX = (offset ?: 0f) + dragX
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        arrange()
    }

    // --- Swiping ---

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (childCount < 2) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                dragging = false
                velocity?.recycle()
                velocity = VelocityTracker.obtain()
                velocity?.addMovement(ev)
                // Keep the page from swiping when the finger starts on the stack
                if (claimTouch()) parent?.requestDisallowInterceptTouchEvent(true)
                showDots()
            }

            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(ev)
                val dx = ev.x - downX
                if (abs(dx) > touchSlop && abs(dx) > abs(ev.y - downY)) {
                    dragging = true
                    animator?.cancel()
                    downX = ev.x - dragX // continue from where a settling swipe is
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!dragging) return false
        velocity?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                dragX = (ev.x - downX).coerceIn(-width.toFloat(), width.toFloat())
                arrange()
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocity?.computeCurrentVelocity(1000)
                val vx = velocity?.xVelocity ?: 0f
                val step = when {
                    ev.actionMasked == MotionEvent.ACTION_CANCEL -> 0
                    vx < -flingVelocity || dragX < -width / 3f -> 1
                    vx > flingVelocity || dragX > width / 3f -> -1
                    else -> 0
                }
                settle(step)
                dragging = false
            }
        }
        return true
    }

    private fun settle(step: Int) {
        val target = -step * width.toFloat()
        animator?.cancel()
        animator = ValueAnimator.ofFloat(dragX, target).apply {
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                dragX = it.animatedValue as Float
                arrange()
            }
            var cancelled = false
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    cancelled = true
                }
            })
            doOnEnd {
                // Grabbed while settling: the finger carries on from where it is
                if (cancelled) return@doOnEnd
                if (step != 0) {
                    index = Math.floorMod(index + step, childCount)
                    performHapticFeedback(WidgetGridView.TICK)
                    onIndexChanged?.invoke(index)
                }
                dragX = 0f
                arrange()
                showDots()
            }
            start()
        }
    }

    private fun ValueAnimator.doOnEnd(action: () -> Unit) = addListener(object : android.animation.AnimatorListenerAdapter() {
        override fun onAnimationEnd(animation: android.animation.Animator) = action()
    })

    // --- Position dots ---

    private fun showDots() {
        if (childCount < 2) return
        fadeDots(1f)
        removeCallbacks(hideDots)
        postDelayed(hideDots, 1500)
    }

    private var dotsAnimator: ValueAnimator? = null

    private fun fadeDots(to: Float) {
        dotsAnimator?.cancel()
        dotsAnimator = ValueAnimator.ofFloat(dotsAlpha, to).apply {
            duration = 200
            addUpdateListener {
                dotsAlpha = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (childCount < 2 || dotsAlpha <= 0f) return
        val r = 3 * density
        val gap = 10 * density
        val y = height - 10 * density
        val startX = width / 2f - (childCount - 1) * gap / 2f
        for (i in 0 until childCount) {
            val x = startX + i * gap
            dotShadow.alpha = (80 * dotsAlpha).toInt()
            dotPaint.alpha = ((if (i == index) 255 else 110) * dotsAlpha).toInt()
            canvas.drawCircle(x, y, r + density, dotShadow)
            canvas.drawCircle(x, y, r, dotPaint)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        showDots()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hideDots)
        animator?.cancel()
        dotsAnimator?.cancel()
        dragX = 0f
        dragging = false
        velocity?.recycle()
        velocity = null
        super.onDetachedFromWindow()
    }
}
