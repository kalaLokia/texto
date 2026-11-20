package com.texto.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.OverScroller
import com.texto.core.DocumentWrapper
import kotlin.math.max
import kotlin.math.min

class EditorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var document: DocumentWrapper? = null
        set(value) {
            field = value
            updateMetrics()
            clampScroll()
            invalidate()
        }

    val gutterRenderer = GutterRenderer()

    var fontSizeSp: Float = 14f
        set(value) {
            field = ViewportMath.clampFontSize(value, 8f, 36f)
            updateMetrics()
            clampScroll()
            invalidate()
        }

    var textPaddingLeftDp: Float = 8f
    var lineHeightMultiplier: Float = 1.35f

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        color = Color.parseColor("#E0E0E0")
    }

    private val backgroundPaint = Paint().apply {
        color = Color.parseColor("#121212")
        style = Paint.Style.FILL
    }

    private val scroller = OverScroller(context)

    var lineHeight: Float = 0f
        private set
    var textBaselineOffset: Float = 0f
        private set
    var charWidth: Float = 0f
        private set

    var scrollXOffset: Float = 0f
        private set
    var scrollYOffset: Float = 0f
        private set

    private var maxContentWidth: Float = 0f

    private fun spToPx(sp: Float): Float {
        return android.util.TypedValue.applyDimension(
            android.util.TypedValue.COMPLEX_UNIT_SP,
            sp,
            resources.displayMetrics
        )
    }

    private fun dpToPx(dp: Float): Float {
        return android.util.TypedValue.applyDimension(
            android.util.TypedValue.COMPLEX_UNIT_DIP,
            dp,
            resources.displayMetrics
        )
    }

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val oldLineHeight = lineHeight
            val newSp = fontSizeSp * detector.scaleFactor
            fontSizeSp = newSp

            // Keep focus point stable
            if (oldLineHeight > 0f && lineHeight > 0f) {
                val focusY = detector.focusY
                val lineUnderFocus = (scrollYOffset + focusY) / oldLineHeight
                scrollYOffset = (lineUnderFocus * lineHeight) - focusY
                clampScroll()
            }
            return true
        }
    })

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            if (!scroller.isFinished) {
                scroller.forceFinished(true)
            }
            return true
        }

        override fun onScroll(
            e1: MotionEvent?,
            e2: MotionEvent,
            distanceX: Float,
            distanceY: Float
        ): Boolean {
            if (scaleDetector.isInProgress) return false

            scrollXOffset += distanceX
            scrollYOffset += distanceY
            clampScroll()
            invalidate()
            return true
        }

        override fun onFling(
            e1: MotionEvent?,
            e2: MotionEvent,
            velocityX: Float,
            velocityY: Float
        ): Boolean {
            if (scaleDetector.isInProgress) return false

            val maxScrollX = getMaxScrollX().toInt()
            val maxScrollY = getMaxScrollY().toInt()

            scroller.fling(
                scrollXOffset.toInt(),
                scrollYOffset.toInt(),
                -velocityX.toInt(),
                -velocityY.toInt(),
                0,
                maxScrollX,
                0,
                maxScrollY
            )
            postInvalidateOnAnimation()
            return true
        }
    })

    init {
        updateMetrics()
    }

    private fun updateMetrics() {
        val fontSizePx = spToPx(fontSizeSp)
        textPaint.textSize = fontSizePx

        val fontMetrics = textPaint.fontMetrics
        lineHeight = (fontMetrics.descent - fontMetrics.ascent) * lineHeightMultiplier
        textBaselineOffset = -fontMetrics.ascent

        charWidth = textPaint.measureText("M")

        val totalLines = document?.getLineCount() ?: 1
        gutterRenderer.updateMetrics(totalLines, fontSizePx)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        clampScroll()
    }

    private fun getMaxScrollY(): Float {
        val totalLines = document?.getLineCount() ?: 0
        // Allow overscrolling 1/3 view height at the bottom
        val bottomPadding = height * 0.33f
        return ViewportMath.computeMaxScrollY(totalLines, lineHeight, height.toFloat()) + bottomPadding
    }

    private fun getMaxScrollX(): Float {
        val textAreaWidth = max(0f, width - gutterRenderer.gutterWidth)
        return max(0f, maxContentWidth - textAreaWidth + (charWidth * 4))
    }

    private fun clampScroll() {
        scrollYOffset = scrollYOffset.coerceIn(0f, max(0f, getMaxScrollY()))
        scrollXOffset = scrollXOffset.coerceIn(0f, max(0f, getMaxScrollX()))
    }

    override fun computeScroll() {
        super.computeScroll()
        if (scroller.computeScrollOffset()) {
            scrollXOffset = scroller.currX.toFloat()
            scrollYOffset = scroller.currY.toFloat()
            clampScroll()
            postInvalidateOnAnimation()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        var handled = scaleDetector.onTouchEvent(event)
        if (!scaleDetector.isInProgress) {
            handled = gestureDetector.onTouchEvent(event) || handled
        }
        return handled || super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val doc = document ?: return
        val totalLines = doc.getLineCount()
        if (totalLines == 0 || lineHeight <= 0f) return

        // 1. Draw editor background
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)

        // 2. Compute visible lines window
        val firstVisible = ViewportMath.computeFirstVisibleLine(scrollYOffset, lineHeight)
        val visibleCount = ViewportMath.computeVisibleLineCount(height.toFloat(), lineHeight)
        val lastVisible = (firstVisible + visibleCount).coerceAtMost(totalLines - 1)

        // 3. Draw gutter
        gutterRenderer.draw(
            canvas = canvas,
            viewHeight = height.toFloat(),
            lineHeight = lineHeight,
            textBaselineOffset = textBaselineOffset,
            scrollY = scrollYOffset,
            firstVisibleLine = firstVisible,
            lastVisibleLine = lastVisible
        )

        // 4. Draw text area (clipped to the right of the gutter)
        canvas.save()
        canvas.clipRect(gutterRenderer.gutterWidth, 0f, width.toFloat(), height.toFloat())

        val textStartX = gutterRenderer.gutterWidth + dpToPx(textPaddingLeftDp) - scrollXOffset
        val visibleLines = doc.getLines(firstVisible, lastVisible, trimNewline = true)

        var currentMaxLineWidth = maxContentWidth
        for ((idx, line) in visibleLines.withIndex()) {
            val lineIndex = firstVisible + idx
            val lineY = (lineIndex * lineHeight) - scrollYOffset + textBaselineOffset

            // Measure line width to track horizontal scroll boundary
            val lineWidth = textPaint.measureText(line)
            if (lineWidth > currentMaxLineWidth) {
                currentMaxLineWidth = lineWidth
            }

            canvas.drawText(line, textStartX, lineY, textPaint)
        }

        if (currentMaxLineWidth > maxContentWidth) {
            maxContentWidth = currentMaxLineWidth
        }

        canvas.restore()
    }

    fun scrollToLine(lineIndex: Int) {
        val totalLines = document?.getLineCount() ?: 1
        val target = lineIndex.coerceIn(0, totalLines - 1)
        scrollYOffset = target * lineHeight
        clampScroll()
        invalidate()
    }
}
