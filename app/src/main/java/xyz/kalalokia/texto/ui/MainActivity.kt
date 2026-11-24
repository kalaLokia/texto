package xyz.kalalokia.texto.ui

import android.app.Dialog
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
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
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.core.NativeLib
import xyz.kalalokia.texto.data.CloseAction
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.data.RecentFilesStore
import xyz.kalalokia.texto.data.SettingsStore
import xyz.kalalokia.texto.data.Tab
import xyz.kalalokia.texto.data.TabManager
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.editor.ExtraKeyRow
import xyz.kalalokia.texto.editor.ViewportMath
import xyz.kalalokia.texto.theme.EditorTheme
import kotlin.math.abs
import kotlin.math.max

class MainActivity : AppCompatActivity() {

    lateinit var editorView: EditorView
    private lateinit var extraKeyRow: ExtraKeyRow

    // Top Header Bar (Spec Section 2: 48dp, edge-to-edge)
    private lateinit var topBar: View
    private lateinit var headerTabArea: View
    private lateinit var pillsContainer: LinearLayout
    private lateinit var pillActive: LinearLayout
    private lateinit var tvActiveTitle: TextView
    private lateinit var dotActiveModified: TextView
    private lateinit var iconActiveLock: ImageView
    private lateinit var pillSecond: LinearLayout
    private lateinit var tvSecondTitle: TextView
    private lateinit var dotSecondModified: TextView
    private lateinit var iconSecondLock: ImageView
    private lateinit var btnCloseActiveTab: ImageView
    private lateinit var btnCloseSecondTab: ImageView
    private lateinit var chipTabList: LinearLayout
    private lateinit var tvTabCountChip: TextView
    private lateinit var ivTabListChevron: ImageView

    private lateinit var btnModeToggleView: ImageView
    private lateinit var btnMore: ImageView

    // Reader Screen (Spec: Markdown reader mobile layer)
    lateinit var mainEditorContainer: View
    lateinit var readerContainer: View
    lateinit var readerBar: View
    lateinit var readerDivider: View
    lateinit var btnReaderClose: ImageView
    lateinit var tvReaderTitle: TextView
    lateinit var btnReaderTheme: ImageView
    lateinit var btnReaderEdit: ImageView
    lateinit var readerContentContainer: FrameLayout
    var tvReaderPlaceholder: TextView? = null

    var isReaderOpen: Boolean = false
        private set

    var readerWebView: WebView? = null
        private set

    data class CachedMarkdown(
        val revision: Long,
        val themeId: String,
        val fontSizeSp: Float,
        val html: String,
        val hasMermaid: Boolean
    )
    private val markdownHtmlCache = mutableMapOf<String, CachedMarkdown>()

    // Scroll memory per tab: tabId -> Pair(revision, scrollY)
    val readerScrollMemory = mutableMapOf<String, Pair<Long, Int>>()

    private var lastOpenTimeMs: Long = 0L
    private var lastReopenDurationMs: Long = 0L
    private var webViewDestroyRunnable: Runnable? = null
    private val webViewDestroyHandler = Handler(Looper.getMainLooper())

    private var readerBackPressedCallback: androidx.activity.OnBackPressedCallback? = null

    data class SavedEditorState(
        val tabId: String,
        val isEditable: Boolean,
        val cursorOffset: Int,
        val selectionStart: Int,
        val selectionEnd: Int,
        val hasSelection: Boolean,
        val scrollX: Float,
        val scrollY: Float
    )
    private var savedEditorState: SavedEditorState? = null

    fun isMarkdownEligible(fileName: String?): Boolean {
        if (fileName.isNullOrEmpty()) return false
        val lower = fileName.lowercase()
        return lower.endsWith(".md") || lower.endsWith(".markdown")
    }

    // Backwards compatibility accessors for test suites & helpers
    val titleText: TextView get() = tvActiveTitle
    val dotModified: TextView get() = dotActiveModified
    val iconReadOnly: ImageView get() = iconActiveLock
    val btnTabs: View get() = chipTabList
    val titleContainer: View get() = pillActive
    val btnModeToggle: ImageView get() = btnModeToggleView

    private lateinit var statusBar: View
    private lateinit var tvStatusPos: TextView
    private lateinit var tvStatusEncoding: TextView
    private lateinit var tvStatusLineEnding: TextView
    private lateinit var tvStatusLanguage: TextView

    private lateinit var tabDropdownOverlay: View
    private lateinit var tabDropdownPanel: View
    private lateinit var tvTabCountHeader: TextView
    private lateinit var rvDropdownTabs: RecyclerView
    private lateinit var dropdownTabsAdapter: TabsAdapter

    private lateinit var draftStore: DraftStore
    private lateinit var recentFilesStore: RecentFilesStore
    lateinit var tabManager: TabManager
    lateinit var settingsStore: SettingsStore

    // Find / Replace (Spec Section 9)
    private lateinit var findReplaceBar: View
    private lateinit var etFindQuery: EditText
    private lateinit var tvMatchCount: TextView
    private lateinit var btnFindPrev: ImageView
    private lateinit var btnFindNext: ImageView
    private lateinit var tvRegexError: TextView
    private lateinit var replaceRow: View
    private lateinit var etReplaceQuery: EditText
    private lateinit var btnReplaceSingle: Button
    private lateinit var btnReplaceAll: Button
    private lateinit var btnToggleMatchCase: TextView
    private lateinit var btnToggleWholeWord: TextView
    private lateinit var btnToggleRegex: TextView
    private lateinit var btnCloseFind: ImageView

    // Go to line (Spec Section 8)
    private lateinit var gotoLineBar: View
    private lateinit var etGotoLine: EditText
    private lateinit var btnGotoGo: Button
    private lateinit var btnGotoClose: View
    private lateinit var tvGotoHelper: TextView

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
    var currentBottomSheet: BottomSheetDialog? = null

    private val draftSaveHandler = Handler(Looper.getMainLooper())
    private val draftSaveRunnable = Runnable {
        tabManager.activeTab?.let { draftStore.saveDraft(it) }
    }

    private fun scheduleDebouncedDraftSave() {
        draftSaveHandler.removeCallbacks(draftSaveRunnable)
        draftSaveHandler.postDelayed(draftSaveRunnable, 500L)
    }

    fun flushPendingDraftSave() {
        draftSaveHandler.removeCallbacks(draftSaveRunnable)
        tabManager.activeTab?.let { draftStore.saveDraft(it) }
    }

    private val openDocumentLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri?.let { openUriInTab(it, fromExternal = false) }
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

        topBar = findViewById(R.id.topBar)
        headerTabArea = findViewById(R.id.headerTabArea)
        pillsContainer = findViewById(R.id.pillsContainer)
        pillActive = findViewById(R.id.pillActive)
        tvActiveTitle = findViewById(R.id.tvActiveTitle)
        dotActiveModified = findViewById(R.id.dotActiveModified)
        iconActiveLock = findViewById(R.id.iconActiveLock)
        pillSecond = findViewById(R.id.pillSecond)
        tvSecondTitle = findViewById(R.id.tvSecondTitle)
        dotSecondModified = findViewById(R.id.dotSecondModified)
        iconSecondLock = findViewById(R.id.iconSecondLock)
        btnCloseActiveTab = findViewById(R.id.btnCloseActiveTab)
        btnCloseSecondTab = findViewById(R.id.btnCloseSecondTab)
        chipTabList = findViewById(R.id.chipTabList)
        tvTabCountChip = findViewById(R.id.tvTabCountChip)
        ivTabListChevron = findViewById(R.id.ivTabListChevron)

        btnModeToggleView = findViewById(R.id.btnModeToggle)
        btnMore = findViewById(R.id.btnMore)

        // Reader views
        mainEditorContainer = findViewById(R.id.mainEditorContainer)
        readerContainer = findViewById(R.id.readerContainer)
        readerBar = findViewById(R.id.readerBar)
        readerDivider = findViewById(R.id.readerDivider)
        btnReaderClose = findViewById(R.id.btnReaderClose)
        tvReaderTitle = findViewById(R.id.tvReaderTitle)
        btnReaderTheme = findViewById(R.id.btnReaderTheme)
        btnReaderEdit = findViewById(R.id.btnReaderEdit)
        readerContentContainer = findViewById(R.id.readerContentContainer)
        tvReaderPlaceholder = findViewById(R.id.tvReaderPlaceholder)

