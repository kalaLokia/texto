package xyz.kalalokia.texto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import xyz.kalalokia.texto.theme.EditorTheme

class EditorThemeTest {
    @Test
    fun amoledPreferenceOnlyChangesSystemNight() {
        for (id in listOf("FOLLOW_SYSTEM", "system")) {
            assertSame(EditorTheme.LIGHT, EditorTheme.resolve(id, false, true))
            assertSame(EditorTheme.DARK, EditorTheme.resolve(id, true, false))
            assertSame(EditorTheme.AMOLED, EditorTheme.resolve(id, true, true))
        }
        for (theme in listOf(EditorTheme.LIGHT, EditorTheme.DARK, EditorTheme.AMOLED)) {
            for (night in listOf(false, true)) {
                assertSame(theme, EditorTheme.resolve(theme.id.uppercase(), night, true))
                assertSame(theme, EditorTheme.resolve(theme.id, night, false))
            }
        }
    }

    @Test
    fun lightSyntaxAndGutterUseOpaqueContrastColors() {
        val light = EditorTheme.LIGHT
        assertEquals(0xFF62636D.toInt(), light.gutterTextColor)
        assertEquals(light.gutterTextColor, light.commentColor)
        assertEquals(0xFF7046BC.toInt(), light.activeLineNumberColor)
        assertEquals(light.accent, light.keywordColor)
        assertEquals(0xFF895100.toInt(), light.numberColor)
        assertEquals(0xFF12674D.toInt(), light.stringColor)
        assertEquals(0xFF165C92.toInt(), light.attributeColor)
        assertEquals(light.textColor, light.punctuationColor)
    }
}
