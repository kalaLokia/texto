package xyz.kalalokia.texto

import android.net.Uri
import java.io.File
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import androidx.core.view.descendants
import androidx.core.view.doOnDetach
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import org.junit.Assert.*
import xyz.kalalokia.texto.data.*
import xyz.kalalokia.texto.ui.MainActivity

class TabPageTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    @Suppress("DEPRECATION")
    private val primaryRoot = android.os.Environment.getExternalStorageDirectory().absolutePath
    private val history = RecentFilesStore(context)

    @Before fun reset() {
        DraftStore(context).clearAllDrafts()
        history.clear()
    }

    @After fun cleanup() = history.clear()

    @Test fun recentLabelsUseLocalDatesAcrossYearAndDaylightSaving() {
        val config = android.content.res.Configuration(context.resources.configuration)
        config.setLocale(java.util.Locale.US)
        val us = context.createConfigurationContext(config)
        val zone = java.time.ZoneId.of("America/New_York")
        for (day in listOf("2026-01-01", "2026-03-09", "2026-11-02")) {
            val today = java.time.LocalDate.parse(day)
            val previous = today.atStartOfDay(zone).minusSeconds(1).toLocalDate()
            assertEquals("Today", xyz.kalalokia.texto.ui.recentDayLabel(us, today, today))
            assertEquals("Yesterday", xyz.kalalokia.texto.ui.recentDayLabel(us, previous, today))
        }
    }

    @Test fun olderRecentDatesKeepAndroidCalendarAndDigits() {
        val day = java.time.LocalDate.of(2025, 12, 28)
        val instant = day.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant()
        for (tag in listOf("ar-EG", "th-TH")) {
            val config = android.content.res.Configuration(context.resources.configuration)
            config.setLocale(java.util.Locale.forLanguageTag(tag))
            val local = context.createConfigurationContext(config)
            val expected = android.text.format.DateFormat.getMediumDateFormat(local).format(java.util.Date.from(instant))
            assertEquals(expected, xyz.kalalokia.texto.ui.recentDayLabel(local, day, day.plusDays(4)))
        }
    }

    @Test fun recentsKeepFileOrderAndLocalTimes() {
        val today = java.time.LocalDate.now()
        val zone = java.time.ZoneId.systemDefault()
        val opened = listOf(0L, 1L, 4L).map { today.minusDays(it).atTime(8, 30).atZone(zone).toInstant().toEpochMilli() }
        val records = org.json.JSONArray()
        opened.forEachIndexed { i, stamp ->
            records.put(org.json.JSONObject().put("uri", "file:///sdcard/Workspace/ltm/interview-doc/$i.txt").put("title", "$i.txt")
                .put("lastOpened", stamp))
        }
        context.getSharedPreferences("texto_recent_files", 0).edit().putString("recent_files_json", records.toString()).apply()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.showTabSwitcher()
                a.findViewById<android.view.ViewGroup>(R.id.tabDropdownOverlay).descendants
                    .single { it.contentDescription == "Recent files" }.performClick()
                val list = a.findViewById<RecyclerView>(R.id.rvDropdownTabs)
                val adapter = list.adapter as xyz.kalalokia.texto.ui.TabsAdapter
                assertEquals(6, adapter.itemCount)
                fun labels(index: Int): List<String> {
                    val holder = adapter.createViewHolder(list, adapter.getItemViewType(index))
                    adapter.bindViewHolder(holder, index)
                    return (holder.itemView as android.view.ViewGroup).descendants
                        .filterIsInstance<android.widget.TextView>().map { it.text.toString() }.toList()
                }
                opened.forEachIndexed { i, stamp ->
                    val date = java.time.Instant.ofEpochMilli(stamp).atZone(zone).toLocalDate()
                    val header = if (i == 2) android.text.format.DateFormat.getMediumDateFormat(a).format(java.util.Date(stamp))
                        else xyz.kalalokia.texto.ui.recentDayLabel(a, date, today)
                    assertTrue(header in labels(2 * i))
                    val file = labels(2 * i + 1)
                    assertTrue("$i.txt" in file)
                    val time = android.text.format.DateFormat.getTimeFormat(a).format(java.util.Date(stamp))
                    assertTrue("$primaryRoot/Workspace/ltm/interview-doc · $time" in file)
                }
            }
        }
    }

    @Test fun recentBodyAndManagerTargetsFollowHistory() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { it.showTabSwitcher() }
            instrumentation.waitForIdleSync()
            scenario.onActivity { a ->
                val overlay = a.findViewById<android.view.ViewGroup>(R.id.tabDropdownOverlay)
                val count = a.findViewById<android.widget.TextView>(R.id.tvTabCountHeader)
                val recent = overlay.descendants.single { it.contentDescription == "Recent files" }
                val target = (48 * a.resources.displayMetrics.density).toInt()
                assertTrue(count.isSelected)
                assertEquals(target, count.width)
                assertEquals(target, count.height)
                assertFalse(recent.isSelected)
                assertEquals(target, recent.width)
                assertEquals(target, recent.height)
                assertTrue(count.layout.getEllipsisCount(0) == 0)
                recent.performClick()
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { a ->
                val overlay = a.findViewById<android.view.ViewGroup>(R.id.tabDropdownOverlay)
                assertFalse(a.findViewById<View>(R.id.tvTabCountHeader).isSelected)
                assertTrue(overlay.descendants.single { it.contentDescription == "Recent files" }.isSelected)
                val empty = overlay.descendants.filterIsInstance<android.widget.TextView>()
                    .single { it.text == a.getString(R.string.recent_empty) }
                assertTrue(empty.isShown)
                val list = a.findViewById<RecyclerView>(R.id.rvDropdownTabs)
                assertEquals(list.height, empty.height)
                assertEquals(android.view.Gravity.CENTER, empty.gravity)
                history.addRecent(Uri.parse("file:///a.txt"), "a.txt")
                a.manager.refresh()
                assertFalse(empty.isShown)
                assertEquals(2, list.adapter!!.itemCount)
                history.clear()
                a.manager.refresh()
                assertTrue(empty.isShown)
                assertTrue(a.findViewById<View>(R.id.btnDropdownNewTab).isShown)
            }
        }
    }

    @Test fun managerAndRecentsDismissEditorMenusWithoutClearingSelection() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val editor = a.editorView
                val doc = editor.document!!
                val text = "trail 😀Orchid"
                doc.insert(0, text)
                val revision = doc.getRevision()
                val selection = editor.selectionManager
                val overlay = a.findViewById<android.view.ViewGroup>(R.id.tabDropdownOverlay)
                for (anchor in listOf(6, text.length)) {
                    selection.setSelection(anchor, 6, text.length)
                    if (selection.hasSelection) editor.showSelectionActionMode() else editor.showCursorActionMode()
                    assertNotNull(editor.actionMode)
                    a.showTabSwitcher()
                    assertNull(editor.actionMode)
                    assertEquals(View.VISIBLE, overlay.visibility)
                    assertTrue(overlay.descendants.single { it.contentDescription == "Recent files" }.performClick())
                    assertNull(editor.actionMode)
                    a.onBackPressedDispatcher.onBackPressed()
                    assertEquals(View.GONE, overlay.visibility)
                    assertSame(doc, editor.document)
                    assertEquals(anchor, selection.start)
                    assertEquals(6, selection.end)
                }
                assertTrue(editor.copySelection())
                assertEquals(revision, doc.getRevision())
                assertEquals(text, doc.getTextSlice(0, text.length))
            }
        }
    }

    @Test fun removeUndoAndClearKeepDocuments() {
        val model = TabManager()
        try {
            val tab = model.createNewTab("same", "example", Uri.parse("file:///a/same"))
            tab.cursorOffset = 4
            tab.viewport = ViewportAnchor(0, 2f, .5f)
            repeat(22) { history.addRecent(Uri.parse("file:///$it"), "same") }
            history.addRecent(tab.uri!!, tab.title)
            history.remember(tab)
            val entries = history.getRecentFiles()
            assertEquals(20, entries.size)
            val undo = checkNotNull(history.remove(entries.first()))
            assertEquals(19, history.getRecentFiles().size)
            undo()
            assertEquals(entries, history.getRecentFiles())
            assertEquals(tab.viewport, entries.first().viewport)
            assertEquals(4, entries.first().cursor)
            history.clear()
            assertEquals("example", tab.document.getTextSlice(0, 7))
        } finally { model.closeAllTabs() }
    }

    @Test fun pinsAndBatchRecheck() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.awaitFileTasks()
            s.onActivity { a ->
                val model = a.tabManager
                val first = model.createNewTab("first", uri = Uri.parse("file:///first"))
                val pin = model.createNewTab("pin", uri = Uri.parse("file:///pin"))
                val changed = model.createNewTab("changed", uri = Uri.parse("file:///changed"))
                model.setPinned(setOf(pin.id), true)
                model.setPinned(setOf(pin.id, first.id), true)
                assertEquals(listOf(pin, first), model.tabs.take(2))
                assertFalse(model.moveTab(1, 2))
                assertSame(changed, model.activeTab)
                model.setPinned(setOf(first.id), false)
                a.showTabSwitcher()
                a.manager.batch(listOf(first, pin, changed), savedOnly = true)
                changed.document.insert(0, "new edit")
            }
            Thread.sleep(250)
            s.onActivity { a ->
                val model = a.tabManager
                assertEquals(listOf("pin", "Untitled 1", "changed"), model.tabs.map { it.title })
                a.manager.batch(listOf(model.tabs.first()))
                assertEquals("Untitled 1", model.tabs.first().title)
                assertTrue(model.activeTab!!.isModified)
            }
        }
    }

    @Test fun searchAndBackKeepTabAndSelection() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.awaitFileTasks()
            s.onActivity { a ->
                val original = a.tabManager.activeTab
                history.addRecent(Uri.parse("file:///a/one.txt"), "one.txt")
                history.addRecent(Uri.parse("file:///b/one.txt"), "one.txt")
                a.showTabSwitcher()
                a.manager.search()
                val overlay = a.findViewById<android.view.ViewGroup>(R.id.tabDropdownOverlay)
                overlay.descendants.filterIsInstance<EditText>().single().setText("/b/")
                assertEquals(2, a.findViewById<RecyclerView>(R.id.rvDropdownTabs).adapter!!.itemCount)
                a.onBackPressedDispatcher.onBackPressed()
                assertFalse(a.manager.searching)
                a.manager.select(original)
                a.onBackPressedDispatcher.onBackPressed()
                assertFalse(a.manager.selecting)
                assertEquals(View.VISIBLE, overlay.visibility)
                a.onBackPressedDispatcher.onBackPressed()
                assertEquals(View.GONE, overlay.visibility)
                assertSame(original, a.tabManager.activeTab)
            }
        }
    }
    @Test fun managerFirstDraw() {
        val large = InstrumentationRegistry.getArguments().getString("largeFiles") == "true"
        val file = java.io.File(context.cacheDir, "manager.txt")
        val block = ("x".repeat(999) + "\n").repeat(1000).toByteArray()
        try {
            file.outputStream().use { output -> repeat(if (large) 100 else 1) { output.write(block) } }
            repeat(20) { history.addRecent(Uri.parse("file:///folder$it/test.txt"), "test.txt") }
            ActivityScenario.launch(MainActivity::class.java).use { s ->
                s.awaitFileTasks()
                s.onActivity { a ->
                    repeat(18) { a.tabManager.createNewTab("Note $it") }
                    a.openUriInTab(Uri.fromFile(file))
                }
                s.awaitFileTasks()
                repeat(if (large) 6 else 1) {
                    val done = java.util.concurrent.CountDownLatch(1)
                    s.onActivity { a ->
                        assertEquals(20, a.tabManager.tabs.size)
                        val view = a.findViewById<RecyclerView>(R.id.rvDropdownTabs)
                        val start = System.nanoTime()
                        view.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                            override fun onPreDraw(): Boolean {
                                if (view.childCount > 0) {
                                    view.viewTreeObserver.removeOnPreDrawListener(this)
                                    android.util.Log.i("TextoTabs", "manager pre-draw us=" + (System.nanoTime() - start) / 1000)
                                    done.countDown()
                                }
                                return true
                            }
                        })
                        a.showTabSwitcher()
                    }
                    assertTrue(done.await(5, java.util.concurrent.TimeUnit.SECONDS))
                    s.onActivity { it.hideTabSwitcher() }
                    instrumentation.waitForIdleSync()
                }
                if (large) {
                    s.onActivity { it.showTabSwitcher() }
                    instrumentation.waitForIdleSync()
                    for (drag in listOf(false, true)) repeat(6) { measureFrames(s, drag) }
                }
            }
        } finally {
            DraftStore(context).clearAllDrafts()
            file.delete()
        }
    }
    private fun click(id: Int) {
        instrumentation.runOnMainSync {
            android.view.inspector.WindowInspector.getGlobalWindowViews()
                .mapNotNull { it.findViewById<View>(id) }.single().performClick()
        }
        instrumentation.waitForIdleSync()
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun reviewStopsAtCancellationAndFailedSave() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.awaitFileTasks()
            s.onActivity { a ->
                val model = a.tabManager
                model.createNewTab("failure", "base", Uri.fromFile(context.cacheDir)).document.insert(0, "edit")
                model.createNewTab("later", uri = Uri.parse("file:///later"))
                a.showTabSwitcher()
                a.manager.batch(model.tabs.toList())
            }
            click(android.R.id.button1)
            Thread.sleep(150)
            click(R.id.btnConfirmCancel)
            s.onActivity { a ->
                assertEquals(listOf("failure", "later"), a.tabManager.tabs.map { it.title })
                a.manager.batch(a.tabManager.tabs.toList())
            }
            click(android.R.id.button1)
            click(R.id.btnConfirmPrimary)
            s.awaitFileTasks()
            s.onActivity { a ->
                assertEquals(listOf("failure", "later"), a.tabManager.tabs.map { it.title })
                assertTrue(a.tabManager.tabs.first().isModified)
            }
        }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun discardedEditsStayDiscardedAndMissingFileCanBeRemoved() {
        val file = java.io.File.createTempFile("recent", ".txt", context.cacheDir)
        file.writeText("source")
        try {
            ActivityScenario.launch(MainActivity::class.java).use { s ->
                s.awaitFileTasks()
                s.onActivity { it.openUriInTab(Uri.fromFile(file)) }
                s.awaitFileTasks()
                s.onActivity { a ->
                    a.tabManager.activeTab!!.document.insert(0, "discard")
                    a.showTabSwitcher()
                    a.requestCloseTab(a.tabManager.activeTab!!)
                }
                click(R.id.btnConfirmDiscard)
                s.onActivity { a ->
                    assertNull(a.tabManager.activeTab!!.uri)
                    assertTrue(a.tabManager.activeTab!!.editable)
                    a.manager.open(history.getRecentFiles().single())
                }
                s.awaitFileTasks()
                s.onActivity { a ->
                    assertEquals("source", a.tabManager.activeTab!!.document.getLine(0))
                    a.requestCloseTab(a.tabManager.activeTab!!)
                }
                file.delete()
                s.onActivity { it.manager.open(history.getRecentFiles().single()) }
                s.awaitFileTasks()
                click(android.R.id.button3)
                assertTrue(history.getRecentFiles().isEmpty())
            }
        } finally { file.delete() }
    }
    private fun measureFrames(s: ActivityScenario<MainActivity>, drag: Boolean) {
        val done = java.util.concurrent.CountDownLatch(1)
        val times = mutableListOf<Long>()
        var reordered = false
        s.onActivity { a ->
            val view = a.findViewById<RecyclerView>(R.id.rvDropdownTabs)
            val original = a.tabManager.tabs.map { it.id }
            val start = android.os.SystemClock.uptimeMillis()
            val clock = android.view.Choreographer.getInstance()
            val first = view.getChildAt(2)
            val y = first.top + a.manager.dp(24).toFloat()
            val x = a.manager.dp(24).toFloat()
            fun touch(action: Int, offset: Float) {
                val event = android.view.MotionEvent.obtain(start, android.os.SystemClock.uptimeMillis(),
                    action, x, y + offset, 0)
                view.dispatchTouchEvent(event)
                event.recycle()
            }
            if (drag) touch(android.view.MotionEvent.ACTION_DOWN, 0f)
            var direction = -1
            clock.postFrameCallback(object : android.view.Choreographer.FrameCallback {
                override fun doFrame(time: Long) {
                    times.add(time)
                    if (drag) {
                        val delta = kotlin.math.sin(times.size * Math.PI / 45) * first.height * 1.4
                        touch(android.view.MotionEvent.ACTION_MOVE, delta.toFloat())
                        if (a.tabManager.tabs.map { it.id } != original) reordered = true
                    } else {
                        if (!view.canScrollVertically(direction)) direction *= -1
                        view.scrollBy(0, direction * a.manager.dp(8))
                    }
                    if (times.size <= 360) clock.postFrameCallback(this)
                    else {
                        if (drag) touch(android.view.MotionEvent.ACTION_UP, 0f)
                        done.countDown()
                    }
                }
            })
        }
        assertTrue(done.await(20, java.util.concurrent.TimeUnit.SECONDS))
        if (drag) assertTrue("Grip did not reorder tabs", reordered)
        val intervals = times.zipWithNext { a, b -> (b - a) / 1000 }.sorted()
        android.util.Log.i("TextoTabs", "drag=$drag p95us=${intervals[341]} maxus=${intervals.last()} late=${intervals.count { it > 25000 }}")
    }
    @Test fun gridTitleTapWithSmallMovementSwitchesWithoutReordering() {
        val settings = SettingsStore(context)
        val previous = settings.gridTabs
        try {
            settings.gridTabs = true
            ActivityScenario.launch(MainActivity::class.java).use { s ->
                s.awaitFileTasks()
                s.onActivity { a ->
                    a.tabManager.createNewTab("Other")
                    a.showTabSwitcher()
                }
                instrumentation.waitForIdleSync()
                s.onActivity { a ->
                    val list = a.findViewById<RecyclerView>(R.id.rvDropdownTabs)
                    val title = list.descendants.filterIsInstance<android.widget.TextView>()
                        .single { it.text.toString() == "Untitled 1" }
                    val bounds = android.graphics.Rect()
                    title.getDrawingRect(bounds)
                    list.offsetDescendantRectToMyCoords(title, bounds)
                    val start = android.os.SystemClock.uptimeMillis()
                    fun send(action: Int, dx: Float) {
                        val event = MotionEvent.obtain(start, android.os.SystemClock.uptimeMillis(), action,
                            bounds.exactCenterX() + dx, bounds.exactCenterY(), 0)
                        try { list.dispatchTouchEvent(event) } finally { event.recycle() }
                    }
                    send(MotionEvent.ACTION_DOWN, 0f)
                    send(MotionEvent.ACTION_MOVE, 2f)
                    send(MotionEvent.ACTION_UP, 2f)
                }
                instrumentation.waitForIdleSync()
                s.onActivity { a ->
                    assertEquals(listOf("Untitled 1", "Other"), a.tabManager.tabs.map { it.title })
                    assertEquals(0, a.tabManager.activeTabIndex)
                }
            }
        } finally { settings.gridTabs = previous }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun hidingManagerDismissesReorderPopup() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.awaitFileTasks()
            s.onActivity { a ->
                a.tabManager.createNewTab("Other")
                a.showTabSwitcher()
            }
            instrumentation.waitForIdleSync()
            s.onActivity { a ->
                val list = a.findViewById<RecyclerView>(R.id.rvDropdownTabs)
                val handle = list.descendants.single { it.contentDescription == "Reorder Other" }
                if (handle.isShown) handle.performClick() else {
                    val title = list.descendants.filterIsInstance<android.widget.TextView>().single { it.text == "Other" }
                    val action = title.createAccessibilityNodeInfo().actionList.single { it.label == "Reorder" }
                    assertTrue(title.performAccessibilityAction(action.id, null))
                }
            }
            val dismissed = java.util.concurrent.CountDownLatch(1)
            instrumentation.waitForIdleSync()
            s.onActivity { a ->
                val popup = android.view.inspector.WindowInspector.getGlobalWindowViews()
                    .filterIsInstance<android.view.ViewGroup>().single { root ->
                        root.descendants.filterIsInstance<android.widget.TextView>()
                            .any { it.text.toString() == "Move earlier" }
                    }
                popup.doOnDetach { dismissed.countDown() }
                a.hideTabSwitcher()
            }
            assertTrue(dismissed.await(2, java.util.concurrent.TimeUnit.SECONDS))
        }
    }

    @Test fun gridShowsBoundedPreviewAndDragOrderMatchesHeader() {
        val settings = SettingsStore(context)
        val previous = settings.gridTabs
        try {
            settings.gridTabs = true
            ActivityScenario.launch(MainActivity::class.java).use { s ->
                s.awaitFileTasks()
                val content = "long".repeat(500)
                s.onActivity { a ->
                    a.tabManager.createNewTab("Preview", content)
                    a.showTabSwitcher()
                }
                instrumentation.waitForIdleSync()
                s.onActivity { a ->
                    val list = a.findViewById<RecyclerView>(R.id.rvDropdownTabs)
                    assertEquals(2, (list.layoutManager as androidx.recyclerview.widget.GridLayoutManager).spanCount)
                    val labels = list.descendants.filterIsInstance<android.widget.TextView>().toList()
                    val sample = labels.single { it.text.toString() == content.take(160) }
                    assertEquals(3, sample.maxLines)
                    assertEquals(android.graphics.Typeface.MONOSPACE, sample.typeface)
                    assertNull(sample.background)
                    assertTrue(labels.none { it.isShown && it.contentDescription == "Reorder Preview" })
                    val title = labels.single { it.text.toString() == "Preview" }
                    val paths = labels.filter { it.text.toString() == "Unsaved draft" }
                    assertEquals(2, paths.size)
                    assertTrue(paths.all { it.maxLines == 1 && it.textSize < sample.textSize })
                    val action = title.createAccessibilityNodeInfo().actionList.single { it.label == "Reorder" }
                    assertTrue(title.performAccessibilityAction(action.id, null))
                }
                instrumentation.waitForIdleSync()
                instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                instrumentation.waitForIdleSync()
                s.onActivity { a ->
                    assertTrue(a.tabManager.moveTab(1, 0))
                    assertEquals(0, a.tabManager.activeTabIndex)
                    a.hideTabSwitcher()
                    a.tabManager.nextTab()
                    assertEquals("Untitled 1", a.tabManager.activeTab!!.title)
                }
            }
        } finally { settings.gridTabs = previous }
    }
    @Test fun undoLargeBatchWaitsForBusyFileWorkerAndRestoresOrder() {
        val files = List(36) { File.createTempFile("undo-$it", ".txt", context.cacheDir) }
        val release = java.util.concurrent.CountDownLatch(1)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { s ->
                s.awaitFileTasks()
                s.onActivity { a ->
                    a.editorView.insertTextAtCursor("keep")
                    val targets = files.map { a.tabManager.createNewTab(it.name, uri = Uri.fromFile(it)) }
                    a.tabManager.setPinned(targets.take(3).map { it.id }.toSet(), true)
                    a.showTabSwitcher()
                    a.manager.batch(targets)
                }
                fun await(condition: (MainActivity) -> Boolean) {
                    val deadline = android.os.SystemClock.elapsedRealtime() + 15000
                    while (android.os.SystemClock.elapsedRealtime() < deadline) {
                        var ready = false
                        s.onActivity { ready = condition(it) }
                        if (ready) return
                        android.os.SystemClock.sleep(20)
                    }
                    fail("Timed out waiting for batch")
                }
                val action = com.google.android.material.R.id.snackbar_action
                await { it.findViewById<View>(action)?.isShown == true }
                s.onActivity { a ->
                    a.fileTasks.submit(work = { release.await(10, java.util.concurrent.TimeUnit.SECONDS) }) {}
                    assertTrue(a.findViewById<View>(action).performClick())
                    assertEquals(2, a.fileTasks.pending)
                }
                release.countDown()
                await { it.tabManager.tabs.size == files.size + 1 }
                s.onActivity { a ->
                    assertEquals(files.map { Uri.fromFile(it) }, a.tabManager.tabs.mapNotNull { it.uri })
                    assertEquals(3, a.tabManager.tabs.takeWhile { it.pinned }.size)
                    assertEquals("keep", a.tabManager.tabs[3].document.getLine(0))
                }
            }
        } finally {
            release.countDown()
            files.forEach { it.delete() }
        }
    }

    @Test fun listRebindsDraftAndShowsFullFolders() {
        val prefs = SettingsStore(context)
        val previous = prefs.gridTabs
        try {
            prefs.gridTabs = false
            ActivityScenario.launch(MainActivity::class.java).use { s ->
                s.awaitFileTasks()
                s.onActivity { a ->
                    a.editorView.insertTextAtCursor("private excerpt")
                    for (root in listOf("Home", "Work"))
                        a.tabManager.createNewTab("notes", uri = Uri.parse("file://$primaryRoot/$root/Docs/notes"))
                    val folder = "Workspace/ltm/interview-doc"
                    val id = Uri.encode("primary:$folder/example.txt")
                    val uri = Uri.parse("content://com.android.externalstorage.documents/document/$id")
                    val tab = a.tabManager.createNewTab("example.txt", uri = uri)
                    val longFolder = "Workspace/" + "nested/".repeat(20) + "interview-doc"
                    a.tabManager.createNewTab("long.txt", uri = Uri.parse("file:///sdcard/$longFolder/long.txt"))
                    a.showTabSwitcher()
                    val list = a.findViewById<RecyclerView>(R.id.rvDropdownTabs)
                    val adapter = list.adapter as xyz.kalalokia.texto.ui.TabsAdapter
                    val holder = adapter.createViewHolder(list, adapter.getItemViewType(0))
                    val row = holder.itemView as android.view.ViewGroup
                    fun bind(index: Int): List<String> {
                        adapter.onBindViewHolder(holder, index)
                        return row.descendants.filterIsInstance<android.widget.TextView>()
                            .filter { it.visibility == View.VISIBLE }.map { it.text.toString() }.toList()
                    }
                    assertTrue("Unsaved draft" in bind(0))
                    assertFalse("private excerpt" in bind(0))
                    assertTrue(row.descendants.any { it.contentDescription == "Unsaved" })
                    assertTrue("$primaryRoot/Home/Docs" in bind(1))
                    assertFalse(row.descendants.any { it.contentDescription == "Unsaved" })
                    assertTrue("$primaryRoot/Work/Docs" in bind(2))
                    for (action in listOf("Close notes", "Reorder notes"))
                        assertTrue(row.descendants.single { it.contentDescription == action }.minimumHeight >= a.manager.dp(48))
                    assertTrue("$primaryRoot/$folder" in bind(3))
                    assertTrue("$primaryRoot/$longFolder" in bind(4))
                    val detail = row.descendants.filterIsInstance<android.widget.TextView>().single { it.text.toString().endsWith(longFolder) }
                    if (detail.maxLines == 1) assertEquals(android.text.TextUtils.TruncateAt.MIDDLE, detail.ellipsize)
                    a.showFileInfo(tab)
                    val label = a.currentBottomSheet!!.findViewById<android.widget.TextView>(R.id.infoLocation)!!
                    assertEquals("$primaryRoot/$folder", label.text.toString())
                    label.performClick()
                    assertEquals(uri.toString(), label.text.toString())
                    label.performClick()
                    assertEquals("$primaryRoot/$folder", label.text.toString())
                }
            }
        } finally { prefs.gridTabs = previous }
    }
}
