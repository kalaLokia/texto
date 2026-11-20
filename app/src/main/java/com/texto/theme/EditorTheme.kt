package com.texto.theme

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import com.texto.core.DocumentWrapper.TokenType

data class EditorTheme(
    val id: String,
    val displayName: String,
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
            backgroundColor = Color.parseColor("#121212"),
            textColor = Color.parseColor("#E6EDF3"),
            gutterBackgroundColor = Color.parseColor("#121212"),
            gutterTextColor = Color.parseColor("#6E7681"),
            activeLineNumberColor = Color.parseColor("#E6EDF3"),
            cursorColor = Color.parseColor("#BB86FC"),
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
            backgroundColor = Color.parseColor("#000000"),
            textColor = Color.parseColor("#F0F6FC"),
            gutterBackgroundColor = Color.parseColor("#000000"),
            gutterTextColor = Color.parseColor("#6E7681"),
            activeLineNumberColor = Color.parseColor("#F0F6FC"),
            cursorColor = Color.parseColor("#BB86FC"),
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
            backgroundColor = Color.parseColor("#FAFAFA"),
            textColor = Color.parseColor("#24292E"),
            gutterBackgroundColor = Color.parseColor("#F6F8FA"),
            gutterTextColor = Color.parseColor("#959DA5"),
            activeLineNumberColor = Color.parseColor("#24292E"),
            cursorColor = Color.parseColor("#6200EE"),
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
