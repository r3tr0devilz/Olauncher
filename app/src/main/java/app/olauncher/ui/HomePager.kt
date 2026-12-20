package app.olauncher.ui

import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.olauncher.helper.EdgeZones
import kotlin.math.abs

/**
 * Holds the home screen pages side by side and lets the user drag between them.
 *
 * Only horizontal drags that start in the centre of the screen change page. Drags that
 * start in a side strip are left to the page's own touch listener, which opens the
 * swipe left/right app. With a single page nothing is intercepted, so the home screen
 * behaves exactly like before.
 */
class HomePager @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    var currentPage = 0
        private set

    var onPageChanged: ((Int) -> Unit)? = null

    /** Called when the user starts dragging between pages. */
    var onDragStart: (() -> Unit)? = null

    /** Width of each side strip in px. 0 turns the strips off. */
    var edgeStripPx = 0

    /** Zone where the latest touch started. */
    var lastDownZone = EdgeZones.Zone.CENTER
        private set

    val pageCount: Int get() = childCount
    val isPagingActive: Boolean get() = childCount > 1

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val flingThreshold = 400 * resources.displayMetrics.density
    private var velocityTracker: VelocityTracker? = null
    private var animator: ValueAnimator? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var dragging = false

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val w = right - left
        val h = bottom - top
        for (i in 0 until childCount)
            getChildAt(i).layout(i * w, 0, i * w + w, h)
        if (animator?.isRunning != true) scrollTo(currentPage * w, 0)
    }

    fun gestureInsets(): Pair<Int, Int> {
        val insets = ViewCompat.getRootWindowInsets(this)
            ?.getInsets(WindowInsetsCompat.Type.systemGestures())
        return (insets?.left ?: 0) to (insets?.right ?: 0)
    }

    private fun zoneOf(x: Float): EdgeZones.Zone {
        val (insetLeft, insetRight) = gestureInsets()
        return EdgeZones.classify(x, width, insetLeft, insetRight, edgeStripPx)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                lastX = ev.x
                dragging = false
                lastDownZone = zoneOf(ev.x)
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().also { it.addMovement(ev) }
                // Catch a page that is still settling, like the stock launcher does
                if (isPagingActive && animator?.isRunning == true) {
                    animator?.cancel()
                    dragging = true
                    onDragStart?.invoke()
                    return true
                }
            }

            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(ev)
                if (shouldStartDrag(ev)) {
                    startDrag(ev)
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (velocityTracker == null) velocityTracker = VelocityTracker.obtain()
        velocityTracker?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> return isPagingActive

            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    if (shouldStartDrag(ev)) startDrag(ev) else return true
                }
                dragBy(lastX - ev.x)
                lastX = ev.x
            }

            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    velocityTracker?.computeCurrentVelocity(1000)
                    val vx = velocityTracker?.xVelocity ?: 0f
                    snapTo(EdgeZones.targetPage(currentPage, scrollX, width, childCount, vx, flingThreshold))
                }
                endDrag()
            }

            MotionEvent.ACTION_CANCEL -> {
                if (dragging) snapTo(currentPage)
                endDrag()
            }
        }
        return true
    }

    private fun shouldStartDrag(ev: MotionEvent): Boolean {
        if (!isPagingActive || lastDownZone != EdgeZones.Zone.CENTER) return false
        val dx = abs(ev.x - downX)
        val dy = abs(ev.y - downY)
        return dx > touchSlop && dx > dy
    }

    private fun startDrag(ev: MotionEvent) {
        dragging = true
        lastX = ev.x
        parent?.requestDisallowInterceptTouchEvent(true)
        onDragStart?.invoke()
    }

    private fun endDrag() {
        dragging = false
        velocityTracker?.recycle()
        velocityTracker = null
    }

    private fun dragBy(delta: Float) {
        val maxScroll = (childCount - 1) * width
        val next = scrollX + delta
        // Resist dragging past the first and last page
        val applied = if (next < 0 || next > maxScroll) delta * 0.35f else delta
        scrollTo((scrollX + applied).toInt(), 0)
    }

    fun snapTo(page: Int, animate: Boolean = true) {
        val target = page.coerceIn(0, (childCount - 1).coerceAtLeast(0))
        val changed = target != currentPage
        currentPage = target
        animator?.cancel()
        if (changed) onPageChanged?.invoke(target)
        if (width == 0) return // Not laid out yet, onLayout scrolls to currentPage
        val endX = target * width
        if (!animate || scrollX == endX) {
            scrollTo(endX, 0)
            return
        }
        animator = ValueAnimator.ofInt(scrollX, endX).apply {
            duration = 260
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { scrollTo(it.animatedValue as Int, 0) }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        velocityTracker?.recycle()
        velocityTracker = null
        super.onDetachedFromWindow()
    }
}
