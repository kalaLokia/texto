package xyz.kalalokia.texto.core

private val duplicateSuffix = Regex(""" \([1-9][0-9]*\)\z""")

// Downloads can append a counter after the extension. Keep the provider's name for display and I/O.
internal fun nameForLanguageDetection(fileName: String): String =
    if (fileName.endsWith(')') && '.' in fileName) fileName.replaceFirst(duplicateSuffix, "") else fileName

internal fun isMarkdownEligible(fileName: String?): Boolean {
    val name = nameForLanguageDetection(fileName ?: return false)
    return name.endsWith(".md", ignoreCase = true) || name.endsWith(".markdown", ignoreCase = true)
}
