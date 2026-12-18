package xyz.kalalokia.texto.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.TextView
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.data.Tab
import xyz.kalalokia.texto.theme.EditorTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/** The controls are siblings, so only gestures starting in the strip can change tabs. */
class JoinedTabStrip(context: Context, attrs: AttributeSet) : FrameLayout(context, attrs) {
    private val active by lazy { findViewById<View>(R.id.pillActive) }
    private val neighbor by lazy { findViewById<View>(R.id.pillSecond) }
    private val title by lazy { findViewById<TextView>(R.id.tvActiveTitle) }
    private val nextTitle by lazy { findViewById<TextView>(R.id.tvSecondTitle) }
    private val rtl get() = layoutDirection == LAYOUT_DIRECTION_RTL
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val fade = Paint()
    private val accent = Paint()
    private var palette = EditorTheme.DARK
    private var current: Tab? = null
    private var next: Tab? = null
    private var previous: Tab? = null
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var canceled = false
    private var offset = 0f
    private var settling: ValueAnimator? = null
    private var preview = ""
    private var previewTab: Tab? = null
    private var revealNext = false
    var onSelect: (Tab) -> Unit = {}

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    fun bind(tab: Tab?, before: Tab?, after: Tab?, enabled: Boolean) {
        if (current !== tab || previous !== before || next !== after) {
            canceled = true
            settling?.cancel()
            offset = 0f
            invalidate()
        }
        active.isSelected = tab != null
        current = tab
        previous = before
        next = after
        neighbor.visibility = if (enabled && after != null) VISIBLE else GONE
        findViewById<View>(R.id.btnCloseActiveTab).visibility = if (enabled && tab != null) VISIBLE else GONE
        if (after != null) {
            nextTitle.text = after.title
            findViewById<TextView>(R.id.dotSecondModified).showIndicator(after)
        }
    }

    fun applyPalette(value: EditorTheme) {
        palette = value
        accent.color = value.accent
        active.setBackgroundColor(value.editorBackground)
        val background = GradientDrawable().apply {
            setColor(value.outline)
            cornerRadius = dp(8).toFloat()
        }
        neighbor.background = InsetDrawable(background, 0, dp(4), 0, dp(4))
        updateFade()
    }

    private fun updateFade() {
        val edge = if (rtl) 0f else width.toFloat()
        val start = edge + if (rtl) dp(12) else -dp(12)
        fade.shader = LinearGradient(start, 0f, edge, 0f,
            palette.surface and 0xffffff, palette.surface, Shader.TileMode.CLAMP)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateFade()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        fun exact(size: Int) = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
        var activeWidth = w
        if (neighbor.visibility == VISIBLE) {
            // An unconstrained pass includes the real glyph widths, indicator and close target.
            active.measure(MeasureSpec.UNSPECIFIED, exact(h))
            val minimum = minOf(w, dp(96))
            activeWidth = active.measuredWidth.coerceIn(minimum, maxOf(minimum, w - dp(18)))
            val spare = w - activeWidth
            val indicator = findViewById<TextView>(R.id.dotSecondModified)
            val indicatorWidth = if (indicator.visibility == VISIBLE)
                indicator.paint.measureText(indicator.text.toString()) + dp(4) else 0f
            val sample = nextTitle.text.take(3).toString()
            val readable = spare >= dp(48) &&
                spare >= neighbor.paddingLeft + neighbor.paddingRight + indicatorWidth + nextTitle.paint.measureText(sample)
            neighbor.isClickable = readable
            neighbor.isFocusable = readable
            neighbor.importantForAccessibility = if (readable) IMPORTANT_FOR_ACCESSIBILITY_AUTO
                else IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            nextTitle.visibility = if (readable) VISIBLE else INVISIBLE
            if (indicator.visibility != GONE) indicator.visibility = nextTitle.visibility
            neighbor.measure(exact(spare), exact(h))
        }
        active.measure(exact(activeWidth), exact(h))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val start = if (rtl) width - active.measuredWidth else 0
        active.layout(start, 0, start + active.measuredWidth, height)
        if (neighbor.visibility == VISIBLE) {
            val edge = if (rtl) 0 else active.right
            neighbor.layout(edge, 0, edge + neighbor.measuredWidth, height)
            updateFade()
        }
    }

    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        // When the neighbor is the destination, its label expands into the space being revealed.
        if (child === neighbor && revealNext && offset != 0f) return false
        return super.drawChild(canvas, child, drawingTime)
    }

    override fun dispatchDraw(canvas: Canvas) {
        canvas.save()
        canvas.translate(offset, 0f)
        super.dispatchDraw(canvas)
        canvas.drawRect(active.left.toFloat(), 0f, active.right.toFloat(), dp(2).toFloat(), accent)
        canvas.restore()
        if (offset != 0f) {
            val paint = title.paint
            val x = when {
                revealNext -> maxOf(0f, active.right + offset) + dp(10)
                offset < 0 -> width + offset + dp(10)
                else -> offset - dp(10) - paint.measureText(preview)
            }
            canvas.drawText(preview, x, (height - paint.ascent() - paint.descent()) / 2, paint)
        }
        if (neighbor.visibility == VISIBLE && neighbor.width >= dp(12)) {
            val left = if (rtl) 0f else width - dp(12).toFloat()
            canvas.drawRect(left, 0f, left + dp(12), height.toFloat(), fade)
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val dx = event.x - downX
        val dy = event.y - downY
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            settling?.cancel()
            offset = 0f
            invalidate()
            downX = event.x
            downY = event.y
            dragging = false
            canceled = false
            previewTab = null
            super.dispatchTouchEvent(event)
            return true
        }
        if (!dragging && (canceled || event.pointerCount > 1 || abs(dx) > slop || abs(dy) > slop)) {
            // Cancel child pressed state even for a reversal ending on the close button.
            val cancel = MotionEvent.obtain(event)
            cancel.action = MotionEvent.ACTION_CANCEL
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
            dragging = true
            canceled = canceled || abs(dy) >= abs(dx)
        }
        if (!dragging) {
            super.dispatchTouchEvent(event)
            return true
        }
        if (event.pointerCount > 1 || event.actionMasked == MotionEvent.ACTION_CANCEL) canceled = true
        val target = if (dx < 0) next else previous
        if (!canceled && target != null) {
            if (target !== previewTab) {
                previewTab = target
                preview = TextUtils.ellipsize(target.title, title.paint, (width - dp(20)).coerceAtLeast(0).toFloat(),
                    TextUtils.TruncateAt.MIDDLE).toString()
            }
            revealNext = dx < 0 && !rtl && neighbor.visibility == VISIBLE
            offset = dx.coerceIn(-width.toFloat(), width.toFloat())
            invalidate()
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (!canceled && target != null && abs(dx) >= dp(40) && abs(dx) > abs(dy)) {
                val remaining = offset + if (dx < 0) width else -width
                preview = TextUtils.ellipsize(title.text, title.paint, (width - dp(20)).coerceAtLeast(0).toFloat(),
                    TextUtils.TruncateAt.MIDDLE).toString()
                revealNext = false
                onSelect(target)
                offset = remaining
            }
            dragging = false
            settle()
        }
        return true
    }

    private fun settle() {
        if (offset == 0f || !ValueAnimator.areAnimatorsEnabled()) {
            offset = 0f
            invalidate()
            return
        }
        settling = ValueAnimator.ofFloat(offset, 0f).apply {
            duration = 150
            addUpdateListener {
                offset = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }
}
