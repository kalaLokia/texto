package com.texto.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.texto.R
import com.texto.core.DocumentWrapper
import com.texto.data.CloseAction
import com.texto.data.DraftStore
import com.texto.data.RecentFilesStore
import com.texto.data.Tab
import com.texto.data.TabManager
import com.texto.editor.EditorView
import com.texto.editor.ExtraKeyRow
import com.texto.editor.ViewportMath
import kotlin.math.abs
import kotlin.math.max

class MainActivity : AppCompatActivity() {

    private lateinit var editorView: EditorView
    private lateinit var extraKeyRow: ExtraKeyRow
    private lateinit var btnTabs: TextView
    private lateinit var titleText: TextView
    private lateinit var statusText: TextView
    private lateinit var btnModeToggle: Button
    private lateinit var topBar: View
    private lateinit var tabDropdownOverlay: View
    private lateinit var tabDropdownPanel: View
    private lateinit var tvTabCountHeader: TextView
    private lateinit var rvDropdownTabs: androidx.recyclerview.widget.RecyclerView
    private lateinit var dropdownTabsAdapter: TabsAdapter

    private lateinit var draftStore: DraftStore
    private lateinit var recentFilesStore: RecentFilesStore
    lateinit var tabManager: TabManager

    private var pendingSaveAsTab: Tab? = null
    private var isPendingCloseAfterSave: Boolean = false
    private var isImeVisible: Boolean = false

