package xyz.kalalokia.texto.editor

import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.MotionEvent
import android.view.ViewConfiguration
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.data.ViewportAnchor
import kotlin.math.abs
import kotlin.math.roundToInt

/** One gesture and one temporary return destination, both owned by this editor binding. */
internal class EdgeNavigation(private val view: EditorView) {
    private val density = view.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(view.context).scaledTouchSlop
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, view.resources.displayMetrics)
    }
    var left = false
        private set
    var enabled = true
        private set
    private var origin: ViewportAnchor? = null
    private var grab = 0f
    private var downX = 0f
    private var downY = 0f
    private var leftInset = 0
    private var rightInset = 0
    private val safeEdge get() = if (left) maxOf(leftInset.toFloat(), view.gutterRenderer.gutterWidth)
        else rightInset.toFloat()

    fun insets(start: Int, end: Int) {
        leftInset = start.coerceAtLeast(0)
        rightInset = end.coerceAtLeast(0)
    }

    private var previousY = 0f
    private var previousTime = 0L
    private var fraction = 0f
    private var queued = false
    private var slowSince = 0L
    private var discarded = false
    private var counter = ""
    var targetLine = -1
        private set
    var excerpt: String? = null
        private set
    private var returnAnchor: ViewportAnchor? = null
    private var returnRevision = -1L
    var onReturnChanged: ((Int?) -> Unit)? = null
    private val expire = Runnable { forgetReturn() }

    private var lastX = 0f
    private var lastY = Float.NaN
    private var scrollable = false
    private var verticalUntil = 0L
    private var horizontalUntil = 0L
    private val thumb get() = minOf(48 * density, view.height / 3f)
    private val active get() = targetLine >= 0

    fun configure(show: Boolean, onLeft: Boolean) {
        if (enabled == show && left == onLeft) return
        cancel()
        enabled = show
        left = onLeft
        lastY = Float.NaN
        view.invalidate()
    }

    fun onRevisionChanged() {
        cancel(restore = false)
        forgetReturn()
    }

    fun reset() {
        onRevisionChanged()
        lastY = Float.NaN
        lastX = 0f
        horizontalUntil = 0
        view.removeCallbacks(fadeVertical)
        view.removeCallbacks(fadeHorizontal)
    }

    private fun forgetReturn() {
        view.removeCallbacks(expire)
        if (returnAnchor != null) onReturnChanged?.invoke(null)
        returnAnchor = null
    }

    fun jumped(from: ViewportAnchor?) {
        if (from == null || view.height == 0) return
        val doc = view.validDocument ?: return
        val previousY = view.rowFor(from) * view.lineHeight
        val farY = abs(view.scrollYOffset - previousY) >= view.height
        val farX = !view.wordWrap && abs(view.scrollXOffset - from.column * view.charWidth) >=
            view.width - view.gutterRenderer.gutterWidth
        if (!farY && !farX) return
        returnAnchor = from
        returnRevision = doc.getRevision()
        onReturnChanged?.invoke(if (farY) from.line else -1)
        view.removeCallbacks(expire)
        view.postDelayed(expire, 4500)
    }

    fun goBack() {
        val saved = returnAnchor ?: return
        forgetReturn()
        if (view.validDocument?.getRevision() != returnRevision) return
        view.stopFling()
        view.restoreViewport(saved)
        view.onViewportChanged?.invoke()
    }

    // No gesture exclusions. The grab zone extends inward from the system
    // gesture inset and never takes the gutter or a selection handle.
    fun down(event: MotionEvent) {
        discarded = false
        if (!enabled || view.jumpPreview != null || view.height <= thumb ||
            view.totalVisualRows * view.lineHeight <= view.height) return
        val inset = if (left) leftInset else rightInset
        if (!ViewportMath.scrubHit(event.x, view.width, left, inset,
                view.gutterRenderer.gutterWidth, 48 * density)) return
        val max = view.getMaxScrollY()
        val top = (view.height - thumb) * view.scrollYOffset / max
        if (event.y !in top..(top + thumb)) return
        origin = view.viewportAnchor() ?: return
        downX = event.x
        downY = event.y
        previousY = downY
        previousTime = event.eventTime
        grab = downY - top
        fraction = view.scrollYOffset / max
        slowSince = 0
        view.postDelayed(hold, 220)
    }

    private fun activate() {
        view.cancelTextGesture()
        view.parent?.requestDisallowInterceptTouchEvent(true)
        forgetReturn()
        targetLine = 0
    }

    private val hold = Runnable {
        if (origin != null) {
            if (!active) activate()
            slowSince = SystemClock.uptimeMillis() - 220
            schedule()
        }
    }

    private val frame = Runnable {
        queued = false
        if (active) applyTarget()
    }

    private fun schedule() {
        if (!queued) {
            queued = true
            view.postOnAnimation(frame)
        }
    }

    private fun applyTarget() {
        val doc = view.validDocument ?: return
        val row = ViewportMath.scrubRow(fraction, view.totalVisualRows)
        val line = view.wrapLayout?.getLogicalLineForVisualRow(row)?.first ?: row
        if (line != targetLine) excerpt = null
        targetLine = line
        counter = view.resources.getString(R.string.scrub_position, line + 1, doc.getLineCount(),
            (100 * fraction).roundToInt())
        if (slowSince != 0L && SystemClock.uptimeMillis() - slowSince >= 160 && excerpt == null) {
            val window = doc.lineWindows(line, 1, 0, 100)
            val text = window.text.single()
            excerpt = when {
                window.length(0) > text.length -> "$text…"
                text.isBlank() -> view.resources.getString(R.string.bookmark_blank)
                else -> text
            }
        }
        view.setScrollOffsets(view.scrollXOffset, fraction * view.getMaxScrollY())
    }

    fun touch(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            discarded = false
            return false
        }
        if (discarded) return true
        val saved = origin ?: return false
        if (event.pointerCount > 1 || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            cancel()
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!active) {
                    val dx = abs(event.x - downX)
                    val dy = abs(event.y - downY)
                    if (dx > slop && dx > dy) {
                        // Leave horizontal drags to the ordinary pan gesture.
                        finish()
                        return false
                    }
                    if (dy <= slop) return false
                }
                if (!active) activate()
                val dy = abs(event.y - previousY)
                val elapsed = (event.eventTime - previousTime).coerceAtLeast(1)
                if (dy > 0.35f * density * elapsed) {
                    slowSince = 0
                    excerpt = null
                } else if (slowSince == 0L) {
                    slowSince = SystemClock.uptimeMillis()
                }
                previousY = event.y
                previousTime = event.eventTime
                fraction = ViewportMath.scrubFraction(event.y, grab, view.height.toFloat(), thumb)
                view.removeCallbacks(hold)
                view.postDelayed(hold, 220)
                schedule()
            }
            MotionEvent.ACTION_UP -> {
                val dragging = active
                if (dragging) {
                    val finalFraction = ViewportMath.scrubFraction(event.y, grab, view.height.toFloat(), thumb)
                    if (queued || fraction != finalFraction) {
                        view.setScrollOffsets(view.scrollXOffset, finalFraction * view.getMaxScrollY())
                    }
                }
                finish()
                if (dragging) {
                    jumped(saved)
                    view.onViewportChanged?.invoke()
                }
                return dragging
            }
        }
        return active
    }

    fun cancel(restore: Boolean = true) {
        val saved = origin ?: return
        discarded = true
        view.cancelTextGesture()
        if (active && restore) view.restoreViewport(saved)
        finish()
    }

    private fun finish() {
        origin = null
        targetLine = -1
        counter = ""
        excerpt = null
        queued = false
        view.removeCallbacks(frame)
        view.removeCallbacks(hold)
        view.parent?.requestDisallowInterceptTouchEvent(false)
        showVertical(SystemClock.uptimeMillis())
        view.invalidate()
    }

    private val fadeVertical = Runnable { view.invalidate() }
    private val fadeHorizontal = Runnable { view.invalidate() }

    private fun showVertical(now: Long) {
        verticalUntil = now + 900
        view.removeCallbacks(fadeVertical)
        view.postDelayed(fadeVertical, 900)
    }

    private fun opacity(now: Long, until: Long): Int {
        if (now < until) return 160
        val remaining = (until + 300 - now).coerceIn(0, 300)
        if (remaining > 0) view.postInvalidateOnAnimation()
        return (remaining * 160 / 300).toInt()
    }

    fun draw(canvas: Canvas, rows: Int) {
        val now = SystemClock.uptimeMillis()
        val canScroll = enabled && rows * view.lineHeight > view.height
        if (lastY != view.scrollYOffset || canScroll != scrollable) {
            scrollable = canScroll
            lastY = view.scrollYOffset
            if (canScroll && !active) showVertical(now)
        }
        if (lastX != view.scrollXOffset) {
            lastX = view.scrollXOffset
            horizontalUntil = now + 900
            view.removeCallbacks(fadeHorizontal)
            view.postDelayed(fadeHorizontal, 900)
        }
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        if (!view.wordWrap && horizontalUntil + 300 > now) {
            val max = view.getMaxScrollX()
            val start = view.gutterRenderer.gutterWidth
            val span = w - start
            if (max > 0 && span > 0) {
                val length = maxOf(20 * density, span * span / (span + max)).coerceAtMost(span)
                val x = start + (span - length) * view.scrollXOffset / max
                paint.color = view.theme.textSecondary
                paint.alpha = opacity(now, horizontalUntil)
                canvas.drawRoundRect(x, h - 4 * density, x + length, h - density, density, density, paint)
            }
        }
        if (!canScroll) return
        view.searchMatches.getOrNull(view.activeSearchMatchIndex)?.let { match ->
            val y = view.getCoordinatesForOffset(match.startUtf16).second
            val mark = y / (rows * view.lineHeight) * h
            val edge = if (left) view.gutterRenderer.gutterWidth + density else w - 4 * density
            paint.color = view.theme.warning
            canvas.drawRect(edge, mark - density, edge + 3 * density, mark + density, paint)
        }
        if (!active && now >= verticalUntil + 300) return
        val top = (h - thumb) * view.scrollYOffset / view.getMaxScrollY()
        val thickness = if (active) 7 * density else 2 * density
        val x = if (left) safeEdge + density else w - safeEdge - density - thickness
        paint.color = if (active) view.theme.accent else view.theme.textSecondary
        paint.alpha = if (active) 255 else opacity(now, verticalUntil)
        canvas.drawRoundRect(x, top, x + thickness, top + thumb, thickness / 2, thickness / 2, paint)
        if (active && counter.isNotEmpty()) drawPreview(canvas, w, h, top)
    }

    private fun drawPreview(canvas: Canvas, width: Float, height: Float, top: Float) {
        val pad = 10 * density
        val available = (width - 6 * pad).coerceAtLeast(1f)
        val second = excerpt?.let { TextUtils.ellipsize(it, label, available, TextUtils.TruncateAt.END).toString() }
        val first = TextUtils.ellipsize(counter, label, available, TextUtils.TruncateAt.END).toString()
        val boxWidth = maxOf(label.measureText(first), second?.let { label.measureText(it) } ?: 0f) + 2 * pad
        val step = label.fontSpacing
        val boxHeight = (if (second == null) step else 2 * step) + 2 * pad
        val x = (width - boxWidth) / 2
        val y = if (top + thumb / 2 > height / 2) pad else (height - boxHeight - pad).coerceAtLeast(0f)
        paint.color = view.theme.outline
        canvas.drawRoundRect(x - density, y - density, x + boxWidth + density, y + boxHeight + density, pad, pad, paint)
        paint.color = view.theme.surfacePopup
        canvas.drawRoundRect(x, y, x + boxWidth, y + boxHeight, pad, pad, paint)
        label.color = view.theme.accent
        val baseline = y + pad - label.ascent()
        canvas.drawText(first, x + pad, baseline, label)
        if (second != null) {
            label.color = view.theme.textPrimary
            canvas.drawText(second, x + pad, baseline + step, label)
        }
    }
}
