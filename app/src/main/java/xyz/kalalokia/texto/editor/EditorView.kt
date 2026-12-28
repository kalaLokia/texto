package xyz.kalalokia.texto.editor

import androidx.core.graphics.toColorInt
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import androidx.core.graphics.withClip
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.AttributeSet
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import android.view.ActionMode
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.OverScroller
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.data.ViewportAnchor
import xyz.kalalokia.texto.core.LatestTask
import xyz.kalalokia.texto.data.WrappedLines
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class EditorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    val selectionManager = SelectionManager()
    val gutterRenderer = GutterRenderer()
    var currentInputConnection: InputConnectionImpl? = null
        private set
    internal var inputSession = 0L
        private set
    internal var editAllowed: () -> Boolean = { true }
    internal val canEdit: Boolean
        get() = isEditable && editAllowed() && validDocument?.isReadOnly() == false

    private fun invalidateInputSession() {
        extraKeyRow?.cancelInputGestures()
        inputSession++
        currentInputConnection = null
    }

    private var notifiedRevision = -1L
    var onViewportChanged: (() -> Unit)? = null
    private var lastRecordedLineCount: Int = -1

    enum class ShortcutAction {
        COPY,
        PASTE,
        CUT,
        UNDO,
        REDO,
        SELECT_ALL,
        SELECT_LINE,
        SAVE,
        FIND,
        REPLACE,
        GOTO_LINE,
        CLOSE_TAB,
        NEW_TAB,
        OPEN_FILE
    }

    var extraKeyRow: ExtraKeyRow? = null
    var onShortcutActionListener: ((ShortcutAction) -> Boolean)? = null
    var onShowTipListener: ((String) -> Unit)? = null

    fun isCtrlModifierActive(): Boolean = extraKeyRow?.isCtrlActive() == true
    fun isShiftModifierActive(): Boolean = extraKeyRow?.isShiftActive() == true
    fun isAltModifierActive(): Boolean = extraKeyRow?.isAltActive() == true
    fun consumeModifiers() {
        extraKeyRow?.consumeModifiersAfterKey()
    }
    fun showTip(msg: String) {
        onShowTipListener?.invoke(msg)
    }

    data class WrapLayout(
        val maxCols: Int,
        val lineRowCounts: IntArray,
        val lineStartRows: IntArray,
        val totalVisualRows: Int
    ) {
        fun getLogicalLineForVisualRow(visualRow: Int): Pair<Int, Int> {
            if (lineStartRows.isEmpty()) return Pair(0, 0)
            val clampedRow = visualRow.coerceIn(0, totalVisualRows - 1)
            var idx = lineStartRows.binarySearch(clampedRow)
            if (idx < 0) {
                idx = -idx - 2
            }
            val logicalLine = idx.coerceIn(lineStartRows.indices)
            val subRow = clampedRow - lineStartRows[logicalLine]
            return Pair(logicalLine, subRow)
        }

        // Fetch at most one window per visible logical line. Ropey rounds a
        // split surrogate down, so keep the corresponding absolute column.
        internal fun visibleText(doc: DocumentWrapper, line: Int, firstSubRow: Int, rows: Int): Pair<Int, String> {
            if (firstSubRow == 0 && rows >= lineRowCounts[line]) {
                return 0 to doc.getLine(line, trimNewline = true).orEmpty()
            }
            val column = firstSubRow * maxCols
            val endColumn = ((firstSubRow.toLong() + rows) * maxCols).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val start = doc.lineColToOffset(line, column)
            val end = doc.lineColToOffset(line, endColumn)
            val base = if (column > 0 && doc.getTextSlice(start, 1).length == 2) column - 1 else column
            return base to doc.getTextSlice(start, end - start)
        }

        fun getVisualRowForLogicalLine(logicalLine: Int, subRow: Int = 0): Int {
            if (lineStartRows.isEmpty()) return 0
            val clampedLine = logicalLine.coerceIn(lineStartRows.indices)
            return (lineStartRows[clampedLine] + subRow).coerceIn(0, totalVisualRows - 1)
        }
    }

    var wrapLayout: WrapLayout? = null
        private set

    val validDocument: DocumentWrapper?
        get() = document?.takeIf { it.isValid }

    val totalVisualRows: Int
        get() = if (wordWrap) (wrapLayout?.totalVisualRows ?: validDocument?.getLineCount() ?: 1) else (validDocument?.getLineCount() ?: 1)

    private fun computeMaxCols(): Int {
        val availableWidth = width.toFloat() - gutterRenderer.gutterWidth - dpToPx(textPaddingLeftDp) - dpToPx(8f)
        return if (charWidth > 0f) max(1, (availableWidth / charWidth).toInt()) else 80
    }

    private var wrapRevision = -1L

    private var resizeWorker: LatestTask? = null
    private var pendingColumns = 0
    private var pendingRevision = -1L

    private fun cancelResize() {
        resizeWorker?.cancel()
        pendingColumns = 0
    }

    fun recomputeWrapLayout() {
        val doc = validDocument
        if (!wordWrap || doc == null || width <= 0) {
            cancelResize()
            wrapLayout = null
            return
        }
        val maxCols = computeMaxCols()
        val revision = doc.getRevision()
        val old = wrapLayout
        if (pendingColumns == maxCols && pendingRevision == revision) return
        cancelResize()
        if (old != null && old.maxCols != maxCols &&
            (doc.getUtf16Length() >= 1_000_000 || doc.getLineCount() >= 50_000)
        ) {
            // Keep the currently drawn width consistent with edits while resizing.
            if (revision != wrapRevision) updateWrap(doc, old.maxCols, revision)
            val worker = resizeWorker ?: LatestTask(Handler(Looper.getMainLooper())::post).also { resizeWorker = it }
            pendingColumns = maxCols
            pendingRevision = revision
            worker.submit({ buildWrap(maxCols, doc.getWrappedLineCounts(maxCols)) }) { result ->
                pendingColumns = 0
                if (validDocument !== doc || !wordWrap || computeMaxCols() != maxCols ||
                    doc.getRevision() != revision) return@submit
                val layout = result.getOrNull() ?: return@submit
                val anchor = viewportAnchor()
                wrapLayout = layout
                wrapRevision = revision
                scroller.forceFinished(true)
                if (anchor != null) restoreViewport(anchor) else clampScroll()
                jumpPreview?.let(::centerJump)
                invalidate()
            }
            return
        }
        updateWrap(doc, maxCols, revision)
    }

    private fun updateWrap(doc: DocumentWrapper, maxCols: Int, revision: Long) {
        val old = wrapLayout
        var patched: IntArray? = null
        if (old != null && old.maxCols == maxCols) {
            if (revision == wrapRevision) return
            val counts = old.lineRowCounts
            val patch = doc.wrapPatch(maxCols, wrapRevision, counts.size)
            if (patch.size > 1) {
                val first = patch[0]
                val size = doc.getLineCount()
                val end = first + patch.size - 1
                if (size == counts.size && patch.size == 2) {
                    val delta = patch[1] - counts[first]
                    if (delta != 0) {
                        counts[first] = patch[1]
                        for (i in first + 1 until counts.size) old.lineStartRows[i] += delta
                        wrapLayout = old.copy(totalVisualRows = old.totalVisualRows + delta)
                    }
                    wrapRevision = revision
                    return
                }
                patched = IntArray(size)
                counts.copyInto(patched, 0, 0, first)
                patch.copyInto(patched, first, 1)
                counts.copyInto(patched, end, counts.size - (size - end))
            }
        }
        wrapRevision = revision
        wrapLayout = buildWrap(maxCols, patched ?: doc.getWrappedLineCounts(maxCols))
    }

    private fun buildWrap(maxCols: Int, counts: IntArray): WrapLayout {
        val startRows = IntArray(counts.size)
        var total = 0
        for (i in counts.indices) {
            startRows[i] = total
            total += counts[i]
        }
        return WrapLayout(maxCols, counts, startRows, total.coerceAtLeast(1))
    }

    fun findOffsetAtTouch(touchX: Float, touchY: Float): Int {
        val doc = document ?: return 0
        val totalLines = doc.getLineCount().coerceAtLeast(1)
        if (wordWrap && wrapLayout != null) {
            val visualRow = (touchY / lineHeight).toInt().coerceIn(0, totalVisualRows - 1)
            val (logicalLine, subRow) = wrapLayout!!.getLogicalLineForVisualRow(visualRow)
            val maxCols = wrapLayout!!.maxCols
            val subRowCol = max(0, if (charWidth > 0f) (touchX / charWidth).toInt() else 0).coerceAtMost(maxCols)
            val logicalCol = (subRow * maxCols) + subRowCol
            return doc.lineColToOffset(logicalLine, logicalCol)
        } else {
            val lineIdx = ViewportMath.computeFirstVisibleLine(touchY, lineHeight).coerceIn(0, totalLines - 1)
            val col = max(0, if (charWidth > 0f) (touchX / charWidth).toInt() else 0)
            return doc.lineColToOffset(lineIdx, col)
        }
    }

    fun getCoordinatesForOffset(offset: Int): Pair<Float, Float> {
        val doc = document ?: return Pair(0f, 0f)
        val (logicalLine, logicalCol) = doc.offsetToLineCol(offset)
        return if (wordWrap && wrapLayout != null) {
            val layout = wrapLayout!!
            val maxCols = layout.maxCols
            val lineRowCount = layout.lineRowCounts.getOrElse(logicalLine) { 1 }
            // An exact-width end of line belongs on the last row, never a phantom next row.
            val (subRow, subCol) = if (logicalCol > 0 && logicalCol / maxCols >= lineRowCount) {
                val row = (logicalCol / maxCols - 1).coerceIn(0, lineRowCount - 1)
                Pair(row, maxCols)
            } else {
                val row = (logicalCol / maxCols).coerceIn(0, lineRowCount - 1)
                val col = logicalCol % maxCols
                Pair(row, col)
            }
            val visualRow = layout.getVisualRowForLogicalLine(logicalLine, subRow)
            val y = visualRow * lineHeight
            val x = subCol * charWidth
            Pair(x, y)
        } else {
            val y = logicalLine * lineHeight
            val x = logicalCol * charWidth
            Pair(x, y)
        }
    }

    fun handleShortcutChar(c: Char, isCtrl: Boolean, isAlt: Boolean): Boolean {
        if (isCtrl) {
            when (c.lowercaseChar()) {
                'c' -> {
                    if (copySelection()) {
                        showTip("Copied")
                    }
                    consumeModifiers()
                    return true
                }
                'v' -> {
                    if (pasteFromClipboard()) {
                        showTip("Pasted")
                    }
                    consumeModifiers()
                    return true
                }
                'x' -> {
                    if (cutSelection()) {
                        showTip("Cut")
                    }
                    consumeModifiers()
                    return true
                }
                'z' -> {
                    if (isShiftModifierActive()) {
                        if (redo()) showTip("Redo")
                    } else if (undo()) {
                        showTip("Undo")
                    }
                    consumeModifiers()
                    return true
                }
                'y' -> {
                    if (redo()) {
                        showTip("Redo")
                    }
                    consumeModifiers()
                    return true
                }
                'a' -> {
                    selectAll()
                    consumeModifiers()
                    return true
                }
                's' -> {
                    consumeModifiers()
                    return onShortcutActionListener?.invoke(ShortcutAction.SAVE) ?: false
                }
                'f' -> {
                    consumeModifiers()
                    return onShortcutActionListener?.invoke(ShortcutAction.FIND) ?: false
                }
                'h' -> {
                    consumeModifiers()
                    return onShortcutActionListener?.invoke(ShortcutAction.REPLACE) ?: false
                }
                'g' -> {
                    consumeModifiers()
                    return onShortcutActionListener?.invoke(ShortcutAction.GOTO_LINE) ?: false
                }
                'l' -> {
                    selectLine()
                    consumeModifiers()
                    return true
                }
                'w' -> {
                    consumeModifiers()
                    return onShortcutActionListener?.invoke(ShortcutAction.CLOSE_TAB) ?: false
                }
                't' -> {
                    consumeModifiers()
                    return onShortcutActionListener?.invoke(ShortcutAction.NEW_TAB) ?: false
                }
                'o' -> {
                    consumeModifiers()
                    return onShortcutActionListener?.invoke(ShortcutAction.OPEN_FILE) ?: false
                }
            }
        }
        return false
    }

    var onSelectionChangedListener: ((line: Int, col: Int, selectionLen: Int) -> Unit)? = null
    var onDocumentModifiedListener: (() -> Unit)? = null
    var onFindRequestListener: ((String) -> Unit)? = null

    internal val selectionDrag = SelectionDrag(this)
    internal var actionMode: ActionMode? = null

    // Gutter touch & drag tracking (Spec Section 18)
    internal var onBookmarksChanged: (() -> Unit)? = null
    private val bookmarkRenderer = BookmarkRenderer()
    internal val navigation = EdgeNavigation(this)

    internal fun stopFling() = scroller.forceFinished(true)

    internal fun cancelTextGesture() {
        tapCount = 0
        val now = android.os.SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        gestureDetector.onTouchEvent(cancel)
        cancel.recycle()
    }
    private var gutterHeld = false
    private var gutterTouchStartX = 0f
    private var gutterRevision = -1L
    private val holdGutter = Runnable {
        val doc = validDocument ?: return@Runnable
        if (isGutterTouch && !gutterDragged && doc.getRevision() == gutterRevision) {
            gutterHeld = true
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            toggleBookmark(gutterTouchStartLine)
        }
    }

    internal fun toggleBookmark(line: Int) {
        val doc = validDocument ?: return
        if (line !in 0 until doc.getLineCount()) return
        doc.toggleBookmark(line)
        invalidate()
        onBookmarksChanged?.invoke()
        val message = if (doc.bookmarks().binarySearch(line) >= 0) R.string.bookmark_added else R.string.bookmark_removed
        @Suppress("DEPRECATION")
        announceForAccessibility(resources.getString(message, line + 1))
    }

    private fun cancelGutterHold() {
        if (!isGutterTouch) return
        removeCallbacks(holdGutter)
        isGutterTouch = false
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    private var isGutterTouch: Boolean = false
    private var gutterTouchStartY: Float = 0f
    private var gutterTouchStartLine: Int = 0
    private var gutterTouchCurrentLine: Int = 0
    private var gutterDragged: Boolean = false

    // Multi-tap tracking for double/triple tap (Spec Section 18)
    private var lastTapTime: Long = 0L
    private var tapCount: Int = 0
    private var lastTapX: Float = 0f
    private var lastTapY: Float = 0f

    var isEditable: Boolean = true
        set(value) {
            val canEdit = value && (validDocument?.isReadOnly() != true)
            if (field != canEdit) invalidateInputSession()
            field = canEdit
            if (!canEdit) {
                hideKeyboard()
                stopCursorBlink()
            } else if (isFocused) {
                startCursorBlink()
            }
            invalidate()
        }

    private var syntax: SyntaxViewport? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (isFocused && isEditable) startCursorBlink()
        if (wordWrap) recomputeWrapLayout()
        syntax = SyntaxViewport { affected ->
            val layout = wrapLayout
            val first = layout?.getVisualRowForLogicalLine(affected.first) ?: affected.first
            val last = layout?.let {
                it.getVisualRowForLogicalLine(affected.last) + it.lineRowCounts[affected.last]
            } ?: (affected.last + 1)
            @Suppress("DEPRECATION")
            invalidate(0, (first * lineHeight - scrollYOffset).toInt(), width,
                (last * lineHeight - scrollYOffset).toInt() + 1)
        }
    }

    override fun onDetachedFromWindow() {
        hideSelectionActionMode()
        stopCursorBlink()
        navigation.reset()
        selectionDrag.finish(false)
        cancelGutterHold()
        cancelResize()
        resizeWorker?.close()
        resizeWorker = null
        syntax?.close()
        syntax = null
        pendingTapGeneration = null
        super.onDetachedFromWindow()
    }

    internal val generatedClosers = GeneratedClosers()

    var document: DocumentWrapper? = null
        set(value) {
            generatedClosers.clear()
            preferredColumn = null
            pendingTapGeneration = null
            navigation.reset()
            selectionDrag.finish(false)
            cancelGutterHold()
            invalidateInputSession()
            publishedWindow = null
            scroller.forceFinished(true)
            pendingViewport = null
            maxContentWidth = 0f
            scrollXOffset = 0f
            scrollYOffset = 0f
            notifiedRevision = value?.getRevision() ?: -1L
            syntax?.reset()
            cancelResize()
            wrapLayout = null
            field = value
            hideSelectionActionMode()
            if (value?.isReadOnly() == true) {
                isEditable = false
            }
            selectionManager.setCursor(0, value?.getUtf16Length() ?: 0)
            updateMetrics()
            if (wordWrap) {
                recomputeWrapLayout()
            }
            clampScroll()
            notifySelectionChanged()
            invalidate()
        }

    var fontSizeSp: Float = 14f
        set(value) {
            if (field == value) return
            val anchor = viewportAnchor()
            field = ViewportMath.clampFontSize(value, 8f, 36f)
            updateMetrics()
            clampScroll()
            anchor?.let(::restoreViewport)
            invalidate()
        }

    var textPaddingLeftDp: Float = 8f
    var lineHeightMultiplier: Float = 1.35f

    var theme: xyz.kalalokia.texto.theme.EditorTheme = xyz.kalalokia.texto.theme.EditorTheme.DARK
        set(value) {
            field = value
            applyTheme(value)
            invalidate()
        }

    var showLineNumbers: Boolean = true
        set(value) {
            if (field == value) return
            val anchor = viewportAnchor()
            field = value
            gutterRenderer.isVisible = value
            updateMetrics()
            clampScroll()
            anchor?.let(::restoreViewport)
            invalidate()
        }

    var highlightCurrentLine: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    private val cues = CanvasCues(this)
    internal var onPinchZoom: ((Float) -> Unit)? = null
    internal var csvFile = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    internal var wrappedLines = WrappedLines.AUTOMATIC
        set(value) {
            field = value
            invalidate()
        }
    internal var indentGuides = false
        set(value) {
            field = value
            invalidate()
        }
    internal var highlightTrailingSpaces = false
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
            if (field == value) return
            val anchor = viewportAnchor()
            field = value
            if (value) {
                scrollXOffset = 0f
                recomputeWrapLayout()
            } else {
                cancelResize()
                wrapLayout = null
            }
            clampScroll()
            anchor?.let(::restoreViewport)
            invalidate()
        }

    var tabWidth: Int = 4
    internal var smartTab = false
    internal var smartBackspace = false
    internal var autoIndent = false
    internal var continueLists = false
    internal var closeBrackets = false
    internal var closeQuotes = false
    internal var smartLists = false
    internal var outdentBlank = false
    internal var alignContinuation = false
    internal var deletePairs = false
    internal var surroundSelection = false
    internal var alignClosing = false
    var useSpacesForTab: Boolean = true

    var fontFamily: String = "Monospace"
        set(value) {
            if (field == value) return
            val anchor = viewportAnchor()
            field = value
            val tf = when (value.lowercase()) {
                "sans-serif", "sans_serif", "sans" -> Typeface.SANS_SERIF
                "serif" -> Typeface.SERIF
                else -> Typeface.MONOSPACE
            }
            textPaint.typeface = tf
            whitespacePaint.typeface = tf
            placeholderPaint.typeface = tf
            for (paint in tokenPaints) {
                paint.typeface = tf
            }
            updateMetrics()
            anchor?.let(::restoreViewport)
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

    private fun applyTheme(t: xyz.kalalokia.texto.theme.EditorTheme) {
        backgroundPaint.color = t.backgroundColor
        textPaint.color = t.textColor
        placeholderPaint.color = t.textMuted
        cursorPaint.color = t.cursorColor
        selectionPaint.color = t.selectionColor
        selectionHandlePaint.color = t.accent
        currentLineHighlightPaint.color = t.currentLineHighlightColor
        whitespacePaint.color = t.whitespaceColor
        composingPaint.color = t.accent
        gutterRenderer.applyTheme(t)
        for (tokenType in DocumentWrapper.TokenType.entries) {
            tokenPaints[tokenType.id].color = t.getColorForToken(tokenType)
            tokenPaints[tokenType.id].textSize = textPaint.textSize
        }
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        color = theme.textColor
    }

    private val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        color = theme.textMuted
    }

    private val backgroundPaint = Paint().apply {
        color = theme.backgroundColor
        style = Paint.Style.FILL
    }

    private val cursorPaint = Paint().apply {
        color = theme.cursorColor
        strokeWidth = 4f
        style = Paint.Style.STROKE
    }

    private val jumpHighlight = Paint()

    private val selectionPaint = Paint().apply {
        color = theme.selectionColor
        style = Paint.Style.FILL
    }

    private val selectionHandlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.accent
        style = Paint.Style.FILL
    }

    private val composingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.accent
        strokeWidth = 3f
        style = Paint.Style.STROKE
    }

    private val searchMatchPaint = Paint().apply {
        color = "#4DFFB74D".toColorInt()
        style = Paint.Style.FILL
    }

    private val activeSearchMatchPaint = Paint().apply {
        color = "#FFFFB74D".toColorInt()
        style = Paint.Style.FILL
    }

    private val activeSearchMatchBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = "#FFA000".toColorInt()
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

    private var lastLongPressX: Float = -1f
    private var lastLongPressY: Float = -1f
    internal val emptyHint: String?
        get() = if (canEdit && document?.getUtf16Length() == 0) resources.getString(R.string.empty_hint) else null

    private val scroller = OverScroller(context)

    var lineHeight: Float = 0f
        private set
    var textBaselineOffset: Float = 0f
        private set
    var charWidth: Float = 0f
        private set

    var scrollXOffset: Float = 0f
    var scrollYOffset: Float = 0f

    private var pendingViewport: ViewportAnchor? = null

    internal fun viewportAnchor(): ViewportAnchor? {
        pendingViewport?.let { return it }
        if (width == 0 || height == 0 || lineHeight <= 0f || charWidth <= 0f) return null
        val raw = scrollYOffset / lineHeight
        // A round trip through Float pixels can land just below an exact row.
        val nearest = kotlin.math.round(raw)
        val row = if (nearest * lineHeight == scrollYOffset) nearest else raw
        val layout = wrapLayout
        val (line, subRow) = layout?.getLogicalLineForVisualRow(row.toInt()) ?: (row.toInt() to 0)
        val column = if (layout == null) scrollXOffset / charWidth else subRow * layout.maxCols.toFloat()
        return ViewportAnchor(line, column, row - row.toInt())
    }

    internal fun rowFor(anchor: ViewportAnchor): Float {
        val layout = wrapLayout
        val line = anchor.line.coerceIn(0, ((validDocument?.getLineCount() ?: 1) - 1).coerceAtLeast(0))
        val row = if (layout == null || layout.lineRowCounts.isEmpty()) line else {
            val sub = (anchor.column / layout.maxCols).toInt()
            layout.getVisualRowForLogicalLine(line, sub.coerceIn(0, layout.lineRowCounts[line] - 1))
        }
        return row + anchor.rowFraction
    }

    internal fun restoreViewport(anchor: ViewportAnchor) {
        if (width == 0 || height == 0) {
            pendingViewport = anchor
            return
        }
        pendingViewport = null
        val x = if (wordWrap) 0f else anchor.column * charWidth
        restoreOffsets(x, rowFor(anchor) * lineHeight)
    }

    private fun restoreOffsets(x: Float, y: Float) {
        // Before the first draw the visible lines have not yet supplied a width.
        if (!wordWrap && x > 0f) maxContentWidth = max(maxContentWidth, x + width - gutterRenderer.gutterWidth)
        setScrollOffsets(x, y)
    }

    internal fun bindPosition(start: Int, end: Int, anchor: ViewportAnchor?, x: Float, y: Float) {
        selectionManager.setSelection(start, end, validDocument?.getUtf16Length() ?: 0)
        if (anchor == null) restoreOffsets(x, y) else restoreViewport(anchor)
        notifySelectionChanged()
        restartInputIfEditable()
    }

    internal fun restartInputIfEditable() {
        if (isFocused && canEdit) {
            invalidateInputSession()
            context.getSystemService(InputMethodManager::class.java)?.restartInput(this)
        }
    }

    fun setScrollOffsets(x: Float, y: Float) {
        scrollXOffset = if (wordWrap) 0f else x.coerceAtLeast(0f)
        scrollYOffset = y.coerceAtLeast(0f)
        clampScroll()
        invalidate()
    }

    fun scrollToMatch(match: DocumentWrapper.Match) {
        val from = viewportAnchor()
        stopFling()
        currentInputConnection?.finishComposingText()
        val doc = document ?: return
        centerMatch(match)
        selectionManager.setSelection(match.startUtf16, match.endUtf16, doc.getUtf16Length())
        notifySelectionChanged()
        clampScroll()
        navigation.jumped(from)
        invalidate()
    }

    private fun centerMatch(match: DocumentWrapper.Match) {
        val (matchX, matchY) = getCoordinatesForOffset(match.startUtf16)

        // Center match vertically in view
        val matchCenterY = matchY + (lineHeight / 2)
        scrollYOffset = (matchCenterY - (height / 2)).coerceIn(0f, getMaxScrollY())

        if (wordWrap) {
            scrollXOffset = 0f
        } else {
            val visibleAreaWidth = width - gutterRenderer.gutterWidth - dpToPx(textPaddingLeftDp)
            if (matchX < scrollXOffset || matchX > scrollXOffset + visibleAreaWidth) {
                maxContentWidth = max(maxContentWidth, matchX + charWidth)
                scrollXOffset = (matchX - (visibleAreaWidth / 2)).coerceIn(0f, getMaxScrollX())
            }
        }
    }

    private val selectedMatch: DocumentWrapper.Match?
        get() = searchMatches.getOrNull(activeSearchMatchIndex)?.takeIf {
            it.startUtf16 == selectionManager.minOffset && it.endUtf16 == selectionManager.maxOffset
        }

    fun gotoLine(targetLine1Based: Int, targetCol1Based: Int = 1) {
        if (targetLine1Based < 1 || targetCol1Based < 1) return
        val offset = validDocument?.displayOffset(targetLine1Based - 1, targetCol1Based - 1) ?: return
        commitJump(offset)
    }

    internal var jumpPreview: Int? = null
        private set

    internal fun previewJump(offset: Int?) {
        jumpPreview = offset
        if (offset != null) centerJump(offset)
        invalidate()
    }

    private fun centerJump(offset: Int) {
        scroller.forceFinished(true)
        val (x, y) = getCoordinatesForOffset(offset)
        val area = width - gutterRenderer.gutterWidth - dpToPx(textPaddingLeftDp)
        if (!wordWrap) maxContentWidth = max(maxContentWidth, x + charWidth)
        setScrollOffsets(if (wordWrap) 0f else x - area / 2, y - (height - lineHeight) / 2)
    }

    internal fun commitJump(offset: Int, from: ViewportAnchor? = viewportAnchor()) {
        val doc = validDocument ?: return
        currentInputConnection?.finishComposingText()
        selectionManager.setCursor(offset, doc.getUtf16Length())
        centerJump(offset)
        navigation.jumped(from)
        notifySelectionChanged()
        restartInputIfEditable()
    }

    private var maxContentWidth: Float = 0f

    // Cursor blink logic
    private var isCursorVisible: Boolean = true
    private val blinkHandler = Handler(Looper.getMainLooper())
    // This handler only posts cursor callbacks (message code zero).
    internal val hasPendingCursorBlink get() = blinkHandler.hasMessages(0)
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
            val oldScrollY = scrollYOffset
            val newSp = fontSizeSp * detector.scaleFactor
            fontSizeSp = newSp
            onPinchZoom?.invoke(fontSizeSp)

            if (!wordWrap && oldLineHeight > 0f && lineHeight > 0f) {
                val focusY = detector.focusY
                val lineUnderFocus = (oldScrollY + focusY) / oldLineHeight
                scrollYOffset = (lineUnderFocus * lineHeight) - focusY
                clampScroll()
            }
            return true
        }
    })

    private var pendingTapGeneration: Long? = null
    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            if (!scroller.isFinished) {
                scroller.forceFinished(true)
            }
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (tapCount >= 2) return true
            requestFocus()
            currentInputConnection?.finishComposingText()
            val doc = validDocument ?: return true

            // Convert tap (x, y) to text offset
            val tapY = e.y + scrollYOffset
            val textStartX = gutterRenderer.gutterWidth + dpToPx(textPaddingLeftDp)
            val tapX = e.x - textStartX + scrollXOffset

            val offset = findOffsetAtTouch(tapX, tapY)
            val isTapOnCurrentCursor = (!selectionManager.hasSelection &&
                    offset == selectionManager.cursorOffset &&
                    actionMode == null)

            selectionManager.setCursor(offset, doc.getUtf16Length())

            if (isTapOnCurrentCursor) {
                showCursorActionMode()
            } else {
                hideSelectionActionMode()
            }

            if (canEdit) {
                // A second tap selects a word. Wait for confirmation before
                // opening a hidden keyboard where text can be selected.
                if (doc.getUtf16Length() == 0) showKeyboard()
                else pendingTapGeneration = doc.generation
                startCursorBlink()
            }
            notifySelectionChanged()
            invalidate()
            return true
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            val generation = pendingTapGeneration ?: return false
            pendingTapGeneration = null
            if (generation == validDocument?.generation && canEdit && isFocused &&
                !selectionManager.hasSelection) showKeyboard()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            currentInputConnection?.finishComposingText()
            val doc = validDocument ?: return false
            val tapY = e.y + scrollYOffset
            val textStartX = gutterRenderer.gutterWidth + dpToPx(textPaddingLeftDp)
            val tapX = e.x - textStartX + scrollXOffset
            val offset = findOffsetAtTouch(tapX, tapY)
            selectWordAt(offset)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            currentInputConnection?.finishComposingText()
            val doc = validDocument ?: return
            lastLongPressX = e.x
            lastLongPressY = e.y
            val tapY = e.y + scrollYOffset
            val textStartX = gutterRenderer.gutterWidth + dpToPx(textPaddingLeftDp)
            val tapX = e.x - textStartX + scrollXOffset
            val offset = findOffsetAtTouch(tapX, tapY)

            val (wStart, wEnd) = selectionWord(doc, offset)
            if (wStart < wEnd) {
                selectionManager.setSelection(wStart, wEnd, doc.getUtf16Length())
                selectionDrag.longPress(e, wStart, wEnd)
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showSelectionActionMode()
            } else {
                selectionManager.setCursor(offset, doc.getUtf16Length())
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                if (doc.getUtf16Length() == 0) {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val hasClip = clipboard?.hasPrimaryClip() == true &&
                            (clipboard.primaryClip?.itemCount ?: 0) > 0 &&
                            !clipboard.primaryClip?.getItemAt(0)?.text.isNullOrEmpty()
                    if (hasClip && isEditable && !doc.isReadOnly()) {
                        showCursorActionMode()
                    }
                } else {
                    showCursorActionMode()
                }
            }
            notifySelectionChanged()
            invalidate()
        }

        override fun onScroll(
            e1: MotionEvent?,
            e2: MotionEvent,
            distanceX: Float,
            distanceY: Float
        ): Boolean {
            tapCount = 0
            if (scaleDetector.isInProgress) return false

            scrollXOffset += distanceX
            scrollYOffset += distanceY
            clampScroll()
            onViewportChanged?.invoke()
            invalidate()
            return true
        }

        override fun onFling(
            e1: MotionEvent?,
            e2: MotionEvent,
            velocityX: Float,
            velocityY: Float
        ): Boolean {
            tapCount = 0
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
        placeholderPaint.textSize = fontSizePx
        whitespacePaint.textSize = fontSizePx
        for (paint in tokenPaints) {
            paint.textSize = fontSizePx
        }

        val fontMetrics = textPaint.fontMetrics
        lineHeight = (fontMetrics.descent - fontMetrics.ascent) * lineHeightMultiplier
        textBaselineOffset = -fontMetrics.ascent

        charWidth = textPaint.measureText("M")

        val totalLines = validDocument?.getLineCount() ?: 1
        lastRecordedLineCount = totalLines
        gutterRenderer.updateMetrics(totalLines, fontSizePx)

        if (wordWrap && width > 0) {
            recomputeWrapLayout()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        selectionDrag.finish(false)
        navigation.cancel()
        val anchor = pendingViewport ?: if (oldw > 0 && w != oldw) viewportAnchor() else null
        if (wordWrap && w != oldw) recomputeWrapLayout()
        if (anchor != null) restoreViewport(anchor) else clampScroll()
        jumpPreview?.let(::centerJump)
        if (w > 0 && h > 0 && (w != oldw || h < oldh)) selectedMatch?.let(::centerMatch)
        // Keep a visible caret above a newly opened keyboard, but never jump to an offscreen caret.
        if (oldw == w && h < oldh && isFocused && canEdit) {
            val y = getCoordinatesForOffset(selectionManager.cursorOffset).second - scrollYOffset
            if (y >= 0 && y < oldh && y + lineHeight > h) ensureCursorVisible()
        }
    }

    internal fun getMaxScrollY(): Float {
        val totalRows = totalVisualRows
        val bottomPadding = height * 0.33f
        return ViewportMath.computeMaxScrollY(totalRows, lineHeight, height.toFloat()) + bottomPadding
    }

    internal fun getMaxScrollX(): Float {
        if (wordWrap) return 0f
        val textAreaWidth = max(0f, width - gutterRenderer.gutterWidth)
        return max(0f, maxContentWidth - textAreaWidth + (charWidth * 4))
    }

    private fun clampScroll() {
        scrollYOffset = scrollYOffset.coerceIn(0f, max(0f, getMaxScrollY()))
        if (wordWrap) {
            scrollXOffset = 0f
        } else {
            scrollXOffset = scrollXOffset.coerceIn(0f, max(0f, getMaxScrollX()))
        }
    }

    override fun computeScroll() {
        super.computeScroll()
        if (scroller.computeScrollOffset()) {
            scrollXOffset = scroller.currX.toFloat()
            scrollYOffset = scroller.currY.toFloat()
            clampScroll()
            onViewportChanged?.invoke()
            postInvalidateOnAnimation()
        }
    }

    private var pinching = false

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            pinching = false
            pendingTapGeneration = null
        }
        var handled = scaleDetector.onTouchEvent(event)
        if (!pinching && (event.pointerCount > 1 || scaleDetector.isInProgress)) {
            navigation.cancel()
            pinching = true
            tapCount = 0
            cancelGutterHold()
            selectionDrag.finish(false)
            val cancel = MotionEvent.obtain(event)
            cancel.action = MotionEvent.ACTION_CANCEL
            gestureDetector.onTouchEvent(cancel)
            cancel.recycle()
        }
        if (pinching) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            return true
        }

        if (selectionDrag.touch(event)) return true
        if (navigation.touch(event)) return true
        val doc = document
        val inGutter = showLineNumbers && gutterRenderer.gutterWidth > 0f && event.x <= gutterRenderer.gutterWidth && doc != null

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (inGutter) {
                    scroller.forceFinished(true)
                    isGutterTouch = true
                    gutterHeld = false
                    gutterTouchStartX = event.x
                    gutterRevision = doc.getRevision()
                    postDelayed(holdGutter, ViewConfiguration.getLongPressTimeout().toLong())
                    gutterTouchStartY = event.y
                    val touchY = event.y + scrollYOffset
                    val visualRow = (touchY / lineHeight).toInt().coerceIn(0, totalVisualRows - 1)
                    gutterTouchStartLine = if (wordWrap && wrapLayout != null) {
                        wrapLayout!!.getLogicalLineForVisualRow(visualRow).first
                    } else {
                        visualRow.coerceIn(0, doc.getLineCount().coerceAtLeast(1) - 1)
                    }
                    gutterTouchCurrentLine = gutterTouchStartLine
                    gutterDragged = false
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }

                val now = System.currentTimeMillis()
                val doubleTapTimeout = ViewConfiguration.getDoubleTapTimeout().toLong()
                val repeatTap = now - lastTapTime <= doubleTapTimeout &&
                    hypot(event.x - lastTapX, event.y - lastTapY) <= dpToPx(24f)
                if (!repeatTap && selectionDrag.down(event)) {
                    tapCount = 0
                    return true
                }
                if (doc != null) navigation.down(event)
            }

            MotionEvent.ACTION_MOVE -> {
                if (isGutterTouch && doc != null) {
                    val touchSlop = dpToPx(8f)
                    if (gutterHeld) return true
                    val distY = abs(event.y - gutterTouchStartY)
                    if (abs(event.x - gutterTouchStartX) > touchSlop) removeCallbacks(holdGutter)
                    if (distY > touchSlop) {
                        removeCallbacks(holdGutter)
                        gutterDragged = true
                    }
                    if (gutterDragged) {
                        val touchY = event.y + scrollYOffset
                        val visualRow = (touchY / lineHeight).toInt().coerceIn(0, totalVisualRows - 1)
                        val curLine = if (wordWrap && wrapLayout != null) {
                            wrapLayout!!.getLogicalLineForVisualRow(visualRow).first
                        } else {
                            visualRow.coerceIn(0, doc.getLineCount().coerceAtLeast(1) - 1)
                        }
                        if (curLine != gutterTouchCurrentLine) {
                            gutterTouchCurrentLine = curLine
                            val minLine = min(gutterTouchStartLine, gutterTouchCurrentLine)
                            val maxLine = max(gutterTouchStartLine, gutterTouchCurrentLine)
                            val totalLines = doc.getLineCount().coerceAtLeast(1)
                            val startOffset = doc.lineColToOffset(minLine, 0)
                            val endOffset = if (maxLine < totalLines - 1) doc.lineColToOffset(maxLine + 1, 0) else doc.getUtf16Length()
                            selectionManager.setSelection(startOffset, endOffset, doc.getUtf16Length())
                            notifySelectionChanged()
                            invalidate()
                        }
                    }
                    return true
                }

            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isGutterTouch && doc != null) {
                    cancelGutterHold()
                    if (gutterHeld || event.actionMasked == MotionEvent.ACTION_CANCEL || gutterRevision != doc.getRevision()) return true
                    if (gutterDragged) {
                        if (selectionManager.hasSelection) {
                            showSelectionActionMode()
                        }
                    } else {
                        // Quick selection gestures: Tap line number in gutter -> select line; tap again -> deselect
                        val line = gutterTouchStartLine
                        val lineStart = doc.lineColToOffset(line, 0)
                        val lineEnd = if (line < doc.getLineCount() - 1) doc.lineColToOffset(line + 1, 0) else doc.getUtf16Length()

                        if (selectionManager.hasSelection &&
                            selectionManager.minOffset == lineStart &&
                            selectionManager.maxOffset == lineEnd) {
                            clearSelection()
                        } else {
                            selectLine(line)
                        }
                    }
                    notifySelectionChanged()
                    invalidate()
                    return true
                }

                if (event.actionMasked == MotionEvent.ACTION_UP && doc != null) {
                    val now = System.currentTimeMillis()
                    val doubleTapTimeout = ViewConfiguration.getDoubleTapTimeout().toLong()
                    val tapSlop = dpToPx(24f)

                    if (now - lastTapTime <= doubleTapTimeout &&
                        hypot((event.x - lastTapX).toDouble(), (event.y - lastTapY).toDouble()) <= tapSlop) {
                        tapCount++
                    } else {
                        tapCount = 1
                    }
                    lastTapTime = now
                    lastTapX = event.x
                    lastTapY = event.y

                    if (tapCount == 2) {
                        // Double tap: select word
                        val tapY = event.y + scrollYOffset
                        val textStartX = gutterRenderer.gutterWidth + dpToPx(textPaddingLeftDp)
                        val tapX = event.x - textStartX + scrollXOffset
                        val offset = findOffsetAtTouch(tapX, tapY)
                        selectWordAt(offset)
                    } else if (tapCount >= 3) {
                        // Triple tap: select line
                        val tapY = event.y + scrollYOffset
                        val visualRow = (tapY / lineHeight).toInt().coerceIn(0, totalVisualRows - 1)
                        val lineIdx = if (wordWrap && wrapLayout != null) {
                            wrapLayout!!.getLogicalLineForVisualRow(visualRow).first
                        } else {
                            visualRow.coerceIn(0, doc.getLineCount().coerceAtLeast(1) - 1)
                        }
                        selectLine(lineIdx)
                    }
                }
            }
        }

        handled = gestureDetector.onTouchEvent(event) || handled
        if (event.actionMasked == MotionEvent.ACTION_UP && tapCount >= 3) {
            tapCount = 0
        }
        return handled || super.onTouchEvent(event)
    }

    // Accessibility action indices refer to the last published node, not the
    // full document. Reject actions after edits, tab changes or caret moves.
    private data class PublishedWindow(
        val generation: Long, val revision: Long, val anchor: Int, val caret: Int,
        val window: TextWindow
    )

    private var publishedWindow: PublishedWindow? = null

    private fun accessibilityWindow(doc: DocumentWrapper): TextWindow? {
        val selection = selectionManager
        // A huge selection cannot be represented in one node. Show its active
        // end and retain the full absolute selection in the node extras.
        val start = if (selection.length > TextWindow.LIMIT) selection.end else selection.start
        return TextWindow.read(doc, start, selection.end)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        publishedWindow = null
        val doc = validDocument ?: return
        val window = accessibilityWindow(doc) ?: return
        info.className = if (canEdit) "android.widget.EditText" else "android.widget.TextView"
        info.isEditable = canEdit
        info.isMultiLine = true
        info.text = window.text
        info.setTextSelection(window.start, window.end)
        info.extras.putInt("xyz.kalalokia.texto.windowOffset", window.offset)
        info.extras.putInt("xyz.kalalokia.texto.selectionStart", selectionManager.start)
        info.extras.putInt("xyz.kalalokia.texto.selectionEnd", selectionManager.end)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_SELECTION)
        publishedWindow = PublishedWindow(
            doc.generation, doc.getRevision(), selectionManager.start, selectionManager.end, window
        )
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (action != AccessibilityNodeInfo.ACTION_SET_SELECTION) {
            return super.performAccessibilityAction(action, arguments)
        }
        val doc = validDocument ?: return false
        val published = publishedWindow ?: return false
        if (doc.generation != published.generation || doc.getRevision() != published.revision ||
            selectionManager.start != published.anchor || selectionManager.end != published.caret
        ) return false
        val window = published.window
        val start = arguments?.getInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, -1) ?: -1
        val end = arguments?.getInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, -1) ?: -1
        fun valid(index: Int) = index in 0..window.text.length &&
            window.text.getOrNull(index)?.isLowSurrogate() != true
        if (!valid(start) || !valid(end)) return false
        selectionManager.setSelection(window.offset + start, window.offset + end, doc.getUtf16Length())
        onTextOrSelectionChanged()
        return true
    }

    override fun onInitializeAccessibilityEvent(event: AccessibilityEvent) {
        super.onInitializeAccessibilityEvent(event)
        if (event.eventType != AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) return
        val doc = validDocument ?: return
        val window = accessibilityWindow(doc) ?: return
        event.fromIndex = window.start
        event.toIndex = window.end
        event.itemCount = window.text.length
        event.text.add(window.text)
    }

    override fun onCheckIsTextEditor(): Boolean = canEdit

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        if (!canEdit) return null
        // Android may create multiple candidates on focus gain and bind an earlier
        // one. Only a binding change or explicit restart retires the whole session.
        outAttrs.initialSelStart = selectionManager.start
        outAttrs.initialSelEnd = selectionManager.end

        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE

        if (Build.VERSION.SDK_INT >= 30) {
            validDocument?.let { doc ->
                TextWindow.read(doc, selectionManager.start, selectionManager.end)?.let {
                    outAttrs.setInitialSurroundingSubText(it.text, it.offset)
                }
            }
        }
        val ic = InputConnectionImpl(this, selectionManager)
        currentInputConnection = ic
        return ic
    }

    internal fun connectionClosed(connection: InputConnectionImpl) {
        if (currentInputConnection === connection) currentInputConnection = null
    }

    internal fun onComposingRegionChanged(connection: InputConnectionImpl) {
        currentInputConnection = connection
        notifySelectionChanged()
        invalidate()
    }

    fun updateCursorAnchorInfo() {
        val doc = document ?: return
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        val builder = CursorAnchorInfo.Builder()
        builder.setSelectionRange(selectionManager.start, selectionManager.end)
        currentInputConnection?.takeIf { it.hasComposingText }?.let { ic ->
            val length = ic.composingEnd - ic.composingStart
            if (length <= TextWindow.LIMIT && ic.composingEnd <= doc.getUtf16Length()) {
                builder.setComposingText(ic.composingStart, doc.getTextSlice(ic.composingStart, length))
            }
        }
        val cursorOffset = selectionManager.cursorOffset
        val (cursorXRel, cursorYRel) = getCoordinatesForOffset(cursorOffset)
        val textStartX = gutterRenderer.gutterWidth + dpToPx(textPaddingLeftDp) - scrollXOffset
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val matrix = android.graphics.Matrix()
        matrix.postTranslate(loc[0].toFloat(), loc[1].toFloat())
        builder.setMatrix(matrix)

        val localX = textStartX + cursorXRel
        val localY = cursorYRel - scrollYOffset
        builder.setInsertionMarkerLocation(
            localX,
            localY,
            localY,
            localY + lineHeight,
            CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION
        )
        imm.updateCursorAnchorInfo(this, builder.build())
    }

    internal fun onEndingsConverted(previousRevision: Long) {
        // Only delimiters changed. Visible content and visual rows are identical.
        if (wrapRevision == previousRevision && wrapLayout != null) {
            wrapRevision = validDocument?.getRevision() ?: -1L
        }
        onTextOrSelectionChanged()
        restartInputIfEditable()
    }

    fun onTextOrSelectionChanged() {
        val doc = document
        if (doc != null) {
            selectionManager.clampTo(doc.getUtf16Length())
        }

        val revision = validDocument?.getRevision() ?: -1L
        val changed = revision != notifiedRevision
        if (changed) {
            // Typing over a selection or past a cursor menu invalidates its actions.
            if (!selectionManager.hasSelection) hideSelectionActionMode()
            selectionDrag.finish(false)
            navigation.onRevisionChanged()
            notifiedRevision = revision
            val lines = validDocument?.getLineCount() ?: 1
            if (lines != lastRecordedLineCount) {
                if (lines.toString().length != lastRecordedLineCount.toString().length) {
                    gutterRenderer.updateMetrics(lines, textPaint.textSize)
                }
                lastRecordedLineCount = lines
            }
            if (wordWrap) recomputeWrapLayout()
        }
        ensureCursorVisible()
        notifySelectionChanged()
        if (changed) onDocumentModifiedListener?.invoke()
        startCursorBlink()
        invalidate()
    }

    internal fun notifySelectionChanged() {
        preferredColumn = null
        val doc = document ?: return
        val (line, col) = doc.offsetToLineCol(selectionManager.cursorOffset)
        onSelectionChangedListener?.invoke(line, col, selectionManager.length)

        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        val selStart = selectionManager.start
        val selEnd = selectionManager.end
        val candStart = currentInputConnection?.composingStart ?: -1
        val candEnd = currentInputConnection?.composingEnd ?: -1
        imm?.updateSelection(this, selStart, selEnd, candStart, candEnd)
        if (context.getSystemService(AccessibilityManager::class.java)?.isEnabled == true) {
            sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED)
        }
    }

    private fun findWordBoundaries(
        doc: DocumentWrapper,
        offset: Int,
        preferPrecedingWordForTap: Boolean = false
    ): Pair<Int, Int> {
        val totalLen = doc.getUtf16Length()
        if (totalLen == 0) return Pair(0, 0)
        val clampedOffset = offset.coerceIn(0, totalLen - 1)
        val (lineIdx, rawCol) = doc.offsetToLineCol(clampedOffset)
        // Scan adjacent chunks only when a word actually spans a window.
        val chunk = 1024
        var window = doc.lineWindows(lineIdx, 1, (rawCol - 1).coerceAtLeast(0), chunk)
        val length = window.length(0)
        val lineStartOffset = doc.lineColToOffset(lineIdx, 0)
        if (length == 0 || rawCol >= length) return lineStartOffset to lineStartOffset + length

        fun charAt(column: Int): Char {
            if (column - window.origin(0) !in window.text[0].indices) {
                val from = if (column < window.origin(0)) (column - chunk + 2).coerceAtLeast(0) else column
                window = doc.lineWindows(lineIdx, 1, from, chunk)
            }
            return window.text[0][column - window.origin(0)]
        }

        fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '_'

        // If tap is on non-word (e.g. whitespace right after a word), inspect preceding character only when tapping
        var col = rawCol
        if (preferPrecedingWordForTap && !isWordChar(charAt(col)) && col > 0 && isWordChar(charAt(col - 1))) {
            col--
        }

        val targetChar = charAt(col)
        val targetIsWord = isWordChar(targetChar)
        val targetIsWhitespace = targetChar.isWhitespace()

        var startCol = col
        while (startCol > 0) {
            val prevChar = charAt(startCol - 1)
            if (targetIsWord && isWordChar(prevChar)) {
                startCol--
            } else if (targetIsWhitespace && prevChar.isWhitespace()) {
                startCol--
            } else {
                break
            }
        }

        var endCol = col
        while (endCol < length) {
            val curChar = charAt(endCol)
            if (targetIsWord && isWordChar(curChar)) {
                endCol++
            } else if (targetIsWhitespace && curChar.isWhitespace()) {
                endCol++
            } else {
                if (!targetIsWord && !targetIsWhitespace && endCol == col) {
                    endCol++
                }
                break
            }
        }

        return Pair(lineStartOffset + startCol, lineStartOffset + endCol)
    }

    private fun selectionWord(doc: DocumentWrapper, offset: Int): Pair<Int, Int> {
        val (start, end) = findWordBoundaries(doc, offset, preferPrecedingWordForTap = true)
        return characterBoundary(doc, start, false) to characterBoundary(doc, end, true)
    }

    fun selectWordAt(offset: Int) {
        val doc = document ?: return
        val (wStart, wEnd) = selectionWord(doc, offset)
        if (wStart < wEnd) {
            selectionManager.setSelection(wStart, wEnd, doc.getUtf16Length())
            notifySelectionChanged()
            invalidate()
            showSelectionActionMode()
        }
    }

    fun selectLine(targetLine: Int? = null) {
        val doc = document ?: return
        val totalLines = doc.getLineCount().coerceAtLeast(1)

        if (targetLine != null) {
            val line = targetLine.coerceIn(0, totalLines - 1)
            val start = doc.lineColToOffset(line, 0)
            val end = if (line < totalLines - 1) doc.lineColToOffset(line + 1, 0) else doc.getUtf16Length()
            selectionManager.setSelection(start, end, doc.getUtf16Length())
        } else if (!selectionManager.hasSelection) {
            val (line, _) = doc.offsetToLineCol(selectionManager.cursorOffset)
            val clampedLine = line.coerceIn(0, totalLines - 1)
            val start = doc.lineColToOffset(clampedLine, 0)
            val end = if (clampedLine < totalLines - 1) doc.lineColToOffset(clampedLine + 1, 0) else doc.getUtf16Length()
            selectionManager.setSelection(start, end, doc.getUtf16Length())
        } else {
            val minOff = selectionManager.minOffset
            val maxOff = selectionManager.maxOffset
            val sLine = doc.offsetToLineCol(minOff).first
            // A selection ends just before its exclusive upper bound.
            val targetEndLine = doc.offsetToLineCol(maxOff - 1).first

            val start = doc.lineColToOffset(sLine.coerceIn(0, totalLines - 1), 0)
            val end = if (targetEndLine < totalLines - 1) {
                doc.lineColToOffset(targetEndLine + 1, 0)
            } else {
                doc.getUtf16Length()
            }
            selectionManager.setSelection(start, end, doc.getUtf16Length())
        }

        notifySelectionChanged()
        invalidate()
        showSelectionActionMode()
    }

    fun showSelectionActionMode() {
        showActionMode()
    }

    fun showCursorActionMode() {
        showActionMode()
    }

    private fun showActionMode() {
        // Gesture callbacks may arrive after the host has paused.
        if (!isAttachedToWindow) return
        val state = findViewTreeLifecycleOwner()?.lifecycle?.currentState
        if (state != null && !state.isAtLeast(Lifecycle.State.RESUMED)) return
        if (actionMode != null) {
            actionMode?.invalidate()
            return
        }
        actionMode = startActionMode(createActionModeCallback(), ActionMode.TYPE_FLOATING)
    }

    private fun createActionModeCallback(): ActionMode.Callback2 {
        return object : ActionMode.Callback2() {
            private var menuStart = 0
            private var menuEnd = 0
            private var menuRevision = -1L

            override fun onCreateActionMode(mode: ActionMode?, menu: Menu?): Boolean {
                if (mode == null || menu == null) return false
                mode.title = null
                populateMenu(menu)
                return true
            }

            override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?): Boolean {
                if (menu == null) return false
                menu.clear()
                populateMenu(menu)
                return true
            }

            private fun populateMenu(menu: Menu) {
                menuStart = selectionManager.start
                menuEnd = selectionManager.end
                menuRevision = validDocument?.getRevision() ?: -1L
                val hasSelection = selectionManager.hasSelection
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val hasClip = clipboard?.hasPrimaryClip() == true

                if (hasSelection) {
                    // Spec Section 18 Selection toolbar priority: Cut, Copy, Paste, Select all, Select line
                    var order = 1
                    if (canEdit) {
                        menu.add(Menu.NONE, ID_CUT, order++, "Cut")
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS or MenuItem.SHOW_AS_ACTION_WITH_TEXT)
                    }
                    menu.add(Menu.NONE, ID_COPY, order++, "Copy")
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS or MenuItem.SHOW_AS_ACTION_WITH_TEXT)
                    if (canEdit && hasClip) {
                        menu.add(Menu.NONE, ID_PASTE, order++, "Paste")
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS or MenuItem.SHOW_AS_ACTION_WITH_TEXT)
                    }
                    menu.add(Menu.NONE, ID_SELECT_ALL, order++, "Select all")
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM or MenuItem.SHOW_AS_ACTION_WITH_TEXT)
                    menu.add(Menu.NONE, ID_SELECT_LINE, order++, "Select line")
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM or MenuItem.SHOW_AS_ACTION_WITH_TEXT)
                } else {
                    // Spec Section 18 Cursor toolbar priority: Paste, Select line, Select all
                    val docLen = document?.getUtf16Length() ?: 0
                    var order = 1
                    if (canEdit && hasClip) {
                        menu.add(Menu.NONE, ID_PASTE, order++, "Paste")
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS or MenuItem.SHOW_AS_ACTION_WITH_TEXT)
                    }
                    if (docLen > 0) {
                        menu.add(Menu.NONE, ID_SELECT_LINE, order++, "Select line")
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM or MenuItem.SHOW_AS_ACTION_WITH_TEXT)
                        menu.add(Menu.NONE, ID_SELECT_ALL, order++, "Select all")
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM or MenuItem.SHOW_AS_ACTION_WITH_TEXT)
                    }
                }
            }

            override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?): Boolean {
                // A dismissed menu can still dispatch a command after the selection changes.
                if (mode == null || mode !== actionMode) return false
                if (menuStart != selectionManager.start || menuEnd != selectionManager.end ||
                    menuRevision != validDocument?.getRevision()) {
                    hideSelectionActionMode()
                    return false
                }
                when (item?.itemId) {
                    ID_CUT -> {
                        cutSelection()
                        hideSelectionActionMode()
                    }
                    ID_COPY -> {
                        copySelection()
                        hideSelectionActionMode()
                    }
                    ID_PASTE -> {
                        pasteFromClipboard()
                        hideSelectionActionMode()
                    }
                    ID_SELECT_ALL -> {
                        selectAll()
                        mode.invalidate()
                    }
                    ID_SELECT_LINE -> {
                        selectLine()
                        mode.invalidate()
                    }
                    else -> return false
                }
                return true
            }

            override fun onDestroyActionMode(mode: ActionMode?) {
                if (actionMode === mode) actionMode = null
            }

            override fun onGetContentRect(mode: ActionMode?, view: View?, outRect: Rect?) {
                val doc = document ?: return
                if (outRect == null) return
                val textStartX = gutterRenderer.gutterWidth + dpToPx(textPaddingLeftDp) - scrollXOffset
                val minWidth = dpToPx(24f)
                if (selectionManager.hasSelection) {
                    val (sXRel, sYRel) = getCoordinatesForOffset(selectionManager.minOffset)
                    val (eXRel, eYRel) = getCoordinatesForOffset(selectionManager.maxOffset)
                    val topY = sYRel - scrollYOffset
                    val bottomY = eYRel - scrollYOffset + lineHeight + dpToPx(18f)
                    val leftX = (textStartX + sXRel).coerceIn(0f, width.toFloat())
                    val rightX = (textStartX + eXRel).coerceIn(0f, width.toFloat())
                    val rectLeft = min(leftX, rightX)
                    val rectRight = max(rectLeft + minWidth, max(leftX, rightX))
                    outRect.set(
                        rectLeft.toInt(),
                        topY.toInt().coerceAtLeast(0),
                        rectRight.toInt().coerceAtMost(width),
                        bottomY.toInt().coerceAtMost(height)
                    )
                } else {
                    if (doc.getUtf16Length() == 0 && lastLongPressX >= 0f && lastLongPressY >= 0f) {
                        val pad = dpToPx(16f)
                        outRect.set(
                            (lastLongPressX - pad).toInt().coerceAtLeast(0),
                            (lastLongPressY - pad).toInt().coerceAtLeast(0),
                            (lastLongPressX + pad).toInt().coerceAtMost(width),
                            (lastLongPressY + pad).toInt().coerceAtMost(height)
                        )
                    } else {
                        val (cXRel, cYRel) = getCoordinatesForOffset(selectionManager.cursorOffset)
                        val topY = cYRel - scrollYOffset
                        val bottomY = topY + lineHeight
                        val cX = (textStartX + cXRel).coerceIn(0f, width.toFloat())
                        val pad = dpToPx(16f)
                        outRect.set(
                            (cX - pad).toInt().coerceAtLeast(0),
                            topY.toInt().coerceAtLeast(0),
                            (cX + pad).toInt().coerceAtMost(width),
                            bottomY.toInt().coerceAtMost(height)
                        )
                    }
                }
            }
        }
    }

    internal var onEditorShortcut: ((KeyEvent) -> Boolean)? = null

    override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
        // Some IMEs request a show on the modifier down alone. Android includes
        // held modifiers in each subsequent event even when we consume that down.
        if (isFocused && ViewCompat.getRootWindowInsets(this)?.isVisible(WindowInsetsCompat.Type.ime()) == false) {
            if (event.action == KeyEvent.ACTION_DOWN && onEditorShortcut?.invoke(event) == true) return true
            when (keyCode) {
                KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT,
                KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT,
                KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> return true
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END,
                KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN ->
                    return event.action == KeyEvent.ACTION_UP ||
                        (event.action == KeyEvent.ACTION_DOWN &&
                            moveByEvent(keyCode, event))
            }
        }
        return super.onKeyPreIme(keyCode, event)
    }

    private fun moveByEvent(keyCode: Int, event: KeyEvent): Boolean {
        val moved = moveByKey(keyCode, event.isCtrlPressed || isCtrlModifierActive(),
            event.isAltPressed || isAltModifierActive(), event.isShiftPressed || isShiftModifierActive())
        if (moved) consumeModifiers()
        return moved
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (event.isCtrlPressed && keyCode == KeyEvent.KEYCODE_L) {
            selectLine()
            return true
        }
        if (moveByEvent(keyCode, event)) return true
        if (canEdit && !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed &&
            currentInputConnection?.hasComposingText != true) {
            when (keyCode) {
                KeyEvent.KEYCODE_DEL -> if (trySmartBackspace()) return true
                KeyEvent.KEYCODE_ENTER -> if (tryTypingKey('\n', event.isShiftPressed)) return true
                else -> if (event.unicodeChar in 1..65535 && tryTypingKey(event.unicodeChar.toChar())) return true
            }
        }
        if (keyCode == KeyEvent.KEYCODE_ESCAPE && selectionManager.hasSelection) {
            moveTo(selectionManager.end, false)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    fun hideSelectionActionMode() {
        val previous = actionMode ?: return
        actionMode = null
        previous.finish()
    }

    internal fun copyToClipboard(text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = ClipData.newPlainText("text", text)
        clipboard?.setPrimaryClip(clip)
    }

    fun copySelection(): Boolean {
        val doc = document ?: return false
        if (!selectionManager.hasSelection) return false
        val text = doc.getTextSlice(selectionManager.minOffset, selectionManager.length)
        copyToClipboard(text)
        return true
    }

    fun cutSelection(): Boolean {
        val doc = document ?: return false
        if (!canEdit || !selectionManager.hasSelection) return false
        val start = selectionManager.minOffset
        val len = selectionManager.length
        val text = doc.getTextSlice(start, len)
        copyToClipboard(text)
        generatedClosers.delete(doc, start, len)
        selectionManager.setCursor(start, doc.getUtf16Length())
        hideSelectionActionMode()
        onTextOrSelectionChanged()
        return true
    }

    fun pasteFromClipboard(): Boolean {
        val doc = document ?: return false
        if (!canEdit) return false
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clipText = clipboard?.primaryClip?.getItemAt(0)?.text?.toString() ?: return false
        if (clipText.isEmpty()) return false

        if (selectionManager.hasSelection) {
            val start = selectionManager.minOffset
            val len = selectionManager.length
            generatedClosers.delete(doc, start, len)
            selectionManager.setCursor(start, doc.getUtf16Length())
        }

        val newCursor = generatedClosers.insert(doc, selectionManager.cursorOffset, clipText)
        selectionManager.setCursor(newCursor, doc.getUtf16Length())
        hideSelectionActionMode()
        onTextOrSelectionChanged()
        return true
    }

    fun selectAll() {
        val doc = document ?: return
        if (doc.getUtf16Length() == 0) return
        selectionManager.selectAll(doc.getUtf16Length())
        onTextOrSelectionChanged()
        showSelectionActionMode()
    }

    fun clearSelection() {
        selectionManager.clearSelection()
        hideSelectionActionMode()
        onTextOrSelectionChanged()
    }

    private fun ensureCursorVisible() {
        val doc = document ?: return
        val (cursorX, cursorY) = getCoordinatesForOffset(selectionManager.cursorOffset)

        // Scroll Y to keep cursor visible
        if (cursorY < scrollYOffset) {
            scrollYOffset = cursorY
        } else if (cursorY + lineHeight > scrollYOffset + height) {
            scrollYOffset = cursorY + lineHeight - height + (lineHeight * 2)
        }

        // Scroll X to keep cursor visible
        if (wordWrap) {
            scrollXOffset = 0f
        } else {
            val visibleAreaWidth = width - gutterRenderer.gutterWidth - dpToPx(textPaddingLeftDp)
            if (cursorX < scrollXOffset) {
                scrollXOffset = max(0f, cursorX - (charWidth * 2))
            } else if (cursorX > scrollXOffset + visibleAreaWidth) {
                scrollXOffset = cursorX - visibleAreaWidth + (charWidth * 4)
            }
        }

        clampScroll()
    }

    private val characterBreaks by lazy { android.icu.text.BreakIterator.getCharacterInstance() }

    // Horizontal hit testing, selection and scrolling use fixed UTF-16 cells.
    // A proportional run would otherwise shift each time its left edge is clipped.
    private fun drawColumns(canvas: Canvas, text: String, start: Int, end: Int,
                            x: Float, y: Float, paint: Paint) {
        // Keep directional runs together so Android can reorder and shape them.
        if (paint.typeface == Typeface.MONOSPACE || text.isEmpty() ||
            android.text.TextDirectionHeuristics.ANYRTL_LTR.isRtl(text, start, end - start)
        ) {
            canvas.drawText(text, start, end, x, y, paint)
            return
        }
        val breaks = characterBreaks
        breaks.setText(text)
        var column = start
        while (column < end) {
            val next = min(end, breaks.following(column))
            canvas.drawTextRun(text, column, next, start, end,
                x + (column - start) * charWidth, y, false, paint)
            column = next
        }
    }

    // Search hits are sorted and non-overlapping. Advance once across the viewport,
    // retaining a multiline hit until its last row and resolving each row only once.
    private fun drawSearchRows(canvas: Canvas, doc: DocumentWrapper, first: Int, last: Int,
                               textX: Float, wrapped: Boolean) {
        if (searchMatches.isEmpty()) return
        val layout = if (wrapped) wrapLayout else null
        var index = 0
        for (row in first..last) {
            val logical = layout?.getLogicalLineForVisualRow(row)
            val line = logical?.first ?: row
            val sub = logical?.second ?: 0
            val continuation = layout != null && sub + 1 < layout.lineRowCounts.getOrElse(line) { 1 }
            val columns = layout?.maxCols ?: 0
            val start = doc.lineColToOffset(line, sub * columns)
            val end = doc.lineColToOffset(line, if (continuation) (sub + 1) * columns else Int.MAX_VALUE)
            val y = row * lineHeight - scrollYOffset
            while (index < searchMatches.size) {
                val hit = searchMatches[index]
                if (hit.startUtf16 > end || (continuation && hit.startUtf16 == end)) break
                val empty = hit.startUtf16 == hit.endUtf16
                if (hit.endUtf16 > start || (empty && hit.startUtf16 == start)) {
                    val left = textX + (max(start, hit.startUtf16) - start) * charWidth
                    val right = when {
                        empty -> left + dpToPx(2f)
                        hit.endUtf16 > end && !continuation -> width.toFloat()
                        else -> textX + (min(end, hit.endUtf16) - start) * charWidth
                    }
                    val active = index == activeSearchMatchIndex
                    canvas.drawRoundRect(left, y, right, y + lineHeight, 4f, 4f,
                        if (active) activeSearchMatchPaint else searchMatchPaint)
                    if (active) canvas.drawRoundRect(left, y, right, y + lineHeight, 4f, 4f,
                        activeSearchMatchBorderPaint)
                }
                if (hit.endUtf16 > end) break
                index++
            }
            if (index == searchMatches.size) break
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val doc = validDocument ?: return
        val totalLines = doc.getLineCount()
        if (totalLines == 0 || lineHeight <= 0f) return

        // 1. Draw editor background
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)

        val activeLine = doc.offsetToLineCol(selectionManager.cursorOffset).first

        if (!wordWrap || wrapLayout == null) {
            // --- UNWRAPPED MODE ---
            val firstVisible = ViewportMath.computeFirstVisibleLine(scrollYOffset, lineHeight)
            val visibleCount = ViewportMath.computeVisibleLineCount(height.toFloat(), lineHeight)
            val lastVisible = (firstVisible + visibleCount).coerceAtMost(totalLines - 1)

            // Draw gutter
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

            // Highlight current line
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

            // Draw text area & cursor (clipped to right of gutter)
            canvas.save()
            canvas.clipRect(gutterRenderer.gutterWidth, 0f, width.toFloat(), height.toFloat())

            val textStartX = gutterRenderer.gutterWidth + dpToPx(textPaddingLeftDp) - scrollXOffset
            cues.brackets(canvas, doc, textStartX)
            val columns = ViewportMath.visibleColumns(scrollXOffset, width, charWidth)
            val windows = doc.lineWindows(firstVisible, (lastVisible - firstVisible + 1).coerceAtLeast(0),
                columns.first, columns.last - columns.first + 1)

            drawSearchRows(canvas, doc, firstVisible, lastVisible, textStartX, false)

            // The active match already paints the selected range.
            if (selectionManager.hasSelection && selectedMatch == null) {
                val selStart = selectionManager.minOffset
                val selEnd = selectionManager.maxOffset
                val (sLine, sCol) = doc.offsetToLineCol(selStart)
                val (eLine, eCol) = doc.offsetToLineCol(selEnd)

                if (sLine <= lastVisible && eLine >= firstVisible) {
                    if (sLine == eLine) {
                        val rectY = (sLine * lineHeight) - scrollYOffset
                        val rectX1 = textStartX + (sCol * charWidth)
                        val rectX2 = textStartX + (eCol * charWidth)
                        canvas.drawRect(rectX1, rectY, max(rectX1 + (charWidth * 0.4f), rectX2), rectY + lineHeight, selectionPaint)
                    } else {
                        for (line in max(firstVisible, sLine)..min(lastVisible, eLine)) {
                            val rectY = (line * lineHeight) - scrollYOffset
                            val lineLength = windows.length(line - firstVisible)
                            val rectX1 = if (line == sLine) textStartX + (sCol * charWidth) else textStartX
                            val rectX2 = if (line == eLine) textStartX + (eCol * charWidth) else textStartX + (lineLength * charWidth) + (charWidth * 0.5f)
                            canvas.drawRect(rectX1, rectY, max(rectX1 + (charWidth * 0.4f), rectX2), rectY + lineHeight, selectionPaint)
                        }
                    }
                }
            }

            val visibleTokens = syntax?.lines(doc, firstVisible, lastVisible).orEmpty()

            var currentMaxLineWidth = maxContentWidth
            for ((idx, line) in windows.text.withIndex()) {
                val lineIndex = firstVisible + idx
                val lineY = (lineIndex * lineHeight) - scrollYOffset + textBaselineOffset

                val origin = windows.origin(idx)
                val lineX = textStartX + origin * charWidth
                if (indentGuides || highlightTrailingSpaces) {
                    cues.window(line, origin == 0, origin + line.length == windows.length(idx))
                    cues.row(canvas, line, 0, line.length, lineX, lineY - textBaselineOffset)
                }
                val lineWidth = windows.length(idx) * charWidth
                if (lineWidth > currentMaxLineWidth) {
                    currentMaxLineWidth = lineWidth
                }

                val lineTokens = visibleTokens[lineIndex]
                if (lineTokens.isNullOrEmpty()) {
                    if (lineIndex == 0 && line.isEmpty()) {
                        emptyHint?.let { canvas.drawText(it, lineX, lineY, placeholderPaint) }
                    } else {
                        drawColumns(canvas, line, 0, line.length, lineX, lineY, textPaint)
                    }
                } else {
                    var currentCol = 0
                    val lineLength = line.length
                    for (token in lineTokens) {
                        if (token.startUtf16 >= origin + lineLength) break
                        val startCol = (token.startUtf16 - origin).coerceIn(0, lineLength)
                        val endCol = (token.endUtf16 - origin).coerceIn(0, lineLength)

                        if (startCol > currentCol) {
                            val x = lineX + (currentCol * charWidth)
                            drawColumns(canvas, line, currentCol, startCol, x, lineY, textPaint)
                        }

                        if (endCol > startCol) {
                            val tokenPaint = tokenPaints[token.tokenType.id]
                            val x = lineX + (startCol * charWidth)
                            drawColumns(canvas, line, startCol, endCol, x, lineY, tokenPaint)
                            currentCol = endCol
                        }
                    }
                    if (currentCol < lineLength) {
                        val x = lineX + (currentCol * charWidth)
                        drawColumns(canvas, line, currentCol, lineLength, x, lineY, textPaint)
                    }
                }

                if (showWhitespace) {
                    for (cIdx in line.indices) {
                        val c = line[cIdx]
                        if (c == ' ') {
                            val x = lineX + (cIdx * charWidth)
                            canvas.drawText("·", x, lineY, whitespacePaint)
                        } else if (c == '\t') {
                            val x = lineX + (cIdx * charWidth)
                            canvas.drawText("→", x, lineY, whitespacePaint)
                        }
                    }
                }
            }

            if (currentMaxLineWidth > maxContentWidth) {
                maxContentWidth = currentMaxLineWidth
            }

            // Draw cursor
            if (isEditable && isCursorVisible && !selectionManager.hasSelection) {
                val (cursorLine, cursorCol) = doc.offsetToLineCol(selectionManager.cursorOffset)
                val cx = textStartX + (cursorCol * charWidth)
                val cyTop = (cursorLine * lineHeight) - scrollYOffset
                val cyBottom = cyTop + lineHeight
                canvas.drawLine(cx, cyTop, cx, cyBottom, cursorPaint)
            }

            // Draw composing text underline
            val icUnwrapped = currentInputConnection
            if (icUnwrapped != null && icUnwrapped.hasComposingText) {
                val cStart = icUnwrapped.composingStart
                val cEnd = icUnwrapped.composingEnd
                val (sLine, sCol) = doc.offsetToLineCol(cStart)
                val (eLine, eCol) = doc.offsetToLineCol(cEnd)
                for (line in max(firstVisible, sLine)..min(lastVisible, eLine)) {
                    val lineY = (line * lineHeight) - scrollYOffset + lineHeight - 2f
                    val x1 = if (line == sLine) textStartX + (sCol * charWidth) else textStartX
                    val x2 = if (line == eLine) textStartX + (eCol * charWidth) else textStartX + (windows.length(line - firstVisible) * charWidth)
                    canvas.drawLine(x1, lineY, max(x1 + (charWidth * 0.5f), x2), lineY, composingPaint)
                }
            }

            canvas.restore()
        } else {
            // --- WORD WRAP MODE ---
            val layout = wrapLayout!!
            val firstVisualRow = ViewportMath.computeFirstVisibleLine(scrollYOffset, lineHeight)
            val visibleCount = ViewportMath.computeVisibleLineCount(height.toFloat(), lineHeight)
            val lastVisualRow = (firstVisualRow + visibleCount).coerceAtMost(layout.totalVisualRows - 1)

            val (firstLogicalLine, _) = layout.getLogicalLineForVisualRow(firstVisualRow)
            val (lastLogicalLine, _) = layout.getLogicalLineForVisualRow(lastVisualRow)

            // Draw gutter background
            gutterRenderer.drawBackground(canvas, height.toFloat())

            val style = cues.style(layout)
            val textStartX = gutterRenderer.gutterWidth + dpToPx(textPaddingLeftDp)
            // Draw gutter line numbers (only on first sub-row of logical line)
            for (vRow in firstVisualRow..lastVisualRow) {
                val (lLine, subRow) = layout.getLogicalLineForVisualRow(vRow)
                if (style != WrappedLines.PLAIN) {
                    cues.wrapRow(canvas, style, lLine, subRow, vRow * lineHeight - scrollYOffset,
                        gutterRenderer.gutterWidth, textStartX)
                }
                if (subRow == 0) {
                    gutterRenderer.drawLineNumber(
                        canvas = canvas,
                        visualRow = vRow,
                        lineNumStr = (lLine + 1).toString(),
                        lineHeight = lineHeight,
                        textBaselineOffset = textBaselineOffset,
                        scrollY = scrollYOffset,
                        isActive = (lLine == activeLine)
                    )
                }
            }

            // Highlight current line across its visual rows
            if (highlightCurrentLine) {
                val startRow = layout.getVisualRowForLogicalLine(activeLine, 0)
                val lineRowCount = layout.lineRowCounts.getOrElse(activeLine) { 1 }
                for (r in ViewportMath.visibleRows(startRow, lineRowCount, firstVisualRow, lastVisualRow)) {
                    val lineTop = (r * lineHeight) - scrollYOffset
                    canvas.drawRect(
                        gutterRenderer.gutterWidth,
                        lineTop,
                        width.toFloat(),
                        lineTop + lineHeight,
                        currentLineHighlightPaint
                    )
                }
            }

            // Draw text area & cursor (clipped to right of gutter)
            canvas.save()
            canvas.clipRect(gutterRenderer.gutterWidth, 0f, width.toFloat(), height.toFloat())

            cues.brackets(canvas, doc, textStartX)
            val maxCols = layout.maxCols

            drawSearchRows(canvas, doc, firstVisualRow, lastVisualRow, textStartX, true)

            if (selectionManager.hasSelection && selectedMatch == null) {
                val selStart = selectionManager.minOffset
                val selEnd = selectionManager.maxOffset
                for (vRow in firstVisualRow..lastVisualRow) {
                    val (lLine, subRow) = layout.getLogicalLineForVisualRow(vRow)
                    val subRowStartOff = doc.lineColToOffset(lLine, subRow * maxCols)
                    val subRowEndOff = doc.lineColToOffset(lLine, (subRow + 1) * maxCols)
                    if (selStart < subRowEndOff && selEnd > subRowStartOff) {
                        val oStart = max(selStart, subRowStartOff)
                        val oEnd = min(selEnd, subRowEndOff)
                        val col1 = doc.offsetToLineCol(oStart).second - (subRow * maxCols)
                        val col2 = doc.offsetToLineCol(oEnd).second - (subRow * maxCols)
                        val rectY = (vRow * lineHeight) - scrollYOffset
                        val rectX1 = textStartX + (col1 * charWidth)
                        val rectX2 = textStartX + (col2 * charWidth)
                        canvas.drawRect(rectX1, rectY, max(rectX1 + (charWidth * 0.4f), rectX2), rectY + lineHeight, selectionPaint)
                    }
                }
            }

            // Draw text and tokens
            val visibleTokens = syntax?.lines(doc, firstLogicalLine, lastLogicalLine).orEmpty()
            var lastCachedLogicalLine = -1
            var cachedLineText = ""
            var baseColumn = 0

            for (vRow in firstVisualRow..lastVisualRow) {
                val (lLine, subRow) = layout.getLogicalLineForVisualRow(vRow)
                val rowY = (vRow * lineHeight) - scrollYOffset + textBaselineOffset

                if (lLine != lastCachedLogicalLine) {
                    lastCachedLogicalLine = lLine
                    val window = layout.visibleText(doc, lLine, subRow, lastVisualRow - vRow + 1)
                    baseColumn = window.first
                    cachedLineText = window.second
                    if (indentGuides || highlightTrailingSpaces) {
                        val lastRow = layout.lineStartRows[lLine] + layout.lineRowCounts[lLine] - 1
                        cues.window(cachedLineText, baseColumn == 0, lastRow <= lastVisualRow)
                    }
                }

                // Assign a pair straddling two rows to the following row.
                val local = subRow * maxCols - baseColumn
                val from = if (cachedLineText.getOrNull(local)?.isLowSurrogate() == true) local - 1 else local
                val limit = min(cachedLineText.length, local + maxCols)
                val to = if (cachedLineText.getOrNull(limit)?.isLowSurrogate() == true) limit - 1 else limit
                val startCol = baseColumn + from
                if (cachedLineText.isEmpty() && lLine == 0 && subRow == 0) {
                    emptyHint?.let { canvas.drawText(it, textStartX, rowY, placeholderPaint) }
                } else if (from < to) {
                    if (indentGuides || highlightTrailingSpaces) {
                        cues.row(canvas, cachedLineText, from, to, textStartX, rowY - textBaselineOffset)
                    }
                    val subText = cachedLineText.substring(from, to)
                    val lineTokens = visibleTokens[lLine]
                    if (lineTokens.isNullOrEmpty()) {
                        canvas.drawText(subText, textStartX, rowY, textPaint)
                    } else {
                        var curSubCol = 0
                        val subLen = subText.length
                        for (token in lineTokens) {
                            val tStartSub = (token.startUtf16 - startCol).coerceIn(0, subLen)
                            val tEndSub = (token.endUtf16 - startCol).coerceIn(0, subLen)
                            if (tStartSub > curSubCol) {
                                val x = textStartX + (curSubCol * charWidth)
                                canvas.drawText(subText, curSubCol, tStartSub, x, rowY, textPaint)
                            }
                            if (tEndSub > tStartSub) {
                                val tokenPaint = tokenPaints[token.tokenType.id]
                                val x = textStartX + (tStartSub * charWidth)
                                canvas.drawText(subText, tStartSub, tEndSub, x, rowY, tokenPaint)
                                curSubCol = tEndSub
                            }
                        }
                        if (curSubCol < subLen) {
                            val x = textStartX + (curSubCol * charWidth)
                            canvas.drawText(subText, curSubCol, subLen, x, rowY, textPaint)
                        }
                    }

                    if (showWhitespace) {
                        for (cIdx in subText.indices) {
                            val c = subText[cIdx]
                            if (c == ' ') {
                                val x = textStartX + (cIdx * charWidth)
                                canvas.drawText("·", x, rowY, whitespacePaint)
                            } else if (c == '\t') {
                                val x = textStartX + (cIdx * charWidth)
                                canvas.drawText("→", x, rowY, whitespacePaint)
                            }
                        }
                    }
                }
            }

            // Draw cursor in wrap mode
            if (isEditable && isCursorVisible && !selectionManager.hasSelection) {
                val (cxRel, cyTop) = getCoordinatesForOffset(selectionManager.cursorOffset)
                val cx = textStartX + cxRel
                val cy = cyTop - scrollYOffset
                canvas.drawLine(cx, cy, cx, cy + lineHeight, cursorPaint)
            }

            // Draw composing text underline in wrap mode
            val icWrapped = currentInputConnection
            if (icWrapped != null && icWrapped.hasComposingText) {
                val cStart = icWrapped.composingStart
                val cEnd = icWrapped.composingEnd
                for (vRow in firstVisualRow..lastVisualRow) {
                    val (lLine, subRow) = layout.getLogicalLineForVisualRow(vRow)
                    val subRowStartOff = doc.lineColToOffset(lLine, subRow * maxCols)
                    val subRowEndOff = doc.lineColToOffset(lLine, (subRow + 1) * maxCols)
                    if (cStart < subRowEndOff && cEnd > subRowStartOff) {
                        val oStart = max(cStart, subRowStartOff)
                        val oEnd = min(cEnd, subRowEndOff)
                        val col1 = doc.offsetToLineCol(oStart).second - (subRow * maxCols)
                        val col2 = doc.offsetToLineCol(oEnd).second - (subRow * maxCols)
                        val lineY = (vRow * lineHeight) - scrollYOffset + lineHeight - 2f
                        val x1 = textStartX + (col1 * charWidth)
                        val x2 = textStartX + (col2 * charWidth)
                        canvas.drawLine(x1, lineY, max(x1 + (charWidth * 0.5f), x2), lineY, composingPaint)
                    }
                }
            }

            canvas.restore()
        }
        if (selectionManager.hasSelection) {
            canvas.withClip(gutterRenderer.gutterWidth, 0f, width.toFloat(), height.toFloat()) {
                selectionDrag.drawHandles(this, cursorPaint, selectionHandlePaint)
            }
        }
        bookmarkRenderer.draw(canvas, this, doc.bookmarks())
        navigation.draw(canvas, wrapLayout?.totalVisualRows ?: totalLines)
        if (selectionDrag.magnifying) drawMagnifier(canvas, doc)
        jumpPreview?.let { offset ->
            val (x, y) = getCoordinatesForOffset(offset)
            val left = gutterRenderer.gutterWidth + dpToPx(textPaddingLeftDp)
            val top = y - scrollYOffset
            val marker = left + x - scrollXOffset
            canvas.save()
            canvas.clipRect(gutterRenderer.gutterWidth, 0f, width.toFloat(), height.toFloat())
            // Draw over both wrapped and unwrapped text without hiding the glyphs.
            jumpHighlight.color = theme.accent
            jumpHighlight.alpha = 40
            canvas.drawRect(gutterRenderer.gutterWidth, top, width.toFloat(), top + lineHeight, jumpHighlight)
            canvas.drawLine(marker, top, marker, top + lineHeight, cursorPaint)
            canvas.restore()
        }
    }

    // Render a bounded, enlarged excerpt in the editor on every supported API.
    // The caret stays at the actual snapped boundary, including on wrapped lines.
    private fun drawMagnifier(canvas: Canvas, doc: DocumentWrapper) {
        val (cx, cy) = selectionDrag.center(selectionManager.end)
        val (line, column) = doc.offsetToLineCol(selectionManager.end)
        val window = doc.lineWindows(line, 1, max(0, column - 24), 48)
        val text = window.text[0]
        val w = min(width.toFloat(), dpToPx(156f))
        val h = min(height.toFloat(), lineHeight * 1.7f + dpToPx(10f))
        val x = (cx - w / 2).coerceIn(0f, width - w)
        val above = cy - lineHeight - dpToPx(26f) - h
        val y = if (above >= 0f) above else (cy + dpToPx(36f)).coerceIn(0f, height - h)
        val r = dpToPx(12f)
        canvas.drawRoundRect(x, y, x + w, y + h, r, r, selectionHandlePaint)
        val inset = dpToPx(1f)
        canvas.drawRoundRect(x + inset, y + inset, x + w - inset, y + h - inset, r, r, backgroundPaint)
        canvas.withClip(x + r, y + inset, x + w - r, y + h - inset) {
            canvas.translate(x + w / 2, y + h / 2)
            canvas.scale(1.6f, 1.6f)
            val half = lineHeight / 2
            val delta = (selectionManager.start - selectionManager.end) * charWidth
            canvas.drawRect(min(delta, 0f), -half, max(delta, 0f), half, selectionPaint)
            drawColumns(canvas, text, 0, text.length, (window.origin(0) - column) * charWidth,
                textBaselineOffset - half, textPaint)
            canvas.drawLine(0f, -half, 0f, half, cursorPaint)
        }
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
        if (isAttachedToWindow) blinkHandler.postDelayed(blinkRunnable, 500)
    }

    private fun stopCursorBlink() {
        blinkHandler.removeCallbacks(blinkRunnable)
        isCursorVisible = false
        invalidate()
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (!gainFocus) {
            pendingTapGeneration = null
            selectionDrag.finish(false)
        }
        if (gainFocus && isEditable) {
            startCursorBlink()
        } else {
            stopCursorBlink()
        }
    }

    // Key Row Actions
    fun insertTextAtCursor(text: String) {
        val doc = document ?: return
        if (!canEdit) return

        doc.beginUndoGroup()
        if (selectionManager.hasSelection) {
            val start = selectionManager.minOffset
            val len = selectionManager.length
            generatedClosers.delete(doc, start, len)
            selectionManager.setCursor(start, doc.getUtf16Length())
        }

        val newCursor = generatedClosers.insert(doc, selectionManager.cursorOffset, text)
        selectionManager.setCursor(newCursor, doc.getUtf16Length())
        doc.endUndoGroup()
        onTextOrSelectionChanged()
    }

    fun indentSelection() {
        val doc = document ?: return
        if (!canEdit) return

        val indentStr = if (useSpacesForTab) " ".repeat(tabWidth) else "\t"

        if (!selectionManager.hasSelection) {
            val indent = if (smartTab && useSpacesForTab) {
                val column = doc.offsetToLineCol(selectionManager.cursorOffset).second
                val visual = if (column <= PREFIX_LIMIT) {
                    doc.getTextSlice(selectionManager.cursorOffset - column, column).columns(tabWidth)
                } else column
                indentStr.drop(visual % tabWidth)
            } else indentStr
            insertTextAtCursor(indent)
            return
        }

        val minOff = selectionManager.minOffset
        val maxOff = selectionManager.maxOffset
        val (sLine, _) = doc.offsetToLineCol(minOff)
        val (eLine, eCol) = doc.offsetToLineCol(maxOff)

        // If selection ends at column 0 of eLine, don't indent eLine
        val endLine = if (eLine > sLine && eCol == 0) eLine - 1 else eLine

        doc.beginUndoGroup()
        var insertedTotal = 0
        var firstLineInserted = 0
        for (line in sLine..endLine) {
            val lineStart = doc.lineColToOffset(line, 0)
            generatedClosers.insert(doc, lineStart, indentStr)
            insertedTotal += indentStr.length
            if (line == sLine) {
                firstLineInserted = indentStr.length
            }
        }
        doc.endUndoGroup()

        val newStart = minOff + firstLineInserted
        val newEnd = maxOff + insertedTotal
        selectionManager.setSelection(newStart, newEnd, doc.getUtf16Length())
        onTextOrSelectionChanged()
    }

    fun unindentSelection() {
        val doc = document ?: return
        if (!canEdit) return

        val (sLine, _) = doc.offsetToLineCol(selectionManager.minOffset)
        val (eLine, eCol) = doc.offsetToLineCol(selectionManager.maxOffset)
        val endLine = if (selectionManager.hasSelection && eLine > sLine && eCol == 0) eLine - 1 else eLine

        doc.beginUndoGroup()
        var deletedTotal = 0
        var firstLineDeleted = 0

        for (line in sLine..endLine) {
            val lineText = doc.lineWindows(line, 1, 0, tabWidth).text.firstOrNull() ?: continue
            var deleteCount = 0
            if (lineText.startsWith("\t")) {
                deleteCount = 1
            } else {
                while (deleteCount < tabWidth && deleteCount < lineText.length && lineText[deleteCount] == ' ') {
                    deleteCount++
                }
            }

            if (deleteCount > 0) {
                val lineStart = doc.lineColToOffset(line, 0)
                generatedClosers.delete(doc, lineStart, deleteCount)
                deletedTotal += deleteCount
                if (line == sLine) {
                    firstLineDeleted = deleteCount
                }
            }
        }
        doc.endUndoGroup()

        if (selectionManager.hasSelection) {
            val newStart = max(0, selectionManager.minOffset - firstLineDeleted)
            val newEnd = max(newStart, selectionManager.maxOffset - deletedTotal)
            selectionManager.setSelection(newStart, newEnd, doc.getUtf16Length())
        } else {
            val newCursor = max(0, selectionManager.cursorOffset - firstLineDeleted)
            selectionManager.setCursor(newCursor, doc.getUtf16Length())
        }
        onTextOrSelectionChanged()
    }

    fun deleteForward() {
        val doc = document ?: return
        if (!canEdit) return

        if (selectionManager.hasSelection) {
            val start = selectionManager.minOffset
            val len = selectionManager.length
            generatedClosers.delete(doc, start, len)
            selectionManager.setCursor(start, doc.getUtf16Length())
        } else {
            val cursor = selectionManager.cursorOffset
            val total = doc.getUtf16Length()
            if (cursor < total) {
                val end = adjacentCharacter(doc, cursor, right = true) ?: return
                generatedClosers.delete(doc, cursor, end - cursor)
            }
        }
        onTextOrSelectionChanged()
    }

    internal fun moveByKey(key: Int, ctrl: Boolean, alt: Boolean, shift: Boolean): Boolean {
        val doc = validDocument ?: return false
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT ->
                moveHorizontal(key == KeyEvent.KEYCODE_DPAD_RIGHT, ctrl || alt, shift)
            KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END -> {
                val end = key == KeyEvent.KEYCODE_MOVE_END
                val target = if (ctrl) {
                    if (end) doc.getUtf16Length() else 0
                } else {
                    val line = doc.offsetToLineCol(selectionManager.end).first
                    doc.lineColToOffset(line, if (end) Int.MAX_VALUE else 0)
                }
                moveTo(target, shift)
            }
            KeyEvent.KEYCODE_DPAD_UP -> moveCursorUp(shift)
            KeyEvent.KEYCODE_DPAD_DOWN -> moveCursorDown(shift)
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN -> {
                val rows = (height / lineHeight).toInt().coerceAtLeast(1)
                moveVertical(if (key == KeyEvent.KEYCODE_PAGE_UP) -rows else rows, shift)
            }
            else -> return false
        }
        return true
    }

    private fun moveTo(target: Int, extend: Boolean) {
        val total = validDocument?.getUtf16Length() ?: return
        selectionManager.setSelection(if (extend) selectionManager.start else target, target, total)
        if (selectionManager.hasSelection) showSelectionActionMode() else hideSelectionActionMode()
        onTextOrSelectionChanged()
    }

    fun moveCursorLeft(expandSelection: Boolean = false) = moveHorizontal(false, false, expandSelection)
    fun moveCursorRight(expandSelection: Boolean = false) = moveHorizontal(true, false, expandSelection)
    fun moveCursorWordLeft() = moveHorizontal(false, true, false)
    fun moveCursorWordRight() = moveHorizontal(true, true, false)

    private fun moveHorizontal(right: Boolean, word: Boolean, extend: Boolean) {
        val doc = validDocument ?: return
        val offset = selectionManager.end
        if (!extend && !word && selectionManager.hasSelection) {
            moveTo(if (right) selectionManager.maxOffset else selectionManager.minOffset, false)
            return
        }
        if ((right && offset >= doc.getUtf16Length()) || (!right && offset <= 0)) return
        if (word) {
            val (line, _) = doc.offsetToLineCol(offset)
            val edge = doc.lineColToOffset(line, if (right) Int.MAX_VALUE else 0)
            if (edge == offset) {
                moveTo(doc.lineColToOffset(if (right) line + 1 else line - 1,
                    if (right) 0 else Int.MAX_VALUE), extend)
                return
            }
            val bounds = findWordBoundaries(doc, if (right) offset else offset - 1)
            moveTo(characterBoundary(doc, if (right) bounds.second else bounds.first, right), extend)
            return
        }
        adjacentCharacter(doc, offset, right)?.let { moveTo(it, extend) }
    }

    private fun adjacentCharacter(doc: DocumentWrapper, offset: Int, right: Boolean): Int? {
        val window = TextWindow.read(doc, offset, offset, limit = 128) ?: return null
        characterBreaks.setText(window.text)
        val next = if (right) characterBreaks.following(window.end) else characterBreaks.preceding(window.end)
        return if (next >= 0) window.offset + next else null
    }

    // Word scans and visual columns use UTF-16 cells and may land inside a cluster.
    internal fun characterBoundary(doc: DocumentWrapper, target: Int, forward: Boolean): Int {
        val window = TextWindow.read(doc, target, target, limit = 128) ?: return target
        characterBreaks.setText(window.text)
        if (characterBreaks.isBoundary(window.end)) return target
        val boundary = if (forward) characterBreaks.following(window.end) else characterBreaks.preceding(window.end)
        return window.offset + boundary
    }

    fun moveCursorUp(expandSelection: Boolean = false) = moveVertical(-1, expandSelection)
    fun moveCursorDown(expandSelection: Boolean = false) = moveVertical(1, expandSelection)

    private var preferredColumn: Int? = null

    private fun moveVertical(delta: Int, extend: Boolean) {
        val doc = validDocument ?: return
        val layout = wrapLayout?.takeIf { wordWrap }
        val (line, col) = doc.offsetToLineCol(selectionManager.end)
        val width = layout?.maxCols ?: Int.MAX_VALUE
        val last = (layout?.lineRowCounts?.getOrNull(line) ?: 1) - 1
        val sub = min(col / width, last)
        val column = preferredColumn ?: (col - sub * width)
        val row = layout?.getVisualRowForLogicalLine(line, sub) ?: line
        val count = layout?.totalVisualRows ?: doc.getLineCount()
        val target = (row + delta).coerceIn(0, count - 1)
        if (target == row) {
            if (extend) moveTo(if (delta < 0) 0 else doc.getUtf16Length(), true)
            return
        }
        val (dest, part) = layout?.getLogicalLineForVisualRow(target) ?: (target to 0)
        val continues = part + 1 < (layout?.lineRowCounts?.getOrNull(dest) ?: 1)
        val x = if (continues) min(column, width - 1) else column
        val offset = doc.lineColToOffset(dest, part * width + x)
        moveTo(characterBoundary(doc, offset, forward = false), extend)
        preferredColumn = column
    }

    fun deleteWordBackward() {
        val doc = document ?: return
        if (!canEdit) return
        if (selectionManager.hasSelection) {
            deleteForward()
            return
        }
        val offset = selectionManager.cursorOffset
        if (offset <= 0) return
        val (wStart, _) = findWordBoundaries(doc, (offset - 1).coerceAtLeast(0), preferPrecedingWordForTap = false)
        val len = offset - wStart
        if (len > 0) {
            generatedClosers.delete(doc, wStart, len)
            selectionManager.setCursor(wStart, doc.getUtf16Length())
            onTextOrSelectionChanged()
        }
    }

    fun deleteWordForward() {
        val doc = document ?: return
        if (!canEdit) return
        if (selectionManager.hasSelection) {
            deleteForward()
            return
        }
        val offset = selectionManager.cursorOffset
        val total = doc.getUtf16Length()
        if (offset >= total) return
        val (_, wEnd) = findWordBoundaries(doc, offset, preferPrecedingWordForTap = false)
        val len = if (wEnd > offset) wEnd - offset else 1
        generatedClosers.delete(doc, offset, len)
        selectionManager.setCursor(offset, doc.getUtf16Length())
        onTextOrSelectionChanged()
    }

    fun moveCursorHome() { moveByKey(KeyEvent.KEYCODE_MOVE_HOME, false, false, false) }
    fun moveCursorEnd() { moveByKey(KeyEvent.KEYCODE_MOVE_END, false, false, false) }

    fun undo(): Boolean {
        val doc = document ?: return false
        if (!canEdit) return false
        val newCursor = doc.undo()
        if (newCursor != -1) {
            selectionManager.setCursor(newCursor, doc.getUtf16Length())
            onTextOrSelectionChanged()
            return true
        }
        return false
    }

    fun redo(): Boolean {
        val doc = document ?: return false
        if (!canEdit) return false
        val newCursor = doc.redo()
        if (newCursor != -1) {
            selectionManager.setCursor(newCursor, doc.getUtf16Length())
            onTextOrSelectionChanged()
            return true
        }
        return false
    }

    fun scrollToLine(lineIndex: Int) {
        val totalLines = validDocument?.getLineCount() ?: 1
        val target = lineIndex.coerceIn(0, totalLines - 1)
        val visualRow = if (wordWrap && wrapLayout != null) {
            wrapLayout!!.getVisualRowForLogicalLine(target, 0)
        } else {
            target
        }
        scrollYOffset = visualRow * lineHeight
        if (wordWrap) {
            scrollXOffset = 0f
        }
        clampScroll()
        onViewportChanged?.invoke()
        invalidate()
    }

    companion object {
        const val ID_CUT = 1
        const val ID_COPY = 2
        const val ID_PASTE = 3
        const val ID_SELECT_ALL = 4
        const val ID_SELECT_LINE = 5
    }
}
