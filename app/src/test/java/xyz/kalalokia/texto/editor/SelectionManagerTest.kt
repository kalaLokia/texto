package xyz.kalalokia.texto.editor

import org.junit.Assert.*
import org.junit.Test

class SelectionManagerTest {

    @Test
    fun testCursorPlacementAndClamping() {
        val sm = SelectionManager()
        assertEquals(0, sm.cursorOffset)
        assertFalse(sm.hasSelection)

        sm.setCursor(15, totalLength = 10)
        assertEquals(10, sm.cursorOffset)
        assertFalse(sm.hasSelection)

        sm.setCursor(-5, totalLength = 10)
        assertEquals(0, sm.cursorOffset)
    }

    @Test
    fun testSelectionRange() {
        val sm = SelectionManager()
        sm.setSelection(2, 8, totalLength = 20)
        assertTrue(sm.hasSelection)
        assertEquals(2, sm.minOffset)
        assertEquals(8, sm.maxOffset)
        assertEquals(6, sm.length)

        // Reversed selection (dragging backwards)
        sm.setSelection(10, 4, totalLength = 20)
        assertTrue(sm.hasSelection)
        assertEquals(4, sm.minOffset)
        assertEquals(10, sm.maxOffset)
        assertEquals(6, sm.length)

        sm.clearSelection()
        assertFalse(sm.hasSelection)
        assertEquals(4, sm.cursorOffset)
    }

    @Test
    fun testMoveCursorLeftRight() {
        val sm = SelectionManager()
        sm.setCursor(5, totalLength = 10)

        assertEquals(4, sm.moveCursorLeft(10))
        assertEquals(5, sm.moveCursorRight(10))

        // When selection is active, left collapses to start
        sm.setSelection(3, 7, totalLength = 10)
        assertEquals(3, sm.moveCursorLeft(10))
        assertFalse(sm.hasSelection)

        // When selection is active, right collapses to end
        sm.setSelection(2, 6, totalLength = 10)
        assertEquals(6, sm.moveCursorRight(10))
        assertFalse(sm.hasSelection)
    }
}
