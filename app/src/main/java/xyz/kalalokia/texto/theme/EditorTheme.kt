package xyz.kalalokia.texto.theme

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import xyz.kalalokia.texto.core.DocumentWrapper.TokenType

data class EditorTheme(
    val id: String,
    val displayName: String,
    // UI Semantic Colors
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
    val managerSelected: Int,
    val managerSelectedTitle: Int,
    val onAccent: Int,
    val danger: Int,
    val warning: Int,
    val modified: Int,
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
    val currentLineHighlightColor: Int = 0x12FFFFFF.toInt(),
    val whitespaceColor: Int = 0x556E7681.toInt()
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
            // UI Semantic Roles
            pageBackground = 0xFF222226.toInt(),
            editorBackground = 0xFF17171A.toInt(),
            surface = 0xFF222226.toInt(),
            surfacePopup = 0xFF2B2B30.toInt(),
            outline = 0xFF36363C.toInt(),
            textPrimary = 0xFFECECF0.toInt(),
            textSecondary = 0xFFA9A9B4.toInt(),
            textMuted = 0xFFA9A9B4.toInt(),
            accent = 0xFFC4A7FF.toInt(),
            accentBg = 0xFF392F4B.toInt(),
            managerSelected = 0xFF403651.toInt(),
            managerSelectedTitle = 0xFFCEB3FF.toInt(), // Keep the original title contrast on the lighter fill.
            onAccent = 0xFF202124.toInt(),
            danger = 0xFFFF8585.toInt(),
            warning = 0xFFFFC267.toInt(),
            modified = 0xFFFFA657.toInt(),
            // Editor
            backgroundColor = 0xFF17171A.toInt(),
            textColor = 0xFFECECF0.toInt(),
            gutterBackgroundColor = 0xFF17171A.toInt(),
            gutterTextColor = 0xFFA9A9B4.toInt(),
            activeLineNumberColor = 0xFFC4A7FF.toInt(),
            cursorColor = 0xFFC4A7FF.toInt(),
            selectionColor = 0xFF403358.toInt(),
            keywordColor = 0xFFC4A7FF.toInt(),
            typeColor = 0xFF79C0FF.toInt(),
            stringColor = 0xFF87DEC2.toInt(),
            commentColor = 0xFFA9A9B4.toInt(),
            numberColor = 0xFFFFC267.toInt(),
            functionColor = 0xFFD2A8FF.toInt(),
            operatorColor = 0xFF79C0FF.toInt(),
            punctuationColor = 0xFFECECF0.toInt(),
            tagColor = 0xFF7EE787.toInt(),
            attributeColor = 0xFF79C0FF.toInt(),
            preprocessorColor = 0xFFFFA657.toInt(),
            currentLineHighlightColor = 0xFF29292F.toInt(),
            whitespaceColor = 0x778B949E.toInt()
        )

        val AMOLED = DARK.copy(
            id = "amoled",
            managerSelected = 0xFF35294A.toInt(),
            managerSelectedTitle = DARK.accent,
            displayName = "AMOLED Black",
            pageBackground = Color.BLACK,
            editorBackground = Color.BLACK,
            backgroundColor = Color.BLACK,
            gutterBackgroundColor = Color.BLACK,
            surface = Color.BLACK,
            surfacePopup = 0xFF171719.toInt(),
            outline = 0xFF26262B.toInt(),
            textPrimary = 0xFFE8E8EC.toInt(),
            textColor = 0xFFE8E8EC.toInt(),
            punctuationColor = 0xFFE8E8EC.toInt(),
            textSecondary = 0xFFA5A5AF.toInt(),
            textMuted = 0xFFA5A5AF.toInt(),
            gutterTextColor = 0xFFA5A5AF.toInt(),
            commentColor = 0xFFA5A5AF.toInt(),
            currentLineHighlightColor = 0xFF151518.toInt()
        )

        val LIGHT = EditorTheme(
            id = "light",
            displayName = "Light",
            // UI Semantic Roles
            pageBackground = 0xFFF5F5F8.toInt(),
            editorBackground = 0xFFFFFFFF.toInt(),
            surface = 0xFFF5F5F8.toInt(),
            surfacePopup = 0xFFFFFFFF.toInt(),
            outline = 0xFFE2E2E8.toInt(),
            textPrimary = 0xFF202124.toInt(),
            textSecondary = 0xFF62636D.toInt(),
            textMuted = 0xFF62636D.toInt(),
            accent = 0xFF7046BC.toInt(),
            accentBg = 0xFFEBE3FC.toInt(),
            managerSelected = 0xFFEBE3FC.toInt(),
            managerSelectedTitle = 0xFF7046BC.toInt(),
            onAccent = 0xFFFFFFFF.toInt(),
            danger = 0xFFA32937.toInt(),
            warning = 0xFF895100.toInt(),
            modified = 0xFFB45309.toInt(),
            // Editor
            backgroundColor = 0xFFFFFFFF.toInt(),
            textColor = 0xFF202124.toInt(),
            gutterBackgroundColor = 0xFFFFFFFF.toInt(),
            gutterTextColor = 0xFF62636D.toInt(),
            activeLineNumberColor = 0xFF7046BC.toInt(),
            cursorColor = 0xFF7046BC.toInt(),
            selectionColor = 0xFFE4D8F9.toInt(),
            keywordColor = 0xFF7046BC.toInt(),
            typeColor = 0xFF165C92.toInt(),
            stringColor = 0xFF12674D.toInt(),
            commentColor = 0xFF62636D.toInt(),
            numberColor = 0xFF895100.toInt(),
            functionColor = 0xFF7046BC.toInt(),
            operatorColor = 0xFF202124.toInt(),
            punctuationColor = 0xFF202124.toInt(),
            tagColor = 0xFF7046BC.toInt(),
            attributeColor = 0xFF165C92.toInt(),
            preprocessorColor = 0xFF895100.toInt(),
            currentLineHighlightColor = 0xFFF2F2F7.toInt(),
            whitespaceColor = 0x8862636D.toInt()
        )

        fun resolve(context: Context, themeId: String, systemDarkAmoled: Boolean = false): EditorTheme {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return resolve(themeId, night == Configuration.UI_MODE_NIGHT_YES, systemDarkAmoled)
        }

        fun resolve(themeId: String, night: Boolean, systemDarkAmoled: Boolean): EditorTheme =
            when (themeId.lowercase()) {
                "dark" -> DARK
                "amoled" -> AMOLED
                "light" -> LIGHT
                else -> when {
                    !night -> LIGHT
                    systemDarkAmoled -> AMOLED
                    else -> DARK
                }
            }
    }
}
