package app.olauncher.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import app.olauncher.R
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Lays widgets out on a cell grid, like a phone launcher.
 *
 * Long pressing a widget (see [startEditing]) selects it: a frame with handles appears.
 * Dragging a handle resizes the widget and dragging the widget moves it, both snapping
 * to cells. A new place is only taken if no other widget is there. A tap outside ends
 * editing.
 */
class WidgetGridView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : ViewGroup(context, attrs) {

    /** Number of cells. Cell sizes in pixels follow from this view's actual size. */
    var spec: GridSpec = GridSpec(WidgetLayout.COLUMNS, 6, 100f, 120f)
        set(value) {
            field = value
            requestLayout()
        }

    /**
     * Widgets are laid out larger by 1 / scale and drawn shrunk back into their cells,
     * as phone launchers do, so text and rows look the size they do on One UI.
     */
    var widgetScale: Float = 1f
        set(value) {
            field = value.coerceIn(0.5f, 1f)
            requestLayout()
        }

    var limitsFor: (Int) -> SpanLimits = { SpanLimits(1, 1, spec.columns, spec.rows) }

    /** A widget was moved or resized to a free place. */
    var onCommit: ((GridWidget) -> Unit)? = null

    /** A widget (or stack) was dropped onto another widget: stack them. */
    var onStack: ((movingId: Int, targetId: Int) -> Unit)? = null

    /** Editing started for a widget id, or ended (null). */
    var onEditingChanged: ((Int?) -> Unit)? = null

    /** A widget's drawn size changed, in dp, so it can be told how much room it has. */
    var onWidgetSized: ((View, Float, Float) -> Unit)? = null

