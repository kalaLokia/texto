package xyz.kalalokia.texto.editor

import org.junit.Assert.assertEquals
import org.junit.Test

class ViewportMathTest {

    @Test
    fun scrubberRespectsBackInsetsAndGutterOnBothEdges() {
        fun hit(x: Float, left: Boolean) = ViewportMath.scrubHit(x, 400, left, 24, 40f, 48f)
        assertEquals(false, hit(399f, false))
        assertEquals(true, hit(366f, false))
        assertEquals(false, hit(15f, true))
        assertEquals(false, hit(39f, true))
        assertEquals(true, hit(55f, true))
        assertEquals(false, hit(110f, true))
        assertEquals(false, ViewportMath.scrubHit(20f, 400, true, 24, 0f, 48f))
    }

    @Test
    fun scrubFractionPreservesGrabPointAndReachesBothEnds() {
        assertEquals(0f, ViewportMath.scrubFraction(-20f, 15f, 100f, 20f))
        assertEquals(0.5f, ViewportMath.scrubFraction(55f, 15f, 100f, 20f))
        assertEquals(1f, ViewportMath.scrubFraction(100f, 15f, 100f, 20f))
        assertEquals(0f, ViewportMath.scrubFraction(8f, 2f, 10f, 10f))
        assertEquals(499999, ViewportMath.scrubRow(1f, 500000))
        assertEquals(0, ViewportMath.scrubRow(1f, 1))
    }

    @Test
    fun horizontalReadsStayBoundedFarFromTheStart() {
        assertEquals(0..14, ViewportMath.visibleColumns(0f, 100, 10f))
        assertEquals(999998..1000012, ViewportMath.visibleColumns(10000000f, 100, 10f))
    }

    @Test
    fun giantLineHighlightVisitsOnlyVisibleRows() {
        assertEquals(500000..500030, ViewportMath.visibleRows(10, 1000000, 500000, 500030))
        assertEquals(20..21, ViewportMath.visibleRows(20, 2, 10, 30))
        assertEquals(true, ViewportMath.visibleRows(0, 10, 20, 30).isEmpty())
    }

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
