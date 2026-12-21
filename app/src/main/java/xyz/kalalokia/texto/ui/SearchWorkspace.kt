package xyz.kalalokia.texto.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import xyz.kalalokia.texto.R

class SearchWorkspace(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {
    enum class Mode { COMPACT, SPLIT, EXPANDED }

    private val editor by lazy { findViewById<View>(R.id.editorPane) }
    private val results by lazy { findViewById<View>(R.id.resultsPane) }
    var mode = Mode.COMPACT
        internal set(value) {
            field = value
            editor.visibility = if (value == Mode.EXPANDED) GONE else VISIBLE
            results.visibility = if (value == Mode.COMPACT) GONE else VISIBLE
            requestLayout()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val sideBySide = width > height && width >= 640 * resources.displayMetrics.density
        orientation = if (sideBySide) HORIZONTAL else VERTICAL
        for (pane in listOf(editor, results)) {
            val params = pane.layoutParams as LayoutParams
            params.width = if (sideBySide) 0 else LayoutParams.MATCH_PARENT
            params.height = if (sideBySide) LayoutParams.MATCH_PARENT else 0
            params.weight = if (pane === editor) 3f else 2f
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
