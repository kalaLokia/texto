package xyz.kalalokia.texto.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import xyz.kalalokia.texto.R

/** Reserve the position first, then shorten syntax before collapsing the format pickers. */
class DocumentStatusBar(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private val tabWidth by lazy { findViewById<TextView>(R.id.statusTabWidth) }
    private val tabWidthDivider by lazy { findViewById<View>(R.id.tabWidthDivider) }
    private val position by lazy { findViewById<TextView>(R.id.tvStatusPos) }
    private val encoding by lazy { findViewById<TextView>(R.id.tvStatusEncoding) }
    private val ending by lazy { findViewById<TextView>(R.id.tvStatusLineEnding) }
    private val syntax by lazy { findViewById<TextView>(R.id.tvStatusLanguage) }
    private val format by lazy { findViewById<TextView>(R.id.tvStatusFormat) }
    private val detail by lazy { listOf<View>(encoding, ending, syntax,
        findViewById(R.id.encodingDivider), findViewById(R.id.endingDivider)) }

    private fun TextView.desired() = kotlin.math.ceil(paint.measureText(text.toString())).toInt() +
        paddingLeft + paddingRight

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val divider = (findViewById<View>(R.id.positionDivider).layoutParams as LayoutParams)
            .let { it.width + it.leftMargin + it.rightMargin }
        val remaining = available - position.desired() - encoding.desired() - ending.desired() - divider * 3
        val widthCost = tabWidth.desired() + divider
        tabWidth.isVisible = remaining >= syntax.desired() + widthCost
        tabWidthDivider.isVisible = tabWidth.isVisible
        val compact = remaining < minOf(syntax.desired(), (44 * resources.displayMetrics.density).toInt())
        detail.forEach { it.visibility = if (compact) GONE else VISIBLE }
        format.visibility = if (compact) VISIBLE else GONE
        val mixed = ending.text.toString() == "Mixed"
        val label = if (mixed) "Mixed ▾" else "Format ▾"
        if (format.text != label) {
            format.text = label
            val title = resources.getString(R.string.menu_document_format)
            format.contentDescription = if (mixed) "$title, Mixed line endings" else title
        }
        format.setTextColor(ending.currentTextColor)
        val maxSyntax = remaining.coerceAtLeast(1)
        if (syntax.maxWidth != maxSyntax) syntax.maxWidth = maxSyntax
        val maxPosition = if (compact) (available - format.desired() - divider).coerceAtLeast(1) else Int.MAX_VALUE
        if (position.maxWidth != maxPosition) position.maxWidth = maxPosition
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
