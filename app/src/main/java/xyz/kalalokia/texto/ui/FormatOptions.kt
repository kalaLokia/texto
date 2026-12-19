package xyz.kalalokia.texto.ui

import xyz.kalalokia.texto.R

internal val encodingOptions = listOf(
    Triple("UTF-8", R.id.rowEncUtf8, R.id.checkEncUtf8),
    Triple("UTF-16LE", R.id.rowEncUtf16Le, R.id.checkEncUtf16Le),
    Triple("UTF-16BE", R.id.rowEncUtf16Be, R.id.checkEncUtf16Be),
    Triple("Windows-1252", R.id.rowEncLatin1, R.id.checkEncLatin1)
)

internal val endingOptions = listOf(
    Triple("LF", R.id.rowLineEndingLf, R.id.checkLineEndingLf),
    Triple("CRLF", R.id.rowLineEndingCrlf, R.id.checkLineEndingCrlf),
    Triple("CR", R.id.rowLineEndingCr, R.id.checkLineEndingCr)
)