        btnReaderClose.setOnClickListener {
            closeMarkdownReader(switchToEdit = false)
        }
        btnReaderTheme.setOnClickListener {
            toggleReaderTheme()
        }
        btnReaderEdit.setOnClickListener {
            closeMarkdownReader(switchToEdit = true)
        }

        statusBar = findViewById(R.id.statusBar)
        tvStatusPos = findViewById(R.id.tvStatusPos)
        tvStatusEncoding = findViewById(R.id.tvStatusEncoding)
        tvStatusLineEnding = findViewById(R.id.tvStatusLineEnding)
        tvStatusLanguage = findViewById(R.id.tvStatusLanguage)

        editorView.extraKeyRow = extraKeyRow
        editorView.onShowTipListener = { msg ->
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
        editorView.onShortcutActionListener = { action ->
            when (action) {
                EditorView.ShortcutAction.COPY -> {
                    if (editorView.copySelection()) {
                        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
                        true
                    } else false
                }
                EditorView.ShortcutAction.PASTE -> {
                    if (editorView.pasteFromClipboard()) {
                        Toast.makeText(this, "Pasted", Toast.LENGTH_SHORT).show()
                        true
                    } else false
                }
                EditorView.ShortcutAction.CUT -> {
                    if (editorView.cutSelection()) {
                        Toast.makeText(this, "Cut", Toast.LENGTH_SHORT).show()
                        true
                    } else false
                }
                EditorView.ShortcutAction.UNDO -> {
                    if (editorView.undo()) {
                        Toast.makeText(this, "Undo", Toast.LENGTH_SHORT).show()
                        true
                    } else false
                }
                EditorView.ShortcutAction.REDO -> {
                    if (editorView.redo()) {
                        Toast.makeText(this, "Redo", Toast.LENGTH_SHORT).show()
                        true
                    } else false
                }
                EditorView.ShortcutAction.SELECT_ALL -> {
                    editorView.selectAll()
                    true
                }
                EditorView.ShortcutAction.SELECT_LINE -> {
                    editorView.selectLine()
                    true
                }
                EditorView.ShortcutAction.SAVE -> {
                    saveActiveTabOrSaveAs()
                    Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
                    true
                }
                EditorView.ShortcutAction.FIND -> {
                    showFindBar(expandReplace = false)
                    true
                }
                EditorView.ShortcutAction.REPLACE -> {
                    showFindBar(expandReplace = true)
                    true
                }
                EditorView.ShortcutAction.GOTO_LINE -> {
                    showGotoLineBar()
                    true
                }
                EditorView.ShortcutAction.CLOSE_TAB -> {
                    tabManager.activeTab?.let { requestCloseTab(it) }
                    true
                }
                EditorView.ShortcutAction.NEW_TAB -> {
                    saveCurrentTabState()
                    tabManager.createNewTab()
                    true
                }
                EditorView.ShortcutAction.OPEN_FILE -> {
                    openDocumentLauncher.launch(arrayOf("*/*"))
                    true
                }
            }
        }

        extraKeyRow.onInsertText = { text ->
            editorView.insertTextAtCursor(text)
        }

        editorView.onFindRequestListener = { query ->
            showFindBar(expandReplace = false)
            etFindQuery.setText(query)
            etFindQuery.selectAll()
        }

        pillActive.setOnClickListener {
            toggleTabSwitcher()
        }

        chipTabList.setOnClickListener {
            toggleTabSwitcher()
        }

        btnModeToggleView.setOnClickListener {
            val current = tabManager.activeTab ?: return@setOnClickListener
            if (current.isReadOnly) {
                Toast.makeText(this, "Document is read-only", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (editorView.isEditable) switchToViewMode() else switchToEditMode()
        }

        btnModeToggleView.setOnLongClickListener {
            val current = tabManager.activeTab ?: return@setOnLongClickListener false
            if (!editorView.isEditable && isMarkdownEligible(current.title)) {
                btnModeToggleView.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                openMarkdownReader()
                true
            } else {
                false
            }
        }

        btnMore.setOnClickListener {
            showOverflowMenu(it)
        }

        tvStatusPos.setOnClickListener {
            showGotoLineBar()
        }

        tvStatusEncoding.setOnClickListener {
            showEncodingSheet()
        }

        tvStatusLineEnding.setOnClickListener {
            showLineEndingSheet()
        }

        tvStatusLanguage.setOnClickListener {
            showSyntaxSheet()
        }

        editorView.onSelectionChangedListener = { line, col, selectionLen ->
            updateStatusUI(line, col, selectionLen)
        }

        editorView.onDocumentModifiedListener = {
            updateHeaderUI()
            updateStatusUI()
            scheduleDebouncedDraftSave()
            if (isFindBarOpen) {
                executeSearch()
            }
        }

        extraKeyRow.onKeyAction = { action ->
            val isCtrl = extraKeyRow.isCtrlActive()
            val isAlt = extraKeyRow.isAltActive()
            when (action) {
                ExtraKeyRow.KeyAction.TAB -> {
                    if (isAlt || isCtrl) {
                        editorView.unindentSelection()
                        extraKeyRow.consumeModifiersAfterKey()
                    } else {
                        editorView.indentSelection()
                    }
                }
                ExtraKeyRow.KeyAction.ARROW_LEFT -> {
                    if (isAlt) {
                        editorView.moveCursorWordLeft()
                    } else if (isCtrl) {
                        editorView.moveCursorHome()
                    } else {
                        editorView.moveCursorLeft()
                    }
                }
                ExtraKeyRow.KeyAction.ARROW_RIGHT -> {
                    if (isAlt) {
                        editorView.moveCursorWordRight()
                    } else if (isCtrl) {
                        editorView.moveCursorEnd()
                    } else {
                        editorView.moveCursorRight()
                    }
                }
                ExtraKeyRow.KeyAction.ARROW_UP -> editorView.moveCursorUp()
                ExtraKeyRow.KeyAction.ARROW_DOWN -> editorView.moveCursorDown()
                ExtraKeyRow.KeyAction.HOME -> editorView.moveCursorHome()
                ExtraKeyRow.KeyAction.END -> editorView.moveCursorEnd()
                ExtraKeyRow.KeyAction.FORWARD_DELETE -> {
                    if (isAlt || isCtrl) {
                        editorView.deleteWordForward()
                    } else {
                        editorView.deleteForward()
                    }
                }
                ExtraKeyRow.KeyAction.PAGE_UP -> {
                    val currentLine = ViewportMath.computeFirstVisibleLine(editorView.scrollYOffset, editorView.lineHeight)
                    editorView.scrollToLine((currentLine - 20).coerceAtLeast(0))
                }
                ExtraKeyRow.KeyAction.PAGE_DOWN -> {
                    val currentLine = ViewportMath.computeFirstVisibleLine(editorView.scrollYOffset, editorView.lineHeight)
                    editorView.scrollToLine(currentLine + 20)
                }
                ExtraKeyRow.KeyAction.UNDO -> {
                    if (editorView.undo()) {
                        Toast.makeText(this, "Undo", Toast.LENGTH_SHORT).show()
                    }
                }
                ExtraKeyRow.KeyAction.REDO -> {
                    if (editorView.redo()) {
                        Toast.makeText(this, "Redo", Toast.LENGTH_SHORT).show()
                    }
                }
                ExtraKeyRow.KeyAction.FIND -> {
                    showFindBar(expandReplace = false)
                }
            }
            extraKeyRow.consumeModifiersAfterKey()
        }

        setupSwipeNavigation()

        // Tab Dropdown setup (Spec Section 3)
        tabDropdownOverlay = findViewById(R.id.tabDropdownOverlay)
        tabDropdownPanel = findViewById(R.id.tabDropdownPanel)
        tvTabCountHeader = findViewById(R.id.tvTabCountHeader)
        val btnDropdownNewTab = findViewById<View>(R.id.btnDropdownNewTab)
        rvDropdownTabs = findViewById(R.id.rvDropdownTabs)

        var itemTouchHelper: ItemTouchHelper? = null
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
            },
            onStartDrag = { holder ->
                itemTouchHelper?.startDrag(holder)
            }
        )
        rvDropdownTabs.layoutManager = LinearLayoutManager(this)
        rvDropdownTabs.adapter = dropdownTabsAdapter

        itemTouchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val fromPos = viewHolder.bindingAdapterPosition
                val toPos = target.bindingAdapterPosition
                if (fromPos != RecyclerView.NO_POSITION && toPos != RecyclerView.NO_POSITION) {
                    tabManager.moveTab(fromPos, toPos)
                    dropdownTabsAdapter.updateData(tabManager.tabs, tabManager.activeTabIndex)
                    tabManager.tabs.forEachIndexed { idx, tab ->
                        draftStore.saveDraft(tab, idx)
                    }
                    updateHeaderUI()
                    return true
                }
                return false
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}
        })
        itemTouchHelper.attachToRecyclerView(rvDropdownTabs)

        tabDropdownOverlay.setOnClickListener {
            hideTabSwitcher()
        }

        btnDropdownNewTab.setOnClickListener {
            hideTabSwitcher()
            saveCurrentTabState()
            tabManager.createNewTab()
        }

        // Setup Go to line bar (Spec Section 8)
        gotoLineBar = findViewById(R.id.gotoLineBar)
        etGotoLine = findViewById(R.id.etGotoLine)
        btnGotoGo = findViewById(R.id.btnGotoGo)
        btnGotoClose = findViewById(R.id.btnGotoClose)
        tvGotoHelper = findViewById(R.id.tvGotoHelper)

        btnGotoGo.setOnClickListener {
            performGotoLine()
        }
        btnGotoClose.setOnClickListener {
            hideGotoLineBar()
        }
        etGotoLine.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                performGotoLine()
                true
            } else false
        }

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isReaderOpen) {
                    closeMarkdownReader(switchToEdit = false)
                } else if (tabDropdownOverlay.visibility == View.VISIBLE) {
                    hideTabSwitcher()
                } else if (gotoLineBar.visibility == View.VISIBLE) {
                    hideGotoLineBar()
                } else if (isFindBarOpen) {
                    hideFindBar()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })

        // Setup Find / Replace Bar (Spec Section 9)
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
        btnCloseFind = findViewById(R.id.btnCloseFind)

        btnCloseFind.setOnClickListener {
            hideFindBar()
        }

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

        btnReplaceSingle.setOnClickListener { replaceActive() }
        btnReplaceAll.setOnClickListener { replaceAllMatches() }

        tabManager.onActiveTabChangedListener = { newTab ->
            bindActiveTab(newTab)
            if (isFindBarOpen) {
                executeSearch()
            }
        }

        tabManager.onTabsChangedListener = {
            updateDropdownUI()
            updateHeaderUI()
        }

        // Restore crash recovery drafts if present
        val restoredCount = tabManager.restoreDrafts(draftStore)
        if (restoredCount == 0) {
            // First run on a phone: start with empty untitled page in plain text
            val initialDoc = DocumentWrapper.createEmpty()
            initialDoc.setLanguage("Plain text")
            initialDoc.setModified(false)
            val initialTab = Tab(
                document = initialDoc,
                title = "Untitled"
            )
            tabManager.addTab(initialTab, makeActive = true)

            // Showcase small tips on clean first start page; goes away as soon as user types
            val prefs = getSharedPreferences("texto_app_prefs", Context.MODE_PRIVATE)
            val hasCompletedTip = prefs.getBoolean("has_completed_first_start_tip", false)
            if (!hasCompletedTip) {
                editorView.showFirstStartTips = true
                editorView.onFirstStartTipsDismissed = {
                    prefs.edit().putBoolean("has_completed_first_start_tip", true).apply()
                }
            }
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
                val uri = intent.data
                if (uri != null) {
                    if (uri.scheme == "file") {
                        val path = uri.path
                        if (path != null) {
                            val file = java.io.File(path)
                            if (file.isDirectory) {
                                // Directory passed from terminal CLI (e.g. `texto .` or `texto <dir>`)
                                val textFiles = file.listFiles { f ->
                                    f.isFile && !f.name.startsWith(".") && (
                                        f.name.endsWith(".txt") || f.name.endsWith(".md") ||
                                        f.name.endsWith(".json") || f.name.endsWith(".xml") ||
                                        f.name.endsWith(".rs") || f.name.endsWith(".kt") ||
                                        f.name.endsWith(".py") || f.name.endsWith(".js") ||
                                        f.name.endsWith(".sh") || f.name.endsWith(".yaml") ||
                                        f.name.endsWith(".yml") || f.name.endsWith(".html") ||
                                        f.length() < 2 * 1024 * 1024
                                    )
                                }?.sortedBy { it.name }?.take(10) ?: emptyList()

                                if (textFiles.isNotEmpty()) {
                                    textFiles.forEach { openUriInTab(Uri.fromFile(it), fromExternal = true) }
                                } else {
                                    Toast.makeText(this, "No text files found in ${file.name}", Toast.LENGTH_SHORT).show()
                                }
                                return
                            } else if (!file.exists()) {
                                // Create file if invoked with a new file path via CLI (e.g. `texto new_file.txt`)
                                try {
                                    file.parentFile?.mkdirs()
                                    file.createNewFile()
                                } catch (_: Exception) {}
                            }
                        }
                    }
                    openUriInTab(uri, fromExternal = true)
                }

                // Support extra files passed in a batch from terminal
                intent.getStringArrayExtra("extra_files")?.forEach { filePath ->
                    val f = java.io.File(filePath)
                    if (f.isFile) {
                        openUriInTab(Uri.fromFile(f), fromExternal = true)
                    }
                }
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
                        switchToViewMode()
                    } else {
                        val streamUri = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(Intent.EXTRA_STREAM)
                        }
                        if (streamUri != null) {
                            openUriInTab(streamUri, fromExternal = true)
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

    fun openUriInTab(uri: Uri, fromExternal: Boolean = false) {
        saveCurrentTabState()
        val existing = tabManager.getTabForUri(uri)
        if (existing != null) {
            tabManager.selectTab(existing)
            if (existing.isReadOnly || fromExternal || settingsStore.openInViewMode) {
                switchToViewMode()
            } else {
                switchToEditMode()
            }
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
            // If the only tab is an initial clean empty untitled tab, replace it
            val singleTab = tabManager.tabs.singleOrNull()
            if (singleTab != null && singleTab.uri == null && singleTab.isEmptyOrWhitespace && !singleTab.isModified) {
                tabManager.closeTab(singleTab, force = true)
            }
            tabManager.addTab(tab, makeActive = true)
            recentFilesStore.addRecent(uri, fileName)

            if (tab.isReadOnly || fromExternal || settingsStore.openInViewMode) {
                switchToViewMode()
            } else {
                switchToEditMode()
            }

            Toast.makeText(this, "Opened ${doc.getLineCount()} lines", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            val msg = e.message ?: ""
            if (msg.contains("PermissionDenied", ignoreCase = true) || msg.contains("Permission denied", ignoreCase = true)) {
                checkStoragePermission {
                    openUriInTab(uri, fromExternal)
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
                draftStore.deleteDraft(tab.id)
                tabManager.forceCloseTab(tab)
                if (tabManager.tabs.isEmpty()) {
                    tabManager.createNewTab()
                }
                updateDropdownUI()
                updateHeaderUI()
            }
            is CloseAction.PromptSave -> {
                showConfirmCloseDialog(
                    tab = tab,
                    onSave = {
                        tab.uri?.let { saveTabToUri(tab, it) }
                        draftStore.deleteDraft(tab.id)
                        tabManager.forceCloseTab(tab)
                        if (tabManager.tabs.isEmpty()) {
                            tabManager.createNewTab()
                        }
                        updateDropdownUI()
                        updateHeaderUI()
                    },
                    onDiscard = {
                        draftStore.deleteDraft(tab.id)
                        tabManager.forceCloseTab(tab)
                        if (tabManager.tabs.isEmpty()) {
                            tabManager.createNewTab()
                        }
                        updateDropdownUI()
                        updateHeaderUI()
                    }
                )
            }
            is CloseAction.PromptSaveAs -> {
                showConfirmCloseDialog(
                    tab = tab,
                    onSave = {
                        pendingSaveAsTab = tab
                        isPendingCloseAfterSave = true
                        saveDocumentLauncher.launch("${tab.title}.txt")
                    },
                    onDiscard = {
                        draftStore.deleteDraft(tab.id)
                        tabManager.forceCloseTab(tab)
                        if (tabManager.tabs.isEmpty()) {
                            tabManager.createNewTab()
                        }
                        updateDropdownUI()
                        updateHeaderUI()
                    }
                )
            }
        }
    }

    fun showConfirmCloseDialog(
        tab: Tab,
        onSave: () -> Unit,
        onDiscard: () -> Unit,
        onCancel: (() -> Unit)? = null
    ) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = layoutInflater.inflate(R.layout.dialog_confirm_close, null)
        dialog.setContentView(view)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setDimAmount(0.5f)

        val tvTitle = view.findViewById<TextView>(R.id.tvConfirmTitle)
        val tvMsg = view.findViewById<TextView>(R.id.tvConfirmMessage)
        val btnPrimary = view.findViewById<Button>(R.id.btnConfirmPrimary)
        val btnDiscard = view.findViewById<Button>(R.id.btnConfirmDiscard)
        val btnCancel = view.findViewById<Button>(R.id.btnConfirmCancel)

        if (tab.uri == null) {
            tvTitle.text = "Save this note?"
            tvMsg.text = "It hasn't been saved to a file."
            btnPrimary.text = "Save as"
        } else {
            tvTitle.text = "Save changes?"
            tvMsg.text = "Your edits to ${tab.title} aren't saved yet."
            btnPrimary.text = "Save"
        }

        btnPrimary.setOnClickListener {
            dialog.dismiss()
            onSave()
        }
        btnDiscard.setOnClickListener {
            dialog.dismiss()
            onDiscard()
        }
        btnCancel.setOnClickListener {
            dialog.dismiss()
            onCancel?.invoke()
        }
        dialog.show()
    }

    fun toggleTabSwitcher() {
        if (tabDropdownOverlay.visibility == View.VISIBLE) {
            hideTabSwitcher()
        } else {
            showTabSwitcher()
        }
    }

    fun showTabSwitcher() {
        if (isFindBarOpen) hideFindBar()
        if (::gotoLineBar.isInitialized && gotoLineBar.visibility == View.VISIBLE) hideGotoLineBar()
        saveCurrentTabState()
        updateDropdownUI()
        tabDropdownOverlay.visibility = View.VISIBLE
        updateHeaderUI()
    }

    fun hideTabSwitcher() {
        tabDropdownOverlay.visibility = View.GONE
        updateHeaderUI()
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
        if (isReaderOpen) {
            return super.dispatchTouchEvent(ev)
        }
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
        flushPendingDraftSave()
        current.cursorOffset = editorView.selectionManager.cursorOffset
        current.scrollY = editorView.scrollYOffset
        current.scrollX = editorView.scrollXOffset
    }

    private fun bindActiveTab(tab: Tab?) {
        if (tab == null) {
            editorView.document = null
            updateHeaderUI()
            updateStatusUI()
            return
        }

        editorView.document = tab.document
        editorView.selectionManager.setCursor(tab.cursorOffset, tab.document.getUtf16Length())
        editorView.setScrollOffsets(tab.scrollX, tab.scrollY)

        if (tab.uri == null && !tab.isReadOnly && !settingsStore.openInViewMode) {
            editorView.isEditable = true
        } else if (tab.isReadOnly) {
            editorView.isEditable = false
        }

        updateHeaderUI()
        updateStatusUI()
        editorView.invalidate()
        if (!editorView.isEditable) {
            checkMarkdownHint()
        }
    }

    fun updateTabsUI() {
        updateHeaderUI()
        updateDropdownUI()
    }

    fun updateHeaderUI() {
        val current = tabManager.activeTab
        if (current == null) {
            tvActiveTitle.text = "No open files"
            dotActiveModified.visibility = View.GONE
            iconActiveLock.visibility = View.GONE
            pillSecond.visibility = View.GONE
            tvTabCountChip.visibility = View.GONE
            chipTabList.visibility = View.GONE
            btnModeToggleView.visibility = View.GONE
            return
        }

        val tabs = tabManager.tabs
        val activeIdx = tabManager.activeTabIndex

        // 1. Active Pill
        tvActiveTitle.text = current.title
        dotActiveModified.visibility = if (current.isModified) View.VISIBLE else View.GONE
        iconActiveLock.visibility = if (current.isReadOnly) View.VISIBLE else View.GONE
        btnCloseActiveTab.visibility = View.VISIBLE
        btnCloseActiveTab.setOnClickListener {
            requestCloseTab(current)
        }

        // 2. Tab constraints:
        // - Tab should have a max allowed fixed length so other elements in header don't overflow
        // - If doc name is too long (> 14 chars), drop the second tab and rely on tab counter
        // - Truncate rest with ...
        val isLastActive = (tabs.size >= 2 && activeIdx == tabs.size - 1)
        val secondTab = if (tabs.size >= 2) {
            if (isLastActive) tabs[activeIdx - 1] else tabs[activeIdx + 1]
        } else null

        val isDocNameTooLong = current.title.length > 14
        val canShowSecondTab = tabs.size >= 2 && !isDocNameTooLong && secondTab != null

        pillsContainer.removeAllViews()
        if (canShowSecondTab && isLastActive) {
            pillsContainer.addView(pillSecond)
            pillsContainer.addView(pillActive)
        } else {
            pillsContainer.addView(pillActive)
            pillsContainer.addView(pillSecond)
        }

        if (canShowSecondTab) {
            val second = secondTab!!
            tvSecondTitle.text = second.title
            dotSecondModified.visibility = if (second.isModified) View.VISIBLE else View.GONE
            iconSecondLock.visibility = if (second.isReadOnly) View.VISIBLE else View.GONE
            pillSecond.visibility = View.VISIBLE

            tvActiveTitle.maxWidth = dpToPx(110)
            tvSecondTitle.maxWidth = dpToPx(100)

            pillSecond.setOnClickListener {
                saveCurrentTabState()
                tabManager.selectTab(second)
            }
            btnCloseSecondTab.setOnClickListener {
                requestCloseTab(second)
            }
        } else {
            pillSecond.visibility = View.GONE
            tvActiveTitle.maxWidth = dpToPx(180)
        }

        // 3. Tab counter chip: ALWAYS visible if tab count > 1
        if (tabs.size > 1) {
            chipTabList.visibility = View.VISIBLE
            tvTabCountChip.text = "${tabs.size}"
            tvTabCountChip.visibility = View.VISIBLE
        } else {
            chipTabList.visibility = View.GONE
            tvTabCountChip.visibility = View.GONE
        }
        val isDropdownOpen = (tabDropdownOverlay.visibility == View.VISIBLE)
        chipTabList.isSelected = isDropdownOpen
        ivTabListChevron.setImageResource(if (isDropdownOpen) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down)

        // 4. Single mode toggle (Spec Section 2 & 13: hidden for read-only files)
        if (current.isReadOnly) {
            btnModeToggleView.visibility = View.GONE
        } else {
            btnModeToggleView.visibility = View.VISIBLE
            btnModeToggleView.isEnabled = true
            if (editorView.isEditable) {
                btnModeToggleView.setImageResource(R.drawable.ic_mode_edit)
                btnModeToggleView.setColorFilter(editorView.theme.accent)
                btnModeToggleView.contentDescription = "Switch to view mode"
            } else {
                btnModeToggleView.setImageResource(R.drawable.ic_mode_view)
                btnModeToggleView.setColorFilter(editorView.theme.textSecondary)
                btnModeToggleView.contentDescription = "Switch to edit mode"
            }
        }

        updateExtraKeyRowVisibility()
    }

    private fun updateTitleUI() {
        updateHeaderUI()
    }

    private fun updateModeToggleUI() {
        updateHeaderUI()
    }

    fun switchToEditMode() {
        val current = tabManager.activeTab
        if (current != null && current.isReadOnly) {
            Toast.makeText(this, "File is read-only", Toast.LENGTH_SHORT).show()
            return
        }
        editorView.isEditable = true
        editorView.requestFocus()
        editorView.showKeyboard()
        updateHeaderUI()
    }

    fun switchToViewMode() {
        editorView.isEditable = false
        editorView.hideKeyboard()
        updateHeaderUI()
        checkMarkdownHint()
    }

    fun saveActiveTabOrSaveAs() {
        val current = tabManager.activeTab ?: return
        if (current.uri == null) {
            pendingSaveAsTab = current
            isPendingCloseAfterSave = false
            saveDocumentLauncher.launch("${current.title}.txt")
        } else {
            saveTabToUri(current, current.uri!!)
        }
    }

    private fun updateExtraKeyRowVisibility() {
        val current = tabManager.activeTab
        val dockedBarOpen = (isFindBarOpen || (::gotoLineBar.isInitialized && gotoLineBar.visibility == View.VISIBLE))
        val shouldShow = isImeVisible && editorView.isEditable && (current?.isReadOnly != true) && !dockedBarOpen
        extraKeyRow.visibility = if (shouldShow) View.VISIBLE else View.GONE
    }

    private fun updateStatusUI(line: Int = 0, col: Int = 0, selectionLen: Int = 0) {
        val current = tabManager.activeTab
        if (current == null || !current.document.isValid) {
            tvStatusPos.text = "Ln 1, Col 1"
            tvStatusEncoding.text = "UTF-8"
            tvStatusLineEnding.text = "LF"
            tvStatusLanguage.text = "Plain Text"
            return
        }
        val doc = current.document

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
        if (isReaderOpen) {
            applyThemeToReader()
        }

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
        updateHeaderUI()
        editorView.invalidate()
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    fun showDocumentSheet() {
        val activeTab = tabManager.activeTab ?: return
        val doc = activeTab.document
        if (!doc.isValid) return

        val dialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.sheet_document, null)
        dialog.setContentView(view)
        dialog.window?.setDimAmount(0.5f)
        (view.parent as? View)?.setBackgroundColor(Color.TRANSPARENT)

        val tvEnc = view.findViewById<TextView>(R.id.tvDocEncodingValue)
        val tvLine = view.findViewById<TextView>(R.id.tvDocLineEndingValue)
        val tvSyn = view.findViewById<TextView>(R.id.tvDocSyntaxValue)

        tvEnc.text = doc.getEncoding()
        tvLine.text = if (doc.getLineEnding() == "\r\n") "CRLF" else if (doc.getLineEnding() == "\r") "CR" else "LF"
        tvSyn.text = doc.getLanguage()

        view.findViewById<View>(R.id.rowDocEncoding).setOnClickListener {
            dialog.dismiss()
            showEncodingSheet()
        }
        view.findViewById<View>(R.id.rowDocLineEnding).setOnClickListener {
            dialog.dismiss()
            showLineEndingSheet()
        }
        view.findViewById<View>(R.id.rowDocSyntax).setOnClickListener {
            dialog.dismiss()
            showSyntaxSheet()
        }
        currentBottomSheet = dialog
        dialog.setOnDismissListener { if (currentBottomSheet == dialog) currentBottomSheet = null }
        dialog.show()
    }

    fun showEncodingDialog() {
        showEncodingSheet()
    }

    fun showEncodingSheet() {
        val activeTab = tabManager.activeTab ?: return
        val doc = activeTab.document
        if (!doc.isValid) return

        val dialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.sheet_encoding, null)
        dialog.setContentView(view)
        dialog.window?.setDimAmount(0.5f)
        (view.parent as? View)?.setBackgroundColor(Color.TRANSPARENT)

        val btnSegReopen = view.findViewById<TextView>(R.id.btnSegReopen)
        val btnSegConvert = view.findViewById<TextView>(R.id.btnSegConvert)
        val tvHelper = view.findViewById<TextView>(R.id.tvEncodingHelper)

        var isReopenMode = activeTab.uri != null
        if (activeTab.uri == null) {
            btnSegReopen.visibility = View.GONE
            isReopenMode = false
        }

        fun updateModeSegments() {
            if (isReopenMode) {
                btnSegReopen.setBackgroundResource(R.drawable.bg_seg_left_active)
                btnSegReopen.setTextColor(editorView.theme.accent)
                btnSegConvert.setBackgroundResource(android.R.color.transparent)
                btnSegConvert.setTextColor(editorView.theme.textSecondary)
                tvHelper.text = "Reload the file, reading it with the encoding you pick."
            } else {
                btnSegConvert.setBackgroundResource(R.drawable.bg_seg_right_active)
                btnSegConvert.setTextColor(editorView.theme.accent)
                btnSegReopen.setBackgroundResource(android.R.color.transparent)
                btnSegReopen.setTextColor(editorView.theme.textSecondary)
                tvHelper.text = "Keep the text and save it in the encoding you pick."
            }
        }
        updateModeSegments()

        btnSegReopen.setOnClickListener {
            isReopenMode = true
            updateModeSegments()
        }
        btnSegConvert.setOnClickListener {
            isReopenMode = false
            updateModeSegments()
        }

        val currentEncoding = doc.getEncoding().uppercase()
        view.findViewById<View>(R.id.checkEncUtf8).visibility =
            if (currentEncoding.contains("UTF-8")) View.VISIBLE else View.GONE
        view.findViewById<View>(R.id.checkEncUtf16Le).visibility =
            if (currentEncoding.contains("UTF-16LE") || currentEncoding.contains("UTF-16 LE")) View.VISIBLE else View.GONE
        view.findViewById<View>(R.id.checkEncUtf16Be).visibility =
            if (currentEncoding.contains("UTF-16BE") || currentEncoding.contains("UTF-16 BE")) View.VISIBLE else View.GONE
        view.findViewById<View>(R.id.checkEncLatin1).visibility =
            if (currentEncoding.contains("1252") || currentEncoding.contains("LATIN")) View.VISIBLE else View.GONE

        fun applyEncodingChoice(chosen: String) {
            if (isReopenMode) {
                if (activeTab.isModified) {
                    showConfirmCloseDialog(
                        tab = activeTab,
                        onSave = {
                            activeTab.uri?.let { saveTabToUri(activeTab, it) }
                            reopenWithEncoding(activeTab, chosen)
                            dialog.dismiss()
                        },
                        onDiscard = {
                            reopenWithEncoding(activeTab, chosen)
                            dialog.dismiss()
                        }
                    )
                } else {
                    reopenWithEncoding(activeTab, chosen)
                    dialog.dismiss()
                }
            } else {
                doc.setEncoding(chosen)
                doc.setModified(true)
                updateStatusUI()
                updateHeaderUI()
                dialog.dismiss()
            }
        }

        view.findViewById<View>(R.id.rowEncUtf8).setOnClickListener { applyEncodingChoice("UTF-8") }
        view.findViewById<View>(R.id.rowEncUtf16Le).setOnClickListener { applyEncodingChoice("UTF-16LE") }
        view.findViewById<View>(R.id.rowEncUtf16Be).setOnClickListener { applyEncodingChoice("UTF-16BE") }
        view.findViewById<View>(R.id.rowEncLatin1).setOnClickListener { applyEncodingChoice("Windows-1252") }

        currentBottomSheet = dialog
        dialog.setOnDismissListener { if (currentBottomSheet == dialog) currentBottomSheet = null }
        dialog.show()
    }

    private fun reopenWithEncoding(tab: Tab, encoding: String) {
        val uri = tab.uri ?: return
        try {
            val newDoc = DocumentWrapper.openUri(this, uri, encoding)
            tab.document.close()
            tab.document = newDoc
            editorView.document = newDoc
            updateStatusUI()
            updateHeaderUI()
            editorView.invalidate()
        } catch (e: Exception) {
            Toast.makeText(this, "Failed to reopen: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun showLineEndingDialog() {
        showLineEndingSheet()
    }

    fun showLineEndingSheet() {
        val activeTab = tabManager.activeTab ?: return
        val doc = activeTab.document
        if (!doc.isValid) return

        val dialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.sheet_line_ending, null)
        dialog.setContentView(view)
        dialog.window?.setDimAmount(0.5f)
        (view.parent as? View)?.setBackgroundColor(Color.TRANSPARENT)

        val currentStr = doc.getLineEnding()
        val checkLf = view.findViewById<View>(R.id.checkLineEndingLf)
        val checkCrlf = view.findViewById<View>(R.id.checkLineEndingCrlf)
        val checkCr = view.findViewById<View>(R.id.checkLineEndingCr)

        checkLf.visibility = if (currentStr != "\r\n" && currentStr != "\r") View.VISIBLE else View.GONE
        checkCrlf.visibility = if (currentStr == "\r\n") View.VISIBLE else View.GONE
        checkCr.visibility = if (currentStr == "\r") View.VISIBLE else View.GONE

        fun applyEnding(ending: String) {
            doc.convertLineEndings(ending)
            editorView.onTextOrSelectionChanged()
            updateStatusUI()
            updateHeaderUI()
            dialog.dismiss()
        }

        view.findViewById<View>(R.id.rowLineEndingLf).setOnClickListener { applyEnding("LF") }
        view.findViewById<View>(R.id.rowLineEndingCrlf).setOnClickListener { applyEnding("CRLF") }
        view.findViewById<View>(R.id.rowLineEndingCr).setOnClickListener { applyEnding("CR") }

        currentBottomSheet = dialog
        dialog.setOnDismissListener { if (currentBottomSheet == dialog) currentBottomSheet = null }
        dialog.show()
    }

    fun showLanguageDialog() {
        showSyntaxSheet()
    }

    fun showSyntaxSheet() {
        val activeTab = tabManager.activeTab ?: return
        val doc = activeTab.document
        if (!doc.isValid) return

        val dialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.sheet_syntax, null)
        dialog.setContentView(view)
        dialog.window?.setDimAmount(0.5f)
        (view.parent as? View)?.setBackgroundColor(Color.TRANSPARENT)

        val currentLang = doc.getLanguage()
        val options = listOf(
            "Auto-detect" to "auto",
            "Plain text" to "Plain text",
            "Rust" to "rust",
            "Kotlin / Java" to "kotlin",
            "Python" to "python",
            "JavaScript" to "javascript",
            "C / C++" to "cpp",
            "JSON" to "json",
            "Markdown" to "markdown",
            "XML / HTML" to "xml",
            "YAML / INI" to "yaml",
            "Shell" to "bash"
        )

        val rv = view.findViewById<RecyclerView>(R.id.rvSyntaxList)
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val v = layoutInflater.inflate(R.layout.item_sheet_pick, parent, false)
                return object : RecyclerView.ViewHolder(v) {}
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val (display, key) = options[position]
                val tvTitle = holder.itemView.findViewById<TextView>(R.id.tvOptionTitle)
                val ivCheck = holder.itemView.findViewById<ImageView>(R.id.ivOptionCheck)

                tvTitle.text = display
                val isSelected = if (key == "auto") false else display.equals(currentLang, ignoreCase = true) || key.equals(currentLang, ignoreCase = true)
                ivCheck.visibility = if (isSelected) View.VISIBLE else View.GONE

                holder.itemView.setOnClickListener {
                    if (key == "auto") {
                        doc.autoDetectLanguage(activeTab.title)
                    } else {
                        doc.setLanguage(key)
                    }
                    updateStatusUI()
                    editorView.invalidate()
                    dialog.dismiss()
                }
            }

            override fun getItemCount(): Int = options.size
        }

        currentBottomSheet = dialog
        dialog.setOnDismissListener { if (currentBottomSheet == dialog) currentBottomSheet = null }
        dialog.show()
    }

    fun showGotoLineDialog() {
        showGotoLineBar()
    }

    fun showGotoLineBar() {
        if (isFindBarOpen) hideFindBar()
        val totalLines = tabManager.activeTab?.document?.getLineCount() ?: 1
        tvGotoHelper.text = if (totalLines == 1) "File has 1 line" else "File has %,d lines".format(totalLines)

        gotoLineBar.visibility = View.VISIBLE
        etGotoLine.setText("")
        etGotoLine.requestFocus()

        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(etGotoLine, InputMethodManager.SHOW_IMPLICIT)
        updateExtraKeyRowVisibility()
    }

    fun hideGotoLineBar() {
        gotoLineBar.visibility = View.GONE
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(etGotoLine.windowToken, 0)
        editorView.requestFocus()
        updateExtraKeyRowVisibility()
    }

    private fun performGotoLine() {
        val text = etGotoLine.text.toString().trim()
        if (text.isNotEmpty()) {
            val parts = text.split(":")
            val line1 = parts.getOrNull(0)?.toIntOrNull() ?: 1
            val col1 = if (parts.size > 1) parts[1].toIntOrNull() ?: 1 else 1
            editorView.gotoLine(line1, col1)
        }
        hideGotoLineBar()
    }

    internal var lastOverflowPopupView: View? = null

    private fun showOverflowMenu(anchor: View) {
        val popupView = LayoutInflater.from(this).inflate(R.layout.popup_overflow_menu, null)
        lastOverflowPopupView = popupView
        val popupWidth = dpToPx(190)
        val popupWindow = PopupWindow(
            popupView,
            popupWidth,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = dpToPx(8).toFloat()
            isOutsideTouchable = true
            isFocusable = true
        }

        fun dismissAnd(action: () -> Unit) {
            popupWindow.dismiss()
            action()
        }

        val hasHardwareKeyboard = resources.configuration.keyboard == Configuration.KEYBOARD_QWERTY
        val shortcutViews = listOfNotNull(
            popupView.findViewById<View>(R.id.shortcutNewTab),
            popupView.findViewById<View>(R.id.shortcutOpen),
            popupView.findViewById<View>(R.id.shortcutSave),
            popupView.findViewById<View>(R.id.shortcutSaveAs),
            popupView.findViewById<View>(R.id.shortcutFind),
            popupView.findViewById<View>(R.id.shortcutReplace),
            popupView.findViewById<View>(R.id.shortcutGotoLine)
        )
        shortcutViews.forEach { it.visibility = if (hasHardwareKeyboard) View.VISIBLE else View.GONE }

        popupView.findViewById<View>(R.id.menuNewTab).setOnClickListener {
            dismissAnd {
                tabManager.createNewTab()
            }
        }

        popupView.findViewById<View>(R.id.menuOpen).setOnClickListener {
            dismissAnd {
                openDocumentLauncher.launch(arrayOf("*/*"))
            }
        }

        val currentTab = tabManager.activeTab
        val isModified = currentTab?.isModified == true
        val menuSave = popupView.findViewById<View>(R.id.menuSave)
        val tvMenuSaveTitle = popupView.findViewById<TextView>(R.id.tvMenuSaveTitle)
        val shortcutSave = popupView.findViewById<TextView>(R.id.shortcutSave)

        if (isModified) {
            menuSave.isEnabled = true
            tvMenuSaveTitle.alpha = 1.0f
            shortcutSave?.alpha = 1.0f
            menuSave.setOnClickListener {
                dismissAnd {
                    saveActiveTabOrSaveAs()
                }
            }
        } else {
            menuSave.isEnabled = false
            tvMenuSaveTitle.alpha = 0.4f
            shortcutSave?.alpha = 0.4f
            menuSave.setOnClickListener(null)
        }

        popupView.findViewById<View>(R.id.menuSaveAs).setOnClickListener {
            dismissAnd {
                val current = tabManager.activeTab ?: return@dismissAnd
                pendingSaveAsTab = current
                isPendingCloseAfterSave = false
                saveDocumentLauncher.launch("${current.title}.txt")
            }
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
                showGotoLineBar()
            }
        }

        val menuReadMarkdown = popupView.findViewById<View>(R.id.menuReadMarkdown)
        val isEligible = isMarkdownEligible(currentTab?.title)
        if (isEligible) {
            menuReadMarkdown.visibility = View.VISIBLE
            menuReadMarkdown.setOnClickListener {
                dismissAnd {
                    openMarkdownReader()
                }
            }
            menuReadMarkdown.isClickable = true
        } else {
            menuReadMarkdown.visibility = View.GONE
            menuReadMarkdown.setOnClickListener(null)
            menuReadMarkdown.isClickable = false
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
        if (::gotoLineBar.isInitialized && gotoLineBar.visibility == View.VISIBLE) hideGotoLineBar()
        isFindBarOpen = true
        isReplaceModeExpanded = expandReplace
        findReplaceBar.visibility = View.VISIBLE
        replaceRow.visibility = if (expandReplace) View.VISIBLE else View.GONE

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

        updateExtraKeyRowVisibility()
        executeSearch()
    }

    fun hideFindBar() {
        isFindBarOpen = false
        findReplaceBar.visibility = View.GONE
        editorView.searchMatches = emptyList()
        editorView.activeSearchMatchIndex = -1
        currentMatches = emptyList()
        currentMatchIndex = -1
        updateExtraKeyRowVisibility()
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
            editorView.onTextOrSelectionChanged()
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
            editorView.onTextOrSelectionChanged()
            updateTitleUI()
            updateStatusUI()
            draftStore.saveDraft(currentTab)
            Toast.makeText(this, "Replaced $count occurrences", Toast.LENGTH_SHORT).show()
            executeSearch()
        } else {
            Toast.makeText(this, "No matches found", Toast.LENGTH_SHORT).show()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (isReaderOpen) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (event.isCtrlPressed) {
                    when (event.keyCode) {
                        KeyEvent.KEYCODE_TAB,
                        KeyEvent.KEYCODE_F,
                        KeyEvent.KEYCODE_H,
                        KeyEvent.KEYCODE_G,
                        KeyEvent.KEYCODE_T,
                        KeyEvent.KEYCODE_W,
                        KeyEvent.KEYCODE_O -> return true
                    }
                }
                if (event.keyCode == KeyEvent.KEYCODE_F3) {
                    return true
                }
            }
            return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_ESCAPE -> {
                    if (tabDropdownOverlay.visibility == View.VISIBLE) {
                        hideTabSwitcher()
                        return true
                    }
                    if (::gotoLineBar.isInitialized && gotoLineBar.visibility == View.VISIBLE) {
                        hideGotoLineBar()
                        return true
                    }
                    if (isFindBarOpen) {
                        hideFindBar()
                        return true
                    }
                }
                KeyEvent.KEYCODE_F3 -> {
                    if (event.isShiftPressed) {
                        findPrev()
                    } else {
                        findNext()
                    }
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
                    KeyEvent.KEYCODE_L -> {
                        editorView.selectLine()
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
                        if (editorView.copySelection()) {
                            Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
                            return true
                        }
                    }
                    KeyEvent.KEYCODE_X -> {
                        if (editorView.isEditable && (tabManager.activeTab?.isReadOnly != true) && editorView.cutSelection()) {
                            Toast.makeText(this, "Cut", Toast.LENGTH_SHORT).show()
                            return true
                        }
                    }
                    KeyEvent.KEYCODE_V -> {
                        if (editorView.isEditable && (tabManager.activeTab?.isReadOnly != true) && editorView.pasteFromClipboard()) {
                            Toast.makeText(this, "Pasted", Toast.LENGTH_SHORT).show()
                            return true
                        }
                    }
                    KeyEvent.KEYCODE_A -> {
                        editorView.selectAll()
                        return true
                    }
                    KeyEvent.KEYCODE_Z -> {
                        if (event.isShiftPressed) {
                            if (editorView.redo()) {
                                Toast.makeText(this, "Redo", Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            if (editorView.undo()) {
                                Toast.makeText(this, "Undo", Toast.LENGTH_SHORT).show()
                            }
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_Y -> {
                        if (editorView.redo()) {
                            Toast.makeText(this, "Redo", Toast.LENGTH_SHORT).show()
                        }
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
                                Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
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
        flushPendingDraftSave()
        saveCurrentTabState()
        tabManager.tabs.forEachIndexed { idx, tab ->
            draftStore.saveDraft(tab, idx)
        }
    }

    override fun onStop() {
        super.onStop()
        saveCurrentTabState()
        tabManager.tabs.forEachIndexed { idx, tab ->
            draftStore.saveDraft(tab, idx)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        saveCurrentTabState()
        tabManager.tabs.forEachIndexed { idx, tab ->
            draftStore.saveDraft(tab, idx)
        }
        editorView.document = null
        destroyCachedWebViewNow()
        tabManager.closeAllTabs()
    }

    fun checkMarkdownHint() {
        val current = tabManager.activeTab ?: return
        if (!editorView.isEditable && isMarkdownEligible(current.title)) {
            if (!settingsStore.hasShownMarkdownHint) {
                settingsStore.hasShownMarkdownHint = true
                Toast.makeText(this, "Long-press the eye to read as Markdown", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun getEffectiveReaderTheme(): EditorTheme {
        val pref = settingsStore.readerTheme
        return when (pref?.lowercase()) {
            "light" -> EditorTheme.LIGHT
            "dark", "amoled" -> EditorTheme.DARK
            else -> if (editorView.theme.id == "light") EditorTheme.LIGHT else EditorTheme.DARK
        }
    }

    fun buildFullHtml(bodyHtml: String, hasMermaid: Boolean, theme: EditorTheme = getEffectiveReaderTheme()): String {
        return xyz.kalalokia.texto.markdown.MarkdownHtmlRenderer.generateHtml(
            bodyHtml = bodyHtml,
            hasMermaid = hasMermaid,
            theme = theme,
            fontSizeSp = settingsStore.fontSizeSp
        )
    }

    fun openMarkdownReader() {
        val currentTab = tabManager.activeTab ?: return
        if (!isMarkdownEligible(currentTab.title)) return

        // 5 MB cap check
        val byteLength = currentTab.document.getByteLength()
        if (byteLength > 5 * 1024 * 1024) {
            Toast.makeText(this, "File too large for Markdown view", Toast.LENGTH_SHORT).show()
            return
        }

        val openStartTime = System.currentTimeMillis()

        // Hide keyboard when opening
        editorView.hideKeyboard()

        // Save current editor state for exact restore
        savedEditorState = SavedEditorState(
            tabId = currentTab.id,
            isEditable = editorView.isEditable,
            cursorOffset = editorView.selectionManager.cursorOffset,
            selectionStart = editorView.selectionManager.start,
            selectionEnd = editorView.selectionManager.end,
            hasSelection = editorView.selectionManager.hasSelection,
            scrollX = editorView.scrollXOffset,
            scrollY = editorView.scrollYOffset
        )

        isReaderOpen = true

        tvReaderTitle.text = currentTab.title
        btnReaderEdit.visibility = if (currentTab.isReadOnly) View.GONE else View.VISIBLE

        val theme = getEffectiveReaderTheme()
        applyThemeToReader(theme)

        mainEditorContainer.visibility = View.GONE
        readerContainer.visibility = View.VISIBLE

        // Cancel any pending destroy runnable for cached WebView
        webViewDestroyRunnable?.let {
            webViewDestroyHandler.removeCallbacks(it)
            webViewDestroyRunnable = null
        }

        // Setup or create WebView
        val webView = readerWebView ?: WebView(this).also { wv ->
            readerWebView = wv
        }

        // Set WebView background and page background BEFORE loading to prevent white flash
        webView.setBackgroundColor(theme.editorBackground)

        if (webView.parent == null) {
            readerContentContainer.removeAllViews()
            val lp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            readerContentContainer.addView(webView, lp)
        }

        // Security configuration
        webView.settings.apply {
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            defaultFontSize = settingsStore.fontSizeSp.toInt().coerceAtLeast(8)
        }

        val tabId = currentTab.id
        val currentRevision = currentTab.document.getRevision()

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url ?: return true
                val scheme = url.scheme?.lowercase() ?: ""
                val urlStr = url.toString()

                if (urlStr.startsWith("#") || (url.fragment != null && urlStr.startsWith("file:///android_asset/markdown/"))) {
                    // #fragment navigates in page
                    return false
                }

                if (scheme == "http" || scheme == "https" || scheme == "mailto") {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, url)
                        startActivity(intent)
                    } catch (_: Exception) {
                    }
                    return true
                }

                // Block everything else
                return true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val memory = readerScrollMemory[tabId]
                if (memory != null && memory.first == currentRevision) {
                    view?.post {
                        view.scrollTo(0, memory.second)
                    }
                }
                lastReopenDurationMs = System.currentTimeMillis() - openStartTime
            }
        }

        // Check HTML cache
        val cached = markdownHtmlCache[tabId]
        if (cached != null && cached.revision == currentRevision && cached.themeId == theme.id && cached.fontSizeSp == settingsStore.fontSizeSp) {
            webView.settings.javaScriptEnabled = cached.hasMermaid
            webView.loadDataWithBaseURL("file:///android_asset/markdown/", cached.html, "text/html", "UTF-8", null)
        } else {
            // Render on background thread
            Thread {
                val bodyHtml = currentTab.document.toMarkdownHtml()
                val hasMermaid = bodyHtml.contains("class=\"mermaid\"")
                val fullHtml = buildFullHtml(bodyHtml, hasMermaid, theme)

                // Cache HTML
                markdownHtmlCache[tabId] = CachedMarkdown(
                    revision = currentRevision,
                    themeId = theme.id,
                    fontSizeSp = settingsStore.fontSizeSp,
                    html = fullHtml,
                    hasMermaid = hasMermaid
                )

                runOnUiThread {
                    if (isReaderOpen && tabManager.activeTab?.id == tabId) {
                        webView.settings.javaScriptEnabled = hasMermaid
                        webView.loadDataWithBaseURL("file:///android_asset/markdown/", fullHtml, "text/html", "UTF-8", null)
                    }
                }
            }.start()
        }
    }

    fun closeMarkdownReader(switchToEdit: Boolean = false) {
        if (!isReaderOpen) return

        isReaderOpen = false

        // Remember scroll position per tab in memory (not persisted)
        val currentTab = tabManager.activeTab
        if (currentTab != null && readerWebView != null) {
            val scrollY = readerWebView!!.scrollY
            readerScrollMemory[currentTab.id] = Pair(currentTab.document.getRevision(), scrollY)
        }

        readerContainer.visibility = View.GONE
        mainEditorContainer.visibility = View.VISIBLE

        val wv = readerWebView
        if (wv != null) {
            readerContentContainer.removeView(wv)
            if (lastReopenDurationMs > 400) {
                val destroyRunnable = Runnable {
                    wv.destroy()
                    if (readerWebView === wv) {
                        readerWebView = null
                    }
                }
                webViewDestroyRunnable = destroyRunnable
                webViewDestroyHandler.postDelayed(destroyRunnable, 30_000L)
            } else {
                wv.destroy()
                readerWebView = null
            }
        }

        val state = savedEditorState
        savedEditorState = null

        if (state != null) {
            val tab = tabManager.tabs.find { it.id == state.tabId }
            if (tab != null && tabManager.activeTab?.id != tab.id) {
                tabManager.selectTab(tab)
            }

            val targetTab = tabManager.activeTab
            val docLen = targetTab?.document?.getUtf16Length() ?: 0

            if (switchToEdit && targetTab?.isReadOnly != true) {
                switchToEditMode()
            } else {
                if (state.isEditable && targetTab?.isReadOnly != true) {
                    switchToEditMode()
                } else {
                    switchToViewMode()
                }
            }

            if (state.hasSelection) {
                editorView.selectionManager.setSelection(
                    state.selectionStart.coerceIn(0, docLen),
                    state.selectionEnd.coerceIn(0, docLen),
                    docLen
                )
            } else {
                editorView.selectionManager.setCursor(
                    state.cursorOffset.coerceIn(0, docLen),
                    docLen
                )
            }

            editorView.setScrollOffsets(state.scrollX, state.scrollY)
            editorView.invalidate()
        }
    }

    fun applyThemeToReader(theme: EditorTheme = getEffectiveReaderTheme()) {
        readerContainer.setBackgroundColor(theme.pageBackground)
        readerBar.setBackgroundColor(theme.surface)
        readerDivider.setBackgroundColor(theme.outline)
        tvReaderTitle.setTextColor(theme.textPrimary)
        btnReaderClose.setColorFilter(theme.textPrimary)
        btnReaderTheme.setColorFilter(theme.textPrimary)
        btnReaderEdit.setColorFilter(theme.accent)

        val isLight = theme.id == "light"
        if (isLight) {
            btnReaderTheme.setImageResource(R.drawable.ic_theme_dark)
            btnReaderTheme.contentDescription = "Switch to dark theme"
        } else {
            btnReaderTheme.setImageResource(R.drawable.ic_theme_light)
            btnReaderTheme.contentDescription = "Switch to light theme"
        }

        readerContentContainer.setBackgroundColor(theme.editorBackground)
        readerWebView?.setBackgroundColor(theme.editorBackground)
        tvReaderPlaceholder?.setTextColor(theme.textMuted)
    }

    fun toggleReaderTheme() {
        val currentTheme = getEffectiveReaderTheme()
        val newTheme = if (currentTheme.id == "light") EditorTheme.DARK else EditorTheme.LIGHT
        settingsStore.readerTheme = newTheme.id
        applyThemeToReader(newTheme)

        val webView = readerWebView ?: return
        val currentTab = tabManager.activeTab ?: return
        val tabId = currentTab.id
        val currentRevision = currentTab.document.getRevision()

        webView.setBackgroundColor(newTheme.editorBackground)

        val hexBg = xyz.kalalokia.texto.markdown.MarkdownHtmlRenderer.hexColor(newTheme.editorBackground)
        val hexText = xyz.kalalokia.texto.markdown.MarkdownHtmlRenderer.hexColor(newTheme.textPrimary)
        val hexSec = xyz.kalalokia.texto.markdown.MarkdownHtmlRenderer.hexColor(newTheme.textSecondary)
        val hexMuted = xyz.kalalokia.texto.markdown.MarkdownHtmlRenderer.hexColor(newTheme.textMuted)
        val hexAccent = xyz.kalalokia.texto.markdown.MarkdownHtmlRenderer.hexColor(newTheme.accent)
        val hexOutline = xyz.kalalokia.texto.markdown.MarkdownHtmlRenderer.hexColor(newTheme.outline)
        val hexSurface = xyz.kalalokia.texto.markdown.MarkdownHtmlRenderer.hexColor(newTheme.surface)

        val js = """
            (function() {
                var styleEl = document.getElementById('theme-vars');
                if (styleEl) {
                    styleEl.textContent = ':root { --background: $hexBg; --text: $hexText; --text-secondary: $hexSec; --text-muted: $hexMuted; --accent: $hexAccent; --outline: $hexOutline; --surface: $hexSurface; --font-size: ${settingsStore.fontSizeSp}px; }';
                }
                var root = document.documentElement;
                root.style.setProperty('--background', '$hexBg');
                root.style.setProperty('--text', '$hexText');
                root.style.setProperty('--text-secondary', '$hexSec');
                root.style.setProperty('--text-muted', '$hexMuted');
                root.style.setProperty('--accent', '$hexAccent');
                root.style.setProperty('--outline', '$hexOutline');
                root.style.setProperty('--surface', '$hexSurface');
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)

        val cached = markdownHtmlCache[tabId]
        if (cached?.hasMermaid == true) {
            val currentScrollY = webView.scrollY
            readerScrollMemory[tabId] = Pair(currentRevision, currentScrollY)
            val bodyHtml = currentTab.document.toMarkdownHtml()
            val fullHtml = buildFullHtml(bodyHtml, true, newTheme)
            markdownHtmlCache[tabId] = CachedMarkdown(
                revision = currentRevision,
                themeId = newTheme.id,
                fontSizeSp = settingsStore.fontSizeSp,
                html = fullHtml,
                hasMermaid = true
            )
            webView.loadDataWithBaseURL("file:///android_asset/markdown/", fullHtml, "text/html", "UTF-8", null)
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        destroyCachedWebViewNow()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            destroyCachedWebViewNow()
        }
    }

    private fun destroyCachedWebViewNow() {
        webViewDestroyRunnable?.let {
            webViewDestroyHandler.removeCallbacks(it)
            webViewDestroyRunnable = null
        }
        if (!isReaderOpen && readerWebView != null) {
            readerWebView?.destroy()
            readerWebView = null
        }
    }
}
