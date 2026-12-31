package xyz.kalalokia.texto

import android.content.Intent
import android.net.Uri
import java.io.File
import java.io.IOException
import xyz.kalalokia.texto.ui.FileFeedback
import android.graphics.Color
import android.view.View
import android.widget.CompoundButton
import android.widget.ScrollView
import android.widget.LinearLayout
import androidx.core.view.children
import androidx.core.view.doOnPreDraw
import android.widget.TextView
import android.widget.EditText
import androidx.lifecycle.LiveData
import androidx.test.core.app.ActivityScenario
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.ListView
import androidx.core.view.descendants
import androidx.test.filters.SdkSuppress
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.data.Tab
import xyz.kalalokia.texto.data.SettingsStore
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.editor.ExtraKeyRow
import xyz.kalalokia.texto.theme.EditorTheme
import xyz.kalalokia.texto.ui.KeyRowCustomizerActivity
import xyz.kalalokia.texto.ui.MainActivity
import xyz.kalalokia.texto.ui.SettingsActivity
import xyz.kalalokia.texto.ui.OfflineHelpActivity
import xyz.kalalokia.texto.ui.TerminalSetup
import xyz.kalalokia.texto.ui.LicenseNotice
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@androidx.annotation.RequiresApi(29)
internal fun ActivityScenario<SettingsActivity>.openResetConfirmation() {
    onActivity { it.findViewById<View>(R.id.settingsOptions).performClick() }
    InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    onActivity { activity ->
        val menu = WindowInspector.getGlobalWindowViews().filterIsInstance<ViewGroup>()
            .flatMap { it.descendants.filterIsInstance<ListView>().toList() }
            .first { it.adapter.getItem(0).toString() == activity.getString(R.string.settings_reset) }
        menu.performItemClick(menu.getChildAt(0), 0, menu.adapter.getItemId(0))
    }
    InstrumentationRegistry.getInstrumentation().waitForIdleSync()
}

@RunWith(AndroidJUnit4::class)
class EditorSettingsInstrumentedTest {

