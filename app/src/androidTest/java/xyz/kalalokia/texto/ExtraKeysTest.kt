package xyz.kalalokia.texto

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.data.SettingsStore
import xyz.kalalokia.texto.editor.ExtraKeyRow
import xyz.kalalokia.texto.editor.ModifierState
import xyz.kalalokia.texto.ui.MainActivity
import xyz.kalalokia.texto.ui.SettingsActivity

@RunWith(AndroidJUnit4::class)
class ExtraKeysTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private fun ExtraKeyRow.key(name: String) = findViewWithTag<Button>(name)!!

    private fun withRows(test: ActivityScenario<MainActivity>.() -> Unit) {
        DraftStore(context).clearAllDrafts()
        val store = SettingsStore(context)
        val main = store.keyRowKeys
        val top = store.topRowKeys
        val enabled = store.extraKeysEnabled
        val second = store.secondRowEnabled
        try {
            store.keyRowKeys = SettingsStore.DEFAULT_KEY_ROW_KEYS + listOf("PgUp", "PgDn", "/")
            store.topRowKeys = listOf("Shift", "Alt", "Ctrl") + SettingsStore.DEFAULT_TOP_ROW + listOf("Home", "End")
            store.extraKeysEnabled = true
            store.secondRowEnabled = true
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.test()
            }
        } finally {
            store.keyRowKeys = main
            store.topRowKeys = top
            store.extraKeysEnabled = enabled
            store.secondRowEnabled = second
        }
    }

    @Test fun switchingTabsCancelsPendingAndRepeatingDelete() = withRows {
        val original = "A".repeat(120)
        val untouched = "Keep this text"
        onActivity { a ->
            a.tabManager.createNewTab("B", untouched)
            a.tabManager.createNewTab("A", original)
            a.switchToEditMode(true)
            a.findViewById<ExtraKeyRow>(R.id.extraKeyRow).configureKeys(listOf("Del"))
        }
        until { it.findViewById<View>(R.id.extraKeyRow).isShown }
        for (alreadyRepeating in listOf(false, true)) {
            onActivity { a ->
                a.editorView.selectionManager.setCursor(0, original.length)
                a.editorView.onTextOrSelectionChanged()
            }
            instrumentation.waitForIdleSync()
            val down = SystemClock.uptimeMillis()
            fun touch(action: Int) = onActivity { a ->
                val row = a.findViewById<ExtraKeyRow>(R.id.extraKeyRow)
                val key = row.key("Del")
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                    key.left + key.width / 2f - row.scrollX, row.height / 2f, 0)
                row.dispatchTouchEvent(event)
                event.recycle()
            }
            touch(MotionEvent.ACTION_DOWN)
            if (alreadyRepeating) until { it.editorView.document!!.getUtf16Length() < original.length - 1 }
            onActivity { a ->
                assertTrue(a.tabManager.prevTab())
                assertEquals("B", a.tabManager.activeTab!!.title)
                a.editorView.selectionManager.setCursor(0, untouched.length)
                a.editorView.onTextOrSelectionChanged()
            }
            SystemClock.sleep(if (alreadyRepeating) 230L else android.view.ViewConfiguration.getLongPressTimeout() + 240L)
            touch(MotionEvent.ACTION_UP)
            instrumentation.waitForIdleSync()
            onActivity { a ->
                val doc = a.editorView.document!!
                assertEquals(untouched, doc.getTextSlice(0, doc.getUtf16Length()))
                assertTrue(a.tabManager.nextTab())
            }
        }
    }

    @Test fun holdArrowRepeatsUntilRelease() = withRows {
        val down = SystemClock.uptimeMillis()
        fun touch(action: Int) = onActivity { a ->
            val row = a.findViewById<ExtraKeyRow>(R.id.extraKeyRow)
            val key = row.key("←")
            val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                key.left + key.width / 2f - row.scrollX, row.height / 2f, 0)
            row.dispatchTouchEvent(e)
            e.recycle()
        }
        onActivity { a ->
            a.editorView.insertTextAtCursor("a".repeat(100))
            a.switchToEditMode(true)
        }
        until { it.findViewById<View>(R.id.extraKeyRow).isShown }
        instrumentation.waitForIdleSync()
        touch(MotionEvent.ACTION_DOWN)
        until { it.editorView.selectionManager.end <= 97 }
        touch(MotionEvent.ACTION_UP)
        var released = 0
        onActivity { released = it.editorView.selectionManager.end }
        SystemClock.sleep(230)
        onActivity { assertEquals(released, it.editorView.selectionManager.end) }
    }

    @Test fun alternateSymbolAndShiftAtDocumentEdges() = withRows {
        onActivity { a ->
            val editor = a.editorView
            val row = a.findViewById<ExtraKeyRow>(R.id.topKeyRow)
            row.key("(").performLongClick()
            assertEquals(")", editor.document!!.getTextSlice(0, 1))
            editor.insertTextAtCursor("ab\nxyz")
            editor.selectionManager.setCursor(2, 7)
            editor.moveCursorUp(true)
            assertEquals(2, editor.selectionManager.start)
            assertEquals(0, editor.selectionManager.end)
            editor.selectionManager.setCursor(5, 7)
            editor.moveCursorDown(true)
            assertEquals(5, editor.selectionManager.start)
            assertEquals(7, editor.selectionManager.end)
        }
    }

    @Test fun trimJoiningCrLfSurvivesUndoAndRedo() {
        xyz.kalalokia.texto.core.DocumentWrapper.fromText("a\r  \nb").use { doc ->
            val before = doc.endingSummary()
            doc.stageTool("TRIM", 2, 2, 2)
            val joined = doc.endingSummary()
            assertEquals(1, joined.crlf)
            assertFalse(doc.mixedEndings)
            doc.undo()
            assertEquals(before, doc.endingSummary())
            doc.redo()
            assertEquals(joined, doc.endingSummary())
            doc.insert(2, "x")
            assertEquals(before, doc.endingSummary())
        }
    }

    @Test fun keyboardSettingsRetainBothLayoutsWhileHidden() {
        val store = SettingsStore(context)
        val enabled = store.extraKeysEnabled
        val second = store.secondRowEnabled
        val top = store.topRowKeys
        val main = store.keyRowKeys
        try {
            store.extraKeysEnabled = true
            store.secondRowEnabled = false
            store.topRowKeys = listOf("Shift", "{", "}")
            store.keyRowKeys = emptyList()
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    a.findViewById<View>(R.id.categoryKeyboard).performClick()
                    assertNull(a.findViewById<View>(R.id.upperPreview))
                    a.findViewById<View>(R.id.switchSecondRow).performClick()
                    assertTrue(a.findViewById<View>(R.id.upperPreview).isEnabled)
                    a.findViewById<View>(R.id.switchExtraKeys).performClick()
                    assertFalse(a.findViewById<View>(R.id.switchSecondRow).isEnabled)
                    assertFalse(a.findViewById<View>(R.id.rowKeyRowCustomizer).isEnabled)
                }
                scenario.recreate()
                scenario.onActivity { a ->
                    a.findViewById<View>(R.id.switchExtraKeys).performClick()
                    assertTrue(store.secondRowEnabled)
                    assertEquals(listOf("Shift", "{", "}"), store.topRowKeys)
                    assertTrue(store.keyRowKeys.isEmpty())
                }
            }
        } finally {
            store.extraKeysEnabled = enabled
            store.secondRowEnabled = second
            store.keyRowKeys = main
            store.topRowKeys = top
        }
    }

    @Test fun modifiersCombineAcrossRowsReverseAndRelease() = withRows {
        onActivity { activity ->
            val view = activity.editorView
            val main = activity.findViewById<ExtraKeyRow>(R.id.extraKeyRow)
            val top = activity.findViewById<ExtraKeyRow>(R.id.topKeyRow)
            view.insertTextAtCursor("one two")
            val sel = view.selectionManager
            sel.setCursor(4, 7)
            top.key("Shift").performClick()
            main.key("Ctrl").performClick()
            main.key("←").performClick()
            assertEquals(4, sel.start)
            assertEquals(3, sel.end)
            assertFalse(top.isShiftActive())
            assertFalse(main.isCtrlActive())
            for (key in listOf("Alt", "Shift")) {
                repeat(2) { top.key(key).performClick() }
                assertTrue(top.key(key).contentDescription.contains("locked"))
            }
            repeat(2) { main.key("→").performClick() }
            assertEquals(4, sel.start)
            assertEquals(7, sel.end)
            assertEquals(ModifierState.LOCKED, main.shiftState)
            assertEquals(ModifierState.LOCKED, main.altState)
            top.key("Alt").performClick()
            repeat(2) { main.key("Ctrl").performClick() }
            top.key("Home").performClick()
            assertEquals(4, sel.start)
            assertEquals(0, sel.end)
            assertEquals(ModifierState.LOCKED, top.ctrlState)
            top.key("Ctrl").performClick()
            top.key("Shift").performClick()
            assertFalse(main.isCtrlActive())
            assertFalse(main.isShiftActive())
            top.key("Shift").performClick()
            main.key("/").performClick()
            assertFalse(main.isShiftActive())
        }
    }

    @Test fun imeUsesSharedShiftAndOnlyLiveConnectionsCanEdit() = withRows {
        onActivity { activity ->
            val view = activity.editorView
            val top = activity.findViewById<ExtraKeyRow>(R.id.topKeyRow)
            val input = view.onCreateInputConnection(EditorInfo())!!
            val other = view.onCreateInputConnection(EditorInfo())!!
            top.key("Shift").performClick()
            assertTrue(input.setComposingText("a", 1))
            assertTrue(input.setComposingText("ab", 1))
            assertTrue(input.commitText("ab", 1))
            assertEquals("Ab", view.document!!.getLine(0))
            assertFalse(top.isShiftActive())
            top.key("Shift").performClick()
            assertTrue(input.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
            assertEquals(2, view.selectionManager.start)
            assertEquals(1, view.selectionManager.end)
            input.closeConnection()
            assertFalse(input.commitText("late", 1))
            activity.tabManager.createNewTab(initialText = "safe")
            assertFalse(other.commitText("stale", 1))
            assertEquals("safe", view.document!!.getLine(0))
        }
    }

    @Test fun dragCannotTypeOrArmEvenOnShortRow() {
        instrumentation.runOnMainSync {
            val row = ExtraKeyRow(context)
            row.configureKeys(listOf("Shift", "#"))
            var inserts = 0
            row.onInsertText = { inserts++ }
            row.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.AT_MOST))
            row.layout(0, 0, 1000, row.measuredHeight)
            for (label in row.currentKeys) {
                val key = row.key(label)
                val x = key.left + key.width / 2f
                val time = SystemClock.uptimeMillis()
                fun event(action: Int, delta: Float) {
                    val e = MotionEvent.obtain(time, time + 10, action, x + delta, row.height / 2f, 0)
                    row.dispatchTouchEvent(e)
                    e.recycle()
                }
                event(MotionEvent.ACTION_DOWN, 0f)
                event(MotionEvent.ACTION_MOVE, 48f)
                event(MotionEvent.ACTION_UP, 0f)
            }
            assertFalse(row.isShiftActive())
            assertEquals(0, inserts)
        }
    }

    private fun ActivityScenario<MainActivity>.until(check: (MainActivity) -> Boolean) {
        repeat(100) {
            var ready = false
            onActivity { ready = check(it) }
            if (ready) return
            SystemClock.sleep(25)
        }
        fail("Timed out waiting for tool")
    }

    @Test fun reversedBlockMoveTracksBookmarksAndUndoesOnce() = withRows {
        onActivity { a ->
            val view = a.editorView
            view.insertTextAtCursor("a\nb\nc\nd")
            view.selectionManager.setSelection(6, 2, 7)
            view.toggleBookmark(2)
            a.textTools.run(ExtraKeyRow.KeyAction.UP, false)
        }
        until { it.editorView.document!!.getLine(0, true) == "b" }
        onActivity { a ->
            val view = a.editorView
            assertEquals(4, view.selectionManager.start)
            assertEquals(0, view.selectionManager.end)
            assertEquals(listOf(1), view.document!!.bookmarks())
            assertTrue(view.undo())
            assertEquals("a\nb\nc\nd", view.document!!.getTextSlice(0, 7))
            assertEquals(listOf(2), view.document!!.bookmarks())
        }
    }

    @Test fun toolsRestoreRangeAndRejectStaleOrLockedPreviews() = withRows {
        fun MainActivity.applyButton() = currentBottomSheet?.window?.decorView
            ?.findViewWithTag<Button>("applyTool")
        onActivity { a ->
            val view = a.editorView
            view.insertTextAtCursor("b\na\nc")
            view.selectionManager.setSelection(4, 0, 5)
            a.textTools.run(ExtraKeyRow.KeyAction.CASE, false)
            a.currentBottomSheet!!.dismiss()
        }
        until { it.currentBottomSheet == null }
        onActivity { a ->
            assertEquals(4, a.editorView.selectionManager.start)
            assertEquals(0, a.editorView.selectionManager.end)
            a.textTools.run(ExtraKeyRow.KeyAction.SORT, false)
        }
        until { it.applyButton()?.isEnabled == true }
        onActivity { a ->
            val doc = a.editorView.document!!
            doc.insert(5, "!")
            a.applyButton()!!.performClick()
            assertEquals("b\na\nc!", doc.getTextSlice(0, 6))
        }
        until { it.currentBottomSheet == null }
        onActivity { it.textTools.run(ExtraKeyRow.KeyAction.SORT, false) }
        until { it.applyButton()?.isEnabled == true }
        onActivity { a ->
            val doc = a.editorView.document!!
            doc.setReadOnly(true)
            a.applyButton()!!.performClick()
            assertEquals("b\na\nc!", doc.getTextSlice(0, 6))
        }
    }

    @Test fun twoRapidTabsPublishInOrderAndUndoIndividually() = withRows {
        val lines = 4096
        val original = "x\n".repeat(lines)
        onActivity { a ->
            val view = a.editorView
            view.tabWidth = 2
            view.useSpacesForTab = true
            view.insertTextAtCursor(original)
            view.selectionManager.setSelection(original.length, 0, original.length)
            view.requestFocus()
            // Neither worker callback can run until this main-thread block returns.
            repeat(2) {
                a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB))
            }
        }
        until { it.editorView.document!!.getUtf16Length() == lines * 6 }
        onActivity { a ->
            val view = a.editorView
            val doc = view.document!!
            assertEquals("    x\n".repeat(lines), doc.getTextSlice(0, doc.getUtf16Length()))
            assertEquals(lines * 6, view.selectionManager.start)
            assertEquals(4, view.selectionManager.end)
            assertTrue(view.undo())
            assertEquals("  x\n".repeat(lines), doc.getTextSlice(0, doc.getUtf16Length()))
            assertTrue(view.undo())
            assertEquals(original, doc.getTextSlice(0, doc.getUtf16Length()))
        }
    }

    @Test fun denseTrimAndOversizedSortRemainSafe() {
        val large = InstrumentationRegistry.getArguments().getString("largeFiles") == "true"
        val file = java.io.File.createTempFile("dense", ".txt", context.cacheDir)
        try {
            val chunk = "a\n".repeat(50_000).toByteArray()
            file.outputStream().buffered().use { stream ->
                repeat(if (large) 1000 else 4) { stream.write(chunk) }
            }
            xyz.kalalokia.texto.core.DocumentWrapper.openDraft(file.path).use { doc ->
                val n = doc.getUtf16Length()
                val version = doc.fileVersion()
                assertArrayEquals(intArrayOf(-1, -1), doc.stageTool("ASC", 0, n, 4))
                assertTrue(doc.stageTool("TRIM", 0, n, 4).isEmpty())
                assertEquals(version, doc.fileVersion())
                assertFalse(doc.canUndo())
            }
        } finally {
            file.delete()
        }
    }

    @Test fun tabAndShiftTabPreserveReversedScope() = withRows {
        fun MainActivity.tab(meta: Int) {
            editorView.requestFocus()
            dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB, 0, meta))
        }
        onActivity { a ->
            val view = a.editorView
            view.tabWidth = 2
            view.useSpacesForTab = true
            view.insertTextAtCursor("a\nb\nc")
            view.selectionManager.setSelection(4, 0, 5)
            a.tab(0)
        }
        until { it.editorView.document!!.getUtf16Length() == 9 }
        onActivity { a ->
            assertEquals("  a\n  b\nc", a.editorView.document!!.getTextSlice(0, 9))
            assertEquals(8, a.editorView.selectionManager.start)
            a.tab(KeyEvent.META_SHIFT_ON)
        }
        until { it.editorView.document!!.getUtf16Length() == 5 }
        onActivity { assertEquals(4, it.editorView.selectionManager.start) }
    }

    @Test fun dismissToolsInBothOrientationsKeepsSelectionAndScrolledViewport() = withRows {
        for ((request, orientation) in listOf(
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE to android.content.res.Configuration.ORIENTATION_LANDSCAPE,
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT to android.content.res.Configuration.ORIENTATION_PORTRAIT
        )) {
            onActivity { it.requestedOrientation = request }
            until { it.resources.configuration.orientation == orientation && it.hasWindowFocus() }
            // Restoring the IME during rotation can scroll the caret into view.
            // Measure only the viewport change caused by opening and closing the sheet.
            onActivity { it.editorView.hideKeyboard() }
            until { a ->
                val root = a.window.decorView
                val ime = androidx.core.view.WindowInsetsCompat.Type.ime()
                androidx.core.view.ViewCompat.getRootWindowInsets(root)?.isVisible(ime) == false &&
                    !root.isLayoutRequested && !a.editorView.isLayoutRequested
            }
            instrumentation.waitForIdleSync()
            var y = 0f
            onActivity { a ->
                val editor = a.editorView
                if (editor.document!!.getUtf16Length() == 0) editor.insertTextAtCursor("line\n".repeat(200))
                editor.selectionManager.setSelection(308, 302, 1000)
                editor.setScrollOffsets(0f, editor.lineHeight * 59)
                y = editor.scrollYOffset
                a.textTools.run(ExtraKeyRow.KeyAction.CASE, false)
            }
            instrumentation.waitForIdleSync()
            onActivity { it.currentBottomSheet!!.dismiss() }
            until { it.currentBottomSheet == null }
            onActivity { a ->
                assertEquals(308, a.editorView.selectionManager.start)
                assertEquals(302, a.editorView.selectionManager.end)
                assertEquals(y, a.editorView.scrollYOffset, 1f)
            }
        }
    }

    @Test fun shallowImeWindowKeepsEditorAndBothToolStripsReachable() = withRows {
        onActivity { a ->
            val root = a.findViewById<View>(R.id.rootLayout)
            val ime = androidx.core.view.WindowInsetsCompat.Type.ime()
            val height = (108 * a.resources.displayMetrics.density).toInt()
            val insets = androidx.core.view.WindowInsetsCompat.Builder()
                .setInsets(ime, androidx.core.graphics.Insets.of(0, 0, 0, root.height - height))
                .setVisible(ime, true).build()
            a.applyEditorInsets(root, insets)
            val wrench = a.findViewById<View>(R.id.keyTools)
            wrench.performClick()
            root.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
            root.layout(root.left, root.top, root.right, root.bottom)
            val quick = a.findViewById<View>(R.id.quickKeyRow)
            val main = a.findViewById<View>(R.id.extraKeyRow)
            assertTrue(a.editorView.height > 0)
            assertTrue(quick.isShown && main.isShown && wrench.isShown)
            assertTrue(quick.width in 1 until root.width)
            assertTrue(kotlin.math.abs(quick.height - wrench.height) <= 1)
            a.applyEditorInsets(root,
                androidx.core.view.WindowInsetsCompat.Builder().setVisible(ime, false).build())
            assertTrue(a.findViewById<View>(R.id.topBar).isShown)
        }
    }

    @Test fun wrenchAndRowsKeepScrollSelectionAndButtonIdentity() = withRows {
        onActivity { activity ->
            val view = activity.editorView
            val main = activity.findViewById<ExtraKeyRow>(R.id.extraKeyRow)
            val top = activity.findViewById<ExtraKeyRow>(R.id.topKeyRow)
            val tools = activity.findViewById<View>(R.id.keyTools)
            val dock = activity.findViewById<View>(R.id.keyDock)
            // Exercise layout even on an emulator configured with a physical keyboard.
            val ime = androidx.core.view.WindowInsetsCompat.Type.ime()
            activity.applyEditorInsets(activity.findViewById(R.id.rootLayout),
                androidx.core.view.WindowInsetsCompat.Builder()
                    .setInsets(ime, androidx.core.graphics.Insets.of(0, 0, 0, 300))
                    .setVisible(ime, true).build())
            assertTrue(dock.isShown && top.isShown)
            dock.measure(View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.AT_MOST))
            dock.layout(0, 0, 640, dock.measuredHeight)
            val fixed = tools.left
            val key = main.key("Tab")
            main.scrollTo(180, 0)
            top.scrollTo(95, 0)
            assertEquals(180, main.scrollX)
            assertEquals(95, top.scrollX)
            assertEquals(fixed, tools.left)
            view.insertTextAtCursor("sample")
            view.selectionManager.setSelection(6, 2, 6)
            tools.performClick()
            assertTrue(tools.isSelected)
            assertEquals(View.GONE, top.visibility)
            assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.quickKeyRow).visibility)
            tools.performClick()
            assertEquals(6, view.selectionManager.start)
            assertEquals(2, view.selectionManager.end)
            assertEquals(180, main.scrollX)
            assertEquals(95, top.scrollX)
            assertSame(key, main.key("Tab"))
            activity.applySettings()
            assertSame(key, main.key("Tab"))
            assertEquals(180, main.scrollX)
            assertEquals(95, top.scrollX)
            val tab = activity.tabManager.activeTab!!
            tab.isReadOnly = true
            view.document!!.setReadOnly(true)
            main.key("/").performClick()
            main.key("Tab").performClick()
            assertEquals("sample", view.document!!.getLine(0))
        }
    }
}
