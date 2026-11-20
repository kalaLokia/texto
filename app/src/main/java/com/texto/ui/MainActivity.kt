package com.texto.ui

import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.texto.R
import com.texto.core.DocumentWrapper
import com.texto.core.NativeLib
import com.texto.data.CloseAction
import com.texto.data.DraftStore
import com.texto.data.RecentFilesStore
import com.texto.data.SettingsStore
import com.texto.data.Tab
import com.texto.data.TabManager
import com.texto.editor.EditorView
import com.texto.editor.ExtraKeyRow
import com.texto.editor.ViewportMath
import com.texto.theme.EditorTheme
import kotlin.math.abs
import kotlin.math.max

class MainActivity : AppCompatActivity() {

    private lateinit var editorView: EditorView
    private lateinit var extraKeyRow: ExtraKeyRow
    private lateinit var btnTabs: TextView
    private lateinit var titleContainer: View
    private lateinit var titleText: TextView
    private lateinit var dotModified: TextView
    private lateinit var iconReadOnly: ImageView
    private lateinit var tvStatusPos: TextView
    private lateinit var tvStatusEncoding: TextView
    private lateinit var tvStatusLineEnding: TextView
    private lateinit var tvStatusLanguage: TextView
    private lateinit var btnMore: ImageButton
    private lateinit var btnModeToggle: ImageButton
    private lateinit var topBar: View
    private lateinit var tabDropdownOverlay: View
    private lateinit var tabDropdownPanel: View
    private lateinit var tvTabCountHeader: TextView
    private lateinit var rvDropdownTabs: androidx.recyclerview.widget.RecyclerView
    private lateinit var dropdownTabsAdapter: TabsAdapter

    private lateinit var draftStore: DraftStore
    private lateinit var recentFilesStore: RecentFilesStore
    lateinit var tabManager: TabManager
    lateinit var settingsStore: SettingsStore
    private lateinit var statusBar: View
    private lateinit var tabStripScrollView: View
    private lateinit var tabStripContainer: LinearLayout

    // Find / Replace
    private lateinit var findReplaceBar: View
    private lateinit var etFindQuery: EditText
    private lateinit var tvMatchCount: TextView
    private lateinit var btnFindPrev: TextView
    private lateinit var btnFindNext: TextView
    private lateinit var tvRegexError: TextView
    private lateinit var replaceRow: View
    private lateinit var etReplaceQuery: EditText
    private lateinit var btnReplaceSingle: Button
    private lateinit var btnReplaceAll: Button
    private lateinit var btnToggleMatchCase: TextView
    private lateinit var btnToggleWholeWord: TextView
    private lateinit var btnToggleRegex: TextView
    private lateinit var btnToggleReplaceMode: TextView
    private lateinit var btnCloseFind: TextView

    var isFindBarOpen: Boolean = false
        private set
    var isReplaceModeExpanded: Boolean = false
        private set
    var searchMatchCase: Boolean = false
        private set
    var searchWholeWord: Boolean = false
        private set
    var searchIsRegex: Boolean = false
        private set
    var currentMatches: List<DocumentWrapper.Match> = emptyList()
        private set
    var currentMatchIndex: Int = -1
        private set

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

    private var onStoragePermissionGranted: (() -> Unit)? = null