    private fun SettingsActivity.indexScroll(): ScrollView {
        val pane = findViewById<ScrollView>(R.id.categoryPane)
        return if (pane.isShown) pane else findViewById(R.id.settingsScroll)
    }

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val draftStore = DraftStore(context)
        draftStore.clearAllDrafts()
    }

    @Test fun recreationDismissesChoiceAndLineEndingWindows() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            lateinit var dialog: androidx.appcompat.app.AlertDialog
            scenario.onActivity { a ->
                a.findViewById<View>(R.id.categoryAppearance).performClick()
                a.findViewById<View>(R.id.rowFontFamily).performClick()
                dialog = requireNotNull(a.choiceDialog)
                assertTrue(dialog.isShowing)
            }
            scenario.recreate()
            scenario.onActivity { assertFalse(dialog.isShowing) }
        }
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            lateinit var popup: android.widget.PopupWindow
            scenario.onActivity { it.findViewById<View>(R.id.categoryFiles).performClick() }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a ->
                a.findViewById<View>(R.id.rowDefaultEnding).performClick()
                popup = requireNotNull(a.endingPopup)
                assertTrue(popup.isShowing)
                assertEquals(1, listOf(R.id.rowLineEndingLf, R.id.rowLineEndingCr, R.id.rowLineEndingCrlf)
                    .count { popup.contentView.findViewById<View>(it).isSelected })
            }
            scenario.recreate()
            scenario.onActivity { assertFalse(popup.isShowing) }
        }
    }

    @Test fun layoutRadiosAndInlineEditorSizePersistAndReset() {
        val store = SettingsStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val grid = store.gridTabs
        val theme = store.theme
        val family = store.fontFamily
        val amoled = store.systemDarkAmoled
        val strip = store.tabStripEnabled
        val edge = store.edgeScrubber
        val left = store.scrubberLeft
        val lines = store.wrappedLines
        val size = store.fontSizeSp
        val reader = store.readerSize
        try {
            store.gridTabs = false
            store.fontSizeSp = 17f
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    a.findViewById<View>(R.id.categoryTabs).performClick()
                    val cards = a.findViewById<CompoundButton>(R.id.layoutGrid)
                    val list = a.findViewById<CompoundButton>(R.id.layoutList)
                    assertTrue(list.isChecked && !cards.isChecked)
                    assertTrue(list.createAccessibilityNodeInfo().isChecked)
                    assertFalse(cards.createAccessibilityNodeInfo().isChecked)
                    cards.performClick()
                    assertTrue(store.gridTabs && cards.isChecked && !list.isChecked)
                }
                scenario.recreate()
                scenario.onActivity { a ->
                    assertTrue(a.findViewById<CompoundButton>(R.id.layoutGrid).isChecked)
                    a.findViewById<View>(R.id.layoutList).performClick()
                    assertFalse(store.gridTabs)
                    a.findViewById<View>(R.id.layoutGrid).performClick()
                }
            }
            store.reset(SettingsStore.ResetScope.TABS)
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    a.findViewById<View>(R.id.settingsSearch).performClick()
                    a.findViewById<EditText>(R.id.settingsQuery).setText("grid")
                    a.findViewById<View>(R.id.settingsContent).findViewWithTag<View>(R.id.switchGrid).performClick()
                    assertTrue(a.findViewById<CompoundButton>(R.id.layoutList).isChecked)
                }
            }
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    a.findViewById<View>(R.id.categoryAppearance).performClick()
                    val minus = a.findViewById<View>(R.id.fontMinus)
                    val plus = a.findViewById<View>(R.id.fontPlus)
                    val sample = a.findViewById<ViewGroup>(R.id.editorSample).descendants.filterIsInstance<TextView>().first()
                    val before = sample.textSize
                    assertEquals(17f, store.fontSizeSp, 0f)
                    plus.performClick()
                    assertEquals(18f, store.fontSizeSp, 0f)
                    assertTrue(sample.textSize > before)
                    repeat(2) { plus.performClick() }
                    assertFalse(plus.isEnabled)
                    assertEquals(24f, store.fontSizeSp, 0f)
                    repeat(6) { minus.performClick() }
                    assertFalse(minus.isEnabled)
                    assertEquals(10f, store.fontSizeSp, 0f)
                    assertEquals(reader, store.readerSize)
                }
                scenario.recreate()
                scenario.onActivity {
                    assertEquals("10 sp", it.findViewById<TextView>(R.id.tvFontSizeValue).text.toString())
                }
            }
            store.reset(SettingsStore.ResetScope.APPEARANCE)
            assertEquals(14f, store.fontSizeSp, 0f)
        } finally {
            store.theme = theme
            store.systemDarkAmoled = amoled
            store.fontFamily = family
            store.tabStripEnabled = strip
            store.edgeScrubber = edge
            store.scrubberLeft = left
            store.wrappedLines = lines
            store.gridTabs = grid
            store.fontSizeSp = size
        }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun privateDraftWarningFollowsActiveTabAndRetryOnlyPublishesRecovery() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val source = File.createTempFile("settings", ".txt", inst.targetContext.cacheDir)
        val monitor = inst.addMonitor(SettingsActivity::class.java.name, null, false)
        fun settings() = (monitor.waitForActivityWithTimeout(5000) as SettingsActivity)
            .also { inst.waitForIdleSync() }
        fun status(a: SettingsActivity) = a.findViewById<View>(R.id.privateDrafts)
            .findViewById<TextView>(R.id.settingValue).text.toString()
        fun dialogText(id: Int) = WindowInspector.getGlobalWindowViews()
            .mapNotNull { it.findViewById<TextView>(id) }.single()
        try {
            source.writeText("safe")
            ActivityScenario.launch(MainActivity::class.java).use { main ->
                main.awaitFileTasks()
                lateinit var host: MainActivity
                lateinit var store: DraftStore
                lateinit var tab: Tab
                main.onActivity { a ->
                    host = a
                    store = a.draftStore
                    tab = a.tabManager.createNewTab("note.txt", "safe", Uri.fromFile(source))
                    a.retryRecovery(tab)
                }
                store.awaitIdle()
                val last = checkNotNull(store.recovery(tab.id).time)
                main.onActivity { a ->
                    store.beforePublish = { throw IOException("disk full") }
                    tab.document.insert(4, " edit")
                    a.retryRecovery(tab)
                    a.openSettings()
                }
                var page = settings()
                store.awaitIdle()
                inst.runOnMainSync {
                    page.findViewById<View>(R.id.categoryFiles).performClick()
                    assertEquals("Needs attention", status(page))
                    page.recreate()
                }
                page = settings()
                lateinit var publisher: LiveData<FileFeedback.RecoveryStatus?>
                inst.runOnMainSync {
                    assertEquals("Needs attention", status(page))
                    publisher = checkNotNull(FileFeedback.editor(page.intent)).recoveryStatus
                    assertTrue(publisher.hasActiveObservers())
                    page.findViewById<View>(R.id.privateDrafts).performClick()
                    val details = dialogText(android.R.id.message).text.toString()
                    assertTrue(details.contains("note.txt"))
                    val formatted = java.text.DateFormat.getDateTimeInstance(
                        java.text.DateFormat.SHORT, java.text.DateFormat.SHORT
                    ).format(java.util.Date(last))
                    assertTrue(details.contains("Last snapshot · $formatted"))
                    assertTrue(details.contains("disk full"))
                    // A successful publication for a different tab must not dismiss these details.
                    val background = host.tabManager.tabs.first { it !== tab }
                    background.document.insert(0, "unrelated")
                    DraftStore(host).saveDraft(background)
                }
                store.awaitIdle()
                inst.runOnMainSync {
                    assertEquals("Needs attention", status(page))
                    assertTrue(dialogText(android.R.id.message).text.contains("note.txt"))
                    dialogText(android.R.id.button1).performClick()
                }
                inst.waitForIdleSync()
                store.awaitIdle()
                inst.waitForIdleSync()
                assertEquals(last, store.recovery(tab.id).time)
                assertEquals("safe", store.draftsDir.listFiles()!!.single {
                    it.name.startsWith(tab.id) && it.extension == "draft"
                }.readText())
                inst.runOnMainSync {
                    assertEquals("Needs attention", status(page))
                    val other = host.tabManager.createNewTab("other")
                    assertEquals("Automatic", status(page))
                    host.retryRecovery(other)
                }
                store.awaitIdle()
                inst.runOnMainSync {
                    assertEquals("Needs attention", status(page))
                    page.findViewById<View>(R.id.privateDrafts).performClick()
                    assertTrue(dialogText(android.R.id.message).text.contains("No confirmed snapshot"))
                    dialogText(android.R.id.button2).performClick()
                    host.tabManager.selectTab(tab)
                    page.findViewById<View>(R.id.privateDrafts).performClick()
                    store.beforePublish = {}
                    dialogText(android.R.id.button1).performClick()
                }
                inst.waitForIdleSync()
                store.awaitIdle()
                inst.waitForIdleSync()
                inst.runOnMainSync {
                    assertNull(store.recovery(tab.id).failure)
                    assertEquals("Automatic", status(page))
                    assertTrue(tab.isModified)
                    page.finish()
                }
                val deadline = android.os.SystemClock.elapsedRealtime() + 5000
                var observing = true
                while (observing && android.os.SystemClock.elapsedRealtime() < deadline) {
                    inst.runOnMainSync { observing = publisher.hasObservers() }
                    android.os.SystemClock.sleep(10)
                }
                assertFalse(observing)
                assertEquals("safe edit", store.draftsDir.listFiles()!!.single {
                    it.name.startsWith(tab.id) && it.extension == "draft"
                }.readText())
                assertEquals("safe", source.readText())
            }
        } finally {
            inst.removeMonitor(monitor)
            source.delete()
        }
    }

    @Test
    fun aboutShowsInstalledVersionAndAccessibleCopyWithoutReset() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val filter = android.content.IntentFilter(Intent.ACTION_VIEW).apply {
            addDataScheme("https")
            addDataAuthority("github.com", null)
            addDataPath("/kalaLokia/texto", android.os.PatternMatcher.PATTERN_LITERAL)
        }
        val monitor = instrumentation.addMonitor(filter, android.app.Instrumentation.ActivityResult(0, null), true)
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    a.findViewById<View>(R.id.categoryAbout).performClick()
                    assertFalse(a.findViewById<View>(R.id.settingsOptions).isShown)
                    val info = a.packageManager.getPackageInfo(a.packageName, 0)
                    val build = androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info)
                    val aboutIcon = a.findViewById<android.widget.ImageView>(R.id.aboutIcon)
                    assertTrue(aboutIcon.drawable is android.graphics.drawable.AdaptiveIconDrawable)
                    assertNull(aboutIcon.colorFilter)
                    assertEquals(a.getString(R.string.release_codename), a.findViewById<TextView>(R.id.aboutCodename).text.toString())
                    val version = a.findViewById<TextView>(R.id.aboutVersion)
                    assertEquals("Version ${info.versionName} ($build)", version.text.toString())
                    assertEquals(xyz.kalalokia.texto.ui.isPrerelease(info.versionName.orEmpty()),
                        a.findViewById<View>(R.id.aboutBeta) != null)
                    val action = version.createAccessibilityNodeInfo().actionList.first {
                        it.label == a.getString(R.string.copy_version)
                    }
                    assertTrue(version.performAccessibilityAction(action.id, null))
                    assertEquals(version.text.toString(), clipboard())
                    a.findViewById<View>(R.id.aboutGitHub).performClick()
                    assertEquals(1, monitor.hits)
                }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun aboutOpensOfflineNoticesThroughSettingsSearch() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            val monitor = instrumentation.addMonitor(OfflineHelpActivity::class.java.name, null, false)
            try {
                scenario.onActivity { a ->
                    a.findViewById<View>(R.id.settingsSearch).performClick()
                    a.findViewById<EditText>(R.id.settingsQuery).setText("license")
                    a.findViewById<View>(R.id.settingsContent).findViewWithTag<View>(R.id.aboutLicenses).performClick()
                    assertTrue(a.findViewById<View>(R.id.aboutLicenses).isShown)
                    a.findViewById<View>(R.id.aboutLicenses).performClick()
                }
                val page = instrumentation.waitForMonitorWithTimeout(monitor, 5000) as OfflineHelpActivity
                instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    assertNotNull(page.findViewById<ListView>(R.id.licenseList))
                    page.finish()
                }
            } finally {
                instrumentation.removeMonitor(monitor)
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun offlineNoticesFilterAndRestoreSelectedText() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val intent = Intent(instrumentation.targetContext, OfflineHelpActivity::class.java)
            .putExtra(OfflineHelpActivity.LICENSES, true)
        ActivityScenario.launch<OfflineHelpActivity>(intent).use { scenario ->
            fun awaitList() {
                val deadline = android.os.SystemClock.elapsedRealtime() + 5000
                do {
                    var ready = false
                    scenario.onActivity { ready = it.findViewById<ListView>(R.id.licenseList).childCount > 0 }
                    if (ready) return
                    android.os.SystemClock.sleep(30)
                } while (android.os.SystemClock.elapsedRealtime() < deadline)
                fail("Notices did not load")
            }
            awaitList()
            scenario.onActivity { a ->
                val list = a.findViewById<ListView>(R.id.licenseList)
                val query = a.findViewById<EditText>(R.id.licenseQuery)
                val all = (0 until list.count).map { list.getItemAtPosition(it) as LicenseNotice }
                assertEquals(all.size, all.map { it.source }.distinct().size)
                assertTrue(all.all { it.text.isNotBlank() && it.license.isNotBlank() })
                assertTrue(all.any { it.name == "androidx.appcompat:appcompat" })
                assertTrue(all.any { it.name == "ropey" })
                assertTrue(all.any { it.name == "encoding_rs" && "WHATWG" in it.text })
                assertTrue(all.any { it.name == "d3" })
                query.setText("no-such-library-789")
                assertEquals(0, list.count)
                assertTrue(a.findViewById<View>(R.id.licenseStatus).isShown)
                query.setText("Apache-2.0")
                assertTrue(list.count > 0)
                query.setText("Sveidqvist")
                assertEquals("Mermaid", (list.getItemAtPosition(0) as LicenseNotice).name)
                query.setText("  MERMAID ")
                assertEquals("Mermaid", (list.getItemAtPosition(0) as LicenseNotice).name)
            }
            awaitList()
            scenario.onActivity {
                val list = it.findViewById<ListView>(R.id.licenseList)
                list.performItemClick(list.getChildAt(0), 0, list.adapter.getItemId(0))
            }
            instrumentation.waitForIdleSync()
            scenario.recreate()
            awaitList()
            instrumentation.waitForIdleSync()
            scenario.onActivity { a ->
                assertEquals("  MERMAID ", a.findViewById<EditText>(R.id.licenseQuery).text.toString())
                val text = WindowInspector.getGlobalWindowViews().firstNotNullOf {
                    it.findViewById<TextView>(R.id.licenseText)
                }
                assertTrue(text.text.contains("Knut Sveidqvist"))
                assertTrue(text.text.contains("Permission is hereby granted"))
            }
        }
    }

    @Test
    fun displayFlagsApplyWithoutHidingEditorControls() {
        val store = SettingsStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val fullscreen = store.fullscreenMode
        val keep = store.keepScreenOn
        try {
            ActivityScenario.launch(MainActivity::class.java).use { main ->
                main.awaitFileTasks()
                for (enabled in listOf(true, false)) {
                    main.onActivity { a ->
                        a.settingsStore.fullscreenMode = enabled
                        a.settingsStore.keepScreenOn = enabled
                        a.applySettings()
                        val flags = a.window.attributes.flags
                        assertEquals(enabled, flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0)
                        assertTrue(a.findViewById<View>(R.id.headerTabArea).isShown)
                        assertTrue(a.editorView.isShown)
                    }
                    val deadline = android.os.SystemClock.elapsedRealtime() + 4000
                    var visible: Boolean? = null
                    do {
                        main.onActivity { a ->
                            visible = androidx.core.view.ViewCompat.getRootWindowInsets(a.editorView)
                                ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.statusBars())
                        }
                        if (visible == !enabled) break
                        android.os.SystemClock.sleep(40)
                    } while (android.os.SystemClock.elapsedRealtime() < deadline)
                    assertEquals(!enabled, visible)
                }
            }
        } finally {
            store.fullscreenMode = fullscreen
            store.keepScreenOn = keep
        }
    }

    @Test
    fun tipsAreSearchableOfflineAndVersionCanBeCopied() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(SettingsActivity::class.java).use { settings ->
            val monitor = instrumentation.addMonitor(OfflineHelpActivity::class.java.name, null, false)
            try {
                settings.onActivity { a ->
                    a.findViewById<View>(R.id.categoryAdvanced).performClick()
                    a.findViewById<View>(R.id.rowTips).performClick()
                }
                val page = instrumentation.waitForMonitorWithTimeout(monitor, 5000) as OfflineHelpActivity
                instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    val field = page.findViewById<EditText>(R.id.tipsQuery)
                    val content = page.findViewById<ScrollView>(R.id.settingsScroll)
                    for (word in listOf("swipe", "bookmark", "pencil", "shift", "version")) {
                        field.setText(word)
                        val labels = content.descendants.filterIsInstance<TextView>().map { it.text.toString() }.toList()
                        assertEquals(word, 2, labels.size)
                        assertTrue(labels.any { it.contains(word, true) })
                    }
                    field.text.clear()
                    assertEquals(10, content.descendants.filterIsInstance<TextView>().count())
                    page.finish()
                }
            } finally {
                instrumentation.removeMonitor(monitor)
            }
            // Back callbacks are lifecycle-bound. Help can finish before Settings resumes.
            val deadline = android.os.SystemClock.elapsedRealtime() + 5000
            while (settings.state != androidx.lifecycle.Lifecycle.State.RESUMED &&
                android.os.SystemClock.elapsedRealtime() < deadline) android.os.SystemClock.sleep(10)
            assertEquals(androidx.lifecycle.Lifecycle.State.RESUMED, settings.state)
            settings.onActivity { a ->
                a.onBackPressedDispatcher.onBackPressed()
                a.findViewById<View>(R.id.categoryAbout).performClick()
                val version = a.findViewById<TextView>(R.id.aboutVersion)
                assertTrue(version.performLongClick())
                assertEquals(version.text.toString(), clipboard())
            }
        }
    }

    private fun clipboard(): String? = InstrumentationRegistry.getInstrumentation().targetContext
        .getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun terminalPreviewAndCopyUseTheSelectedEnvironment() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val store = SettingsStore(context)
        fun awaitFocus(viewId: Int) {
            // Clipboard reads require a focused window even after the main queue goes idle.
            val deadline = android.os.SystemClock.uptimeMillis() + 5000
            while (android.os.SystemClock.uptimeMillis() < deadline) {
                var focused = false
                instrumentation.runOnMainSync {
                    focused = WindowInspector.getGlobalWindowViews().any {
                        it.hasWindowFocus() && it.findViewById<View>(viewId) != null
                    }
                }
                if (focused) return
                Thread.sleep(30)
            }
            fail("Window did not gain focus for view $viewId")
        }
        val previous = store.adbInstructions
        val launcher = context.resources.openRawResource(R.raw.texto_launcher).bufferedReader().use { it.readText() }
        assertTrue(launcher.startsWith("#!/system/bin/sh"))
        assertTrue(launcher.contains("for arg in \"\$@\""))
        assertTrue(launcher.contains("xyz.kalalokia.texto/.ui.MainActivity"))
        assertTrue(launcher.contains("termux-open --view --chooser --content-type text/plain"))
        assertTrue(launcher.contains("touch \"\$path\" || continue"))
        try {
            store.adbInstructions = false
            ActivityScenario.launch(OfflineHelpActivity::class.java).use { scenario ->
                for (env in TerminalSetup.entries) {
                    if (env == TerminalSetup.ADB) {
                        scenario.onActivity { it.findViewById<View>(R.id.cliAdb).performClick() }
                        scenario.recreate()
                    }
                    awaitFocus(R.id.cliCopy)
                    val expected = env.script(launcher)
                    scenario.onActivity { a ->
                        val active = if (env == TerminalSetup.ADB) R.id.cliAdb else R.id.cliTermux
                        assertTrue(a.findViewById<CompoundButton>(active).isChecked)
                        a.findViewById<View>(R.id.cliDestination).performClick()
                        assertEquals(env.destination, clipboard())
                        val scroll = a.findViewById<ScrollView>(R.id.settingsScroll)
                        val buttons = scroll.descendants.filterIsInstance<TextView>().filter { it.text == "Copy command" }.toList()
                        assertEquals(5, buttons.size)
                        buttons.zip(TerminalSetup.examples).forEach { (button, example) ->
                            button.performClick()
                            assertEquals(example.first, clipboard())
                        }
                    }
                    for (key in listOf(R.id.cliUpdate, R.id.cliRemove, R.id.cliTrouble, R.id.cliDenied, R.id.cliInaccessible)) {
                        scenario.onActivity { it.findViewById<View>(key).performClick() }
                        awaitFocus(android.R.id.message)
                        if (key == R.id.cliTrouble) {
                            scenario.recreate()
                            awaitFocus(android.R.id.message)
                        }
                        scenario.onActivity {
                            val message = WindowInspector.getGlobalWindowViews().firstNotNullOf {
                                it.findViewById<TextView>(android.R.id.message)
                            }
                            assertTrue(message.isShown)
                            if (key != R.id.cliDenied) assertTrue(message.text.contains(
                                if (env == TerminalSetup.ADB) "shell" else "Termux", ignoreCase = true))
                        }
                        instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                        awaitFocus(R.id.cliCopy)
                        assertEquals(TerminalSetup.examples.last().first, clipboard())
                    }
                    scenario.onActivity { a ->
                        val copy = a.findViewById<TextView>(R.id.cliCopy)
                        copy.performClick()
                        assertEquals(expected, clipboard())
                        assertEquals(a.getString(R.string.help_copied), copy.text.toString())
                        a.findViewById<View>(R.id.cliPreview).performClick()
                    }
                    awaitFocus(R.id.cliScript)
                    scenario.onActivity {
                        val sheet = WindowInspector.getGlobalWindowViews().first { it.findViewById<View>(R.id.cliScript) != null }
                        val code = sheet.findViewById<TextView>(R.id.cliScript)
                        assertEquals(expected, code.text.toString())
                        assertNull(code.keyListener)
                        assertTrue(code.parent is android.widget.HorizontalScrollView)
                        assertTrue(code.width > (code.parent as View).width)
                        assertTrue(code.getGlobalVisibleRect(android.graphics.Rect()))
                        sheet.findViewById<View>(R.id.cliSheetCopy).performClick()
                        assertEquals(expected, clipboard())
                    }
                    instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                    instrumentation.waitForIdleSync()
                }
            }
        } finally {
            store.adbInstructions = previous
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun cancellingResetPreservesExplicitTabChoices() {
        val store = SettingsStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val original = store.tabStripEnabled
        try {
            store.tabStripEnabled = false
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { it.findViewById<View>(R.id.categoryTabs).performClick() }
                scenario.openResetConfirmation()
                scenario.onActivity {
                    WindowInspector.getGlobalWindowViews().firstNotNullOf {
                        it.findViewById<View>(android.R.id.button2)
                    }.performClick()
                }
                assertFalse(store.tabStripEnabled)
                scenario.onActivity {
                    assertFalse(it.findViewById<CompoundButton>(R.id.switchTabStrip).isChecked)
                }
            }
        } finally {
            store.tabStripEnabled = original
        }
    }

    @Test
    fun testSettingsApplyToEditorView() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val editorView = activity.findViewById<EditorView>(R.id.editorView)
            val settings = activity.settingsStore

            // Test line numbers toggle
            settings.showLineNumbers = false
            activity.applySettings()
            assertFalse(editorView.showLineNumbers)
            assertEquals(0f, editorView.gutterRenderer.gutterWidth, 0.01f)

            settings.showLineNumbers = true
            activity.applySettings()
            assertTrue(editorView.showLineNumbers)
            assertTrue(editorView.gutterRenderer.gutterWidth > 0f)

            // Test highlight current line
            settings.highlightCurrentLine = false
            activity.applySettings()
            assertFalse(editorView.highlightCurrentLine)

            settings.highlightCurrentLine = true
            activity.applySettings()
            assertTrue(editorView.highlightCurrentLine)

            // Test show whitespace
            settings.showWhitespace = true
            activity.applySettings()
            assertTrue(editorView.showWhitespace)

            // Test font size
            settings.fontSizeSp = 20f
            activity.applySettings()
            assertEquals(20f, editorView.fontSizeSp, 0.01f)

            // Test font family
            settings.fontFamily = "Sans-Serif"
            activity.applySettings()
            assertEquals("Sans-Serif", editorView.fontFamily)

            // Test tab width and spaces
            settings.tabWidth = 2
            settings.useSpacesForTab = true
            activity.applySettings()
            assertEquals(2, editorView.tabWidth)
            assertTrue(editorView.useSpacesForTab)

            // Test themes
            settings.theme = "LIGHT"
            activity.applySettings()
            assertEquals(EditorTheme.LIGHT.id, editorView.theme.id)

            settings.theme = "AMOLED"
            activity.applySettings()
            assertEquals(EditorTheme.AMOLED.id, editorView.theme.id)
        }

        scenario.close()
    }

    @Test
    fun joinedHeaderKeepsCountReachable() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val pillActive = activity.findViewById<View>(R.id.pillActive)
            val tvActiveTitle = activity.findViewById<TextView>(R.id.tvActiveTitle)
            val pillSecond = activity.findViewById<View>(R.id.pillSecond)
            val chipTabList = activity.findViewById<View>(R.id.chipTabList)

            assertNotNull(pillActive)
            assertNotNull(tvActiveTitle)
            assertTrue(tvActiveTitle.text.contains("Untitled"))

            // One tab still opens the switcher.
            assertEquals(View.GONE, pillSecond.visibility)
            assertEquals(View.VISIBLE, chipTabList.visibility)
            assertEquals("1", activity.findViewById<TextView>(R.id.tvTabCountChip).text)

            chipTabList.performClick()
            assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.tabDropdownOverlay).visibility)
            activity.hideTabSwitcher()

            activity.tabManager.createNewTab("File2.txt")
            activity.updateTabsUI()
            assertEquals(View.VISIBLE, pillSecond.visibility)
            assertEquals(View.VISIBLE, chipTabList.visibility)

            activity.tabManager.createNewTab("File3.txt")
            activity.updateTabsUI()
            assertEquals(View.VISIBLE, pillSecond.visibility)
            assertEquals(View.VISIBLE, chipTabList.visibility)
        }

        scenario.close()
    }

    @Test
    fun testKeyRowCustomizerConfiguration() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val extraKeyRow = activity.findViewById<ExtraKeyRow>(R.id.extraKeyRow)
            val settings = activity.settingsStore

            val customKeys = listOf("Tab", "Ctrl", "/", "{", "}")
            settings.keyRowKeys = customKeys
            activity.applySettings()

            assertEquals(customKeys, extraKeyRow.currentKeys)
        }

        scenario.close()
    }

    @Test
    fun searchRestoresQueryScrollAndValuesWithoutTogglingOnNavigation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val store = SettingsStore(instrumentation.targetContext)
        val original = store.wordWrap
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    a.findViewById<View>(R.id.settingsSearch).performClick()
                    val field = a.findViewById<EditText>(R.id.settingsQuery)
                    assertTrue(field.hasFocus())
                    assertFalse(a.findViewById<View>(R.id.settingsClear).isShown)
                    field.setText("unmatched-xyz")
                    assertTrue(a.findViewById<LinearLayout>(R.id.settingsContent).children
                        .filterIsInstance<TextView>().any { it.text == a.getString(R.string.settings_empty) })
                    a.findViewById<View>(R.id.settingsClear).performClick()
                    assertTrue(field.hasFocus())
                    assertNotNull(a.findViewById<View>(R.id.settingsContent).findViewWithTag<View>(R.id.switchPositions))
                    field.setText("editor")
                    val scroll = a.findViewById<ScrollView>(R.id.settingsScroll)
                    scroll.layoutParams = scroll.layoutParams.apply { height = 300 }
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    val scroll = a.findViewById<ScrollView>(R.id.settingsScroll)
                    scroll.scrollTo(0, 90)
                    assertEquals(90, scroll.scrollY)
                    scroll.findViewWithTag<View>(R.id.switchWordWrap).performClick()
                    assertEquals(original, store.wordWrap)
                    a.findViewById<View>(R.id.switchWordWrap).performClick()
                    assertEquals(!original, store.wordWrap)
                }
                scenario.recreate()
                scenario.onActivity { a ->
                    val scroll = a.findViewById<ScrollView>(R.id.settingsScroll)
                    scroll.layoutParams = scroll.layoutParams.apply { height = 300 }
                    a.onBackPressedDispatcher.onBackPressed()
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    val scroll = a.findViewById<ScrollView>(R.id.settingsScroll)
                    assertEquals("editor", a.findViewById<EditText>(R.id.settingsQuery).text.toString())
                    assertEquals(90, scroll.scrollY)
                    val row = scroll.findViewWithTag<View>(R.id.switchWordWrap)
                    val expected = a.getString(if (store.wordWrap) R.string.setting_on else R.string.setting_off)
                    assertTrue(row.findViewById<TextView>(R.id.settingSummary).text.endsWith(expected))
                    a.findViewById<View>(R.id.btnSettingsBack).performClick()
                    assertTrue(a.findViewById<View>(R.id.categoryEditor).isShown)
                    a.findViewById<View>(R.id.settingsSearch).performClick()
                    assertEquals("", a.findViewById<EditText>(R.id.settingsQuery).text.toString())
                }
            }
        } finally {
            store.wordWrap = original
        }
    }

    @Test
    fun searchResultsReachNextDrawAndNavigateToPrivateDrafts() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { it.findViewById<View>(R.id.settingsSearch).performClick() }
            instrumentation.waitForIdleSync()
            val queries = listOf("e", "ed", "editor", "font", "termux", "zoom", "CRLF", "resume", "night", "backup")
            val samples = mutableListOf<Long>()
            repeat(4) {
                for (query in queries) {
                    val ready = java.util.concurrent.CountDownLatch(1)
                    scenario.onActivity { a ->
                        val field = a.findViewById<EditText>(R.id.settingsQuery)
                        val start = System.nanoTime()
                        field.setText(query)
                        a.findViewById<View>(R.id.settingsContent).doOnPreDraw {
                            samples.add((System.nanoTime() - start) / 1_000_000)
                            ready.countDown()
                        }
                    }
                    assertTrue(ready.await(5, java.util.concurrent.TimeUnit.SECONDS))
                }
            }
            val p95 = samples.sorted()[kotlin.math.ceil(samples.size * 0.95).toInt() - 1]
            android.util.Log.i("TextoSettings", "Query to pre-draw p95=${p95}ms n=${samples.size}")
            scenario.onActivity { a ->
                val scroll = a.findViewById<ScrollView>(R.id.settingsScroll)
                val result = scroll.findViewWithTag<View>(R.id.privateDrafts)
                assertTrue(result.findViewById<TextView>(R.id.settingSummary).text
                    .contains(a.getString(R.string.draft_explanation)))
                result.performClick()
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { a ->
                assertTrue(a.findViewById<View>(R.id.privateDrafts).getGlobalVisibleRect(android.graphics.Rect()))
            }
        }
    }

    @Test
    fun previewsFollowPreferencesAndKeepIndependentThemes() {
        val store = SettingsStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val reader = store.readerPreferences
        val original = store.fontSizeSp
        val theme = store.theme
        try {
            store.theme = "light"
            store.readerTheme = "amoled"
            store.fontSizeSp = 20f
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    val wide = a.resources.configuration.screenWidthDp >= 720
                    assertEquals(wide, a.findViewById<View>(R.id.categoryPane).isShown)
                    a.findViewById<View>(R.id.categoryAppearance).performClick()
                    val sample = a.findViewById<LinearLayout>(R.id.editorSample)
                    val line = sample.getChildAt(0) as LinearLayout
                    val code = line.getChildAt(line.childCount - 1) as TextView
                    assertEquals(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 20f, a.resources.displayMetrics), code.textSize, 1f)
                    assertTrue(code.text is android.text.Spanned)
                    assertEquals(EditorTheme.LIGHT.editorBackground,
                        (sample.background as android.graphics.drawable.ColorDrawable).color)
                    if (!wide) a.findViewById<View>(R.id.btnSettingsBack).performClick()
                    a.findViewById<View>(R.id.categoryReader).performClick()
                    if (wide) assertTrue(a.findViewById<View>(R.id.categoryReader).isSelected)
                    val preview = a.findViewById<LinearLayout>(R.id.readerSample)
                    assertEquals(Color.BLACK, (preview.background as android.graphics.drawable.ColorDrawable).color)
                    a.findViewById<View>(if (store.readerSize < 28) R.id.readerSizePlus else R.id.readerSizeMinus).performClick()
                    assertNotSame(preview, a.findViewById<View>(R.id.readerSample))
                    assertEquals(20f, store.fontSizeSp)
                    assertEquals("light", store.theme)
                }
            }
        } finally {
            store.theme = theme
            store.fontSizeSp = original
            store.readerPreferences = reader
        }
    }

    @Test
    fun settingsIndexOpensOnlyTheRequestedCategory() {
        val destinations = linkedMapOf(
            R.id.categoryAppearance to R.id.tvFontSizeValue,
            R.id.categoryEditor to R.id.switchWordWrap,
            R.id.categoryKeyboard to R.id.rowKeyRowCustomizer,
            R.id.categoryTabs to R.id.switchTabStrip,
            R.id.categoryFiles to R.id.switchOpenInViewMode,
            R.id.categoryReader to R.id.rowReaderTheme,
            R.id.categoryAdvanced to R.id.rowTerminalCli,
            R.id.categoryAbout to R.id.tvSettingsSignature
        )
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val split = activity.findViewById<View>(R.id.categoryPane).isShown
                val content = activity.findViewById<LinearLayout>(if (split) R.id.categoryList else R.id.settingsContent)
                val groups = content.children.filterIsInstance<LinearLayout>().map { group ->
                    group.children.filter { it.isClickable }.map { it.id }.toList()
                }.toList()
                assertEquals(destinations.keys.chunked(4), groups)
                for ((category, control) in destinations) {
                    if (!split) assertNull(activity.findViewById<View>(control))
                    activity.findViewById<View>(category).performClick()
                    assertNotNull(activity.findViewById<View>(control))
                    assertEquals(category != R.id.categoryAbout,
                        activity.findViewById<View>(R.id.settingsOptions).isShown)
                    if (category == R.id.categoryAbout) {
                        assertEquals("Created by kalaLokia", activity.findViewById<TextView>(control).text)
                    }
                    activity.findViewById<View>(R.id.btnSettingsBack).performClick()
                    assertNotNull(activity.findViewById<View>(category))
                }
            }
        }
    }

    @Test
    fun recreationKeepsCategoryAndBackRestoresIndexPosition() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            var indexY = 0
            scenario.onActivity { activity ->
                val scroll = activity.indexScroll()
                // Exercise a short window even on a tall emulator.
                scroll.layoutParams = scroll.layoutParams.apply { height = 400 }
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val scroll = activity.indexScroll()
                scroll.scrollTo(0, 220)
                indexY = scroll.scrollY
                assertTrue(indexY > 0)
                activity.findViewById<View>(R.id.categoryAdvanced).performClick()
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                assertNotNull(activity.findViewById<View>(R.id.switchFullscreen))
                val scroll = activity.indexScroll()
                scroll.layoutParams = scroll.layoutParams.apply { height = 400 }
                activity.onBackPressedDispatcher.onBackPressed()
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                assertNotNull(activity.findViewById<View>(R.id.categoryAdvanced))
                assertEquals(indexY, activity.indexScroll().scrollY)
            }
        }
    }

    @Test
    fun overflowAndSettingsShareDisplayChoicesWithoutLosingSelection() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val store = SettingsStore(instrumentation.targetContext)
        val wrap = store.wordWrap
        val numbers = store.showLineNumbers
        try {
            ActivityScenario.launch(MainActivity::class.java).use { main ->
                main.awaitFileTasks()
                main.onActivity { a ->
                    a.editorView.insertTextAtCursor("a😀bc")
                    a.editorView.selectionManager.setSelection(5, 1, 5)
                    a.findViewById<View>(R.id.btnMore).performClick()
                    val menu = checkNotNull(a.lastOverflowPopupView)
                    menu.findViewById<View>(R.id.menuWordWrap).performClick()
                    menu.findViewById<View>(R.id.menuLineNumbers).performClick()
                }
                val monitor = instrumentation.addMonitor(SettingsActivity::class.java.name, null, false)
                try {
                    main.onActivity { a ->
                        checkNotNull(a.lastOverflowPopupView).findViewById<View>(R.id.menuSettings).performClick()
                    }
                    val a = instrumentation.waitForMonitorWithTimeout(monitor, 5000) as SettingsActivity
                    instrumentation.waitForIdleSync()
                    instrumentation.runOnMainSync {
                        a.findViewById<View>(R.id.categoryEditor).performClick()
                        val wrapToggle = a.findViewById<CompoundButton>(R.id.switchWordWrap)
                        val numbersToggle = a.findViewById<CompoundButton>(R.id.switchLineNumbers)
                        assertEquals(!wrap, wrapToggle.isChecked)
                        assertEquals(!numbers, numbersToggle.isChecked)
                        wrapToggle.performClick()
                        numbersToggle.performClick()
                        assertEquals(wrap, store.wordWrap)
                        assertEquals(numbers, store.showLineNumbers)
                        a.onBackPressedDispatcher.onBackPressed()
                        a.findViewById<View>(R.id.btnSettingsBack).performClick()
                    }
                } finally {
                    instrumentation.removeMonitor(monitor)
                }
                // The main queue can be idle before Android resumes the editor.
                val deadline = android.os.SystemClock.elapsedRealtime() + 5000
                while (main.state != androidx.lifecycle.Lifecycle.State.RESUMED &&
                    android.os.SystemClock.elapsedRealtime() < deadline) android.os.SystemClock.sleep(10)
                assertEquals(androidx.lifecycle.Lifecycle.State.RESUMED, main.state)
                main.onActivity { a ->
                    assertEquals(wrap, a.editorView.wordWrap)
                    assertEquals(numbers, a.editorView.showLineNumbers)
                    assertEquals(5, a.editorView.selectionManager.start)
                    assertEquals(1, a.editorView.selectionManager.end)
                    a.findViewById<View>(R.id.btnMore).performClick()
                    val menu = checkNotNull(a.lastOverflowPopupView)
                    assertEquals(wrap, menu.findViewById<CompoundButton>(R.id.menuWordWrap).isChecked)
                    assertEquals(numbers, menu.findViewById<CompoundButton>(R.id.menuLineNumbers).isChecked)
                }
            }
        } finally {
            store.wordWrap = wrap
            store.showLineNumbers = numbers
        }
    }

    @Test
    fun reopeningCategoriesPreservesExplicitChoicesAndKeyOrder() {
        val store = SettingsStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val strip = store.tabStripEnabled
        val theme = store.theme
        val amoled = store.systemDarkAmoled
        val keys = store.keyRowKeys
        try {
            store.tabStripEnabled = false
            store.theme = "FOLLOW_SYSTEM"
            store.systemDarkAmoled = true
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    a.findViewById<View>(R.id.categoryTabs).performClick()
                    assertFalse(a.findViewById<CompoundButton>(R.id.switchTabStrip).isChecked)
                    a.onBackPressedDispatcher.onBackPressed()
                    a.findViewById<View>(R.id.categoryAppearance).performClick()
                    val black = a.findViewById<CompoundButton>(R.id.switchSystemDarkAmoled)
                    assertTrue(black.isChecked)
                    black.performClick()
                    assertFalse(store.systemDarkAmoled)
                }
                scenario.recreate()
                scenario.onActivity { a ->
                    assertFalse(a.findViewById<CompoundButton>(R.id.switchSystemDarkAmoled).isChecked)
                    assertFalse(store.tabStripEnabled)
                    assertEquals(keys, store.keyRowKeys)
                    assertEquals("FOLLOW_SYSTEM", store.theme)
                }
            }
        } finally {
            store.tabStripEnabled = strip
            store.theme = theme
            store.systemDarkAmoled = amoled
        }
    }

    @Test
    fun readerFollowsEditorUntilExplicitlyOverridden() {
        val store = SettingsStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val theme = store.theme
        val reader = store.readerTheme
        try {
            store.theme = "AMOLED"
            store.readerTheme = null
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    assertEquals(EditorTheme.AMOLED, a.getEffectiveReaderTheme())
                    a.toggleReaderTheme()
                    assertEquals(EditorTheme.LIGHT, a.getEffectiveReaderTheme())
                    assertEquals(EditorTheme.AMOLED, a.editorView.theme)
                    a.toggleReaderTheme()
                    assertEquals(EditorTheme.AMOLED, a.getEffectiveReaderTheme())
                    a.settingsStore.theme = "LIGHT"
                    assertEquals(EditorTheme.AMOLED, a.getEffectiveReaderTheme())
                    assertEquals(EditorTheme.LIGHT, a.editorView.theme)
                }
            }
        } finally {
            store.theme = theme
            store.readerTheme = reader
        }
    }

    @Test
    fun testKeyRowCustomizerActivityLaunch() {
        val scenario = ActivityScenario.launch(KeyRowCustomizerActivity::class.java)
        scenario.onActivity { activity ->
            assertNotNull(activity)
            val previewContainer = activity.findViewById<LinearLayout>(R.id.keyRowPreviewContainer)
            assertNotNull(previewContainer)
            assertTrue(previewContainer.childCount > 0)
        }
        scenario.close()
    }

    @Test fun keyboardSearchOpensSharedOrder() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                a.findViewById<View>(R.id.settingsSearch).performClick()
                a.findViewById<EditText>(R.id.settingsQuery).setText("top row")
                a.findViewById<View>(R.id.settingsContent).findViewWithTag<View>(R.id.rowKeyRowCustomizer).performClick()
                assertNotNull(a.findViewById<View>(R.id.keyPreview))
                assertNotNull(a.findViewById<View>(R.id.addKeys))
                a.onBackPressedDispatcher.onBackPressed()
                assertEquals("top row", a.findViewById<EditText>(R.id.settingsQuery).text.toString())
            }
        }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun editorSampleAndResetFollowDisplayChoices() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val prefs = SettingsStore(inst.targetContext)
        val original = prefs.showLineNumbers
        val tools = prefs.quickTools
        try {
            prefs.showLineNumbers = true
            fun SettingsActivity.numbered() = findViewById<LinearLayout>(R.id.editorSample)
                .descendants.filterIsInstance<TextView>().any { it.text == "1" }
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    a.findViewById<View>(R.id.categoryEditor).performClick()
                    assertTrue(a.numbered())
                    repeat(2) {
                        a.findViewById<View>(R.id.switchIndentGuides).performClick()
                        val shown = a.findViewById<LinearLayout>(R.id.editorSample)
                            .descendants.filterIsInstance<TextView>().any { '│' in it.text }
                        assertEquals(prefs.indentGuides, shown)
                    }
                    val scroll = a.findViewById<ScrollView>(R.id.settingsScroll)
                    scroll.layoutParams = scroll.layoutParams.apply { height = 360 }
                }
                inst.waitForIdleSync()
                scenario.onActivity { a ->
                    val scroll = a.findViewById<ScrollView>(R.id.settingsScroll)
                    scroll.scrollTo(0, 72)
                    assertEquals(72, scroll.scrollY)
                    a.findViewById<View>(R.id.switchLineNumbers).performClick()
                    assertFalse(a.numbered())
                }
                inst.waitForIdleSync()
                scenario.onActivity { assertEquals(72, it.findViewById<ScrollView>(R.id.settingsScroll).scrollY) }
                scenario.recreate()
                scenario.openResetConfirmation()
                scenario.onActivity { a ->
                    val dialog = WindowInspector.getGlobalWindowViews().single { it.findViewById<View>(android.R.id.button1) != null }
                    assertEquals(a.getString(R.string.reset_editor), dialog.findViewById<TextView>(android.R.id.message).text.toString())
                    dialog.findViewById<View>(android.R.id.button1).performClick()
                    assertEquals(prefs.showLineNumbers, a.numbered())
                    assertEquals(tools, prefs.quickTools)
                }
            }
        } finally {
            prefs.showLineNumbers = original
        }
    }
}
