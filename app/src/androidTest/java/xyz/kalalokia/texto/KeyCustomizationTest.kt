package xyz.kalalokia.texto

import android.content.Intent
import android.view.View
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import android.view.inspector.WindowInspector
import android.widget.ListView
import android.widget.TextView
import androidx.core.view.allViews
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import xyz.kalalokia.texto.data.SettingsStore
import xyz.kalalokia.texto.editor.ExtraKeyRow
import xyz.kalalokia.texto.ui.KeyRowCustomizerActivity
import xyz.kalalokia.texto.ui.SettingsActivity

@SdkSuppress(minSdkVersion = 29)
class KeyCustomizationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun interact(name: String, predicate: (View) -> Boolean, action: (View) -> Unit) {
        repeat(60) {
            var found = false
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                val view = WindowInspector.getGlobalWindowViews().asReversed().asSequence()
                    .flatMap { it.allViews }.firstOrNull { it.isShown && predicate(it) }
                if (view != null) {
                    action(view)
                    found = true
                }
            }
            if (found) return
            android.os.SystemClock.sleep(30)
        }
        fail("Missing $name")
    }

    private fun tap(name: String) = interact(name, {
        (it is TextView && it.text.toString() == name && it.tag != name) ||
            (name.startsWith("Hide ") && it.contentDescription?.toString() == name)
    }) {
        val parent = it.parent
        if (parent is ListView) parent.performItemClick(it, parent.getPositionForView(it), 0)
        else it.performClick()
    }

    private fun search(query: String, result: String) {
        interact("Search", { it is EditText }) { (it as EditText).setText(query) }
        interact(result, { it is TextView && it.text.toString() == result }) {}
    }

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val settings = SettingsStore(context)

    @Test fun addInSelectionOrderMoveAcrossRowsAndUndoHide() {
        val main = settings.keyRowKeys
        val top = settings.topRowKeys
        val second = settings.secondRowEnabled
        try {
            settings.secondRowEnabled = true
            settings.topRowKeys = listOf("#")
            settings.keyRowKeys = emptyList()
            ActivityScenario.launch(KeyRowCustomizerActivity::class.java).use { scenario ->
                interact("Button", { it.id == R.id.addKeys }) { it.performClick() }
                tap("Shift")
                tap("Ctrl")
                tap("Add 2 keys")
                assertEquals(listOf("Shift", "Ctrl"), settings.keyRowKeys)
                tap("Hide Ctrl")
                assertEquals(listOf("Shift"), settings.keyRowKeys)
                tap("Undo")
                tap("Shift")
                tap("Move to Top row")
                assertEquals(listOf("#", "Shift"), settings.topRowKeys)
                assertEquals(listOf("Ctrl"), settings.keyRowKeys)
                scenario.onActivity { activity ->
                    assertEquals(settings.topRowKeys, activity.findViewById<ExtraKeyRow>(R.id.upperPreview).currentKeys)
                }
            }
        } finally {
            settings.keyRowKeys = main
            settings.topRowKeys = top
            settings.secondRowEnabled = second
        }
    }

    @Test fun quickReplacementKeepsMoreFixedAndRegularLayoutIntact() {
        val before = settings.quickTools
        val main = settings.keyRowKeys
        try {
            settings.quickTools = SettingsStore.DEFAULT_TOOLS
            val intent = Intent(context, KeyRowCustomizerActivity::class.java)
                .putExtra(KeyRowCustomizerActivity.TOOLS, true)
            ActivityScenario.launch<KeyRowCustomizerActivity>(intent).use { scenario ->
                tap("Move up")
                tap("Copy lines")
                assertEquals("Copy lines", settings.quickTools.first())
                scenario.onActivity { a ->
                    assertEquals(settings.quickTools + "More", a.findViewById<ExtraKeyRow>(R.id.keyPreview).currentKeys)
                }
                interact("Button", { it.id == R.id.btnResetKeyRow }) { it.performClick() }
                interact("Button", { it.id == android.R.id.button1 }) { it.performClick() }
                interact("Reset preview", {
                    it.id == R.id.keyPreview && (it as ExtraKeyRow).currentKeys == SettingsStore.DEFAULT_TOOLS + "More"
                }) {}
                assertEquals(SettingsStore.DEFAULT_TOOLS, settings.quickTools)
                assertEquals(main, settings.keyRowKeys)
            }
        } finally {
            settings.quickTools = before
        }
    }

    @Test fun shortcutSearchAcceptsKeyOrAction() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                a.findViewById<View>(R.id.categoryKeyboard).performClick()
                a.findViewById<View>(R.id.hardwareShortcuts).performClick()
            }
            search("ctrl+g", "Go to line")
            search("next match", "F3")
        }
    }
}