    class LayoutParams(var widget: GridWidget) : ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)

    private val density = resources.displayMetrics.density
    private val gapPx = WidgetLayout.CELL_GAP_DP * density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val handleRadius = 7 * density
    private val handleTouch = 32 * density
    private val cornerRadius = 20 * density

    private var editingId: Int? = null
    val isEditing get() = editingId != null

    private enum class Mode { NONE, MOVE, RESIZE, OUTSIDE }

    private var mode = Mode.NONE
    private var edge = Edge.RIGHT
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var candidate: GridWidget? = null
    private var stackTarget: GridWidget? = null

    init {
        setWillNotDraw(false)
        clipChildren = false
    }

    fun addWidget(view: View, widget: GridWidget) = addView(view, LayoutParams(widget))

    fun widgets(): List<GridWidget> = (0 until childCount).mapNotNull { (getChildAt(it).layoutParams as? LayoutParams)?.widget }

    fun viewFor(id: Int): View? =
        (0 until childCount).map { getChildAt(it) }.firstOrNull { (it.layoutParams as? LayoutParams)?.widget?.appWidgetId == id }

    private fun widgetFor(id: Int?): GridWidget? = id?.let { i -> widgets().firstOrNull { it.appWidgetId == i } }

    fun startEditing(id: Int) {
        if (widgetFor(id) == null) return
        editingId = id
        // Keep the pager from taking this touch, so a drag right after the long press moves the widget
        parent?.requestDisallowInterceptTouchEvent(true)
        onEditingChanged?.invoke(id)
        invalidate()
    }

    fun stopEditing() {
        if (editingId == null) return
        viewFor(editingId!!)?.apply { translationX = 0f; translationY = 0f; alpha = 1f }
        editingId = null
        mode = Mode.NONE
        candidate = null
        stackTarget = null
        onEditingChanged?.invoke(null)
        invalidate()
    }

    /** Moves or resizes a widget already shown, e.g. after it was saved elsewhere. */
    fun update(widget: GridWidget) {
        val view = viewFor(widget.appWidgetId) ?: return
        (view.layoutParams as LayoutParams).widget = widget
        requestLayout()
        invalidate()
    }

    // --- Layout ---

    private val cellW get() = (width - paddingLeft - paddingRight) / spec.columns.toFloat()
    private val cellH get() = (height - paddingTop - paddingBottom) / spec.rows.toFloat()

    /** Where a widget covering these cells is drawn, gap already taken off. */
    private fun rectFor(w: GridWidget, out: RectF = RectF()): RectF = out.apply {
        set(
            paddingLeft + w.col * cellW + gapPx, paddingTop + w.row * cellH + gapPx,
            paddingLeft + (w.col + w.colSpan) * cellW - gapPx, paddingTop + (w.row + w.rowSpan) * cellH - gapPx,
        )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val cw = (w - paddingLeft - paddingRight) / spec.columns.toFloat()
        val ch = (h - paddingTop - paddingBottom) / spec.rows.toFloat()
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val g = (child.layoutParams as LayoutParams).widget
            val cw2 = (g.colSpan * cw - 2 * gapPx).toInt().coerceAtLeast(0)
            val ch2 = (g.rowSpan * ch - 2 * gapPx).toInt().coerceAtLeast(0)
            child.measure(
                MeasureSpec.makeMeasureSpec((cw2 / widgetScale).toInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((ch2 / widgetScale).toInt(), MeasureSpec.EXACTLY),
            )
        }
    }

    private val tmp = RectF()

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val g = (child.layoutParams as LayoutParams).widget
            rectFor(g, tmp)
            val left = tmp.left.roundToInt()
            val top = tmp.top.roundToInt()
            child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
            child.pivotX = 0f
            child.pivotY = 0f
            child.scaleX = widgetScale
            child.scaleY = widgetScale
            val size = child.measuredWidth to child.measuredHeight
            if (child.getTag(R.id.widgetGridSize) != size && size.first > 0 && size.second > 0) {
                child.setTag(R.id.widgetGridSize, size)
                onWidgetSized?.invoke(child, size.first / density, size.second / density)
            }
        }
    }

    // --- Drawing the edit frame ---

    private val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1 * density
        color = Color.argb(70, 255, 255, 255)
    }
    private val dropPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4 * density
        color = Color.argb(90, 0, 0, 0)
    }
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * density
        color = Color.WHITE
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val handleShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(90, 0, 0, 0)
    }

    override fun dispatchDraw(canvas: Canvas) {
        val selected = widgetFor(editingId)
        if (selected != null) {
            // Faint cells so the grid is visible while arranging
            for (row in 0 until spec.rows) for (col in 0 until spec.columns) {
                rectFor(GridWidget(-1, col, row, 1, 1), tmp)
                canvas.drawRoundRect(tmp, cornerRadius / 2, cornerRadius / 2, cellPaint)
            }
            stackTarget?.let { t ->
                // Dropping here stacks the two widgets
                dropPaint.color = Color.argb(70, 255, 255, 255)
                rectFor(t, tmp)
                tmp.inset(-gapPx / 2, -gapPx / 2)
                canvas.drawRoundRect(tmp, cornerRadius, cornerRadius, dropPaint)
                canvas.drawRoundRect(tmp, cornerRadius, cornerRadius, framePaint)
            }
            candidate?.takeIf { moved && it != selected && stackTarget == null }?.let { c ->
                val free = WidgetLayout.isFree(widgets(), c, spec)
                dropPaint.color = if (free) Color.argb(60, 255, 255, 255) else Color.argb(70, 255, 60, 60)
                canvas.drawRoundRect(rectFor(c, tmp), cornerRadius, cornerRadius, dropPaint)
            }
        }
        super.dispatchDraw(canvas)
        if (selected != null) drawFrame(canvas, selected)
    }

    private fun drawFrame(canvas: Canvas, selected: GridWidget) {
        val shown = if (mode == Mode.RESIZE) candidate ?: selected else selected
        rectFor(shown, tmp)
        if (mode == Mode.MOVE) viewFor(selected.appWidgetId)?.let { tmp.offset(it.translationX, it.translationY) }
        tmp.inset(-gapPx / 2, -gapPx / 2)
        canvas.drawRoundRect(tmp, cornerRadius, cornerRadius, shadowPaint)
        canvas.drawRoundRect(tmp, cornerRadius, cornerRadius, framePaint)
        val limits = limitsFor(selected.appWidgetId)
        for (e in handlesFor(limits)) {
            val (x, y) = handlePoint(tmp, e)
            canvas.drawCircle(x, y, handleRadius + 2 * density, handleShadow)
            canvas.drawCircle(x, y, handleRadius, handlePaint)
        }
    }

    private fun handlesFor(limits: SpanLimits): List<Edge> {
        val list = mutableListOf<Edge>()
        if (limits.minCols < limits.maxCols) list += listOf(Edge.LEFT, Edge.RIGHT)
        if (limits.minRows < limits.maxRows) list += listOf(Edge.TOP, Edge.BOTTOM)
        return list
    }

    private fun handlePoint(r: RectF, e: Edge): Pair<Float, Float> = when (e) {
        Edge.LEFT -> r.left to r.centerY()
        Edge.RIGHT -> r.right to r.centerY()
        Edge.TOP -> r.centerX() to r.top
        Edge.BOTTOM -> r.centerX() to r.bottom
    }

    // --- Touch while editing ---

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (editingId == null) return false
        // Take every touch while editing. This also takes over the long press that started
        // editing, so the finger can keep going and drag the widget.
        if (mode == Mode.NONE && ev.actionMasked != MotionEvent.ACTION_UP && ev.actionMasked != MotionEvent.ACTION_CANCEL)
            beginGesture(ev.x, ev.y)
        return true
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (editingId == null) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (mode == Mode.NONE) beginGesture(ev.x, ev.y)
            MotionEvent.ACTION_MOVE -> {
                if (mode == Mode.NONE) beginGesture(ev.x, ev.y)
                drag(ev.x - downX, ev.y - downY)
            }

            MotionEvent.ACTION_UP -> endGesture(commit = true)
            MotionEvent.ACTION_CANCEL -> endGesture(commit = false)
        }
        return true
    }

    private fun beginGesture(x: Float, y: Float) {
        parent?.requestDisallowInterceptTouchEvent(true)
        downX = x
        downY = y
        moved = false
        candidate = null
        stackTarget = null
        var selected = widgetFor(editingId) ?: return
        rectFor(selected, tmp)
        tmp.inset(-gapPx / 2, -gapPx / 2)
        val handle = handlesFor(limitsFor(selected.appWidgetId))
            .map { it to handlePoint(tmp, it) }
            .map { (e, p) -> e to hypot(x - p.first, y - p.second) }
            .filter { it.second <= handleTouch }
            .minByOrNull { it.second }
        mode = when {
            handle != null -> {
                edge = handle.first
                Mode.RESIZE
            }

            tmp.contains(x, y) -> Mode.MOVE
            else -> {
                // Pressing another widget selects it instead
                val other = widgets().firstOrNull { rectFor(it).contains(x, y) }
                if (other != null) {
                    editingId = other.appWidgetId
                    selected = other
                    onEditingChanged?.invoke(other.appWidgetId)
                    Mode.MOVE
                } else Mode.OUTSIDE
            }
        }
        if (mode == Mode.MOVE) viewFor(selected.appWidgetId)?.apply { alpha = 0.85f; bringToFront() }
        invalidate()
    }

    private fun drag(dx: Float, dy: Float) {
        if (!moved && abs(dx) < touchSlop && abs(dy) < touchSlop) return
        moved = true
        val selected = widgetFor(editingId) ?: return
        val next = when (mode) {
            Mode.MOVE -> {
                viewFor(selected.appWidgetId)?.apply { translationX = dx; translationY = dy }
                // Finger over the middle of another widget: offer to stack onto it
                val fx = downX + dx
                val fy = downY + dy
                val target = widgets().firstOrNull { w ->
                    w.appWidgetId != selected.appWidgetId && rectFor(w).apply {
                        inset(width() * 0.2f, height() * 0.2f)
                    }.contains(fx, fy)
                }
                if (target != stackTarget) {
                    if (target != null) performHapticFeedback(TICK)
                    stackTarget = target
                }
                WidgetLayout.moveTo(selected, selected.col + (dx / cellW).roundToInt(), selected.row + (dy / cellH).roundToInt(), spec)
            }

            Mode.RESIZE -> {
                val cells = when (edge) {
                    Edge.LEFT, Edge.RIGHT -> (dx / cellW).roundToInt()
                    Edge.TOP, Edge.BOTTOM -> (dy / cellH).roundToInt()
                }
                WidgetLayout.resizeEdge(selected, edge, cells, limitsFor(selected.appWidgetId), spec)
            }

            else -> return
        }
        if (next != candidate) {
            if (stackTarget == null && (candidate != null || next != selected)) performHapticFeedback(TICK)
            candidate = next
        }
        invalidate()
    }

    private fun endGesture(commit: Boolean) {
        val selected = widgetFor(editingId)
        val target = candidate
        val stackOnto = stackTarget
        viewFor(selected?.appWidgetId ?: -1)?.apply { translationX = 0f; translationY = 0f; alpha = 1f }
        val wasOutsideTap = mode == Mode.OUTSIDE
        mode = Mode.NONE
        candidate = null
        stackTarget = null
        if (commit && selected != null && stackOnto != null) {
            onStack?.invoke(selected.appWidgetId, stackOnto.appWidgetId)
            invalidate()
            return
        }
        if (wasOutsideTap && commit) {
            stopEditing()
            return
        }
        if (commit && selected != null && target != null && target != selected && WidgetLayout.isFree(widgets(), target, spec)) {
            update(target)
            onCommit?.invoke(target)
        }
        invalidate()
    }

    companion object {
        /** Tick felt when something snaps into place. */
        val TICK: Int =
            if (android.os.Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK
            else HapticFeedbackConstants.KEYBOARD_TAP
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        editingId = null
        mode = Mode.NONE
    }
}