    private val storagePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            val allGranted = permissions.values.all { it }
            if (allGranted) {
                onStoragePermissionGranted?.invoke()
            } else {
                Toast.makeText(this, "Storage permission is required to access files", Toast.LENGTH_SHORT).show()
            }
            onStoragePermissionGranted = null
        }

    fun checkStoragePermission(onGranted: () -> Unit) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            if (android.os.Environment.isExternalStorageManager()) {
                onGranted()
            } else {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Storage Permission Required")
                    .setMessage("Texto requires storage access to browse, open, and save files directly on your device storage.")
                    .setPositiveButton("Grant Access") { _, _ ->
                        try {
                            val intent = Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                data = Uri.parse("package:$packageName")
                            }
                            startActivity(intent)
                        } catch (_: Exception) {
                            val intent = Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                            startActivity(intent)
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        } else {
            val readPerm = android.Manifest.permission.READ_EXTERNAL_STORAGE
            val writePerm = android.Manifest.permission.WRITE_EXTERNAL_STORAGE
            if (checkSelfPermission(readPerm) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(writePerm) == android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                onGranted()
            } else {
                onStoragePermissionGranted = onGranted
                storagePermissionLauncher.launch(arrayOf(readPerm, writePerm))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        draftStore = DraftStore(this)
        recentFilesStore = RecentFilesStore(this)
        tabManager = TabManager(draftStore)
        settingsStore = SettingsStore(this)
        settingsStore.onSettingsChangedListener = {
            runOnUiThread { applySettings() }
        }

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
        titleContainer = findViewById(R.id.titleContainer)
        titleText = findViewById(R.id.titleText)
        dotModified = findViewById(R.id.dotModified)
        iconReadOnly = findViewById(R.id.iconReadOnly)
        tvStatusPos = findViewById(R.id.tvStatusPos)
        tvStatusEncoding = findViewById(R.id.tvStatusEncoding)
        tvStatusLineEnding = findViewById(R.id.tvStatusLineEnding)
        tvStatusLanguage = findViewById(R.id.tvStatusLanguage)
        btnMore = findViewById(R.id.btnMore)
        btnModeToggle = findViewById(R.id.btnModeToggle)
        topBar = findViewById(R.id.topBar)
        statusBar = findViewById(R.id.statusBar)
        tabStripScrollView = findViewById(R.id.tabStripScrollView)
        tabStripContainer = findViewById(R.id.tabStripContainer)

        extraKeyRow.onInsertText = { text ->
            editorView.insertTextAtCursor(text)
        }

        editorView.onFindRequestListener = { query ->
            showFindBar(expandReplace = false)
            etFindQuery.setText(query)
            etFindQuery.selectAll()
        }

        tvStatusPos.setOnClickListener {
            showGotoLineDialog()
        }

        tvStatusEncoding.setOnClickListener {
            showEncodingDialog()
        }

        tvStatusLineEnding.setOnClickListener {
            showLineEndingDialog()
        }

        tvStatusLanguage.setOnClickListener {
            showLanguageDialog()
        }

        btnMore.setOnClickListener {
            showOverflowMenu(it)
        }

        btnTabs.setOnClickListener {
            showTabSwitcher()
        }

        titleContainer.setOnClickListener {
            showTabSwitcher()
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
            if (isFindBarOpen) {
                executeSearch()
            }
        }

        extraKeyRow.onKeyAction = { action ->
            when (action) {
                ExtraKeyRow.KeyAction.TAB -> {
                    val tabStr = if (settingsStore.useSpacesForTab) " ".repeat(settingsStore.tabWidth) else "\t"
                    editorView.insertTextAtCursor(tabStr)
                }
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
                    showFindBar(expandReplace = false)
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
                } else if (isFindBarOpen) {
                    hideFindBar()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })

        // Setup Find / Replace Bar
        findReplaceBar = findViewById(R.id.findReplaceBar)
        etFindQuery = findViewById(R.id.etFindQuery)
        tvMatchCount = findViewById(R.id.tvMatchCount)
        btnFindPrev = findViewById(R.id.btnFindPrev)
        btnFindNext = findViewById(R.id.btnFindNext)
        tvRegexError = findViewById(R.id.tvRegexError)
        replaceRow = findViewById(R.id.replaceRow)
        etReplaceQuery = findViewById(R.id.etReplaceQuery)
        btnReplaceSingle = findViewById(R.id.btnReplaceSingle)
        btnReplaceAll = findViewById(R.id.btnReplaceAll)
        btnToggleMatchCase = findViewById(R.id.btnToggleMatchCase)
        btnToggleWholeWord = findViewById(R.id.btnToggleWholeWord)
        btnToggleRegex = findViewById(R.id.btnToggleRegex)
        btnToggleReplaceMode = findViewById(R.id.btnToggleReplaceMode)
        btnCloseFind = findViewById(R.id.btnCloseFind)

        etFindQuery.doAfterTextChanged {
            if (isFindBarOpen) {
                executeSearch()
            }
        }

        etFindQuery.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_NEXT ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                if (event != null && event.isShiftPressed) {
                    findPrev()
                } else {
                    findNext()
                }
                true
            } else {
                false
            }
        }

        btnFindNext.setOnClickListener { findNext() }
        btnFindPrev.setOnClickListener { findPrev() }
        btnCloseFind.setOnClickListener { hideFindBar() }

        btnToggleMatchCase.setOnClickListener {
            searchMatchCase = !searchMatchCase
            btnToggleMatchCase.isSelected = searchMatchCase
            executeSearch()
        }

        btnToggleWholeWord.setOnClickListener {
            searchWholeWord = !searchWholeWord
            btnToggleWholeWord.isSelected = searchWholeWord
            executeSearch()
        }

        btnToggleRegex.setOnClickListener {
            searchIsRegex = !searchIsRegex
            btnToggleRegex.isSelected = searchIsRegex
            executeSearch()
        }

        btnToggleReplaceMode.setOnClickListener {
            isReplaceModeExpanded = !isReplaceModeExpanded
            replaceRow.visibility = if (isReplaceModeExpanded) View.VISIBLE else View.GONE
            btnToggleReplaceMode.text = if (isReplaceModeExpanded) "▲ Find only" else "⇄ Replace"
            if (isReplaceModeExpanded) {
                etReplaceQuery.requestFocus()
            }
        }

        btnReplaceSingle.setOnClickListener { replaceActive() }
        btnReplaceAll.setOnClickListener { replaceAllMatches() }

        tabManager.onActiveTabChangedListener = { newTab ->
            bindActiveTab(newTab)
            if (isFindBarOpen) {
                executeSearch()
            }
        }

        tabManager.onTabsChangedListener = {
            btnTabs.text = tabManager.tabs.size.toString()
            updateDropdownUI()
            updateTabStripUI()
        }

        // Restore crash recovery drafts if present
        val restoredCount = tabManager.restoreDrafts(draftStore)
        if (restoredCount == 0) {
            // First run: initialize with Welcome document
            val initialDoc = DocumentWrapper.fromText(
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
            initialDoc.setModified(false)
            val welcomeTab = Tab(
                document = initialDoc,
                title = "Welcome.rs"
            )
            initialDoc.autoDetectLanguage("Welcome.rs")
            tabManager.addTab(welcomeTab, makeActive = true)
        }

        // Handle opening file from Intent if any
        handleIntent(intent)

        applySettings()
        if (settingsStore.openInViewMode) {
            editorView.isEditable = false
            updateModeToggleUI()
        }
    }

    override fun onResume() {
        super.onResume()
        applySettings()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> {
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

    private fun getDisplayNameFromUri(uri: Uri): String {
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            val name = uri.lastPathSegment
            if (!name.isNullOrBlank()) return name
        }
        if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            try {
                contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIndex != -1) {
                            val name = cursor.getString(nameIndex)
                            if (!name.isNullOrBlank()) {
                                return name
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        val seg = uri.lastPathSegment
        return if (!seg.isNullOrBlank()) {
            if (seg.contains("/")) seg.substringAfterLast("/") else seg
        } else {
            "Document.txt"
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
            // Attempt persistable permission if granted
            try {
                val flags = (intent?.flags ?: 0) and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                if (flags != 0) {
                    contentResolver.takePersistableUriPermission(uri, flags)
                }
            } catch (_: Exception) {
            }

            val doc = DocumentWrapper.openUri(this, uri)
            val fileName = getDisplayNameFromUri(uri)
            doc.autoDetectLanguage(fileName)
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
            val msg = e.message ?: ""
            if (msg.contains("PermissionDenied", ignoreCase = true) || msg.contains("Permission denied", ignoreCase = true)) {
                checkStoragePermission {
                    openUriInTab(uri)
                }
            } else {
                Toast.makeText(this, "Failed to open: $msg", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun saveTabToUri(tab: Tab, uri: Uri): Boolean {
        return try {
            val success = tab.document.saveToUri(this, uri)
            if (success) {
                tab.uri = uri
                tab.title = getDisplayNameFromUri(uri)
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
            val msg = e.message ?: ""
            if (msg.contains("PermissionDenied", ignoreCase = true) || msg.contains("Permission denied", ignoreCase = true)) {
                checkStoragePermission {
                    saveTabToUri(tab, uri)
                }
            } else {
                Toast.makeText(this, "Failed to save: $msg", Toast.LENGTH_LONG).show()
            }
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
        updateTabStripUI()
        editorView.invalidate()
    }

    private fun updateTitleUI() {
        val current = tabManager.activeTab ?: return
        titleText.text = current.title
        dotModified.visibility = if (current.isModified) View.VISIBLE else View.GONE
        iconReadOnly.visibility = if (current.isReadOnly) View.VISIBLE else View.GONE
        updateTabStripUI()
    }

    private fun updateExtraKeyRowVisibility() {
        val current = tabManager.activeTab
        val shouldShow = isImeVisible && editorView.isEditable && (current?.isReadOnly != true)
        extraKeyRow.visibility = if (shouldShow) View.VISIBLE else View.GONE
    }

    private fun updateModeToggleUI() {
        val current = tabManager.activeTab
        if (current != null && current.isReadOnly) {
            btnModeToggle.visibility = View.GONE
        } else {
            btnModeToggle.visibility = View.VISIBLE
            if (editorView.isEditable) {
                btnModeToggle.setImageResource(R.drawable.ic_mode_view)
                btnModeToggle.contentDescription = "Switch to view mode"
            } else {
                btnModeToggle.setImageResource(R.drawable.ic_mode_edit)
                btnModeToggle.contentDescription = "Switch to edit mode"
            }
        }
        updateExtraKeyRowVisibility()
    }

    private fun updateStatusUI(line: Int = 0, col: Int = 0, selectionLen: Int = 0) {
        val current = tabManager.activeTab ?: return
        val doc = current.document
        if (!doc.isValid) return

        val encoding = doc.getEncoding()
        val lineEnding = if (doc.getLineEnding() == "\r\n") "CRLF" else "LF"

        val posText = if (selectionLen > 0) {
            "$selectionLen chars selected"
        } else {
            "Ln ${line + 1}, Col ${col + 1}"
        }

        tvStatusPos.text = posText
        tvStatusEncoding.text = encoding
        tvStatusLineEnding.text = lineEnding
        tvStatusLanguage.text = doc.getLanguage()
    }

    fun applySettings() {
        if (!::settingsStore.isInitialized) return
        editorView.showLineNumbers = settingsStore.showLineNumbers
        statusBar.visibility = if (settingsStore.showStatusBar) View.VISIBLE else View.GONE
        editorView.wordWrap = settingsStore.wordWrap
        editorView.highlightCurrentLine = settingsStore.highlightCurrentLine
        editorView.showWhitespace = settingsStore.showWhitespace
        editorView.fontSizeSp = settingsStore.fontSizeSp
        editorView.fontFamily = settingsStore.fontFamily
        editorView.tabWidth = settingsStore.tabWidth
        editorView.useSpacesForTab = settingsStore.useSpacesForTab
        editorView.theme = EditorTheme.resolve(this, settingsStore.theme)

        tabStripScrollView.visibility = if (settingsStore.tabStripEnabled) View.VISIBLE else View.GONE
        updateTabStripUI()

        extraKeyRow.configureKeys(settingsStore.keyRowKeys)

        if (settingsStore.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        if (settingsStore.fullscreenMode) {
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            insetsController.show(WindowInsetsCompat.Type.systemBars())
        }
        editorView.invalidate()
    }

    private fun updateTabStripUI() {
        if (!::settingsStore.isInitialized || !settingsStore.tabStripEnabled) return
        tabStripContainer.removeAllViews()
        val active = tabManager.activeTab

        for (tab in tabManager.tabs) {
            val isActive = tab == active
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val bgRes = if (isActive) Color.parseColor("#2E2E3E") else Color.parseColor("#222222")
                setBackgroundColor(bgRes)
                setPadding(dpToPx(10), dpToPx(4), dpToPx(8), dpToPx(4))

                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.MATCH_PARENT
                ).apply {
                    marginEnd = dpToPx(4)
                }
                layoutParams = lp

                setOnClickListener {
                    if (tab != tabManager.activeTab) {
                        saveCurrentTabState()
                        tabManager.selectTab(tab)
                    }
                }
            }

            val tvTitle = TextView(this).apply {
                text = tab.title
                textSize = 12f
                setTextColor(if (isActive) Color.parseColor("#BB86FC") else Color.parseColor("#CCCCCC"))
            }
            chip.addView(tvTitle)

            if (tab.isModified) {
                val tvDot = TextView(this).apply {
                    text = " ●"
                    textSize = 10f
                    setTextColor(Color.parseColor("#FFA000"))
                }
                chip.addView(tvDot)
            }

            val btnClose = TextView(this).apply {
                text = " ×"
                textSize = 14f
                setTextColor(Color.parseColor("#888888"))
                setPadding(dpToPx(4), 0, dpToPx(2), 0)
                setOnClickListener {
                    requestCloseTab(tab)
                }
            }
            chip.addView(btnClose)

            tabStripContainer.addView(chip)
        }
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    fun showEncodingDialog() {
        val currentTab = tabManager.activeTab ?: return
        val doc = currentTab.document
        if (!doc.isValid) return

        val currentEncoding = doc.getEncoding()
        val encodings = arrayOf("UTF-8", "UTF-16LE", "UTF-16BE", "Windows-1252")
        val displayNames = arrayOf<CharSequence>(
            "UTF-8",
            "UTF-16 LE",
            "UTF-16 BE",
            "Latin-1 (Windows-1252)"
        )
        var selectedIdx = encodings.indexOfFirst { it.equals(currentEncoding, ignoreCase = true) }.coerceAtLeast(0)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Encoding")
            .setSingleChoiceItems(displayNames, selectedIdx) { _: DialogInterface, which: Int ->
                selectedIdx = which
            }
            .setPositiveButton("Convert to") { _: DialogInterface, _ ->
                val chosen = encodings[selectedIdx]
                doc.setEncoding(chosen)
                updateStatusUI()
                updateTitleUI()
                Toast.makeText(this, "Encoding converted to $chosen", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Reopen with") { _: DialogInterface, _ ->
                val chosen = encodings[selectedIdx]
                val uri = currentTab.uri
                if (uri != null) {
                    try {
                        val newDoc = DocumentWrapper.openUri(this, uri)
                        newDoc.setEncoding(chosen)
                        currentTab.document.close()
                        currentTab.document = newDoc
                        editorView.document = newDoc
                        Toast.makeText(this, "Reopened with $chosen", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        Toast.makeText(this, "Failed to reopen: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    doc.setEncoding(chosen)
                    Toast.makeText(this, "Encoding set to $chosen", Toast.LENGTH_SHORT).show()
                }
                updateStatusUI()
                editorView.invalidate()
            }
            .setNegativeButton("Cancel", null)
            .show()

        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.parseColor("#BB86FC"))
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(Color.parseColor("#BB86FC"))
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.parseColor("#888888"))
    }

    fun showLineEndingDialog() {
        val currentTab = tabManager.activeTab ?: return
        val doc = currentTab.document
        if (!doc.isValid) return

        val lineEndings = arrayOf("LF", "CRLF", "CR")
        val displayNames = arrayOf<CharSequence>(
            "LF (\\n) — Unix / macOS",
            "CRLF (\\r\\n) — Windows",
            "CR (\\r) — Classic Mac"
        )
        val currentStr = doc.getLineEnding()
        val currentEnding = when (currentStr) {
            "\r\n" -> "CRLF"
            "\r" -> "CR"
            else -> "LF"
        }
        val selectedIdx = lineEndings.indexOf(currentEnding).coerceAtLeast(0)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Line Ending")
            .setSingleChoiceItems(displayNames, selectedIdx) { d: DialogInterface, which: Int ->
                val chosen = lineEndings[which]
                doc.convertLineEndings(chosen)
                editorView.onTextOrSelectionChanged()
                updateStatusUI()
                updateTitleUI()
                d.dismiss()
                Toast.makeText(this, "Converted line endings to $chosen", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()

        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.parseColor("#888888"))
    }

    fun showLanguageDialog() {
        val currentTab = tabManager.activeTab ?: return
        val doc = currentTab.document
        if (!doc.isValid) return

        val languages = arrayOf<CharSequence>(
            "Auto-detect",
            "Plain Text",
            "Rust",
            "Kotlin / Java",
            "Python",
            "JavaScript",
            "C / C++",
            "JSON",
            "Markdown",
            "XML / HTML",
            "YAML / INI",
            "Shell"
        )
        val currentLang = doc.getLanguage()
        val selectedIdx = languages.indexOfFirst { it.toString().equals(currentLang, ignoreCase = true) }.coerceAtLeast(1)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Syntax Highlighting")
            .setSingleChoiceItems(languages, selectedIdx) { d: DialogInterface, which: Int ->
                val chosen = languages[which].toString()
                if (chosen == "Auto-detect") {
                    val detected = doc.autoDetectLanguage(currentTab.title)
                    Toast.makeText(this, "Language: $detected", Toast.LENGTH_SHORT).show()
                } else {
                    doc.setLanguage(chosen)
                    Toast.makeText(this, "Language: $chosen", Toast.LENGTH_SHORT).show()
                }
                updateStatusUI()
                editorView.invalidate()
                d.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()

        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.parseColor("#888888"))
    }

    fun showThemeDialog() {
        val themes = arrayOf<CharSequence>("Dark", "AMOLED Black", "Light", "Follow System")
        val themeIds = arrayOf("dark", "amoled", "light", "system")
        val currentId = editorView.theme.id
        val selectedIdx = themeIds.indexOf(currentId).coerceAtLeast(0)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Theme")
            .setSingleChoiceItems(themes, selectedIdx) { d: DialogInterface, which: Int ->
                val chosenId = themeIds[which]
                editorView.theme = com.texto.theme.EditorTheme.resolve(this, chosenId)
                editorView.invalidate()
                d.dismiss()
                Toast.makeText(this, "Theme: ${themes[which]}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()

        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.parseColor("#888888"))
    }

    internal var lastOverflowPopupView: View? = null

    private fun showOverflowMenu(anchor: View) {
        val popupView = LayoutInflater.from(this).inflate(R.layout.popup_overflow_menu, null)
        lastOverflowPopupView = popupView
        val popupWidth = dpToPx(220)
        val popupWindow = PopupWindow(
            popupView,
            popupWidth,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            elevation = dpToPx(8).toFloat()
            isOutsideTouchable = true
            isFocusable = true
        }

        fun dismissAnd(action: () -> Unit) {
            popupWindow.dismiss()
            action()
        }

        popupView.findViewById<View>(R.id.menuNewTab).setOnClickListener {
            dismissAnd {
                saveCurrentTabState()
                tabManager.createNewTab()
            }
        }

        popupView.findViewById<View>(R.id.menuOpen).setOnClickListener {
            dismissAnd {
                openDocumentLauncher.launch(arrayOf("*/*"))
            }
        }

        popupView.findViewById<View>(R.id.menuSave).setOnClickListener {
            dismissAnd {
                val current = tabManager.activeTab ?: return@dismissAnd
                if (current.uri != null) {
                    saveTabToUri(current, current.uri!!)
                } else {
                    pendingSaveAsTab = current
                    isPendingCloseAfterSave = false
                    saveDocumentLauncher.launch("${current.title}.txt")
                }
            }
        }

        popupView.findViewById<View>(R.id.menuSaveAs).setOnClickListener {
            dismissAnd {
                val current = tabManager.activeTab ?: return@dismissAnd
                pendingSaveAsTab = current
                isPendingCloseAfterSave = false
                saveDocumentLauncher.launch("${current.title}.txt")
            }
        }

        val outValue = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)
        val selectableBgRes = outValue.resourceId

        fun setMenuItemState(
            layoutId: Int,
            titleId: Int,
            shortcutId: Int?,
            enabled: Boolean,
            action: () -> Unit
        ) {
            val layout = popupView.findViewById<LinearLayout>(layoutId) ?: return
            val title = popupView.findViewById<TextView>(titleId)
            val shortcut = shortcutId?.let { popupView.findViewById<TextView>(it) }

            layout.isEnabled = enabled
            layout.isFocusable = enabled

            if (enabled) {
                if (selectableBgRes != 0) {
                    layout.setBackgroundResource(selectableBgRes)
                }
                title?.setTextColor(Color.parseColor("#E0E0E0"))
                shortcut?.setTextColor(Color.parseColor("#888888"))
                layout.setOnClickListener {
                    dismissAnd(action)
                }
            } else {
                layout.setOnClickListener(null)
                layout.isClickable = false
                layout.background = null
                title?.setTextColor(Color.parseColor("#555555"))
                shortcut?.setTextColor(Color.parseColor("#444444"))
            }
        }

        val activeTab = tabManager.activeTab
        val isEditable = editorView.isEditable && (activeTab?.isReadOnly != true)
        val hasSelection = editorView.selectionManager.hasSelection
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val hasClipText = clipboard?.hasPrimaryClip() == true &&
            (clipboard.primaryClip?.let { it.itemCount > 0 && !it.getItemAt(0)?.text.isNullOrEmpty() } == true)

        val canUndo = isEditable && (editorView.document?.canUndo() == true)
        val canRedo = isEditable && (editorView.document?.canRedo() == true)
        val canCut = isEditable && hasSelection
        val canCopy = hasSelection
        val canPaste = isEditable && hasClipText

        setMenuItemState(
            R.id.menuUndo,
            R.id.tvMenuUndoTitle,
            R.id.tvMenuUndoShortcut,
            canUndo
        ) {
            editorView.undo()
        }

        setMenuItemState(
            R.id.menuRedo,
            R.id.tvMenuRedoTitle,
            R.id.tvMenuRedoShortcut,
            canRedo
        ) {
            editorView.redo()
        }

        setMenuItemState(
            R.id.menuCut,
            R.id.tvMenuCutTitle,
            R.id.tvMenuCutShortcut,
            canCut
        ) {
            editorView.cutSelection()
        }

        setMenuItemState(
            R.id.menuCopy,
            R.id.tvMenuCopyTitle,
            R.id.tvMenuCopyShortcut,
            canCopy
        ) {
            editorView.copySelection()
        }

        setMenuItemState(
            R.id.menuPaste,
            R.id.tvMenuPasteTitle,
            R.id.tvMenuPasteShortcut,
            canPaste
        ) {
            editorView.pasteFromClipboard()
        }

        popupView.findViewById<View>(R.id.menuFind).setOnClickListener {
            dismissAnd {
                showFindBar(expandReplace = false)
            }
        }

        popupView.findViewById<View>(R.id.menuReplace).setOnClickListener {
            dismissAnd {
                showFindBar(expandReplace = true)
            }
        }

        popupView.findViewById<View>(R.id.menuGotoLine).setOnClickListener {
            dismissAnd {
                showGotoLineDialog()
            }
        }

        popupView.findViewById<View>(R.id.menuTheme).setOnClickListener {
            dismissAnd {
                showThemeDialog()
            }
        }

        popupView.findViewById<View>(R.id.menuSyntax).setOnClickListener {
            dismissAnd {
                showLanguageDialog()
            }
        }

        popupView.findViewById<View>(R.id.menuEncoding).setOnClickListener {
            dismissAnd {
                showEncodingDialog()
            }
        }

        popupView.findViewById<View>(R.id.menuLineEnding).setOnClickListener {
            dismissAnd {
                showLineEndingDialog()
            }
        }

        popupView.findViewById<View>(R.id.menuSettings).setOnClickListener {
            dismissAnd {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
        }

        val xOffset = -(popupWidth - anchor.width)
        popupWindow.showAsDropDown(anchor, xOffset, dpToPx(4))
    }

    fun showFindBar(expandReplace: Boolean = false) {
        isFindBarOpen = true
        isReplaceModeExpanded = expandReplace
        findReplaceBar.visibility = View.VISIBLE
        replaceRow.visibility = if (expandReplace) View.VISIBLE else View.GONE
        btnToggleReplaceMode.text = if (expandReplace) "▲ Find only" else "⇄ Replace"

        // Pre-fill selection if available
        if (editorView.selectionManager.hasSelection) {
            val selected = editorView.document?.getTextSlice(
                editorView.selectionManager.minOffset,
                editorView.selectionManager.length
            )
            if (!selected.isNullOrEmpty() && !selected.contains('\n')) {
                etFindQuery.setText(selected)
                etFindQuery.selectAll()
            }
        }

        if (expandReplace) {
            etReplaceQuery.requestFocus()
        } else {
            etFindQuery.requestFocus()
        }

        executeSearch()
    }

    fun hideFindBar() {
        isFindBarOpen = false
        findReplaceBar.visibility = View.GONE
        editorView.searchMatches = emptyList()
        editorView.activeSearchMatchIndex = -1
        currentMatches = emptyList()
        currentMatchIndex = -1
        editorView.requestFocus()
    }

    fun executeSearch() {
        val currentDoc = tabManager.activeTab?.document
        if (currentDoc == null || !currentDoc.isValid) {
            tvMatchCount.text = "0/0"
            editorView.searchMatches = emptyList()
            editorView.activeSearchMatchIndex = -1
            return
        }

        val query = etFindQuery.text.toString()

        if (searchIsRegex && query.isNotEmpty()) {
            val error = NativeLib.validateSearchRegex(query, searchMatchCase)
            if (error != null) {
                tvRegexError.text = error
                tvRegexError.visibility = View.VISIBLE
                etFindQuery.setBackgroundResource(R.drawable.bg_search_input_error)
                tvMatchCount.text = "0"
                currentMatches = emptyList()
                currentMatchIndex = -1
                editorView.searchMatches = emptyList()
                editorView.activeSearchMatchIndex = -1
                return
            }
        }

        tvRegexError.visibility = View.GONE
        etFindQuery.setBackgroundResource(R.drawable.bg_search_input)

        if (query.isEmpty()) {
            tvMatchCount.text = "0/0"
            currentMatches = emptyList()
            currentMatchIndex = -1
            editorView.searchMatches = emptyList()
            editorView.activeSearchMatchIndex = -1
            return
        }

        val matches = currentDoc.findMatches(
            query = query,
            matchCase = searchMatchCase,
            wholeWord = searchWholeWord,
            isRegex = searchIsRegex,
            maxMatches = 1000
        )

        currentMatches = matches
        if (matches.isEmpty()) {
            tvMatchCount.text = "0"
            currentMatchIndex = -1
            editorView.searchMatches = emptyList()
            editorView.activeSearchMatchIndex = -1
        } else {
            if (currentMatchIndex < 0 || currentMatchIndex >= matches.size) {
                currentMatchIndex = 0
            }
            tvMatchCount.text = "${currentMatchIndex + 1}/${matches.size}"
            editorView.searchMatches = matches
            editorView.activeSearchMatchIndex = currentMatchIndex
            editorView.scrollToMatch(matches[currentMatchIndex])
        }
    }

    fun findNext() {
        if (currentMatches.isEmpty()) return
        currentMatchIndex = (currentMatchIndex + 1) % currentMatches.size
        tvMatchCount.text = "${currentMatchIndex + 1}/${currentMatches.size}"
        editorView.activeSearchMatchIndex = currentMatchIndex
        editorView.scrollToMatch(currentMatches[currentMatchIndex])
    }

    fun findPrev() {
        if (currentMatches.isEmpty()) return
        currentMatchIndex = (currentMatchIndex - 1 + currentMatches.size) % currentMatches.size
        tvMatchCount.text = "${currentMatchIndex + 1}/${currentMatches.size}"
        editorView.activeSearchMatchIndex = currentMatchIndex
        editorView.scrollToMatch(currentMatches[currentMatchIndex])
    }

    fun replaceActive() {
        val currentTab = tabManager.activeTab ?: return
        if (currentTab.isReadOnly) {
            Toast.makeText(this, "File is read-only", Toast.LENGTH_SHORT).show()
            return
        }
        if (currentMatches.isEmpty() || currentMatchIndex < 0 || currentMatchIndex >= currentMatches.size) {
            return
        }

        val activeMatch = currentMatches[currentMatchIndex]
        val query = etFindQuery.text.toString()
        val replacement = etReplaceQuery.text.toString()

        val replaced = currentTab.document.replaceMatch(
            startUtf16 = activeMatch.startUtf16,
            endUtf16 = activeMatch.endUtf16,
            replacement = replacement,
            query = query,
            matchCase = searchMatchCase,
            isRegex = searchIsRegex
        )

        if (replaced != null) {
            updateTitleUI()
            updateStatusUI()
            draftStore.saveDraft(currentTab)
            executeSearch()
        }
    }

    fun replaceAllMatches() {
        val currentTab = tabManager.activeTab ?: return
        if (currentTab.isReadOnly) {
            Toast.makeText(this, "File is read-only", Toast.LENGTH_SHORT).show()
            return
        }
        val query = etFindQuery.text.toString()
        if (query.isEmpty()) return
        val replacement = etReplaceQuery.text.toString()

        val count = currentTab.document.replaceAll(
            query = query,
            replacement = replacement,
            matchCase = searchMatchCase,
            wholeWord = searchWholeWord,
            isRegex = searchIsRegex
        )

        if (count > 0) {
            updateTitleUI()
            updateStatusUI()
            draftStore.saveDraft(currentTab)
            Toast.makeText(this, "Replaced $count occurrences", Toast.LENGTH_SHORT).show()
            executeSearch()
        } else {
            Toast.makeText(this, "No matches found", Toast.LENGTH_SHORT).show()
        }
    }

    fun showGotoLineDialog() {
        val currentDoc = tabManager.activeTab?.document ?: return
        val totalLines = currentDoc.getLineCount()

        val dialogView = layoutInflater.inflate(R.layout.dialog_goto_line, null)
        val etGotoLine = dialogView.findViewById<EditText>(R.id.etGotoLine)
        val tvGotoLineHint = dialogView.findViewById<TextView>(R.id.tvGotoLineHint)
        tvGotoLineHint.text = "Lines 1 to $totalLines"

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(dialogView)
            .setPositiveButton("Go") { _, _ ->
                processGotoLine(etGotoLine.text.toString())
            }
            .setNegativeButton("Cancel", null)
            .create()

        etGotoLine.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                processGotoLine(etGotoLine.text.toString())
                dialog.dismiss()
                true
            } else {
                false
            }
        }

        dialog.show()
        etGotoLine.requestFocus()
    }

    private fun processGotoLine(input: String) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return
        val parts = trimmed.split(":")
        val line = parts[0].toIntOrNull() ?: return
        val col = if (parts.size > 1) parts[1].toIntOrNull() ?: 1 else 1
        editorView.gotoLine(line, col)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (isFindBarOpen) {
                    hideFindBar()
                    return true
                }
            }
            if (event.isCtrlPressed) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_F -> {
                        showFindBar(expandReplace = false)
                        return true
                    }
                    KeyEvent.KEYCODE_H -> {
                        showFindBar(expandReplace = true)
                        return true
                    }
                    KeyEvent.KEYCODE_G -> {
                        showGotoLineDialog()
                        return true
                    }
                    KeyEvent.KEYCODE_T -> {
                        saveCurrentTabState()
                        tabManager.createNewTab()
                        return true
                    }
                    KeyEvent.KEYCODE_O -> {
                        openDocumentLauncher.launch(arrayOf("*/*"))
                        return true
                    }
                    KeyEvent.KEYCODE_C -> {
                        if (editorView.selectionManager.hasSelection) {
                            editorView.copySelection()
                            return true
                        }
                    }
                    KeyEvent.KEYCODE_X -> {
                        if (editorView.isEditable && (tabManager.activeTab?.isReadOnly != true) && editorView.selectionManager.hasSelection) {
                            editorView.cutSelection()
                            return true
                        }
                    }
                    KeyEvent.KEYCODE_V -> {
                        if (editorView.isEditable && (tabManager.activeTab?.isReadOnly != true)) {
                            editorView.pasteFromClipboard()
                            return true
                        }
                    }
                    KeyEvent.KEYCODE_A -> {
                        editorView.selectAll()
                        return true
                    }
                    KeyEvent.KEYCODE_Z -> {
                        if (event.isShiftPressed) {
                            editorView.redo()
                        } else {
                            editorView.undo()
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_Y -> {
                        editorView.redo()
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
