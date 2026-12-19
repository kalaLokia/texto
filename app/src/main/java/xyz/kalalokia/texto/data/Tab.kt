package xyz.kalalokia.texto.data

import android.net.Uri
import xyz.kalalokia.texto.core.SourceVersion
import xyz.kalalokia.texto.core.DocumentWrapper

/** Top visible logical line, UTF-16 column and fraction of a row scrolled away. */
data class ViewportAnchor(val line: Int, val column: Float, val rowFraction: Float)

data class Tab(
    val id: String = java.util.UUID.randomUUID().toString(),
    var document: DocumentWrapper,
    var title: String,
    var uri: Uri? = null,
    var cursorOffset: Int = 0,
    var scrollY: Float = 0f,
    var scrollX: Float = 0f,
    var isReadOnly: Boolean = false,
    var editable: Boolean = !isReadOnly,
    var selectionAnchor: Int? = null,
    var viewport: ViewportAnchor? = null
) {
    var pinned = false
    internal var sourceVersion: SourceVersion? = null
    internal var saving = false
    internal var saved = false
    internal var restoredUnsaved = false
    internal var sourceMissing = false

    val isModified: Boolean
        get() = document.isValid && document.isModified()

    val isEmptyOrWhitespace: Boolean
        get() = document.isValid && document.isEmptyOrWhitespace()

    fun close() {
        if (document.isValid) {
            document.close()
        }
    }
}
