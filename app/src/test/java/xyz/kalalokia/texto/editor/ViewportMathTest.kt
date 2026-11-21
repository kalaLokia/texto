package xyz.kalalokia.texto.editor

import org.junit.Assert.assertEquals
import org.junit.Test

class ViewportMathTest {

    @Test
    fun testComputeFirstVisibleLine() {
        val lineHeight = 40f
        assertEquals(0, ViewportMath.computeFirstVisibleLine(0f, lineHeight))
        assertEquals(0, ViewportMath.computeFirstVisibleLine(20f, lineHeight))
        assertEquals(1, ViewportMath.computeFirstVisibleLine(40f, lineHeight))
        assertEquals(2, ViewportMath.computeFirstVisibleLine(85f, lineHeight))
    }

    @Test
    fun testComputeVisibleLineCount() {
        val lineHeight = 40f
        val viewHeight = 800f
        // 800 / 40 = 20 lines visible + 2 buffer lines = 22
        assertEquals(22, ViewportMath.computeVisibleLineCount(viewHeight, lineHeight))
    }

    @Test
    fun testComputeGutterWidth() {
        val charWidth = 20f
        val padding = 16f
        // 9 lines -> 1 digit: 1 * 20 + 16 = 36
        assertEquals(36f, ViewportMath.computeGutterWidth(9, charWidth, padding), 0.01f)
        // 99 lines -> 2 digits: 2 * 20 + 16 = 56
        assertEquals(56f, ViewportMath.computeGutterWidth(99, charWidth, padding), 0.01f)
        // 1000 lines -> 4 digits: 4 * 20 + 16 = 96
        assertEquals(96f, ViewportMath.computeGutterWidth(1000, charWidth, padding), 0.01f)
    }

    @Test
    fun testComputeMaxScrollY() {
        val lineHeight = 40f
        val viewHeight = 800f
        // 10 lines * 40 = 400 < 800 -> cannot scroll (0)
        assertEquals(0f, ViewportMath.computeMaxScrollY(10, lineHeight, viewHeight), 0.01f)
        // 100 lines * 40 = 4000 - 800 = 3200
        assertEquals(3200f, ViewportMath.computeMaxScrollY(100, lineHeight, viewHeight), 0.01f)
    }

    @Test
    fun testClampFontSize() {
        assertEquals(16f, ViewportMath.clampFontSize(16f, 8f, 32f), 0.01f)
        assertEquals(8f, ViewportMath.clampFontSize(6f, 8f, 32f), 0.01f)
        assertEquals(32f, ViewportMath.clampFontSize(40f, 8f, 32f), 0.01f)
    }
}
