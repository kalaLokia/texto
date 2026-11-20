package com.texto.editor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.OverScroller
import com.texto.core.DocumentWrapper
import kotlin.math.max
import kotlin.math.min

class EditorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    val selectionManager = SelectionManager()
    val gutterRenderer = GutterRenderer()

    var onSelectionChangedListener: ((line: Int, col: Int, selectionLen: Int) -> Unit)? = null
    var onDocumentModifiedListener: (() -> Unit)? = null

    var isEditable: Boolean = true
        set(value) {
            val canEdit = value && (document?.isReadOnly() != true)
            field = canEdit
            if (!canEdit) {
                hideKeyboard()
                stopCursorBlink()
            } else if (isFocused) {
                startCursorBlink()
            }
            invalidate()
        }

    var document: DocumentWrapper? = null
        set(value) {
            field = value
            if (value?.isReadOnly() == true) {
                isEditable = false
            }
            selectionManager.setCursor(0, value?.getUtf16Length() ?: 0)
            updateMetrics()
            clampScroll()
            notifySelectionChanged()
            invalidate()
        }

    var fontSizeSp: Float = 14f
        set(value) {
            field = ViewportMath.clampFontSize(value, 8f, 36f)
            updateMetrics()
            clampScroll()
            invalidate()
        }

    var textPaddingLeftDp: Float = 8f
    var lineHeightMultiplier: Float = 1.35f

    var theme: com.texto.theme.EditorTheme = com.texto.theme.EditorTheme.DARK
        set(value) {
            field = value
            applyTheme(value)
            invalidate()
        }

    var showLineNumbers: Boolean = true
        set(value) {
            field = value
            gutterRenderer.isVisible = value
            updateMetrics()
            clampScroll()
            invalidate()
        }

    var highlightCurrentLine: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    var showWhitespace: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var wordWrap: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var tabWidth: Int = 4
    var useSpacesForTab: Boolean = true

    var fontFamily: String = "Monospace"
        set(value) {
            field = value
            val tf = when (value.lowercase()) {
                "sans-serif", "sans_serif", "sans" -> Typeface.SANS_SERIF
                "serif" -> Typeface.SERIF
                else -> Typeface.MONOSPACE
            }
            textPaint.typeface = tf
            whitespacePaint.typeface = tf
            for (paint in tokenPaints) {
                paint.typeface = tf
            }
            updateMetrics()
            invalidate()
        }

    private val currentLineHighlightPaint = Paint().apply {
        color = theme.currentLineHighlightColor
        style = Paint.Style.FILL
    }

    private val whitespacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        color = theme.whitespaceColor
    }

    private val tokenPaints: Array<Paint> = Array(DocumentWrapper.TokenType.entries.size) { idx ->
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            color = theme.getColorForToken(DocumentWrapper.TokenType.fromId(idx))
        }
    }

    private fun applyTheme(t: com.texto.theme.EditorTheme) {
        backgroundPaint.color = t.backgroundColor
        textPaint.color = t.textColor
        cursorPaint.color = t.cursorColor
        selectionPaint.color = t.selectionColor
        currentLineHighlightPaint.color = t.currentLineHighlightColor
        whitespacePaint.color = t.whitespaceColor
        gutterRenderer.applyTheme(t)
        for (tokenType in DocumentWrapper.TokenType.entries) {
            tokenPaints[tokenType.id].color = t.getColorForToken(tokenType)
            tokenPaints[tokenType.id].textSize = textPaint.textSize
        }
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        color = Color.parseColor("#E0E0E0")
    }

    private val backgroundPaint = Paint().apply {
        color = Color.parseColor("#121212")
        style = Paint.Style.FILL
    }

    private val cursorPaint = Paint().apply {
        color = Color.parseColor("#BB86FC")
        strokeWidth = 4f
        style = Paint.Style.STROKE
    }

    private val selectionPaint = Paint().apply {
        color = Color.parseColor("#33BB86FC")
        style = Paint.Style.FILL
    }

    private val searchMatchPaint = Paint().apply {
        color = Color.parseColor("#4DFFB74D")
        style = Paint.Style.FILL
    }

    private val activeSearchMatchPaint = Paint().apply {
        color = Color.parseColor("#FFFFB74D")
        style = Paint.Style.FILL
    }

    private val activeSearchMatchBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFA000")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    var searchMatches: List<DocumentWrapper.Match> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    var activeSearchMatchIndex: Int = -1
        set(value) {
            field = value
            invalidate()
        }

    private val scroller = OverScroller(context)

    var lineHeight: Float = 0f
        private set
    var textBaselineOffset: Float = 0f
        private set
    var charWidth: Float = 0f
        private set

    var scrollXOffset: Float = 0f
    var scrollYOffset: Float = 0f

    fun setScrollOffsets(x: Float, y: Float) {
        scrollXOffset = x.coerceAtLeast(0f)
        scrollYOffset = y.coerceAtLeast(0f)
        invalidate()
    }

    fun scrollToMatch(match: DocumentWrapper.Match) {
        val doc = document ?: return
        val (startLine, startCol) = doc.offsetToLineCol(match.startUtf16)

        // Center line vertically in view
        val matchCenterY = (startLine * lineHeight) + (lineHeight / 2)
        scrollYOffset = (matchCenterY - (height / 2)).coerceIn(0f, getMaxScrollY())

        val matchStartX = startCol * charWidth
        val visibleAreaWidth = width - gutterRenderer.gutterWidth - dpToPx(textPaddingLeftDp)
        if (matchStartX < scrollXOffset || matchStartX > scrollXOffset + visibleAreaWidth) {
            scrollXOffset = (matchStartX - (visibleAreaWidth / 2)).coerceIn(0f, getMaxScrollX())
        }

        selectionManager.setSelection(match.startUtf16, match.endUtf16, doc.getUtf16Length())
        notifySelectionChanged()
        clampScroll()
        invalidate()
    }

    fun gotoLine(targetLine1Based: Int, targetCol1Based: Int = 1) {
        val doc = document ?: return
        val totalLines = doc.getLineCount()
        if (totalLines == 0) return

        val targetLine0Based = (targetLine1Based - 1).coerceIn(0, totalLines - 1)
        val targetCol0Based = (targetCol1Based - 1).coerceAtLeast(0)

        val targetOffset = doc.lineColToOffset(targetLine0Based, targetCol0Based)
        selectionManager.setCursor(targetOffset, doc.getUtf16Length())
        notifySelectionChanged()

        val lineY = targetLine0Based * lineHeight
        scrollYOffset = (lineY - (height / 2) + (lineHeight / 2)).coerceIn(0f, getMaxScrollY())
        scrollXOffset = 0f
        clampScroll()
        invalidate()
    }

    private var maxContentWidth: Float = 0f

    // Cursor blink logic
    private var isCursorVisible: Boolean = true
    private val blinkHandler = Handler(Looper.getMainLooper())
    private val blinkRunnable = object : Runnable {
        override fun run() {
            if (isFocused && isEditable) {
                isCursorVisible = !isCursorVisible
                invalidate()
                blinkHandler.postDelayed(this, 500)
            }
        }
    }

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

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            requestFocus()
            val doc = document ?: return true

            // Convert tap (x, y) to text offset
            val tapY = e.y + scrollYOffset
            val lineIdx = ViewportMath.computeFirstVisibleLine(tapY, lineHeight)
            val textStartX = gutterRenderer.gutterWidth + dpToPx(textPaddingLeftDp)
            val tapX = e.x - textStartX + scrollXOffset
            val col = max(0, if (charWidth > 0f) (tapX / charWidth).toInt() else 0)

            val offset = doc.lineColToOffset(lineIdx, col)
            selectionManager.setCursor(offset, doc.getUtf16Length())

            if (isEditable) {
                showKeyboard()
                startCursorBlink()
            }
            notifySelectionChanged()
            invalidate()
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
        isFocusable = true
        isFocusableInTouchMode = true
        updateMetrics()
    }

    private fun updateMetrics() {
        val fontSizePx = spToPx(fontSizeSp)
        textPaint.textSize = fontSizePx
        whitespacePaint.textSize = fontSizePx
        for (paint in tokenPaints) {
            paint.textSize = fontSizePx
        }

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
        if (isFocused && isEditable) {
            ensureCursorVisible()
        }
    }

    private fun getMaxScrollY(): Float {
        val totalLines = document?.getLineCount() ?: 0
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

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        if (!isEditable) return null

        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE

        return InputConnectionImpl(this, selectionManager)
    }

    fun onTextOrSelectionChanged() {
        updateMetrics()
        ensureCursorVisible()
        notifySelectionChanged()
        onDocumentModifiedListener?.invoke()
        resetCursorBlink()
        invalidate()
    }

    private fun notifySelectionChanged() {
        val doc = document ?: return
        val (line, col) = doc.offsetToLineCol(selectionManager.cursorOffset)
        onSelectionChangedListener?.invoke(line, col, selectionManager.length)
    }

    private fun ensureCursorVisible() {
        val doc = document ?: return
        val (line, col) = doc.offsetToLineCol(selectionManager.cursorOffset)
        val cursorY = line * lineHeight
        val cursorX = col * charWidth

        // Scroll Y to keep cursor visible
        if (cursorY < scrollYOffset) {
            scrollYOffset = cursorY
        } else if (cursorY + lineHeight > scrollYOffset + height) {
            scrollYOffset = cursorY + lineHeight - height + (lineHeight * 2)
        }

        // Scroll X to keep cursor visible
        val visibleAreaWidth = width - gutterRenderer.gutterWidth - dpToPx(textPaddingLeftDp)
        if (cursorX < scrollXOffset) {
            scrollXOffset = max(0f, cursorX - (charWidth * 2))
        } else if (cursorX > scrollXOffset + visibleAreaWidth) {
            scrollXOffset = cursorX - visibleAreaWidth + (charWidth * 4)
        }

        clampScroll()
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

        val activeLine = doc.offsetToLineCol(selectionManager.cursorOffset).first

        // 3. Draw gutter
        gutterRenderer.draw(
            canvas = canvas,
            viewHeight = height.toFloat(),
            lineHeight = lineHeight,
            textBaselineOffset = textBaselineOffset,
            scrollY = scrollYOffset,
            firstVisibleLine = firstVisible,
            lastVisibleLine = lastVisible,
            activeLine = activeLine
        )

        // 3.5. Highlight current line
        if (highlightCurrentLine && activeLine in firstVisible..lastVisible) {
            val lineTop = (activeLine * lineHeight) - scrollYOffset
            canvas.drawRect(
                gutterRenderer.gutterWidth,
                lineTop,
                width.toFloat(),
                lineTop + lineHeight,
                currentLineHighlightPaint
            )
        }

        // 4. Draw text area & cursor (clipped to right of gutter)
        canvas.save()
        canvas.clipRect(gutterRenderer.gutterWidth, 0f, width.toFloat(), height.toFloat())

        val textStartX = gutterRenderer.gutterWidth + dpToPx(textPaddingLeftDp) - scrollXOffset
        val visibleLines = doc.getLines(firstVisible, lastVisible, trimNewline = true)

        // 4. Draw search match highlights (behind text)
        if (searchMatches.isNotEmpty()) {
            for ((idx, match) in searchMatches.withIndex()) {
                val (sLine, sCol) = doc.offsetToLineCol(match.startUtf16)
                val (eLine, eCol) = doc.offsetToLineCol(match.endUtf16)

                if (sLine <= lastVisible && eLine >= firstVisible) {
                    val isActive = idx == activeSearchMatchIndex
                    val paint = if (isActive) activeSearchMatchPaint else searchMatchPaint

                    if (sLine == eLine) {
                        val rectY = (sLine * lineHeight) - scrollYOffset
                        val rectX1 = textStartX + (sCol * charWidth)
                        val rectX2 = textStartX + (eCol * charWidth)
                        val rect = RectF(rectX1, rectY, rectX2, rectY + lineHeight)
                        canvas.drawRoundRect(rect, 4f, 4f, paint)
                        if (isActive) {
                            canvas.drawRoundRect(rect, 4f, 4f, activeSearchMatchBorderPaint)
                        }
                    } else {
                        for (line in sLine..eLine) {
                            if (line in firstVisible..lastVisible) {
                                val rectY = (line * lineHeight) - scrollYOffset
                                val rectX1 = if (line == sLine) textStartX + (sCol * charWidth) else textStartX
                                val rectX2 = if (line == eLine) textStartX + (eCol * charWidth) else width.toFloat()
                                val rect = RectF(rectX1, rectY, rectX2, rectY + lineHeight)
                                canvas.drawRoundRect(rect, 4f, 4f, paint)
                                if (isActive) {
                                    canvas.drawRoundRect(rect, 4f, 4f, activeSearchMatchBorderPaint)
                                }
                            }
                        }
                    }
                }
            }
        }

        val visibleTokens = doc.getVisibleTokens(firstVisible, lastVisible)

        var currentMaxLineWidth = maxContentWidth
        for ((idx, line) in visibleLines.withIndex()) {
            val lineIndex = firstVisible + idx
            val lineY = (lineIndex * lineHeight) - scrollYOffset + textBaselineOffset

            val lineWidth = textPaint.measureText(line)
            if (lineWidth > currentMaxLineWidth) {
                currentMaxLineWidth = lineWidth
            }

            val lineTokens = visibleTokens[lineIndex]
            if (lineTokens.isNullOrEmpty()) {
                canvas.drawText(line, textStartX, lineY, textPaint)
            } else {
                var currentCol = 0
                val lineLength = line.length
                for (token in lineTokens) {
                    val startCol = token.startUtf16.coerceIn(0, lineLength)
                    val endCol = token.endUtf16.coerceIn(0, lineLength)

                    if (startCol > currentCol) {
                        val x = textStartX + (currentCol * charWidth)
                        canvas.drawText(line, currentCol, startCol, x, lineY, textPaint)
                    }

                    if (endCol > startCol) {
                        val tokenPaint = tokenPaints[token.tokenType.id]
                        val x = textStartX + (startCol * charWidth)
                        canvas.drawText(line, startCol, endCol, x, lineY, tokenPaint)
                        currentCol = endCol
                    }
                }
                if (currentCol < lineLength) {
                    val x = textStartX + (currentCol * charWidth)
                    canvas.drawText(line, currentCol, lineLength, x, lineY, textPaint)
                }
            }

            if (showWhitespace) {
                for (cIdx in line.indices) {
                    val c = line[cIdx]
                    if (c == ' ') {
                        val x = textStartX + (cIdx * charWidth)
                        canvas.drawText("·", x, lineY, whitespacePaint)
                    } else if (c == '\t') {
                        val x = textStartX + (cIdx * charWidth)
                        canvas.drawText("→", x, lineY, whitespacePaint)
                    }
                }
            }
        }

        if (currentMaxLineWidth > maxContentWidth) {
            maxContentWidth = currentMaxLineWidth
        }

        // 5. Draw cursor (if editable & visible)
        if (isEditable && isCursorVisible && !selectionManager.hasSelection) {
            val (cursorLine, cursorCol) = doc.offsetToLineCol(selectionManager.cursorOffset)
            val cx = textStartX + (cursorCol * charWidth)
            val cyTop = (cursorLine * lineHeight) - scrollYOffset
            val cyBottom = cyTop + lineHeight

            canvas.drawLine(cx, cyTop, cx, cyBottom, cursorPaint)
        }

        canvas.restore()
    }

    fun showKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
    }

    fun hideKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(windowToken, 0)
    }

    private fun startCursorBlink() {
        blinkHandler.removeCallbacks(blinkRunnable)
        isCursorVisible = true
        blinkHandler.postDelayed(blinkRunnable, 500)
    }

    private fun stopCursorBlink() {
        blinkHandler.removeCallbacks(blinkRunnable)
        isCursorVisible = false
        invalidate()
    }

    private fun resetCursorBlink() {
        blinkHandler.removeCallbacks(blinkRunnable)
        isCursorVisible = true
        blinkHandler.postDelayed(blinkRunnable, 500)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (gainFocus && isEditable) {
            startCursorBlink()
        } else {
            stopCursorBlink()
        }
    }

    // Key Row Actions
    fun insertTextAtCursor(text: String) {
        val doc = document ?: return
        if (doc.isReadOnly() || !isEditable) return

        if (selectionManager.hasSelection) {
            val start = selectionManager.minOffset
            val len = selectionManager.length
            doc.delete(start, len)
            selectionManager.setCursor(start, doc.getUtf16Length())
        }

        val newCursor = doc.insert(selectionManager.cursorOffset, text)
        selectionManager.setCursor(newCursor, doc.getUtf16Length())
        onTextOrSelectionChanged()
    }

    fun deleteForward() {
        val doc = document ?: return
        if (doc.isReadOnly() || !isEditable) return

        if (selectionManager.hasSelection) {
            val start = selectionManager.minOffset
            val len = selectionManager.length
            doc.delete(start, len)
            selectionManager.setCursor(start, doc.getUtf16Length())
        } else {
            val cursor = selectionManager.cursorOffset
            val total = doc.getUtf16Length()
            if (cursor < total) {
                doc.delete(cursor, 1)
            }
        }
        onTextOrSelectionChanged()
    }

    fun moveCursorLeft() {
        document?.let {
            selectionManager.moveCursorLeft(it.getUtf16Length())
            onTextOrSelectionChanged()
        }
    }

    fun moveCursorRight() {
        document?.let {
            selectionManager.moveCursorRight(it.getUtf16Length())
            onTextOrSelectionChanged()
        }
    }

    fun moveCursorUp() {
        val doc = document ?: return
        val (line, col) = doc.offsetToLineCol(selectionManager.cursorOffset)
        if (line > 0) {
            val newOffset = doc.lineColToOffset(line - 1, col)
            selectionManager.setCursor(newOffset, doc.getUtf16Length())
            onTextOrSelectionChanged()
        }
    }

    fun moveCursorDown() {
        val doc = document ?: return
        val (line, col) = doc.offsetToLineCol(selectionManager.cursorOffset)
        if (line + 1 < doc.getLineCount()) {
            val newOffset = doc.lineColToOffset(line + 1, col)
            selectionManager.setCursor(newOffset, doc.getUtf16Length())
            onTextOrSelectionChanged()
        }
    }

    fun moveCursorHome() {
        val doc = document ?: return
        val (line, _) = doc.offsetToLineCol(selectionManager.cursorOffset)
        val lineStart = doc.lineColToOffset(line, 0)
        selectionManager.setCursor(lineStart, doc.getUtf16Length())
        onTextOrSelectionChanged()
    }

    fun moveCursorEnd() {
        val doc = document ?: return
        val (line, _) = doc.offsetToLineCol(selectionManager.cursorOffset)
        val lineEnd = doc.lineColToOffset(line, Int.MAX_VALUE)
        selectionManager.setCursor(lineEnd, doc.getUtf16Length())
        onTextOrSelectionChanged()
    }

    fun undo() {
        val doc = document ?: return
        if (doc.isReadOnly() || !isEditable) return
        val newCursor = doc.undo()
        if (newCursor != -1) {
            selectionManager.setCursor(newCursor, doc.getUtf16Length())
            onTextOrSelectionChanged()
        }
    }

    fun redo() {
        val doc = document ?: return
        if (doc.isReadOnly() || !isEditable) return
        val newCursor = doc.redo()
        if (newCursor != -1) {
            selectionManager.setCursor(newCursor, doc.getUtf16Length())
            onTextOrSelectionChanged()
        }
    }

    fun scrollToLine(lineIndex: Int) {
        val totalLines = document?.getLineCount() ?: 1
        val target = lineIndex.coerceIn(0, totalLines - 1)
        scrollYOffset = target * lineHeight
        clampScroll()
        invalidate()
    }
}
