package xyz.kalalokia.texto.ui

import android.webkit.WebView
import org.json.JSONArray

/** Position within a top-level Markdown block, independent of its rendered height. */
internal data class ReaderPosition(val block: Int, val fraction: Double) {
    fun restore(view: WebView, restored: (Int) -> Unit) {
        view.evaluateReaderScript("""
            (() => {
                const el = document.body.children[$block];
                if (!el) return;
                const r = el.getBoundingClientRect();
                window.scrollBy(0, r.top + r.height * $fraction);
                return Math.round(window.scrollY * window.devicePixelRatio);
            })()
        """.trimIndent()) { it?.toIntOrNull()?.let(restored) }
    }

    companion object {
        fun capture(view: WebView, done: (ReaderPosition?) -> Unit) {
            view.evaluateReaderScript("""
                (() => {
                    const blocks = document.body.children;
                    let lo = 0, hi = blocks.length;
                    while (lo < hi) {
                        const mid = (lo + hi) >>> 1;
                        if (blocks[mid].getBoundingClientRect().bottom <= 0) lo = mid + 1;
                        else hi = mid;
                    }
                    if (!blocks[lo]) return null;
                    const r = blocks[lo].getBoundingClientRect();
                    return [lo, -r.top / Math.max(1, r.height)];
                })()
            """.trimIndent()) { result ->
                done(if (result == null || result == "null") null else JSONArray(result).let {
                    ReaderPosition(it.getInt(0), it.getDouble(1))
                })
            }
        }
    }
}

/** Only fixed scripts with numeric arguments may run in the offline Reader. */
internal fun WebView.evaluateReaderScript(script: String, done: (String?) -> Unit) {
    val enabled = settings.javaScriptEnabled
    if (!enabled) settings.javaScriptEnabled = true
    try {
        evaluateJavascript(script, done)
    } finally {
        if (!enabled) settings.javaScriptEnabled = false
    }
}
