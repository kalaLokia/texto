package xyz.kalalokia.texto.theme

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import xyz.kalalokia.texto.core.DocumentWrapper.TokenType

data class EditorTheme(
    val id: String,
    val displayName: String,
    // UI Semantic Colors (UI_SPEC.md Section 1)
    val pageBackground: Int,
    val editorBackground: Int,
    val surface: Int,
    val surfacePopup: Int,
    val outline: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textMuted: Int,
    val accent: Int,
    val accentBg: Int,
    val onAccent: Int,
    val danger: Int,
    val warning: Int,
    // Editor syntax / gutter colors
    val backgroundColor: Int,
    val textColor: Int,
    val gutterBackgroundColor: Int,
    val gutterTextColor: Int,
    val activeLineNumberColor: Int,
    val cursorColor: Int,
    val selectionColor: Int,
    val keywordColor: Int,
    val typeColor: Int,
    val stringColor: Int,
    val commentColor: Int,
    val numberColor: Int,
    val functionColor: Int,
    val operatorColor: Int,
    val punctuationColor: Int,
    val tagColor: Int,
    val attributeColor: Int,
    val preprocessorColor: Int,
    val currentLineHighlightColor: Int = Color.parseColor("#12FFFFFF"),
    val whitespaceColor: Int = Color.parseColor("#556E7681")
) {
    fun getColorForToken(tokenType: TokenType): Int {
        return when (tokenType) {
            TokenType.PLAIN_TEXT -> textColor
            TokenType.KEYWORD -> keywordColor
            TokenType.TYPE -> typeColor
            TokenType.STRING -> stringColor
            TokenType.COMMENT -> commentColor
            TokenType.NUMBER -> numberColor
            TokenType.FUNCTION -> functionColor
            TokenType.OPERATOR -> operatorColor
            TokenType.PUNCTUATION -> punctuationColor
            TokenType.TAG -> tagColor
            TokenType.ATTRIBUTE -> attributeColor
            TokenType.PREPROCESSOR -> preprocessorColor
        }
    }

    companion object {
        val DARK = EditorTheme(
            id = "dark",
            displayName = "Dark",
            // UI Semantic Roles (from UI_SPEC.md & ui_reference.html)
            pageBackground = Color.parseColor("#0A0A0B"),
            editorBackground = Color.parseColor("#121214"),
            surface = Color.parseColor("#1B1B1E"),
            surfacePopup = Color.parseColor("#26262A"),
            outline = Color.parseColor("#38383E"),
            textPrimary = Color.parseColor("#ECECF0"),
            textSecondary = Color.parseColor("#A2A2AB"),
            textMuted = Color.parseColor("#6E6E78"),
            accent = Color.parseColor("#B69CFF"),
            accentBg = Color.parseColor("#29B69CFF"), // rgba(182, 156, 255, .16)
            onAccent = Color.parseColor("#1C1233"),
            danger = Color.parseColor("#FF6B6B"),
            warning = Color.parseColor("#F5A524"),
            // Editor
            backgroundColor = Color.parseColor("#121214"),
            textColor = Color.parseColor("#ECECF0"),
            gutterBackgroundColor = Color.parseColor("#121214"),
            gutterTextColor = Color.parseColor("#6E7681"),
            activeLineNumberColor = Color.parseColor("#ECECF0"),
            cursorColor = Color.parseColor("#B69CFF"),
            selectionColor = Color.parseColor("#38444D"),
            keywordColor = Color.parseColor("#FF7B72"),
            typeColor = Color.parseColor("#79C0FF"),
            stringColor = Color.parseColor("#A5D6FF"),
            commentColor = Color.parseColor("#8B949E"),
            numberColor = Color.parseColor("#F78C6C"),
            functionColor = Color.parseColor("#D2A8FF"),
            operatorColor = Color.parseColor("#79C0FF"),
            punctuationColor = Color.parseColor("#8B949E"),
            tagColor = Color.parseColor("#7EE787"),
            attributeColor = Color.parseColor("#79C0FF"),
            preprocessorColor = Color.parseColor("#FFA657"),
            currentLineHighlightColor = Color.parseColor("#15FFFFFF"),
            whitespaceColor = Color.parseColor("#558B949E")
        )

        val AMOLED = EditorTheme(
            id = "amoled",
            displayName = "AMOLED Black",
            // UI Semantic Roles (from UI_SPEC.md & ui_reference.html)
            pageBackground = Color.parseColor("#000000"),
            editorBackground = Color.parseColor("#000000"),
            surface = Color.parseColor("#0B0B0B"),
            surfacePopup = Color.parseColor("#161616"),
            outline = Color.parseColor("#2A2A2E"),
            textPrimary = Color.parseColor("#ECECF0"),
            textSecondary = Color.parseColor("#A2A2AB"),
            textMuted = Color.parseColor("#6E6E78"),
            accent = Color.parseColor("#B69CFF"),
            accentBg = Color.parseColor("#29B69CFF"), // rgba(182, 156, 255, .16)
            onAccent = Color.parseColor("#1C1233"),
            danger = Color.parseColor("#FF6B6B"),
            warning = Color.parseColor("#F5A524"),
            // Editor
            backgroundColor = Color.parseColor("#000000"),
            textColor = Color.parseColor("#ECECF0"),
            gutterBackgroundColor = Color.parseColor("#000000"),
            gutterTextColor = Color.parseColor("#6E7681"),
            activeLineNumberColor = Color.parseColor("#ECECF0"),
            cursorColor = Color.parseColor("#B69CFF"),
            selectionColor = Color.parseColor("#263238"),
            keywordColor = Color.parseColor("#FF7B72"),
            typeColor = Color.parseColor("#79C0FF"),
            stringColor = Color.parseColor("#A5D6FF"),
            commentColor = Color.parseColor("#8B949E"),
            numberColor = Color.parseColor("#F78C6C"),
            functionColor = Color.parseColor("#D2A8FF"),
            operatorColor = Color.parseColor("#79C0FF"),
            punctuationColor = Color.parseColor("#8B949E"),
            tagColor = Color.parseColor("#7EE787"),
            attributeColor = Color.parseColor("#79C0FF"),
            preprocessorColor = Color.parseColor("#FFA657"),
            currentLineHighlightColor = Color.parseColor("#1EFFFFFF"),
            whitespaceColor = Color.parseColor("#558B949E")
        )

        val LIGHT = EditorTheme(
            id = "light",
            displayName = "Light",
            // UI Semantic Roles (from UI_SPEC.md & ui_reference.html)
            pageBackground = Color.parseColor("#E9E9EE"),
            editorBackground = Color.parseColor("#FFFFFF"),
            surface = Color.parseColor("#F6F6F9"),
            surfacePopup = Color.parseColor("#FFFFFF"),
            outline = Color.parseColor("#D6D6DD"),
            textPrimary = Color.parseColor("#1B1B1F"),
            textSecondary = Color.parseColor("#5D5D66"),
            textMuted = Color.parseColor("#8E8E98"),
            accent = Color.parseColor("#6A45D6"),
            accentBg = Color.parseColor("#1F6A45D6"), // rgba(106, 69, 214, .12)
            onAccent = Color.parseColor("#FFFFFF"),
            danger = Color.parseColor("#C62828"),
            warning = Color.parseColor("#D98200"),
            // Editor
            backgroundColor = Color.parseColor("#FFFFFF"),
            textColor = Color.parseColor("#1B1B1F"),
            gutterBackgroundColor = Color.parseColor("#F6F8FA"),
            gutterTextColor = Color.parseColor("#8E8E98"),
            activeLineNumberColor = Color.parseColor("#1B1B1F"),
            cursorColor = Color.parseColor("#6A45D6"),
            selectionColor = Color.parseColor("#B4D5FE"),
            keywordColor = Color.parseColor("#D73A49"),
            typeColor = Color.parseColor("#005CC5"),
            stringColor = Color.parseColor("#22863A"),
            commentColor = Color.parseColor("#6A737D"),
            numberColor = Color.parseColor("#E36209"),
            functionColor = Color.parseColor("#6F42C1"),
            operatorColor = Color.parseColor("#D73A49"),
            punctuationColor = Color.parseColor("#586069"),
            tagColor = Color.parseColor("#22863A"),
            attributeColor = Color.parseColor("#005CC5"),
            preprocessorColor = Color.parseColor("#E36209"),
            currentLineHighlightColor = Color.parseColor("#0C000000"),
            whitespaceColor = Color.parseColor("#55959DA5")
        )

        fun resolve(context: Context, themeId: String): EditorTheme {
            return when (themeId.lowercase()) {
                "dark" -> DARK
                "amoled" -> AMOLED
                "light" -> LIGHT
                "system", "follow_system" -> {
                    val nightModeFlags = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                    if (nightModeFlags == Configuration.UI_MODE_NIGHT_YES) DARK else LIGHT
                }
                else -> DARK
            }
        }
    }
}