    private val openDocumentLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri?.let { openUriInTab(it) }
        }

    private val saveDocumentLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
            uri?.let { handleSaveAsResult(it) } ?: run {
                pendingSaveAsTab = null
                isPendingCloseAfterSave = false
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        draftStore = DraftStore(this)
        recentFilesStore = RecentFilesStore(this)
        tabManager = TabManager(draftStore)

        val rootLayout = findViewById<View>(R.id.rootLayout)
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { view, insets ->
            val imeInsets = insets.getInsets(WindowInsetsCompat.Type.ime())
            val sysInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            isImeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            updateExtraKeyRowVisibility()

            view.setPadding(
                sysInsets.left,
                sysInsets.top,
                sysInsets.right,
                max(sysInsets.bottom, imeInsets.bottom)
            )
            insets
        }

        editorView = findViewById(R.id.editorView)
        extraKeyRow = findViewById(R.id.extraKeyRow)
        btnTabs = findViewById(R.id.btnTabs)
        titleText = findViewById(R.id.titleText)
        statusText = findViewById(R.id.statusText)
        btnModeToggle = findViewById(R.id.btnModeToggle)
        topBar = findViewById(R.id.topBar)

        val btnOpen = findViewById<Button>(R.id.btnOpen)
        val btnSave = findViewById<Button>(R.id.btnSave)

        btnTabs.setOnClickListener {
            showTabSwitcher()
        }

        titleText.setOnClickListener {
            showTabSwitcher()
        }

        btnOpen.setOnClickListener {
            openDocumentLauncher.launch(arrayOf("*/*"))
        }

        btnSave.setOnClickListener {
            val current = tabManager.activeTab ?: return@setOnClickListener
            if (current.uri != null) {
                saveTabToUri(current, current.uri!!)
            } else {
                pendingSaveAsTab = current
                isPendingCloseAfterSave = false
                saveDocumentLauncher.launch("${current.title}.txt")
            }
        }

        btnModeToggle.setOnClickListener {
            val current = tabManager.activeTab
            if (current != null && current.isReadOnly) {
                Toast.makeText(this, "File is read-only", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            editorView.isEditable = !editorView.isEditable
            if (editorView.isEditable) {
                editorView.requestFocus()
                editorView.showKeyboard()
            }
            updateModeToggleUI()
        }

        editorView.onSelectionChangedListener = { line, col, selectionLen ->
            updateStatusUI(line, col, selectionLen)
        }

        editorView.onDocumentModifiedListener = {
            updateTitleUI()
            updateStatusUI()
            tabManager.activeTab?.let { draftStore.saveDraft(it) }
        }

        extraKeyRow.onKeyAction = { action ->
            when (action) {
                ExtraKeyRow.KeyAction.TAB -> editorView.insertTextAtCursor("    ")
                ExtraKeyRow.KeyAction.ARROW_LEFT -> editorView.moveCursorLeft()
                ExtraKeyRow.KeyAction.ARROW_RIGHT -> editorView.moveCursorRight()
                ExtraKeyRow.KeyAction.ARROW_UP -> editorView.moveCursorUp()
                ExtraKeyRow.KeyAction.ARROW_DOWN -> editorView.moveCursorDown()
                ExtraKeyRow.KeyAction.HOME -> editorView.moveCursorHome()
                ExtraKeyRow.KeyAction.END -> editorView.moveCursorEnd()
                ExtraKeyRow.KeyAction.FORWARD_DELETE -> editorView.deleteForward()
                ExtraKeyRow.KeyAction.PAGE_UP -> {
                    val currentLine = ViewportMath.computeFirstVisibleLine(editorView.scrollYOffset, editorView.lineHeight)
                    editorView.scrollToLine((currentLine - 20).coerceAtLeast(0))
                }
                ExtraKeyRow.KeyAction.PAGE_DOWN -> {
                    val currentLine = ViewportMath.computeFirstVisibleLine(editorView.scrollYOffset, editorView.lineHeight)
                    editorView.scrollToLine(currentLine + 20)
                }
                ExtraKeyRow.KeyAction.UNDO -> editorView.undo()
                ExtraKeyRow.KeyAction.REDO -> editorView.redo()
                ExtraKeyRow.KeyAction.FIND -> {
                    Toast.makeText(this, "Find will be available in Phase 5", Toast.LENGTH_SHORT).show()
                }
            }
            extraKeyRow.consumeModifiersAfterKey()
        }

        setupSwipeNavigation()

        tabDropdownOverlay = findViewById(R.id.tabDropdownOverlay)
        tabDropdownPanel = findViewById(R.id.tabDropdownPanel)
        tvTabCountHeader = findViewById(R.id.tvTabCountHeader)
        val btnCloseDropdown = findViewById<TextView>(R.id.btnCloseDropdown)
        val btnDropdownNewTab = findViewById<Button>(R.id.btnDropdownNewTab)
        rvDropdownTabs = findViewById(R.id.rvDropdownTabs)

        dropdownTabsAdapter = TabsAdapter(
            tabs = tabManager.tabs,
            activeTabIndex = tabManager.activeTabIndex,
            onTabClick = { tab, _ ->
                hideTabSwitcher()
                saveCurrentTabState()
                tabManager.selectTab(tab)
            },
            onTabCloseClick = { tab, _ ->
                requestCloseTab(tab)
            }
        )
        rvDropdownTabs.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this)
        rvDropdownTabs.adapter = dropdownTabsAdapter

        tabDropdownOverlay.setOnClickListener {
            hideTabSwitcher()
        }

        btnCloseDropdown.setOnClickListener {
            hideTabSwitcher()
        }

        btnDropdownNewTab.setOnClickListener {
            hideTabSwitcher()
            saveCurrentTabState()
            tabManager.createNewTab()
        }

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (tabDropdownOverlay.visibility == View.VISIBLE) {
                    hideTabSwitcher()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })

        tabManager.onActiveTabChangedListener = { newTab ->
            bindActiveTab(newTab)
        }

        tabManager.onTabsChangedListener = {
            btnTabs.text = tabManager.tabs.size.toString()
            updateDropdownUI()
        }

        // Restore crash recovery drafts if present
        val restoredCount = tabManager.restoreDrafts(draftStore)
        if (restoredCount == 0) {
            // First run: initialize with Welcome document
            val initialDoc = DocumentWrapper.createEmpty()
            initialDoc.insert(
                0,
                """// Welcome to Texto!
// Fast, phone-first plain text editor powered by Rust.
//
// Phase 4 Tabs & File Lifecycle:
// - Tab switcher: tap the [ 1 ] button to switch or close tabs
// - Swipe horizontally across the top bar to switch between tabs
// - Close rules: prompts when closing unsaved edits or untitled notes
// - Draft recovery: tabs & unsaved edits survive app restart or crash!

fn main() {
    println!("Type anywhere to edit this file!");
}
"""
            )
            val welcomeTab = Tab(
                document = initialDoc,
                title = "Welcome.rs"
            )
            tabManager.addTab(welcomeTab, makeActive = true)
        }

        // Handle opening file from Intent if any
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return
                openUriInTab(uri)
            }
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("text/") == true) {
                    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                    if (sharedText != null) {
                        saveCurrentTabState()
                        val tab = tabManager.createNewTab(
                            title = tabManager.nextUntitledTitle(),
                            initialText = sharedText
                        )
                        recentFilesStore.addRecent(Uri.parse("text://shared"), tab.title)
                    } else {
                        val streamUri = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(Intent.EXTRA_STREAM)
                        }
                        if (streamUri != null) {
                            openUriInTab(streamUri)
                        }
                    }
                }
            }
        }
    }

    fun openUriInTab(uri: Uri) {
        saveCurrentTabState()
        val existing = tabManager.getTabForUri(uri)
        if (existing != null) {
            tabManager.selectTab(existing)
            Toast.makeText(this, "Switched to ${existing.title}", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            val doc = DocumentWrapper.openUri(this, uri)
            val fileName = uri.lastPathSegment ?: "Document"
            val tab = Tab(
                document = doc,
                title = fileName,
                uri = uri,
                isReadOnly = doc.isReadOnly()
            )
            tabManager.addTab(tab, makeActive = true)
            recentFilesStore.addRecent(uri, fileName)
            Toast.makeText(this, "Opened ${doc.getLineCount()} lines", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Failed to open: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun saveTabToUri(tab: Tab, uri: Uri): Boolean {
        return try {
            val success = tab.document.saveToUri(this, uri)
            if (success) {
                tab.uri = uri
                tab.title = uri.lastPathSegment ?: "document.txt"
                recentFilesStore.addRecent(uri, tab.title)
                draftStore.deleteDraft(tab.id)
                updateTitleUI()
                updateStatusUI()
                Toast.makeText(this, "Saved ${tab.title}", Toast.LENGTH_SHORT).show()
                true
            } else {
                Toast.makeText(this, "Save failed", Toast.LENGTH_LONG).show()
                false
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Failed to save: ${e.message}", Toast.LENGTH_LONG).show()
            false
        }
    }

    private fun handleSaveAsResult(uri: Uri) {
        val tab = pendingSaveAsTab ?: tabManager.activeTab ?: return
        val saved = saveTabToUri(tab, uri)
        if (saved && isPendingCloseAfterSave) {
            tabManager.forceCloseTab(tab)
            if (tabManager.tabs.isEmpty()) {
                tabManager.createNewTab()
            }
            updateDropdownUI()
        }
        pendingSaveAsTab = null
        isPendingCloseAfterSave = false
    }

    fun requestCloseTab(tab: Tab) {
        when (tabManager.checkCloseAction(tab)) {
            is CloseAction.CloseSilently -> {
                tabManager.forceCloseTab(tab)
                if (tabManager.tabs.isEmpty()) {
                    tabManager.createNewTab()
                }
                updateDropdownUI()
            }
            is CloseAction.PromptSave -> {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Save changes?")
                    .setMessage("Your edits to ${tab.title} aren't saved yet.")
                    .setPositiveButton("Save") { _, _ ->
                        tab.uri?.let { saveTabToUri(tab, it) }
                        tabManager.forceCloseTab(tab)
                        if (tabManager.tabs.isEmpty()) {
                            tabManager.createNewTab()
                        }
                        updateDropdownUI()
                    }
                    .setNegativeButton("Discard") { _, _ ->
                        tabManager.forceCloseTab(tab)
                        if (tabManager.tabs.isEmpty()) {
                            tabManager.createNewTab()
                        }
                        updateDropdownUI()
                    }
                    .setNeutralButton("Cancel", null)
                    .show()
            }
            is CloseAction.PromptSaveAs -> {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Save this note?")
                    .setMessage("It hasn't been saved to a file.")
                    .setPositiveButton("Save as") { _, _ ->
                        pendingSaveAsTab = tab
                        isPendingCloseAfterSave = true
                        saveDocumentLauncher.launch("${tab.title}.txt")
                    }
                    .setNegativeButton("Discard") { _, _ ->
                        tabManager.forceCloseTab(tab)
                        if (tabManager.tabs.isEmpty()) {
                            tabManager.createNewTab()
                        }
                        updateDropdownUI()
                    }
                    .setNeutralButton("Cancel", null)
                    .show()
            }
        }
    }

    fun showTabSwitcher() {
        saveCurrentTabState()
        updateDropdownUI()
        tabDropdownOverlay.visibility = View.VISIBLE
    }

    fun hideTabSwitcher() {
        tabDropdownOverlay.visibility = View.GONE
    }

    private fun updateDropdownUI() {
        if (!::tvTabCountHeader.isInitialized || !::dropdownTabsAdapter.isInitialized) return
        val count = tabManager.tabs.size
        tvTabCountHeader.text = if (count == 1) "1 tab" else "$count tabs"
        dropdownTabsAdapter.updateData(tabManager.tabs, tabManager.activeTabIndex)
    }

    private lateinit var swipeGestureDetector: GestureDetector
    private var isTopBarSwiping: Boolean = false

    private fun setupSwipeNavigation() {
        swipeGestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            private val SWIPE_THRESHOLD = 40
            private val SWIPE_VELOCITY_THRESHOLD = 40

            override fun onDown(e: MotionEvent): Boolean = true

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (e1 == null) return false
                val diffX = e2.x - e1.x
                val diffY = e2.y - e1.y
                if (abs(diffX) > abs(diffY) && abs(diffX) > SWIPE_THRESHOLD && abs(velocityX) > SWIPE_VELOCITY_THRESHOLD) {
                    saveCurrentTabState()
                    if (diffX < 0) {
                        // Swiped Left -> Next Tab
                        if (tabManager.nextTab()) {
                            Toast.makeText(this@MainActivity, tabManager.activeTab?.title, Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        // Swiped Right -> Previous Tab
                        if (tabManager.prevTab()) {
                            Toast.makeText(this@MainActivity, tabManager.activeTab?.title, Toast.LENGTH_SHORT).show()
                        }
                    }
                    return true
                }
                return false
            }
        })
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (::swipeGestureDetector.isInitialized) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val location = IntArray(2)
                    topBar.getLocationOnScreen(location)
                    val top = location[1]
                    val bottom = top + topBar.height
                    isTopBarSwiping = ev.rawY in top.toFloat()..bottom.toFloat()
                }
            }
            if (isTopBarSwiping) {
                swipeGestureDetector.onTouchEvent(ev)
            }
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                isTopBarSwiping = false
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun saveCurrentTabState() {
        val current = tabManager.activeTab ?: return
        current.cursorOffset = editorView.selectionManager.cursorOffset
        current.scrollY = editorView.scrollYOffset
        current.scrollX = editorView.scrollXOffset
    }

    private fun bindActiveTab(tab: Tab?) {
        if (tab == null) {
            editorView.document = null
            titleText.text = "No open files"
            btnTabs.text = "0"
            return
        }

        editorView.document = tab.document
        editorView.selectionManager.setCursor(tab.cursorOffset, tab.document.getUtf16Length())
        editorView.setScrollOffsets(tab.scrollX, tab.scrollY)

        btnTabs.text = tabManager.tabs.size.toString()
        updateTitleUI()
        updateModeToggleUI()
        updateStatusUI()
        editorView.invalidate()
    }

    private fun updateTitleUI() {
        val current = tabManager.activeTab ?: return
        val modIndicator = if (current.isModified) " •" else ""
        titleText.text = "${current.title}$modIndicator"
    }

    private fun updateExtraKeyRowVisibility() {
        val current = tabManager.activeTab
        val shouldShow = isImeVisible && editorView.isEditable && (current?.isReadOnly != true)
        extraKeyRow.visibility = if (shouldShow) View.VISIBLE else View.GONE
    }

    private fun updateModeToggleUI() {
        val current = tabManager.activeTab
        if (current != null && current.isReadOnly) {
            btnModeToggle.text = "Locked"
            btnModeToggle.isEnabled = false
        } else if (editorView.isEditable) {
            btnModeToggle.text = "View"
            btnModeToggle.isEnabled = true
        } else {
            btnModeToggle.text = "Edit"
            btnModeToggle.isEnabled = true
        }
        updateExtraKeyRowVisibility()
    }

    private fun updateStatusUI(line: Int = 0, col: Int = 0, selectionLen: Int = 0) {
        val current = tabManager.activeTab ?: return
        val doc = current.document
        if (!doc.isValid) return

        val encoding = doc.getEncoding()
        val lineEnding = if (doc.getLineEnding() == "\r\n") "CRLF" else "LF"
        val modified = if (current.isModified) " • Modified" else ""

        val posText = if (selectionLen > 0) {
            "$selectionLen chars selected"
        } else {
            "Ln ${line + 1}, Col ${col + 1}"
        }

        statusText.text = "$posText · $encoding · $lineEnding · Plain Text$modified"
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.isCtrlPressed) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_T -> {
                    saveCurrentTabState()
                    tabManager.createNewTab()
                    return true
                }
                KeyEvent.KEYCODE_W -> {
                    tabManager.activeTab?.let { requestCloseTab(it) }
                    return true
                }
                KeyEvent.KEYCODE_S -> {
                    val current = tabManager.activeTab
                    if (current != null) {
                        if (current.uri != null) {
                            saveTabToUri(current, current.uri!!)
                        } else {
                            pendingSaveAsTab = current
                            isPendingCloseAfterSave = false
                            saveDocumentLauncher.launch("${current.title}.txt")
                        }
                    }
                    return true
                }
                KeyEvent.KEYCODE_TAB -> {
                    saveCurrentTabState()
                    if (event.isShiftPressed) {
                        tabManager.prevTab()
                    } else {
                        tabManager.nextTab()
                    }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onPause() {
        super.onPause()
        saveCurrentTabState()
        for (tab in tabManager.tabs) {
            draftStore.saveDraft(tab)
        }
    }

    override fun onStop() {
        super.onStop()
        saveCurrentTabState()
        for (tab in tabManager.tabs) {
            draftStore.saveDraft(tab)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        saveCurrentTabState()
        for (tab in tabManager.tabs) {
            draftStore.saveDraft(tab)
        }
        editorView.document = null
        tabManager.closeAllTabs()
    }
}
