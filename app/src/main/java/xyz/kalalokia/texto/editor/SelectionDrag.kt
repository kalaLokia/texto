package xyz.kalalokia.texto.editor

import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.hypot
import kotlin.math.min

/** A drag owns a fixed opposite endpoint even when the moving end crosses it. */
internal class SelectionDrag(private val view: EditorView) : Runnable {
    private val density = view.resources.displayMetrics.density
    private val radius = 7f * density
    private val slop = ViewConfiguration.get(view.context).scaledTouchSlop
    private val left get() = view.gutterRenderer.gutterWidth + view.textPaddingLeftDp * density
    private val selection get() = view.selectionManager
    private var revision = -1L
    private var anchor = 0
    private var wordStart = -1
    private var wordEnd = -1
    private var downX = 0f
    private var downY = 0f
    private var x = 0f
    private var y = 0f
    private var grabX = 0f
    private var grabY = 0f
    private var lastFrame = 0L
    var magnifying = false
        private set

    internal fun center(offset: Int): Pair<Float, Float> {
        val (col, row) = view.getCoordinatesForOffset(offset)
        return (left + col - view.scrollXOffset) to
            (row + view.lineHeight + radius - view.scrollYOffset)
    }

    fun drawHandles(canvas: Canvas, stem: Paint, knob: Paint) {
        fun draw(offset: Int) {
            val (cx, cy) = center(offset)
            canvas.drawLine(cx, cy - radius - view.lineHeight, cx, cy - radius, stem)
            canvas.drawCircle(cx, cy, radius, knob)
        }
        draw(selection.start)
        draw(selection.end)
    }

    fun down(event: MotionEvent): Boolean {
        if (!selection.hasSelection || view.validDocument == null) return false
        fun distance(offset: Int): Float {
            val (cx, cy) = center(offset)
            if (cx < view.gutterRenderer.gutterWidth || cx > view.width ||
                cy < 0 || cy - radius > view.height) return Float.MAX_VALUE
            return hypot(event.x - cx, event.y - cy)
        }
        val a = distance(selection.start)
        val b = distance(selection.end)
        if (min(a, b) > 24 * density) return false
        val moving = if (a < b) selection.start else selection.end
        anchor = if (a < b) selection.end else selection.start
        val (cx, cy) = center(moving)
        // Preserve the grab point instead of jumping a row down to the fingertip.
        grabX = event.x - cx
        grabY = event.y - cy + radius + view.lineHeight / 2
        begin(event)
        return true
    }

    fun longPress(event: MotionEvent, start: Int, end: Int) {
        view.navigation.cancel()
        wordStart = start
        wordEnd = end
        grabX = 0f
        grabY = 0f
        begin(event)
    }

    private fun begin(event: MotionEvent) {
        revision = view.validDocument!!.getRevision()
        downX = event.x
        downY = event.y
        view.stopFling()
        view.parent?.requestDisallowInterceptTouchEvent(true)
    }

    fun touch(event: MotionEvent): Boolean {
        if (revision < 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_CANCEL -> finish(false)
            MotionEvent.ACTION_UP -> finish(true)
            MotionEvent.ACTION_MOVE -> {
                if (!magnifying) {
                    if (hypot(event.x - downX, event.y - downY) < slop) return true
                    view.hideSelectionActionMode()
                    magnifying = true
                    lastFrame = android.os.SystemClock.uptimeMillis()
                }
                x = event.x - grabX
                y = event.y - grabY
                view.removeCallbacks(this)
                run()
            }
        }
        return event.actionMasked != MotionEvent.ACTION_DOWN
    }

    override fun run() {
        val doc = view.validDocument
        if (!magnifying || doc == null || doc.getRevision() != revision) {
            finish(false)
            return
        }
        val now = android.os.SystemClock.uptimeMillis()
        val seconds = (now - lastFrame).coerceIn(0L, 40L) / 1000f
        lastFrame = now
        fun speed(position: Float, size: Float): Float {
            val edge = min(36f * density, size / 4)
            if (edge <= 0f) return 0f
            val depth = (edge - min(position, size - position)) / edge
            val rate = depth.coerceIn(0f, 1f) * 18f * view.lineHeight
            return if (position < size / 2) -rate else rate
        }
        val dx = if (view.wordWrap) 0f else speed(x - left, view.width - left)
        val dy = speed(y, view.height.toFloat())
        val oldX = view.scrollXOffset
        val oldY = view.scrollYOffset
        val maxX = view.getMaxScrollX()
        val maxY = (view.totalVisualRows * view.lineHeight - view.height).coerceAtLeast(0f)
        view.scrollXOffset = (oldX + dx * seconds).coerceIn(0f, maxX)
        view.scrollYOffset = (oldY + dy * seconds).coerceIn(0f, maxOf(maxY, oldY))
        if (oldX != view.scrollXOffset || oldY != view.scrollYOffset) view.onViewportChanged?.invoke()

        val raw = view.findOffsetAtTouch(x.coerceIn(0f, view.width.toFloat()) - left +
            view.scrollXOffset + view.charWidth / 2, y.coerceIn(0f, (view.height - 1).coerceAtLeast(0).toFloat()) +
            view.scrollYOffset)
        if (wordStart >= 0) anchor = if (raw < wordStart) wordEnd else wordStart
        val target = view.characterBoundary(doc, raw, forward = raw >= anchor)
        if (selection.start != anchor || selection.end != target) {
            selection.setSelection(anchor, target, doc.getUtf16Length())
            view.notifySelectionChanged()
        }
        view.invalidate()
        if ((dx < 0 && view.scrollXOffset > 0) || (dx > 0 && view.scrollXOffset < maxX) ||
            (dy < 0 && view.scrollYOffset > 0) || (dy > 0 && view.scrollYOffset < maxY)) {
            view.postOnAnimation(this)
        }
    }

    fun finish(showMenu: Boolean) {
        if (revision < 0) return
        view.removeCallbacks(this)
        revision = -1L
        wordStart = -1
        magnifying = false
        view.parent?.requestDisallowInterceptTouchEvent(false)
        if (showMenu && selection.hasSelection) view.showSelectionActionMode()
        view.invalidate()
    }
}
