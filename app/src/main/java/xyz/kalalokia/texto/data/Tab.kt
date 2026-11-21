package xyz.kalalokia.texto.data

import android.net.Uri
import xyz.kalalokia.texto.core.DocumentWrapper

data class Tab(
    val id: String = java.util.UUID.randomUUID().toString(),
    var document: DocumentWrapper,
    var title: String,
    var uri: Uri? = null,
    var cursorOffset: Int = 0,
    var scrollY: Float = 0f,
    var scrollX: Float = 0f,
    var isReadOnly: Boolean = false
) {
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
