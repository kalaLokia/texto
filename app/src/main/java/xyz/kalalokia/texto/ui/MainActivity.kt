package xyz.kalalokia.texto.ui

import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.isVisible
import androidx.core.net.toUri
import android.app.Dialog
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import java.io.File
import xyz.kalalokia.texto.core.DocumentFiles
import xyz.kalalokia.texto.core.FileTasks
import xyz.kalalokia.texto.core.SourceState
import xyz.kalalokia.texto.core.isMarkdownEligible
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import androidx.core.view.descendants
import androidx.core.view.doOnPreDraw
import com.google.android.material.materialswitch.MaterialSwitch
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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.core.LatestTask
import xyz.kalalokia.texto.markdown.MarkdownHtmlRenderer
import xyz.kalalokia.texto.data.ReaderPreferences
import xyz.kalalokia.texto.data.CloseAction
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.data.RecentFilesStore
import xyz.kalalokia.texto.data.SettingsStore
import xyz.kalalokia.texto.data.Tab
import xyz.kalalokia.texto.data.TabManager
import xyz.kalalokia.texto.data.ViewportAnchor
import xyz.kalalokia.texto.editor.changeListLevel
import xyz.kalalokia.texto.editor.tryTypingKey
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.editor.ExtraKeyRow
import xyz.kalalokia.texto.editor.KeyDock
import xyz.kalalokia.texto.theme.EditorTheme
import kotlin.math.max

class MainActivity : AppCompatActivity() {

    lateinit var editorView: EditorView
    internal val textTools by lazy {
        xyz.kalalokia.texto.editor.TextTools(this, editorView) { focusForInput(editorView) }
    }
    private lateinit var keyDock: KeyDock
    private lateinit var extraKeyRow: ExtraKeyRow

    // Top Header Bar (Spec Section 2: 48dp, edge-to-edge)
    private lateinit var headerTabArea: JoinedTabStrip
    private lateinit var pillActive: LinearLayout
    private lateinit var tvActiveTitle: TextView
    private lateinit var dotActiveModified: TextView
    private lateinit var pillSecond: LinearLayout
    private lateinit var tvSecondTitle: TextView
    private lateinit var dotSecondModified: TextView
    private lateinit var btnCloseActiveTab: ImageView
    private lateinit var chipTabList: LinearLayout
    private lateinit var tvTabCountChip: TextView

    private lateinit var btnModeToggleView: ImageView
    private lateinit var btnMore: ImageView

    // Reader Screen (Spec: Markdown reader mobile layer)
    lateinit var mainEditorContainer: View
    lateinit var readerContainer: View
    private lateinit var readerNavigation: ReaderNavigation
    lateinit var readerBar: View
    lateinit var readerDivider: View
    lateinit var btnReaderClose: ImageView
    lateinit var tvReaderTitle: TextView
    lateinit var btnReaderTheme: ImageView
    lateinit var readerContentContainer: FrameLayout
    private lateinit var tvReaderPlaceholder: TextView

    var isReaderOpen: Boolean = false
        private set

    var readerWebView: WebView? = null
        private set

    private data class ReaderSource(val tabId: String, val generation: Long, val revision: Long)
    private data class RenderKey(val source: ReaderSource, val theme: EditorTheme, val prefs: ReaderPreferences)
    private data class CachedMarkdown(val key: RenderKey, val html: String, val hasMermaid: Boolean, val headings: Boolean)

    // Only the main thread touches the cache, WebView and per-tab scroll state.
    private var cachedMarkdown: CachedMarkdown? = null
    private data class ReadingLocation(val source: ReaderSource, val y: Int, val height: Int, val anchor: ReaderPosition?)
    private val readerScrollMemory = mutableMapOf<String, ReadingLocation>()
    private var requestedPage: RenderKey? = null
    private val captureLocation = Runnable { captureReaderLocation() }
    private val infoWorker = LatestTask(Handler(Looper.getMainLooper())::post)
    private var fileInfo: FileInfoSheet? = null
    private val positionWorker = LatestTask(Handler(Looper.getMainLooper())::post)
    private val readerWorker = LatestTask(Handler(Looper.getMainLooper())::post)
    @Volatile private var readerRequest = 0L
    private var readerStarted = false
    private var retainedDiagram: RenderKey? = null
    private var displayedSource: ReaderSource? = null

    private var lastOpenTimeMs: Long = 0L
    private var lastReopenDurationMs: Long = 0L
    private var webViewDestroyRunnable: Runnable? = null
    private val webViewDestroyHandler = Handler(Looper.getMainLooper())

    private var readerBackPressedCallback: androidx.activity.OnBackPressedCallback? = null

    data class SavedEditorState(
        val tabId: String,
        val isEditable: Boolean,
        val keyboardVisible: Boolean,
        val generation: Long,
        val selectionStart: Int,
        val selectionEnd: Int,
        val viewport: ViewportAnchor?,
        val scrollX: Float,
        val scrollY: Float
    )
    private var savedEditorState: SavedEditorState? = null

    // Backwards compatibility accessors for test suites & helpers
    val titleText: TextView get() = tvActiveTitle
    val dotModified: TextView get() = dotActiveModified
    val btnTabs: View get() = chipTabList
    val titleContainer: View get() = pillActive
    val btnModeToggle: ImageView get() = btnModeToggleView

    private lateinit var statusBar: View
    private lateinit var statusTabWidth: TextView
    private lateinit var tvStatusPos: TextView
    private lateinit var tvStatusEncoding: TextView
    private lateinit var tvStatusLineEnding: TextView
    private lateinit var tvStatusLanguage: TextView

    private lateinit var tabDropdownOverlay: FrameLayout
    internal lateinit var manager: TabPage

    internal lateinit var draftStore: DraftStore
    private lateinit var feedback: FileFeedback
    private lateinit var recentFilesStore: RecentFilesStore
    lateinit var tabManager: TabManager
    lateinit var settingsStore: SettingsStore

    // Find / Replace (Spec Section 9)
    private lateinit var findReplaceBar: FindBar
    private lateinit var results: SearchResults
    private lateinit var replacementUndo: ReplacementUndo
    private lateinit var etFindQuery: EditText
    private lateinit var tvMatchCount: TextView
    private lateinit var btnFindPrev: ImageView
    private lateinit var btnFindNext: ImageView
    private lateinit var tvRegexError: TextView
    private lateinit var replaceRow: View
    private lateinit var etReplaceQuery: EditText
    private lateinit var btnReplaceSingle: Button
    private lateinit var btnReplaceAll: Button
    private data class FrozenSelection(
        val document: DocumentWrapper, val revision: Long, val range: DocumentWrapper.Match
    )
    private var frozenSelection: FrozenSelection? = null
    private var withinSelection = false

    // Go to line (Spec Section 8)
    private lateinit var gotoLineBar: View
    private lateinit var gotoController: GoToLineController
    private var restoreGotoKeyboard = false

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

    internal val fileTasks = FileTasks()
    private val opening = mutableMapOf<Uri, Boolean>()
    private var focusEpoch = 0L
    private var applyingOpen = false
    private var restoring = true
    private var startupTab: Tab? = null
    private val provisionalDrafts = mutableSetOf<String>()
    private val restoringOrder = mutableMapOf<String, Int>()
    private val launchIntents = mutableListOf<Intent>()
    private var isImeVisible: Boolean = false
    var currentBottomSheet: BottomSheetDialog? = null

    private val draftSaveHandler = Handler(Looper.getMainLooper())
    private var tabLayoutChanged = false
    private val draftSaveRunnable = Runnable {
        if (tabLayoutChanged) flushDrafts() else saveCurrentTabState()
    }

    private fun scheduleDebouncedDraftSave() {
        draftSaveHandler.removeCallbacks(draftSaveRunnable)
        draftSaveHandler.postDelayed(draftSaveRunnable, 500L)
    }

    private fun captureEditorState(tab: Tab) {
        if (editorView.document !== tab.document) return
        tab.editable = editorView.isEditable && !tab.isReadOnly
        // Keep the selection and viewport captured before the preview.
        if (::gotoLineBar.isInitialized && gotoLineBar.isVisible) return
        tab.selectionAnchor = editorView.selectionManager.start
        tab.cursorOffset = editorView.selectionManager.end
        tab.viewport = editorView.viewportAnchor() ?: tab.viewport
        tab.scrollY = editorView.scrollYOffset
        tab.scrollX = editorView.scrollXOffset
    }

    private fun flushDrafts() {
        draftSaveHandler.removeCallbacks(draftSaveRunnable)
        tabLayoutChanged = false
        tabManager.activeTab?.let(::captureEditorState)
        tabManager.tabs.forEachIndexed { index, tab ->
            if (tab !== startupTab || tab.isModified) {
                draftStore.saveDraft(tab, restoringOrder[tab.id] ?: index, tab === tabManager.activeTab)
            }
        }
    }

    private val openDocumentLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri?.let { openUriInTab(it, fromExternal = false) }
        }

    private val saveDocumentLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
            saves.picked(uri)
        }

    internal val saves: SaveCoordinator by lazy {
        SaveCoordinator(applicationContext, tabManager, fileTasks, { it.id in checkingAccess },
            { saveDocumentLauncher.launch(it) }, ::saveCompleted).also {
            it.onConflict = ::showSourceConflict
            it.onProgress = { updateTabsUI() }
            it.onFailure = { tab, error, retry ->
                if (tab.isReadOnly && retry == null) feedback.accessLost(tab)
                else feedback.failed(tab, error.message ?: "Write failed", retry)
            }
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

    // Transient prompts have no pending work to resume after recreation.
    private val prompts = mutableSetOf<Dialog>()

    internal fun showPrompt(dialog: Dialog) {
        if (isFinishing || isDestroyed) return
        prompts.add(dialog)
        dialog.setOnDismissListener { prompts.remove(dialog) }
        dialog.show()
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
                        onStoragePermissionGranted = onGranted
                        try {
                            val intent = Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                data = "package:$packageName".toUri()
                            }
                            startActivity(intent)
                        } catch (_: Exception) {
                            val intent = Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                            startActivity(intent)
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .create().also(::showPrompt)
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
        settingsStore = SettingsStore(this)
        tabManager = TabManager(draftStore, settingsStore)
        feedback = FileFeedback(this, draftStore)
        settingsStore.onSettingsChangedListener = {
            runOnUiThread { applySettings() }
        }

        editorView = findViewById(R.id.editorView)
        val rootLayout = findViewById<View>(R.id.rootLayout)
        rootLayout.addOnLayoutChangeListener { _, _, _, _, bottom, _, _, _, oldBottom ->
            if (bottom != oldBottom) updateKeyboardSpace(rootLayout)
        }
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout, ::applyEditorInsets)
        val returnButton = findViewById<Button>(R.id.returnToPosition)
        returnButton.setOnClickListener { editorView.navigation.goBack() }
        editorView.navigation.onReturnChanged = { line ->
            if (line == null) {
                returnButton.visibility = View.GONE
            } else {
                returnButton.text = if (line < 0) getString(R.string.return_to_position)
                    else getString(R.string.return_to_line, line + 1)
                returnButton.visibility = View.VISIBLE
            }
        }
        val zoom = findViewById<TextView>(R.id.editorZoomReset)
        val hideZoom = Runnable { zoom.visibility = View.GONE }
        zoom.setOnClickListener {
            editorView.fontSizeSp = settingsStore.fontSizeSp
            zoom.removeCallbacks(hideZoom)
            hideZoom.run()
        }
        editorView.onPinchZoom = { size ->
            zoom.text = getString(R.string.editor_zoom_reset, size)
            zoom.visibility = View.VISIBLE
            zoom.removeCallbacks(hideZoom)
            zoom.postDelayed(hideZoom, 2500)
        }
        extraKeyRow = findViewById(R.id.extraKeyRow)
        keyDock = KeyDock(findViewById(R.id.keyDock), editorView) { key ->
            when (key) {
                "Markdown Reader" -> isMarkdownEligible(tabManager.activeTab?.title)
                "Previous tab", "Next tab" -> tabManager.tabs.size > 1
                else -> true
            }
        }

        headerTabArea = findViewById(R.id.headerTabArea)
        pillActive = findViewById(R.id.pillActive)
        tvActiveTitle = findViewById(R.id.tvActiveTitle)
        dotActiveModified = findViewById(R.id.dotActiveModified)
        pillSecond = findViewById(R.id.pillSecond)
        tvSecondTitle = findViewById(R.id.tvSecondTitle)
        dotSecondModified = findViewById(R.id.dotSecondModified)
        btnCloseActiveTab = findViewById(R.id.btnCloseActiveTab)
        chipTabList = findViewById(R.id.chipTabList)
        tvTabCountChip = findViewById(R.id.tvTabCountChip)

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
        readerContentContainer = findViewById(R.id.readerContentContainer)
        tvReaderPlaceholder = findViewById(R.id.tvReaderPlaceholder)

        readerNavigation = ReaderNavigation(this, ::focusForInput)
        btnReaderClose.setOnClickListener {
            if (!readerNavigation.back()) closeMarkdownReader()
        }
        btnReaderTheme.setOnClickListener {
            ReaderAppearance(this, settingsStore, editorView.theme, getEffectiveReaderTheme()) {
                refreshReader()
            }.show(inReader = true)
        }

        statusBar = findViewById(R.id.statusBar)
        statusTabWidth = findViewById(R.id.statusTabWidth)
        tvStatusPos = findViewById(R.id.tvStatusPos)
        tvStatusEncoding = findViewById(R.id.tvStatusEncoding)
        tvStatusLineEnding = findViewById(R.id.tvStatusLineEnding)
        tvStatusLanguage = findViewById(R.id.tvStatusLanguage)

        editorView.extraKeyRow = extraKeyRow
        editorView.onEditorShortcut = { event ->
            !isReaderOpen && tabDropdownOverlay.visibility != View.VISIBLE && editorShortcut(event)
        }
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
                    newDraft()
                    true
                }
                EditorView.ShortcutAction.OPEN_FILE -> {
                    openDocumentLauncher.launch(arrayOf("*/*"))
                    true
                }
            }
        }

        extraKeyRow.onInsertText = { text ->
            if (editorView.canEdit) {
                editorView.currentInputConnection?.takeIf { it.hasComposingText }?.finishComposingText()
                if (text.length != 1 || !editorView.tryTypingKey(text[0])) editorView.insertTextAtCursor(text)
            }
            extraKeyRow.consumeModifiersAfterKey()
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
                showLockDetails()
                return@setOnClickListener
            }
            if (editorView.isEditable) switchToViewMode() else switchToEditMode()
        }

        btnModeToggleView.setOnLongClickListener {
            val current = tabManager.activeTab ?: return@setOnLongClickListener false
            if (!current.isReadOnly && isMarkdownEligible(current.title)) {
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

        statusTabWidth.setOnClickListener { showTabWidthPopup() }
        tvStatusPos.setOnClickListener {
            showGotoLineBar()
        }

        tvStatusEncoding.setOnClickListener {
            showEncodingSheet()
        }

        tvStatusLineEnding.setOnClickListener {
            showLineEndingSheet()
        }

        findViewById<View>(R.id.tvStatusFormat).setOnClickListener { showDocumentSheet() }
        tvStatusLanguage.setOnClickListener {
            showSyntaxSheet()
        }

        editorView.editAllowed = {
            val tab = tabManager.activeTab
            !isReaderOpen && tab != null && tab.document === editorView.document && !tab.isReadOnly &&
                tab.id !in checkingAccess
        }
        editorView.onBookmarksChanged = ::scheduleDebouncedDraftSave
        editorView.onViewportChanged = ::scheduleDebouncedDraftSave
        editorView.onSelectionChangedListener = { line, col, selectionLen ->
            updatePositionUI(line, col, selectionLen)
            keyDock.updateActions()
            scheduleDebouncedDraftSave()
        }

        editorView.onDocumentModifiedListener = {
            fileInfo?.refresh()
            if (::gotoLineBar.isInitialized && gotoLineBar.isVisible) hideGotoLineBar()
            if (!applyingOpen) focusEpoch++
            updateStatusUI()
            updateHeaderUI()
            scheduleDebouncedDraftSave()
            if (isFindBarOpen) {
                executeSearch()
            }
        }

        extraKeyRow.onKeyAction = action@{ action ->
            if (!editorView.canEdit) {
                extraKeyRow.clearModifiers()
                updateExtraKeyRowVisibility()
                return@action
            }
            editorView.currentInputConnection?.takeIf { it.hasComposingText }?.finishComposingText()
            val shift = extraKeyRow.isShiftActive()
            val isCtrl = extraKeyRow.isCtrlActive()
            val isAlt = extraKeyRow.isAltActive()
            when (action) {
                ExtraKeyRow.KeyAction.TAB -> indentKey(isAlt || isCtrl || shift)
                ExtraKeyRow.KeyAction.ARROW_LEFT -> editorView.moveByKey(KeyEvent.KEYCODE_DPAD_LEFT, isCtrl, isAlt, shift)
                ExtraKeyRow.KeyAction.ARROW_RIGHT -> editorView.moveByKey(KeyEvent.KEYCODE_DPAD_RIGHT, isCtrl, isAlt, shift)
                ExtraKeyRow.KeyAction.ARROW_UP -> editorView.moveByKey(KeyEvent.KEYCODE_DPAD_UP, isCtrl, isAlt, shift)
                ExtraKeyRow.KeyAction.ARROW_DOWN -> editorView.moveByKey(KeyEvent.KEYCODE_DPAD_DOWN, isCtrl, isAlt, shift)
                ExtraKeyRow.KeyAction.HOME -> editorView.moveByKey(KeyEvent.KEYCODE_MOVE_HOME, isCtrl, isAlt, shift)
                ExtraKeyRow.KeyAction.END -> editorView.moveByKey(KeyEvent.KEYCODE_MOVE_END, isCtrl, isAlt, shift)
                ExtraKeyRow.KeyAction.PAGE_UP -> editorView.moveByKey(KeyEvent.KEYCODE_PAGE_UP, isCtrl, isAlt, shift)
                ExtraKeyRow.KeyAction.PAGE_DOWN -> editorView.moveByKey(KeyEvent.KEYCODE_PAGE_DOWN, isCtrl, isAlt, shift)
                ExtraKeyRow.KeyAction.FORWARD_DELETE -> {
                    if (isAlt || isCtrl) {
                        editorView.deleteWordForward()
                    } else {
                        editorView.deleteForward()
                    }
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
                ExtraKeyRow.KeyAction.REPLACE -> showFindBar(expandReplace = true)
                ExtraKeyRow.KeyAction.GOTO -> showGotoLineBar()
                ExtraKeyRow.KeyAction.READER -> openMarkdownReader()
                ExtraKeyRow.KeyAction.WRAP -> settingsStore.wordWrap = !settingsStore.wordWrap
                ExtraKeyRow.KeyAction.BOOKMARK -> editorView.validDocument?.let {
                    editorView.toggleBookmark(it.offsetToLineCol(editorView.selectionManager.end).first)
                }
                ExtraKeyRow.KeyAction.PREVIOUS -> tabManager.prevTab()
                ExtraKeyRow.KeyAction.NEXT -> tabManager.nextTab()
                ExtraKeyRow.KeyAction.MANAGER -> showTabSwitcher()
                ExtraKeyRow.KeyAction.SELECT_LINE -> editorView.selectLine()
                ExtraKeyRow.KeyAction.COPY -> editorView.copySelection()
                ExtraKeyRow.KeyAction.PASTE -> editorView.pasteFromClipboard()
                ExtraKeyRow.KeyAction.FIND -> {
                    showFindBar(expandReplace = false)
                }
                else -> textTools.run(action, isImeVisible)
            }
            extraKeyRow.consumeModifiersAfterKey()
        }

        headerTabArea.onSelect = { tabManager.selectTab(it) }
        pillSecond.setOnClickListener { tabManager.nextTab() }
        btnCloseActiveTab.setOnClickListener { tabManager.activeTab?.let { requestCloseTab(it) } }

        // Tab Dropdown setup (Spec Section 3)
        tabDropdownOverlay = findViewById(R.id.tabDropdownOverlay)
        manager = TabPage(this, tabDropdownOverlay, recentFilesStore,
            pick = { openDocumentLauncher.launch(arrayOf("*/*")) },
            create = { newDraft() }, focus = ::focusForInput)

        // Setup Go to line bar (Spec Section 8)
        gotoLineBar = findViewById(R.id.gotoLineBar)
        gotoController = GoToLineController(gotoLineBar, editorView, ::hideGotoLineBar)
        gotoLineBar.findViewById<View>(R.id.btnBookmarks).setOnClickListener {
            hideGotoLineBar()
            showBookmarks()
        }

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isReaderOpen) {
                    if (!readerNavigation.back()) closeMarkdownReader()
                } else if (tabDropdownOverlay.isVisible) {
                    manager.back()
                } else if (gotoLineBar.isVisible) {
                    hideGotoLineBar()
                } else if (isFindBarOpen) {
                    if (!results.back()) hideFindBar()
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
        results = SearchResults(this, ::selectMatch)
        replacementUndo = ReplacementUndo(this)
        etFindQuery.setOnClickListener {
            results.compact()
            focusForInput(etFindQuery)
        }
        btnFindPrev = findViewById(R.id.btnFindPrev)
        btnFindNext = findViewById(R.id.btnFindNext)
        tvRegexError = findViewById(R.id.tvRegexError)
        findViewById<View>(R.id.regexHelp).setOnClickListener {
            val field = if (etReplaceQuery.hasFocus()) etReplaceQuery else etFindQuery
            val keyboard = isImeVisible
            val sheet = BottomSheetDialog(this)
            currentBottomSheet = sheet
            sheet.setContentView(findReplaceBar.patternHelp())
            sheet.setOnDismissListener {
                if (currentBottomSheet === sheet) {
                    currentBottomSheet = null
                    if (keyboard && isFindBarOpen && field.isShown && !isDestroyed) focusForInput(field)
                }
            }
            sheet.show()
            sheet.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        }
        replaceRow = findViewById(R.id.replaceRow)
        etReplaceQuery = findViewById(R.id.etReplaceQuery)
        btnReplaceSingle = findViewById(R.id.btnReplaceSingle)
        btnReplaceAll = findViewById(R.id.btnReplaceAll)
        findViewById<View>(R.id.btnCloseFind).setOnClickListener { hideFindBar() }
        findViewById<View>(R.id.toggleReplace).setOnClickListener {
            setReplaceExpanded(!isReplaceModeExpanded)
        }
        fun option(id: Int, change: () -> Unit) {
            findViewById<View>(id).setOnClickListener {
                change()
                executeSearch()
            }
        }
        option(R.id.findMatchCase) { searchMatchCase = !searchMatchCase }
        option(R.id.findWholeWord) { searchWholeWord = !searchWholeWord }
        option(R.id.findRegex) { searchIsRegex = !searchIsRegex }
        option(R.id.findScope) { withinSelection = !withinSelection }
        val clear = findViewById<View>(R.id.clearFind)
        clear.visibility = View.GONE
        clear.setOnClickListener {
            etFindQuery.text.clear()
            focusForInput(etFindQuery)
        }
        updateReplacementLabels()
        etReplaceQuery.doAfterTextChanged {
            updateReplacementLabels()
            if (replacing) requestSearch(currentSearch(), null)
        }
        etFindQuery.doAfterTextChanged {
            clear.visibility = if (it.isNullOrEmpty()) View.GONE else View.VISIBLE
            if (isFindBarOpen) {
                executeSearch()
            }
        }

        // Android can insert Shift+Enter before dispatching an editor action.
        etFindQuery.setOnKeyListener { _, code, event ->
            if (findReplaceBar.multiline || (code != KeyEvent.KEYCODE_ENTER &&
                    code != KeyEvent.KEYCODE_NUMPAD_ENTER)) return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (event.isShiftPressed) findPrev() else findNext()
            }
            true
        }
        etFindQuery.setOnEditorActionListener { _, actionId, _ ->
            if (findReplaceBar.multiline || actionId != EditorInfo.IME_ACTION_NEXT) {
                return@setOnEditorActionListener false
            }
            findNext()
            true
        }

        btnFindNext.setOnClickListener { findNext() }
        btnFindPrev.setOnClickListener { findPrev() }
        btnReplaceSingle.setOnClickListener { replaceActive() }
        btnReplaceAll.setOnClickListener { replaceAllMatches() }

        tabManager.onActiveTabChangedListener = { newTab ->
            replacementUndo.validate()
            if (!applyingOpen) focusEpoch++
            draftSaveHandler.removeCallbacks(draftSaveRunnable)
            val previous = tabManager.tabs.indexOfFirst { it.document === editorView.document }
            if (previous >= 0 && tabManager.tabs[previous] !== newTab) {
                val outgoing = tabManager.tabs[previous]
                captureEditorState(outgoing)
                draftStore.saveDraft(outgoing, restoringOrder[outgoing.id] ?: previous, false)
            }
            if (isReaderOpen && newTab?.id != savedEditorState?.tabId) {
                savedEditorState = null
                closeMarkdownReader()
            }
            bindActiveTab(newTab)
            if (!restoring && !applyingOpen && settingsStore.rememberRecents) {
                newTab?.uri?.let { recentFilesStore.addRecent(it, newTab.title) }
            }
            feedback.render()
            if (isFindBarOpen) {
                requestSearch(currentSearch(), null, selectFirst = false)
            }
        }

        tabManager.onTabsChangedListener = {
            editorView.csvFile = tabManager.activeTab?.title?.endsWith(".csv", ignoreCase = true) == true
            fileInfo?.refresh()
            feedback.render()
            tabLayoutChanged = true
            scheduleDebouncedDraftSave()
            readerScrollMemory.keys.retainAll(tabManager.tabs.map { it.id }.toSet())
            cachedMarkdown?.let { cached ->
                if (tabManager.tabs.none { it.document.generation == cached.key.source.generation }) {
                    destroyCachedWebViewNow()
                }
            }
            updateDropdownUI()
            updateHeaderUI()
        }

        // A usable blank tab lets the first frame and typing proceed during recovery.
        val initial = tabManager.createNewTab()
        provisionalDrafts.add(initial.id)
        startupTab = initial
        if (savedInstanceState == null) launchIntents.add(intent)
        val app = applicationContext
        fileTasks.submit(work = {
            draftStore.restoreEach({ fileTasks.closed }) { meta, tab ->
                val uri = tab.uri
                if (uri != null && !tab.isReadOnly) {
                    val state = sourceAccess(app, uri)
                    tab.sourceMissing = state.missing
                    if (state.protected) lockTab(tab)
                }
                draftSaveHandler.post {
                    if (fileTasks.closed || tabManager.tabs.any { it.id == tab.id }) {
                        tab.close()
                    } else {
                        if (tabManager.tabs.any { it === initial } && !initial.isModified && !initial.saving &&
                            initial.uri == null && !initial.pinned && initial.document.getUtf16Length() == 0) {
                            provisionalDrafts.remove(initial.id)
                            tabManager.forceCloseTab(initial)
                        }
                        restoringOrder[tab.id] = meta.orderIndex
                        tabManager.insertRestored(tab, restoringOrder, provisionalDrafts)
                        if (savedInstanceState == null) feedback.restored(tab)
                        if (!meta.isReadOnly && tab.isReadOnly) feedback.accessLost(tab)
                    }
                }
            }
        }) { result ->
            restoringOrder.clear()
            provisionalDrafts.clear()
            startupTab = null
            restoring = false
            result.onFailure { fileError("restore drafts", it) }
            val blankLaunch = savedInstanceState == null && launchIntents.all {
                it.action == null || it.action == Intent.ACTION_MAIN
            }
            if (blankLaunch && tabManager.activeTab === initial && !initial.isModified &&
                opening.isEmpty() && !isFindBarOpen && gotoLineBar.visibility != View.VISIBLE) {
                focusForInput(editorView)
            }
            launchIntents.forEach(::handleIntent)
            launchIntents.clear()
        }

        applySettings()
    }

    override fun onResume() {
        super.onResume()
        recheckAccess(tabManager.tabs)
        if (android.os.Build.VERSION.SDK_INT >= 30 && android.os.Environment.isExternalStorageManager()) {
            val retry = onStoragePermissionGranted
            onStoragePermissionGranted = null
            retry?.invoke()
        }
        applySettings()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (restoring) launchIntents.add(intent) else handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> {
                val uri = intent.data
                val extras = intent.getStringArrayExtra("extra_files").orEmpty()
                if (uri?.scheme == "file" || extras.isNotEmpty()) {
                    val flags = intent.flags
                    fileTasks.submit(work = {
                        val file = uri?.takeIf { it.scheme == "file" }?.path?.let(::File)
                        if (file?.isDirectory == true) {
                            val extensions = setOf("txt", "md", "json", "xml", "rs", "kt", "py", "js", "sh", "yaml", "yml", "html")
                            file.listFiles().orEmpty().filter {
                                it.isFile && !it.name.startsWith(".") &&
                                    (it.extension in extensions || it.length() < 2 * 1024 * 1024)
                            }.sortedBy { it.name }.take(10).map(Uri::fromFile)
                        } else {
                            if (file != null && !file.exists()) {
                                file.parentFile?.mkdirs()
                                file.createNewFile()
                            }
                            listOfNotNull(uri) + extras.map(::File).filter { it.isFile }.map(Uri::fromFile)
                        }
                    }) { result ->
                        result.onSuccess { files ->
                            if (files.isEmpty()) Toast.makeText(this, "No text files found", Toast.LENGTH_SHORT).show()
                            files.distinct().forEach { openUriInTab(it, true, flags) }
                        }.onFailure { fileError("open", it) }
                    }
                } else if (uri != null) openUriInTab(uri, true, intent.flags)
            }
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("text/") == true) {
                    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                    if (sharedText != null) {
                        tabManager.createNewTab(
                            title = tabManager.nextUntitledTitle(),
                            initialText = sharedText
                        )

                        switchToViewMode()
                    } else {
                        val streamUri = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(Intent.EXTRA_STREAM)
                        }
                        if (streamUri != null) {
                            val source = when (streamUri.scheme) {
                                "content" -> streamUri.takeIf { !it.authority.isNullOrBlank() }
                                "file" -> streamUri.takeIf { it.path?.startsWith("/") == true }
                                else -> null
                            }
                            if (source != null) openUriInTab(source, true, intent.flags)
                            else Toast.makeText(this, "Unsupported shared file", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    }

    private fun fileError(action: String, error: Throwable) {
        val detail = if (error is java.util.concurrent.RejectedExecutionException)
            "File queue is busy. Please retry." else error.message
        Toast.makeText(this, "Failed to $action: $detail", Toast.LENGTH_LONG).show()
    }

    private val checkingAccess = mutableMapOf<String, Long>()
    private var accessRequest = 0L

    private fun lockTab(tab: Tab) {
        tab.isReadOnly = true
        tab.editable = false
        tab.document.setReadOnly(true)
    }

    private fun sourceAccess(context: Context, uri: Uri): SourceState {
        val state = try {
            DocumentFiles.inspectReadableSource(context, uri)
        } catch (_: Exception) {
            // An inaccessible source must never prevent recovery of private text.
            return SourceState(protected = true)
        }
        return if (state.missing || DocumentFiles.hasWriteAccess(context, uri)) state
            else state.copy(protected = true)
    }

    private fun recheckAccess(tabs: List<Tab>) {
        val targets = tabs.filter { !it.isReadOnly && it.uri != null }
            .map { Triple(it, it.document.generation, requireNotNull(it.uri)) }
        if (targets.isEmpty()) return
        val request = ++accessRequest
        targets.forEach { checkingAccess[it.first.id] = request }
        val app = applicationContext
        fileTasks.submit(work = {
            targets.map { (_, _, uri) -> sourceAccess(app, uri) }
        }) { result ->
            val states = result.getOrElse {
                // Rejection is synchronous. Keep the edit gate closed and retry off
                // this call stack, without superseding a newer check or document.
                draftSaveHandler.postDelayed({
                    if (!fileTasks.closed) recheckAccess(targets.mapNotNull { (tab, generation, uri) ->
                        if (checkingAccess[tab.id] != request) return@mapNotNull null
                        checkingAccess.remove(tab.id)
                        tab.takeIf { tab.document.isValid && tab.document.generation == generation &&
                            tab.uri == uri && tabManager.tabs.any { it === tab } }
                    })
                }, 200)
                return@submit
            }
            targets.forEachIndexed { index, (tab, generation, uri) ->
                if (checkingAccess[tab.id] != request) return@forEachIndexed
                checkingAccess.remove(tab.id)
                if (!tab.document.isValid || tab.document.generation != generation || tab.uri != uri ||
                    tabManager.tabs.none { it === tab }) return@forEachIndexed
                val state = states[index]
                tab.sourceMissing = state.missing
                if (state.protected) {
                    lockTab(tab)
                    feedback.accessLost(tab)
                    if (tab === tabManager.activeTab) editorView.isEditable = false
                    updateTabsUI()
                    tabLayoutChanged = true
                    scheduleDebouncedDraftSave()
                } else if (tab === tabManager.activeTab && editorView.document === tab.document) {
                    editorView.restartInputIfEditable()
                }
            }
        }
    }

    fun openUriInTab(uri: Uri, fromExternal: Boolean = false,
                     flags: Int = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                     requestPermission: Boolean = true) {
        tabManager.getTabForUri(uri)?.let {
            focusEpoch++
            tabManager.selectTab(it)
            recheckAccess(listOf(it))
            return
        }
        if (opening.put(uri, fromExternal) != null) return
        val epoch = focusEpoch
        val app = applicationContext
        fileTasks.submit(discard = Tab::close, work = {
            DocumentFiles.persist(app, uri, flags)
            val title = DocumentFiles.title(app, uri)
            val (doc, state) = DocumentFiles.openTracked(app, uri)
            try {
                doc.autoDetectLanguage(title)
                Tab(document = doc, title = title, uri = uri, isReadOnly = doc.isReadOnly()).also {
                    it.sourceVersion = state.version
                }
            } catch (e: Exception) {
                doc.close()
                throw e
            }
        }) { result ->
            val external = opening.remove(uri) ?: fromExternal
            result.onSuccess { opened ->
                val existing = tabManager.getTabForUri(uri) ?: opened.sourceVersion?.identity?.let { id ->
                    tabManager.tabs.firstOrNull { it.sourceVersion?.identity == id }
                }
                val activate = epoch == focusEpoch && !isReaderOpen
                applyingOpen = true
                try {
                    if (existing != null) {
                        manager.resolvedAlias(uri)
                        opened.close()
                        if (activate) {
                            tabManager.selectTab(existing)
                            recheckAccess(listOf(existing))
                        }
                    } else {
                        val single = tabManager.tabs.singleOrNull()
                        if (activate && single != null && single.uri == null && !single.pinned && !single.isModified &&
                            single.document.getUtf16Length() == 0) tabManager.forceCloseTab(single)
                        opened.editable = !opened.isReadOnly && !external && !settingsStore.openInViewMode
                        if (activate && external) externalHintTab = opened
                        if (settingsStore.rememberPosition) {
                            recentFilesStore.getRecentFiles().find { it.uriString == uri.toString() }?.let {
                                opened.cursorOffset = (it.cursor ?: 0).coerceIn(0, opened.document.getUtf16Length())
                                opened.viewport = it.viewport
                                opened.scrollX = it.scrollX
                            }
                        }
                        tabManager.addTab(opened, makeActive = activate)
                        manager.opened(opened)
                        externalHintTab = null
                        // Binding already applied the mode and scheduled the first-use hint.
                        if (activate && opened.editable) focusForInput(editorView)
                        if (settingsStore.rememberRecents) recentFilesStore.addRecent(uri, opened.title)
                    }
                } finally { applyingOpen = false }
            }.onFailure { error ->
                if (error is java.util.concurrent.RejectedExecutionException && manager.retryReopen(uri)) {
                    return@submit
                }
                if (requestPermission && uri.scheme == "file" && error.message.orEmpty().contains("Permission denied", true)) {
                    checkStoragePermission { openUriInTab(uri, external, flags, requestPermission = false) }
                } else if (!manager.failed(uri)) fileError("open", error)
            }
            manager.finishReopen(uri)
        }
    }

    private var sourceDialog: Dialog? = null

    private fun showSourceConflict(tab: Tab, state: SourceState, copy: () -> Unit, overwrite: () -> Unit) {
        if (isFinishing || isDestroyed) return
        tab.sourceMissing = state.missing
        if (state.protected) {
            lockTab(tab)
            feedback.accessLost(tab)
            if (tab === tabManager.activeTab) editorView.isEditable = false
            updateTabsUI()
        }
        if (tab === tabManager.activeTab) captureEditorState(tab)
        draftStore.saveDraft(tab, tabManager.tabs.indexOf(tab), tab === tabManager.activeTab)
        sourceDialog?.dismiss()
        val dialog = Dialog(this)
        sourceDialog = dialog
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = layoutInflater.inflate(R.layout.dialog_confirm_close, null)
        dialog.setContentView(view)
        dialog.window?.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
        dialog.window?.setDimAmount(0.5f)
        val title = view.findViewById<TextView>(R.id.tvConfirmTitle)
        val message = view.findViewById<TextView>(R.id.tvConfirmMessage)
        when {
            state.missing -> {
                title.text = getString(R.string.file_not_found)
                message.text = getString(R.string.missing_file_new_location, tab.title)
            }
            state.protected -> {
                title.text = getString(R.string.save_copy_question)
                message.text = getString(R.string.original_unwritable, tab.title)
            }
            else -> {
                title.text = getString(R.string.external_changes)
                message.text = getString(R.string.overwrite_warning, tab.title)
            }
        }
        view.findViewById<Button>(R.id.btnConfirmPrimary).apply {
            setText(if (state.missing) R.string.menu_save_as else R.string.save_copy)
            setOnClickListener { dialog.dismiss(); copy() }
        }
        view.findViewById<Button>(R.id.btnConfirmDiscard).apply {
            text = getString(R.string.overwrite)
            visibility = if (state.missing || state.protected || tab.isReadOnly) View.GONE else View.VISIBLE
            setOnClickListener { dialog.dismiss(); overwrite() }
        }
        view.findViewById<Button>(R.id.btnConfirmCancel).setOnClickListener { dialog.dismiss() }
        dialog.setOnDismissListener { if (sourceDialog === dialog) sourceDialog = null }
        dialog.show()
    }

    private fun saveCompleted(tab: Tab, result: Result<String>, current: Boolean) {
        if (tab === tabManager.activeTab && !isReaderOpen && result.isSuccess) {
            val editable = tab.editable && !tab.isReadOnly
            if (editorView.isEditable != editable) editorView.isEditable = editable
        }
        if (current) {
            if (tab === tabManager.activeTab && !tabLayoutChanged) draftSaveHandler.removeCallbacks(draftSaveRunnable)
            draftStore.deleteDraft(tab.id)
        } else {
            if (tab === tabManager.activeTab) captureEditorState(tab)
            draftStore.saveDraft(tab, restoringOrder[tab.id] ?: tabManager.tabs.indexOf(tab), tab === tabManager.activeTab)
        }
        result.onSuccess { title ->
            if (!tab.document.manualLanguage) tab.document.autoDetectLanguage(title)
            feedback.saved(tab, current)
            if (current) {
                tab.restoredUnsaved = false
                tab.saved = true
                val document = tab.document
                draftSaveHandler.postDelayed({
                    if (!isDestroyed && tab.document === document && tab.saved) {
                        tab.saved = false
                        updateTabsUI()
                    }
                }, 1500)
            }
            fileInfo?.refreshSource()
            if (settingsStore.rememberRecents) recentFilesStore.addRecent(requireNotNull(tab.uri), title)
            updateTabsUI()
            updateStatusUI()
        }
    }

    private fun newDraft() {
        if (isFindBarOpen) hideFindBar()
        if (gotoLineBar.isVisible) hideGotoLineBar()
        val draft = tabManager.createNewTab()
        if (restoring) provisionalDrafts.add(draft.id)
        focusForInput(editorView)
    }

    // A popup may still own window focus when its action requests the keyboard.
    private var pendingInput: View? = null

    private fun focusForInput(view: View) {
        if (view === editorView && tabDropdownOverlay.isVisible) return
        if (!view.requestFocus()) return
        pendingInput = view
        view.postOnAnimation { showPendingKeyboard() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) pendingInput?.postOnAnimation { showPendingKeyboard() }
    }

    private fun showPendingKeyboard() {
        val view = pendingInput ?: return
        if (!hasWindowFocus()) return
        pendingInput = null
        if (view.isShown && view.isFocused && view.onCheckIsTextEditor()) {
            WindowCompat.getInsetsController(window, view).show(WindowInsetsCompat.Type.ime())
        }
    }

    private fun closeTab(tab: Tab) {
        if (tab === tabManager.activeTab) captureEditorState(tab)
        if (tab.uri != null && !tab.isModified) {
            if (settingsStore.rememberPosition && settingsStore.rememberRecents) recentFilesStore.remember(tab)
            manager.closed(tab)
        }
        provisionalDrafts.remove(tab.id)
        tabManager.forceCloseTab(tab)
        if (tabManager.tabs.isEmpty()) {
            if (tabDropdownOverlay.isVisible) hideTabSwitcher()
            newDraft()
        }
        updateDropdownUI()
        updateHeaderUI()
    }

    fun requestCloseTab(tab: Tab, done: () -> Unit = {}) {
        fun complete() {
            closeTab(tab)
            done()
        }
        if (tabManager.checkCloseAction(tab) is CloseAction.CloseSilently) {
            complete()
            return
        }
        showConfirmCloseDialog(tab,
            onSave = { saves.request(tab, saveAs = tab.isReadOnly || tab.sourceMissing) { complete() } },
            onDiscard = { complete() })
    }

    fun showConfirmCloseDialog(
        tab: Tab,
        onSave: () -> Unit,
        onDiscard: () -> Unit,
        onCancel: (() -> Unit)? = null,
        reopening: Boolean = false
    ) {
        val document = tab.document
        val version = document.fileVersion()
        val source = tab.uri
        fun stillCurrent() = tab.document === document && document.isValid &&
            tab.uri == source && document.fileVersion() == version && tabManager.tabs.any { it === tab }

        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = layoutInflater.inflate(R.layout.dialog_confirm_close, null)
        dialog.setContentView(view)
        dialog.window?.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
        dialog.window?.setDimAmount(0.5f)

        val tvTitle = view.findViewById<TextView>(R.id.tvConfirmTitle)
        val tvMsg = view.findViewById<TextView>(R.id.tvConfirmMessage)
        val btnPrimary = view.findViewById<Button>(R.id.btnConfirmPrimary)
        val btnDiscard = view.findViewById<Button>(R.id.btnConfirmDiscard)
        val btnCancel = view.findViewById<Button>(R.id.btnConfirmCancel)

        if (tab.uri == null) {
            tvTitle.text = getString(R.string.save_draft_question)
            tvMsg.text = getString(R.string.draft_destination)
            btnPrimary.text = getString(R.string.menu_save_as)
        } else if (tab.sourceMissing) {
            tvTitle.text = getString(R.string.file_not_found)
            tvMsg.text = getString(R.string.new_location, tab.title)
            btnPrimary.text = getString(R.string.menu_save_as)
        } else if (tab.isReadOnly) {
            tvTitle.text = getString(R.string.save_copy_question)
            tvMsg.text = getString(R.string.original_unwritable, tab.title)
            btnPrimary.text = getString(R.string.save_copy)
        } else {
            tvTitle.text = getString(R.string.save_changes)
            tvMsg.text = getString(R.string.unsaved_file_named, tab.title)
            btnPrimary.text = getString(R.string.menu_save)
        }

        if (reopening) {
            tvTitle.text = getString(R.string.reopen_question, tab.title)
            btnDiscard.text = getString(R.string.discard_reopen)
            if (!tab.isReadOnly && !tab.sourceMissing) {
                btnPrimary.text = getString(R.string.save_reopen)
                tvMsg.text = getString(R.string.reopen_save_prompt)
            } else {
                tvMsg.text = getString(R.string.reopen_copy_prompt)
            }
        }

        btnPrimary.setOnClickListener {
            dialog.dismiss()
            if (stillCurrent()) onSave()
        }
        btnDiscard.setOnClickListener {
            dialog.dismiss()
            if (stillCurrent()) onDiscard()
        }
        btnCancel.setOnClickListener {
            dialog.dismiss()
            onCancel?.invoke()
        }
        showPrompt(dialog)
    }

    fun toggleTabSwitcher() {
        if (tabDropdownOverlay.isVisible) {
            hideTabSwitcher()
        } else {
            showTabSwitcher()
        }
    }

    fun showTabSwitcher() {
        editorView.hideSelectionActionMode()
        dismissModeHint()
        if (isFindBarOpen) hideFindBar()
        if (::gotoLineBar.isInitialized && gotoLineBar.isVisible) hideGotoLineBar()
        pendingInput = null
        mainEditorContainer.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        tabDropdownOverlay.visibility = View.VISIBLE
        manager.show()
        updateHeaderUI()
    }

    fun hideTabSwitcher() {
        manager.hide()
        mainEditorContainer.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        tabDropdownOverlay.visibility = View.GONE
        updateHeaderUI()
    }

    private fun updateDropdownUI() {
        if (::manager.isInitialized) manager.refresh()
    }

    internal fun openSettings() = startActivity(feedback.settingsIntent())

    internal fun retryRecovery(tab: Tab) {
        if (tab !== tabManager.activeTab) return
        captureEditorState(tab)
        draftStore.saveDraft(tab, restoringOrder[tab.id] ?: tabManager.activeTabIndex, true, retry = true)
    }

    private fun saveCurrentTabState() {
        draftSaveHandler.removeCallbacks(draftSaveRunnable)
        val current = tabManager.activeTab ?: return
        captureEditorState(current)
        draftStore.saveDraft(current, restoringOrder[current.id] ?: tabManager.activeTabIndex, true)
    }

    private fun bindActiveTab(tab: Tab?) {
        statusPopup?.dismiss()
        normalizeDialog?.dismiss()
        currentBottomSheet?.dismiss()
        if (::gotoLineBar.isInitialized && gotoLineBar.isVisible) hideGotoLineBar()
        pendingInput = null
        overflow?.dismiss()
        dismissModeHint()
        findViewById<View>(R.id.editorZoomReset).visibility = View.GONE
        if (tab == null) {
            editorView.document = null
            updateHeaderUI()
            updateStatusUI()
            return
        }

        editorView.csvFile = tab.title.endsWith(".csv", ignoreCase = true)
        editorView.document = tab.document
        editorView.isEditable = tab.editable && !tab.isReadOnly
        editorView.bindPosition(tab.selectionAnchor ?: tab.cursorOffset, tab.cursorOffset,
            tab.viewport, tab.scrollX, tab.scrollY)

        updateHeaderUI()
        updateStatusUI()
        editorView.invalidate()
        scheduleModeHint(tab, external = tab === externalHintTab)
    }

    fun updateTabsUI() {
        updateHeaderUI()
        updateDropdownUI()
    }

    fun updateHeaderUI() {
        if (::replacementUndo.isInitialized) replacementUndo.validate()
        val current = tabManager.activeTab
        val tabs = tabManager.tabs
        val index = tabManager.activeTabIndex
        val next = if (tabs.size > 1) tabs[(index + 1) % tabs.size] else null
        val previous = if (tabs.size > 1) tabs[(index + tabs.size - 1) % tabs.size] else null
        headerTabArea.bind(current, previous, next, settingsStore.tabStripEnabled)
        tvActiveTitle.text = current?.title ?: "No open files"
        tvTabCountChip.text = tabs.size.toString()
        chipTabList.contentDescription = if (tabs.size == 1) "1 open tab, show tabs" else "${tabs.size} open tabs, show tabs"
        chipTabList.isSelected = tabDropdownOverlay.isVisible
        btnModeToggleView.visibility = if (current == null) View.GONE else View.VISIBLE
        if (current == null) {
            keyDock.show(false)
            dotActiveModified.visibility = View.GONE
            return
        }
        if (isFindBarOpen) {
            if (!editorView.canEdit && isReplaceModeExpanded) setReplaceExpanded(false)
            updateSearchActions()
        }
        if (current.isReadOnly && modeHint?.isFocusable != true) dismissModeHint()
        dotActiveModified.showIndicator(current)
        btnCloseActiveTab.contentDescription = "Close ${current.title}"
        btnModeToggleView.setImageResource(when {
            current.isReadOnly -> R.drawable.ic_lock
            editorView.isEditable -> R.drawable.ic_mode_view
            else -> R.drawable.ic_mode_edit
        })
        btnModeToggleView.setColorFilter(if (current.isReadOnly) editorView.theme.textSecondary else editorView.theme.accent)
        btnModeToggleView.contentDescription = when {
            current.isReadOnly -> "Read-only, show details"
            editorView.isEditable -> "Edit mode, switch to View"
            else -> "View mode, switch to Edit"
        }
        updateExtraKeyRowVisibility()
    }

    private fun showLockDetails() {
        dismissModeHint()
        val palette = editorView.theme
        val message = TextView(this).apply {
            text = getString(R.string.read_only_copy_hint)
            setTextColor(palette.textPrimary)
            setPadding(dpToPx(16), dpToPx(12), dpToPx(16), dpToPx(12))
        }
        PopupWindow(message, minOf(dpToPx(288), headerTabArea.rootView.width),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            elevation = dpToPx(6).toFloat()
            isOutsideTouchable = true
            setBackgroundDrawable(raisedSurface(12))
            modeHint = this
            setOnDismissListener { if (modeHint === this) modeHint = null }
            showAsDropDown(btnModeToggleView, 0, 0, android.view.Gravity.END)
        }
    }

    private fun updateTitleUI() {
        updateHeaderUI()
    }

    private fun updateModeToggleUI() {
        updateHeaderUI()
    }

    fun switchToEditMode(showKeyboard: Boolean = true) {
        dismissModeHint()
        val current = tabManager.activeTab
        if (current != null && current.isReadOnly) {
            Toast.makeText(this, "File is read-only", Toast.LENGTH_SHORT).show()
            return
        }
        // View mode may have kept focus while Android detached the input connection.
        val reconnect = editorView.isFocused && !editorView.isEditable
        editorView.isEditable = true
        if (reconnect) editorView.restartInputIfEditable()
        current?.editable = editorView.isEditable
        scheduleDebouncedDraftSave()
        if (showKeyboard) focusForInput(editorView) else editorView.requestFocus()
        updateHeaderUI()
    }

    fun switchToViewMode() {
        editorView.isEditable = false
        tabManager.activeTab?.editable = false
        scheduleDebouncedDraftSave()
        editorView.hideKeyboard()
        updateHeaderUI()
        dismissModeHint()
    }

    fun saveActiveTabOrSaveAs(saveAs: Boolean = false) {
        tabManager.activeTab?.let { saves.request(it, saveAs) }
    }

    private fun updateKeyboardSpace(root: View) {
        if (!::keyDock.isInitialized || !::statusBar.isInitialized) return
        val room = root.height - root.paddingTop - root.paddingBottom
        val compact = isImeVisible && room > 0 && room < dpToPx(176)
        keyDock.useCompactLayout(compact)
        findViewById<View>(R.id.topBar).visibility = if (compact) View.GONE else View.VISIBLE
        statusBar.visibility = if (settingsStore.showStatusBar && (!compact || room >= dpToPx(128)))
            View.VISIBLE else View.GONE
    }

    private fun updateExtraKeyRowVisibility() {
        val current = tabManager.activeTab
        val dockedBarOpen = (isFindBarOpen || (::gotoLineBar.isInitialized && gotoLineBar.isVisible))
        val shouldShow = isImeVisible && editorView.isEditable && (current?.isReadOnly != true) && !dockedBarOpen
        keyDock.show(shouldShow && current != null && !isReaderOpen)
    }

    private fun updateStatusUI() {
        val selection = editorView.selectionManager
        val (line, col) = editorView.validDocument?.offsetToLineCol(selection.cursorOffset) ?: (0 to 0)
        updateStatusUI(line, col, selection.length)
    }

    private fun updateStatusUI(line: Int, col: Int, selectionLen: Int) {
        val current = tabManager.activeTab
        if (current == null || !current.document.isValid) {
            positionWorker.cancel()
            tvStatusPos.text = getString(R.string.initial_position)
            tvStatusEncoding.text = getString(R.string.utf_8)
            tvStatusLineEnding.text = getString(R.string.lf)
            tvStatusLanguage.text = getString(R.string.plain_text_status)
            return
        }
        val doc = current.document

        val encoding = doc.getEncoding()
        updatePositionUI(line, col, selectionLen)
        tvStatusEncoding.text = encoding
        tvStatusLineEnding.text = doc.endingLabel
        tvStatusLineEnding.setTextColor(if (doc.mixedEndings) editorView.theme.warning else editorView.theme.textSecondary)
        tvStatusLanguage.text = doc.getLanguage()
    }

    private fun updatePositionUI(line: Int, col: Int, selectionLen: Int) {
        positionWorker.cancel()
        val doc = editorView.validDocument ?: return
        val selection = editorView.selectionManager
        val start = selection.start
        val end = selection.end
        fun show(range: Pair<Int, Int>) {
            val (lines, chars) = range
            tvStatusPos.text = if (start == end) {
                "Ln ${lines + 1}, Col ${chars + 1}"
            } else {
                val charLabel = if (chars == 1) "char" else "chars"
                val lineLabel = if (lines == 1) "line" else "lines"
                "$chars $charLabel · $lines $lineLabel"
            }
        }
        val units = if (selectionLen > 0) selectionLen else col
        if (units <= 1024) {
            show(doc.displayRange(start, end))
            return
        }
        val revision = doc.getRevision()
        tvStatusPos.text = if (selectionLen > 0) "…" else "Ln ${line + 1}, Col …"
        positionWorker.submit({ doc.displayRange(start, end) }) { result ->
            if (editorView.validDocument === doc && doc.getRevision() == revision &&
                selection.start == start && selection.end == end
            ) result.onSuccess(::show)
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::editorView.isInitialized) return
        overflow?.dismiss()
        dismissModeHint()
        applyEditorPalette()
        updateHeaderUI()
        refreshReader()
    }

    private fun applyBarContrast(palette: EditorTheme) {
        findViewById<View>(R.id.rootLayout).setBackgroundColor(palette.surface)
        val light = palette == EditorTheme.LIGHT
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    private fun applyEditorPalette() {
        val palette = EditorTheme.resolve(this, settingsStore.theme, settingsStore.systemDarkAmoled)
        findViewById<Button>(R.id.returnToPosition).apply {
            setTextColor(palette.onAccent)
            backgroundTintList = android.content.res.ColorStateList.valueOf(palette.accent)
        }
        findViewById<TextView>(R.id.editorZoomReset).apply {
            setTextColor(palette.accent)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(palette.surfacePopup)
                setStroke(1, palette.outline)
                cornerRadius = 24f * resources.displayMetrics.density
            }
        }
        editorView.theme = palette
        keyDock.applyPalette(palette)
        feedback.applyPalette(palette)
        gotoController.applyPalette(palette)
        findReplaceBar.applyPalette(palette)
        results.applyPalette()
        if (!isReaderOpen) applyBarContrast(palette)
        findViewById<View>(R.id.topBar).setBackgroundColor(palette.surface)
        statusBar.setBackgroundColor(palette.surface)
        for (id in intArrayOf(R.id.positionDivider, R.id.tabWidthDivider, R.id.encodingDivider,
            R.id.endingDivider, R.id.keyDivider)) {
            findViewById<View>(id).setBackgroundColor(palette.outline)
        }
        headerTabArea.applyPalette(palette)
        tvTabCountChip.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dpToPx(5).toFloat()
            setStroke(dpToPx(1), palette.textSecondary)
        }
        tvActiveTitle.setTextColor(palette.textPrimary)
        tvTabCountChip.setTextColor(palette.textPrimary)
        btnMore.setColorFilter(palette.textPrimary)
        btnCloseActiveTab.setColorFilter(palette.textSecondary)
        for (label in listOf(tvSecondTitle, statusTabWidth, tvStatusPos, tvStatusEncoding, tvStatusLineEnding, tvStatusLanguage)) {
            label.setTextColor(palette.textSecondary)
        }
        if (tvStatusLineEnding.text == "Mixed") tvStatusLineEnding.setTextColor(palette.warning)
        dotActiveModified.setTextColor(palette.modified)
        dotSecondModified.setTextColor(palette.modified)
    }

    fun applySettings() {
        if (!::settingsStore.isInitialized) return
        editorView.showLineNumbers = settingsStore.showLineNumbers
        updateKeyboardSpace(findViewById(R.id.rootLayout))
        editorView.wordWrap = settingsStore.wordWrap
        editorView.highlightCurrentLine = settingsStore.highlightCurrentLine
        editorView.showWhitespace = settingsStore.showWhitespace
        editorView.indentGuides = settingsStore.indentGuides
        editorView.highlightTrailingSpaces = settingsStore.highlightTrailingSpaces
        editorView.wrappedLines = settingsStore.wrappedLines
        editorView.navigation.configure(settingsStore.edgeScrubber, settingsStore.scrubberLeft)
        editorView.fontSizeSp = settingsStore.fontSizeSp
        editorView.fontFamily = settingsStore.fontFamily
        editorView.tabWidth = settingsStore.tabWidth
        statusTabWidth.text = getString(R.string.status_tab_width, editorView.tabWidth)
        statusTabWidth.contentDescription = "${getString(R.string.tab_width)}, ${editorView.tabWidth}"
        editorView.smartTab = settingsStore.smartTab
        editorView.smartBackspace = settingsStore.smartBackspace
        editorView.autoIndent = settingsStore.autoIndent
        editorView.continueLists = settingsStore.continueLists
        editorView.closeBrackets = settingsStore.closeBrackets
        editorView.closeQuotes = settingsStore.closeQuotes
        editorView.smartLists = settingsStore.smartLists
        editorView.outdentBlank = settingsStore.outdentBlank
        editorView.alignContinuation = settingsStore.alignContinuation
        editorView.deletePairs = settingsStore.deletePairs
        editorView.surroundSelection = settingsStore.surroundSelection
        editorView.alignClosing = settingsStore.alignClosing
        editorView.useSpacesForTab = settingsStore.useSpacesForTab
        applyEditorPalette()
        refreshReader()

        keyDock.configure(settingsStore)
        updateExtraKeyRowVisibility()

        if (settingsStore.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        if (android.os.Build.VERSION.SDK_INT < 30) {
            @Suppress("DEPRECATION")
            val flag = WindowManager.LayoutParams.FLAG_FULLSCREEN
            window.setFlags(if (settingsStore.fullscreenMode) flag else 0, flag)
        }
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

    internal fun applyEditorInsets(view: View, insets: WindowInsetsCompat): WindowInsetsCompat {
        val imeInsets = insets.getInsets(WindowInsetsCompat.Type.ime())
        val sysInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        val gestures = insets.getInsets(WindowInsetsCompat.Type.systemGestures())
        editorView.navigation.insets(gestures.left - sysInsets.left, gestures.right - sysInsets.right)
        isImeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
        updateExtraKeyRowVisibility()

        view.setPadding(
            sysInsets.left,
            sysInsets.top,
            sysInsets.right,
            max(sysInsets.bottom, imeInsets.bottom)
        )
        updateKeyboardSpace(view)
        return insets
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    internal fun showFileInfo(tab: Tab) {
        if (!tab.document.isValid || fileInfo != null) return
        val doc = tab.document
        val inEditor = editorView.validDocument === doc && tabDropdownOverlay.visibility != View.VISIBLE
        val keyboard = inEditor && isImeVisible && editorView.canEdit
        val anchor = if (inEditor) editorView.viewportAnchor() else null
        val revision = doc.getRevision()
        val sheet = FileInfoSheet(this, tab, infoWorker)
        fileInfo = sheet
        currentBottomSheet = sheet.dialog
        sheet.show {
            if (currentBottomSheet === sheet.dialog) currentBottomSheet = null
            fileInfo = null
            if (inEditor && !isFinishing && !isDestroyed && editorView.validDocument === doc &&
                tabDropdownOverlay.visibility != View.VISIBLE && doc.getRevision() == revision
            ) {
                if (keyboard && editorView.canEdit) focusForInput(editorView)
                anchor?.let(editorView::restoreViewport)
            }
        }
    }

    private fun showTabWidthPopup() {
        val options = layoutInflater.inflate(R.layout.sheet_tab_width, null) as LinearLayout
        for (width in tabWidths) {
            val row = layoutInflater.inflate(R.layout.item_sheet_pick, options, false)
            row.layoutParams.height = dpToPx(48)
            row.isSelected = width == settingsStore.tabWidth
            row.findViewById<TextView>(R.id.tvOptionTitle).text = getString(R.string.tab_width_spaces, width)
            row.findViewById<View>(R.id.ivOptionCheck).isVisible = row.isSelected
            row.setOnClickListener {
                statusPopup?.dismiss()
                if (width != settingsStore.tabWidth) settingsStore.tabWidth = width
            }
            options.addView(row)
        }
        showStatusPopup(statusTabWidth, options, 168)
    }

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
        tvLine.text = doc.endingLabel
        if (doc.mixedEndings) tvLine.setTextColor(editorView.theme.warning)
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

        val apply = view.findViewById<Button>(R.id.btnApplyEncoding)
        val current = doc.getEncoding()
        var chosen = current
        var reopen = activeTab.uri != null
        btnSegReopen.visibility = if (reopen) View.VISIBLE else View.GONE
        btnSegConvert.isEnabled = editorView.canEdit
        btnSegConvert.alpha = if (editorView.canEdit) 1f else 0.45f

        fun render() {
            btnSegReopen.setBackgroundResource(if (reopen) R.drawable.bg_seg_left_active else android.R.color.transparent)
            btnSegConvert.setBackgroundResource(if (reopen) android.R.color.transparent else R.drawable.bg_seg_right_active)
            val hint = when {
                reopen -> R.string.encoding_reopen
                !editorView.canEdit -> R.string.encoding_read_only
                else -> R.string.encoding_convert
            }
            tvHelper.text = getString(R.string.encoding_help, current, getString(hint))
            encodingOptions.forEach { (name, row, check) ->
                view.findViewById<View>(row).isSelected = name == chosen
                view.findViewById<View>(check).visibility = if (name == chosen) View.VISIBLE else View.GONE
            }
            val label = chosen.replace("UTF-16", "UTF-16 ")
            apply.text = getString(if (reopen) R.string.reopen_with_label else R.string.convert_to_label, label)
            apply.isEnabled = reopen || (editorView.canEdit && chosen != current)
            apply.alpha = if (apply.isEnabled) 1f else 0.6f
            apply.setTextColor(getColor(if (apply.isEnabled) R.color.on_accent else R.color.text_secondary))
            btnSegReopen.setTextColor(getColor(if (reopen) R.color.accent else R.color.text_secondary))
            btnSegConvert.setTextColor(getColor(if (reopen) R.color.text_secondary else R.color.accent))
        }
        btnSegReopen.setOnClickListener { reopen = true; render() }
        btnSegConvert.setOnClickListener { reopen = false; render() }
        encodingOptions.forEach { (name, row, _) ->
            view.findViewById<View>(row).setOnClickListener { chosen = name; render() }
        }
        render()
        apply.setOnClickListener {
            if (editorView.validDocument !== doc || tabManager.activeTab !== activeTab) return@setOnClickListener
            dialog.dismiss()
            if (reopen) requestReload(activeTab, chosen)
            else if (editorView.canEdit && chosen != current) convertEncoding(doc, chosen)
        }

        currentBottomSheet = dialog
        dialog.setOnDismissListener { if (currentBottomSheet == dialog) currentBottomSheet = null }
        dialog.show()
    }

    private val reloading = mutableSetOf<String>()
    private var reloadError: Dialog? = null

    internal fun requestReload(tab: Tab, encoding: String? = null) {
        if (tab.uri == null || !tab.document.isValid || tabManager.tabs.none { it === tab }) return
        if (tab.id in reloading || saves.pendingFor(tab)) {
            Toast.makeText(this, "A file operation is already in progress", Toast.LENGTH_SHORT).show()
            return
        }
        if (!tab.isModified) {
            stageReload(tab, encoding)
            return
        }
        showConfirmCloseDialog(tab,
            onSave = {
                if (tab.isReadOnly || tab.sourceMissing) {
                    saves.request(tab, saveAs = true, requireCopy = true)
                } else {
                    saves.request(tab, reopen = true) { stageReload(tab, encoding) }
                }
            },
            onDiscard = { stageReload(tab, encoding) },
            reopening = true
        )
    }

    private fun stageReload(tab: Tab, encoding: String?) {
        val uri = tab.uri ?: return
        if (saves.pendingFor(tab) || !reloading.add(tab.id)) return
        val old = tab.document
        val version = old.fileVersion()
        val source = tab.sourceVersion
        val discarding = tab.isModified
        val wasReadOnly = tab.isReadOnly || old.isReadOnly()
        val app = applicationContext
        fun current() = tab.document === old && old.isValid && tab.uri == uri &&
            tabManager.tabs.any { it === tab } && tab.sourceVersion == source &&
            old.fileVersion() == version && !saves.pendingFor(tab)

        fileTasks.submit(discard = { it.first.close() }, work = {
            val staged = DocumentFiles.stageReload(app, uri, encoding, wasReadOnly)
            try {
                Triple(staged.first, staged.second, old.sameText(staged.first))
            } catch (error: Exception) {
                staged.first.close()
                throw error
            }
        }) { result ->
            reloading.remove(tab.id)
            val active = tabManager.activeTab === tab
            if (!current() || (active && isReaderOpen)) {
                result.getOrNull()?.first?.close()
                return@submit
            }
            val staged = result.getOrNull()
            if (staged == null || (!wasReadOnly && (tab.isReadOnly || old.isReadOnly()))) {
                staged?.first?.close()
                val error = result.exceptionOrNull()
                if (error is SecurityException) {
                    lockTab(tab)
                    feedback.accessLost(tab)
                    if (active) editorView.isEditable = false
                    updateTabsUI()
                }
                if (active) captureEditorState(tab)
                draftStore.saveDraft(tab, tabManager.tabs.indexOf(tab), active)
                showReloadError(tab, error?.message) {
                    if (current()) stageReload(tab, encoding)
                    else if (tab.document === old && old.isValid && tab.uri == uri) requestReload(tab, encoding)
                }
                return@submit
            }

            val (replacement, state, identical) = staged
            if (identical) replacement.restoreBookmarks(old.bookmarks())
            if (old.manualLanguage) replacement.setLanguage(old.getLanguage().replace(" / ", "/"))
            else replacement.autoDetectLanguage(tab.title)
            if (active) captureEditorState(tab)
            tab.sourceVersion = state.version
            tab.sourceMissing = false
            feedback.clear(tab)
            tab.saved = false
            tab.restoredUnsaved = false
            tab.document = replacement
            tab.isReadOnly = replacement.isReadOnly()
            tab.editable = tab.editable && !tab.isReadOnly
            if (active) {
                bindActiveTab(tab)
                captureEditorState(tab)
                if (isFindBarOpen) requestSearch(currentSearch(), null, selectFirst = false)
            }
            fileInfo?.refresh()
            old.close()
            // Invalidate any publication of the discarded generation before queuing its replacement.
            if (discarding) draftStore.deleteDraft(tab.id)
            draftStore.saveDraft(tab, tabManager.tabs.indexOf(tab), active)
            updateTabsUI()
        }
    }

    private fun showReloadError(tab: Tab, reason: String?, retry: () -> Unit) {
        if (isFinishing || isDestroyed) return
        reloadError?.dismiss()
        val dialog = Dialog(this)
        reloadError = dialog
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = layoutInflater.inflate(R.layout.dialog_confirm_close, null)
        dialog.setContentView(view)
        dialog.window?.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
        view.findViewById<TextView>(R.id.tvConfirmTitle).text = getString(R.string.reopen_failed, tab.title)
        view.findViewById<TextView>(R.id.tvConfirmMessage).text =
            getString(R.string.reopen_preserved, reason ?: getString(R.string.access_changed))
        view.findViewById<Button>(R.id.btnConfirmPrimary).apply {
            text = getString(R.string.feedback_retry)
            setOnClickListener { dialog.dismiss(); retry() }
        }
        view.findViewById<Button>(R.id.btnConfirmDiscard).visibility = View.GONE
        view.findViewById<Button>(R.id.btnConfirmCancel).setOnClickListener { dialog.dismiss() }
        dialog.setOnDismissListener { if (reloadError === dialog) reloadError = null }
        dialog.show()
    }

    fun showLineEndingDialog() {
        showLineEndingSheet()
    }

    private fun convertEncoding(doc: DocumentWrapper, chosen: String) {
        val version = doc.fileVersion()
        fun apply() {
            if (editorView.validDocument !== doc || !editorView.canEdit || doc.fileVersion() != version) return
            if (!doc.setEncoding(chosen)) return
            scheduleDebouncedDraftSave()
            updateStatusUI()
            updateHeaderUI()
        }
        if (chosen != "Windows-1252") return apply()
        fileTasks.submit(work = { doc.fitsWindows1252() }) { result ->
            if (editorView.validDocument !== doc || doc.fileVersion() != version) return@submit
            if (result.getOrNull() == true) apply()
            else Toast.makeText(this, "Cannot convert to Windows-1252. Encoding unchanged.", Toast.LENGTH_LONG).show()
        }
    }

    internal var statusPopup: PopupWindow? = null
        private set
    internal var normalizeDialog: android.app.AlertDialog? = null
        private set

    fun showLineEndingSheet() {
        val doc = editorView.validDocument ?: return
        val version = doc.fileVersion()
        val mixed = doc.mixedEndings
        val anchor = if (tvStatusLineEnding.isShown) tvStatusLineEnding else if (statusBar.isShown) statusBar else editorView
        val view = layoutInflater.inflate(R.layout.sheet_line_ending, null)
        view.findViewById<TextView>(R.id.endingTitle).text =
            if (mixed) "Mixed endings · Choosing a format will normalize every line." else "Line ending"
        fun current() = editorView.validDocument === doc && editorView.canEdit && doc.fileVersion() == version
        fun choose(ending: String) {
            statusPopup?.dismiss()
            if (!current() || (!mixed && ending == doc.endingLabel)) return
            if (!mixed) return normalize(doc, version, ending)
            normalizeDialog = android.app.AlertDialog.Builder(this)
                .setTitle("Normalize to $ending?")
                .setMessage("Replace all line endings with $ending. The original file changes only when you save.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Normalize") { _, _ -> if (current()) normalize(doc, version, ending) }
                .setOnDismissListener { normalizeDialog = null }
                .show()
        }
        for ((ending, row, check) in endingOptions) {
            view.findViewById<View>(row).isSelected = ending == doc.endingLabel
            view.findViewById<View>(check).visibility = if (ending == doc.endingLabel) View.VISIBLE else View.GONE
            view.findViewById<View>(row).apply {
                isEnabled = editorView.canEdit
                alpha = if (isEnabled) 1f else 0.5f
                setOnClickListener { choose(ending) }
            }
        }
        showStatusPopup(anchor, view, 276)
    }

    private fun showStatusPopup(anchor: View, view: View, widthDp: Int) {
        val highlight = anchor === tvStatusLineEnding || anchor === statusTabWidth
        statusPopup?.dismiss()
        val width = minOf(dpToPx(widthDp), editorView.width)
        val popup = PopupWindow(view, width, ViewGroup.LayoutParams.WRAP_CONTENT, true)
        statusPopup = popup
        if (anchor === statusTabWidth) popup.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        popup.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
        popup.isOutsideTouchable = true
        val originalBackground = anchor.background
        popup.setOnDismissListener {
            anchor.isActivated = false
            if (highlight) anchor.background = originalBackground
            statusPopup = null
        }
        anchor.isActivated = true
        if (highlight) anchor.setBackgroundColor(editorView.theme.accentBg)
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        popup.showAsDropDown(anchor, 0, -view.measuredHeight - if (anchor === editorView) 0 else anchor.height,
            android.view.Gravity.END)
    }

    private fun normalize(doc: DocumentWrapper, version: DocumentWrapper.FileVersion, ending: String) {
        fileTasks.submit(discard = DocumentWrapper::close, work = {
            val prepared = doc.forkDraft()
            try {
                check(prepared.convertLineEndings(ending))
                prepared
            } catch (error: Exception) {
                prepared.close()
                throw error
            }
        }) { result ->
            val next = result.getOrElse {
                if (editorView.validDocument === doc) Toast.makeText(this, "Could not convert line endings", Toast.LENGTH_LONG).show()
                return@submit
            }
            next.use {
                if (editorView.validDocument !== doc || !editorView.canEdit || doc.fileVersion() != version) return@submit
                val selection = editorView.selectionManager
                val start = doc.offsetToLineCol(selection.start)
                val end = doc.offsetToLineCol(selection.end)
                editorView.currentInputConnection?.finishComposingText()
                if (!doc.publishReplacement(version.revision, next)) return@submit
                selection.setSelection(doc.lineColToOffset(start.first, start.second),
                    doc.lineColToOffset(end.first, end.second), doc.getUtf16Length())
                editorView.onEndingsConverted(version.revision)
            }
        }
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
        val extensions = sortedMapOf(
            "C / C++" to "c cpp cc cxx h hpp",
            "JSON" to "json",
            "JavaScript" to "js mjs cjs ts jsx tsx",
            "Kotlin / Java" to "kt kts java",
            "Markdown" to "md markdown mdown",
            "Plain Text" to "txt",
            "Python" to "py pyw",
            "Rust" to "rs",
            "Shell" to "sh bash zsh",
            "XML / HTML" to "xml html htm svg xhtml",
            "YAML / INI" to "yaml yml ini toml conf properties"
        )
        fun choose(language: String?) {
            if (editorView.validDocument !== doc) return
            if (language == null) doc.autoDetectLanguage(activeTab.title)
            else doc.setLanguage(language.replace(" / ", "/"))
            scheduleDebouncedDraftSave()
            updateStatusUI()
            editorView.invalidate()
            dialog.dismiss()
        }
        fun bind(row: View, language: String?) {
            val label = if (language == null) {
                if (doc.manualLanguage) "Auto-detect" else "Auto-detect · $currentLang"
            } else {
                val suffix = extensions[language].orEmpty().split(" ").joinToString(" ") { ".$it" }
                "$language\n$suffix"
            }
            row.findViewById<TextView>(R.id.tvOptionTitle).text = label
            val checked = if (doc.manualLanguage) language == currentLang else language == null
            row.isSelected = checked
            row.findViewById<View>(R.id.ivOptionCheck).visibility = if (checked) View.VISIBLE else View.GONE
            row.setOnClickListener { choose(language) }
        }
        bind(view.findViewById(R.id.syntaxAuto), null)
        bind(view.findViewById(R.id.syntaxCurrent), currentLang)
        val rv = view.findViewById<RecyclerView>(R.id.rvSyntaxList)
        rv.layoutManager = LinearLayoutManager(this)
        val languages = extensions.keys.filter { it != currentLang }.sortedBy { it.lowercase() }
        var results = languages
        rv.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val row = layoutInflater.inflate(R.layout.item_sheet_pick, parent, false)
                return object : RecyclerView.ViewHolder(row) {}
            }
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) =
                bind(holder.itemView, results[position])
            override fun getItemCount() = results.size
        }
        view.findViewById<EditText>(R.id.syntaxSearch).doAfterTextChanged { text ->
            val query = text.toString().trim().removePrefix(".")
            results = languages.filter { name ->
                name.contains(query, true) || extensions.getValue(name).contains(query, true)
            }
            rv.adapter?.notifyDataSetChanged()
            rv.scrollToPosition(0)
        }
        dialog.setOnShowListener {
            dialog.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        }
        currentBottomSheet = dialog
        dialog.setOnDismissListener { if (currentBottomSheet == dialog) currentBottomSheet = null }
        dialog.show()
    }

    fun showGotoLineDialog() {
        showGotoLineBar()
    }

    private fun showBookmarks() {
        val doc = editorView.validDocument ?: return
        val sheet = BookmarkSheet(this, editorView, doc)
        currentBottomSheet = sheet.dialog
        sheet.dialog.setOnDismissListener {
            if (currentBottomSheet === sheet.dialog) currentBottomSheet = null
        }
        sheet.dialog.show()
    }

    fun showGotoLineBar() {
        dismissModeHint()
        if (isFindBarOpen) hideFindBar()
        val doc = editorView.validDocument ?: return
        if (gotoLineBar.visibility != View.VISIBLE) {
            tabManager.activeTab?.let(::captureEditorState)
            restoreGotoKeyboard = isImeVisible && editorView.canEdit
            gotoLineBar.visibility = View.VISIBLE
            gotoController.begin(doc)
        }
        focusForInput(gotoController.field)
        updateExtraKeyRowVisibility()
    }

    fun hideGotoLineBar() {
        gotoController.cancel()
        gotoLineBar.visibility = View.GONE
        if (restoreGotoKeyboard && isImeVisible && editorView.canEdit) {
            focusForInput(editorView)
        } else {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(gotoController.field.windowToken, 0)
            editorView.requestFocus()
        }
        updateExtraKeyRowVisibility()
    }

    private var overflow: PopupWindow? = null
    internal val lastOverflowPopupView: View? get() = overflow?.contentView

    private fun showOverflowMenu(anchor: View) {
        dismissModeHint()
        overflow?.dismiss()
        val tab = tabManager.activeTab ?: return
        val menu = layoutInflater.inflate(R.layout.popup_overflow_menu, anchor.parent as ViewGroup, false) as ViewGroup
        val palette = editorView.theme
        val width = minOf(dpToPx(336), anchor.rootView.width - dpToPx(16))
        val popup = PopupWindow(menu, width, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(raisedSurface(16))
            elevation = dpToPx(8).toFloat()
            isOutsideTouchable = true
            // A focusable menu handles Back without taking over the editor's IME connection.
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        }
        overflow = popup
        popup.setOnDismissListener { if (overflow === popup) overflow = null }

        fun action(id: Int, visible: Boolean = true, enabled: Boolean = true, run: () -> Unit) {
            val row = menu.findViewById<View>(id)
            row.visibility = if (visible) View.VISIBLE else View.GONE
            row.isEnabled = enabled
            row.alpha = if (enabled) 1f else 0.45f
            if (visible && enabled) row.setOnClickListener {
                if (overflow !== popup || tabManager.activeTab !== tab) return@setOnClickListener
                popup.dismiss()
                run()
            }
        }

        val modified = tab.isModified
        val canSave = !tab.isReadOnly && !tab.sourceMissing && tab.id !in checkingAccess && !tab.saving &&
            (modified || (tab.uri == null && tab.document.getUtf16Length() > 0))
        action(R.id.menuNewTab) { newDraft() }
        action(R.id.menuOpen) { openDocumentLauncher.launch(arrayOf("*/*")) }
        action(R.id.menuSave, enabled = canSave) { saveActiveTabOrSaveAs() }
        action(R.id.menuSaveAs) { saveActiveTabOrSaveAs(saveAs = true) }
        if (tab.isReadOnly) menu.findViewById<TextView>(R.id.tvMenuSaveAsTitle).setText(R.string.save_copy)
        action(R.id.menuFind) { showFindBar() }
        action(R.id.menuReplace, enabled = editorView.canEdit) { showFindBar(expandReplace = true) }
        action(R.id.menuGotoLine) { showGotoLineBar() }
        action(R.id.menuReadMarkdown, visible = isMarkdownEligible(tab.title)) { openMarkdownReader() }
        action(R.id.menuDocumentFormat, visible = !settingsStore.showStatusBar) { showDocumentSheet() }
        action(R.id.menuFileInfo) { showFileInfo(tab) }
        action(R.id.menuReload, visible = tab.uri != null) { requestReload(tab) }
        action(R.id.menuSettings) { openSettings() }

        menu.findViewById<MaterialSwitch>(R.id.menuWordWrap).bindSetting(settingsStore::wordWrap, palette)
        val hardware = resources.configuration.keyboard == Configuration.KEYBOARD_QWERTY
        for (item in menu.descendants) {
            if (item.tag == "divider") item.setBackgroundColor(palette.outline)
            if (item !is TextView) continue
            val shortcut = item.tag == "shortcut"
            if (shortcut && !hardware) item.visibility = View.GONE
            val color = when {
                item.id == R.id.tvMenuSaveTitle && canSave && modified -> palette.accent
                shortcut -> palette.textSecondary
                else -> palette.textPrimary
            }
            item.setTextColor(color)
            item.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(color)
        }
        val gap = dpToPx(4)
        val room = popup.getMaxAvailableHeight(anchor, gap)
        menu.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(room, View.MeasureSpec.AT_MOST))
        popup.height = menu.measuredHeight
        popup.showAsDropDown(anchor, 0, gap, android.view.Gravity.END)
    }

    private fun updateReplacementLabels() {
        val delete = etReplaceQuery.text.isEmpty()
        btnReplaceSingle.text = if (delete) "Delete" else "Replace"
        btnReplaceAll.text = if (delete) "Delete all" else "Replace all"
        btnReplaceSingle.tooltipText = btnReplaceSingle.text
        btnReplaceAll.tooltipText = btnReplaceAll.text
    }

    private fun setReplaceExpanded(expanded: Boolean) {
        if (expanded && !editorView.canEdit) return
        if (!expanded && replacing) requestSearch(currentSearch(), null)
        isReplaceModeExpanded = expanded
        if (!expanded && etReplaceQuery.hasFocus()) etFindQuery.requestFocus()
        replaceRow.visibility = if (expanded) View.VISIBLE else View.GONE
        updateSearchActions()
    }

    fun showFindBar(expandReplace: Boolean = false) {
        if (expandReplace && !editorView.canEdit) return
        editorView.hideSelectionActionMode()
        dismissModeHint()
        if (::gotoLineBar.isInitialized && gotoLineBar.isVisible) hideGotoLineBar()
        if (!isFindBarOpen) {
            val selection = editorView.selectionManager
            val doc = editorView.document
            if (selection.hasSelection && doc != null) {
                frozenSelection = FrozenSelection(doc, doc.getRevision(),
                    DocumentWrapper.Match(selection.minOffset, selection.maxOffset))
                // A large selection is a scope, not a query to copy onto the UI thread.
                if (selection.length <= 4096) {
                    val selected = doc.getTextSlice(selection.minOffset, selection.length)
                    if (!selected.isNullOrEmpty() && '\n' !in selected && '\r' !in selected) {
                        etFindQuery.setText(selected)
                        etFindQuery.selectAll()
                    }
                }
            }
        }
        results.compact()
        isFindBarOpen = true
        findReplaceBar.visibility = View.VISIBLE
        setReplaceExpanded(expandReplace)
        focusForInput(if (expandReplace) etReplaceQuery else etFindQuery)

        updateExtraKeyRowVisibility()
        executeSearch()
    }

    fun hideFindBar() {
        isFindBarOpen = false
        cancelSearch()
        results.reset()
        findReplaceBar.setExpanded(false)
        frozenSelection = null
        withinSelection = false
        findReplaceBar.visibility = View.GONE
        editorView.searchMatches = emptyList()
        editorView.activeSearchMatchIndex = -1
        currentMatches = emptyList()
        currentMatchIndex = -1
        updateExtraKeyRowVisibility()
        editorView.requestFocus()
    }

    private data class SearchKey(
        val tabId: String, val document: DocumentWrapper, val revision: Long, val query: String,
        val matchCase: Boolean, val wholeWord: Boolean, val regex: Boolean,
        val scope: DocumentWrapper.Match?
    )

    private data class SearchOutcome(
        val matches: List<DocumentWrapper.Match> = emptyList(),
        val lines: List<ResultLine> = emptyList(),
        val preview: DocumentWrapper.Preview? = null
    )

    private val navigationLimit = 1_000
    private var moreMatches = false
    private val showSearchProgress = Runnable {
        if (searchPending) tvMatchCount.text = "…"
    }

    private fun updateSearchActions() {
        findReplaceBar.update(editorView.canEdit, isReplaceModeExpanded,
            searchMatchCase, searchWholeWord, searchIsRegex,
            withinSelection.takeIf { it || frozenSelection != null })
        val available = currentMatches.isNotEmpty()
        btnFindPrev.isEnabled = available
        btnFindNext.isEnabled = available
        btnReplaceAll.isEnabled = available && editorView.canEdit
        btnReplaceSingle.isEnabled = btnReplaceAll.isEnabled && currentMatchIndex >= 0
        for (action in listOf(btnFindPrev, btnFindNext, btnReplaceSingle, btnReplaceAll)) {
            action.alpha = if (action.isEnabled) 1f else 0.4f
        }
    }

    private val searchHandler = Handler(Looper.getMainLooper())
    private val searchWorker = LatestTask(searchHandler::post)
    private var searchSnapshot: DocumentWrapper? = null
    private var searchKey: SearchKey? = null
    private var replacing = false
    internal var searchPending = false
        private set

    private fun currentSearch(): SearchKey? {
        if (!isFindBarOpen) return null
        val tab = tabManager.activeTab ?: return null
        val doc = tab.document.takeIf { it.isValid } ?: return null
        val revision = doc.getRevision()
        val frozen = frozenSelection
        if (frozen != null && (doc !== frozen.document || revision != frozen.revision)) {
            frozenSelection = null
            if (doc !== frozen.document) withinSelection = false
        }
        if (withinSelection && frozenSelection == null) return null
        val query = etFindQuery.text.toString().ifEmpty { return null }
        return SearchKey(tab.id, doc, revision, query, searchMatchCase, searchWholeWord, searchIsRegex,
            if (withinSelection) frozenSelection?.range else null)
    }

    internal var replacementDialog: androidx.appcompat.app.AlertDialog? = null
        private set

    private fun cancelSearch() {
        val dialog = replacementDialog
        replacementDialog = null
        dialog?.dismiss()
        if (replacing && isFindBarOpen && !isDestroyed && !isFinishing) {
            Toast.makeText(this, "Search or document changed. Replacement cancelled.", Toast.LENGTH_SHORT).show()
        }
        searchHandler.removeCallbacksAndMessages(null)
        searchWorker.cancel()
        searchSnapshot?.let {
            it.cancelSearch()
            it.close()
        }
        searchSnapshot = null
        searchKey = null
        searchPending = false
        replacing = false
    }

    fun executeSearch() {
        val key = currentSearch()
        if (key != null && key == searchKey) return
        requestSearch(key, null)
    }

    private var advanceFrom: Int? = null

    private fun requestSearch(key: SearchKey?, replacement: String?, selectFirst: Boolean = true) {
        val advance = advanceFrom
        advanceFrom = null
        cancelSearch()
        results.reset()
        currentMatches = emptyList()
        currentMatchIndex = -1
        editorView.searchMatches = emptyList()
        editorView.activeSearchMatchIndex = -1
        tvRegexError.visibility = View.GONE
        findReplaceBar.showError(false)
        tvMatchCount.text = ""
        moreMatches = false
        findViewById<View>(R.id.searchLimit).visibility = View.GONE
        updateSearchActions()
        if (key == null) {
            if (withinSelection && frozenSelection == null) {
                tvRegexError.text = getString(R.string.selection_search_changed)
                tvRegexError.visibility = View.VISIBLE
            }
            return
        }
        searchKey = key
        searchPending = true
        searchHandler.postDelayed(showSearchProgress, 250L)
        replacing = replacement != null
        // Coalesce typing, but dispatch an explicit Replace All immediately.
        searchHandler.postDelayed({
            if (key != currentSearch()) {
                executeSearch()
                return@postDelayed
            }
            val snapshot = key.document.forkDraft()
            searchSnapshot = snapshot
            searchWorker.submit({
                if (replacement == null) {
                    val hits = snapshot.findMatches(key.query, key.matchCase, key.wholeWord,
                        key.regex, navigationLimit + 1, key.scope)
                    SearchOutcome(hits, groupMatches(snapshot, hits.take(navigationLimit)))
                } else {
                    SearchOutcome(preview = snapshot.prepareReplacement(
                        key.query, replacement, key.matchCase, key.wholeWord, key.regex, key.scope
                    ))
                }
            }) { result ->
                searchHandler.removeCallbacks(showSearchProgress)
                searchPending = false
                if (key != currentSearch() || (replacement != null && !canPublish(key, replacement))) {
                    requestSearch(currentSearch(), null)
                    return@submit
                }
                // Keep the private fork alive only while its confirmation owns it.
                val preview = result.getOrNull()?.preview
                if (replacement != null && preview != null && preview.count > 0) {
                    confirmReplacement(key, replacement, snapshot, preview)
                    return@submit
                }
                searchSnapshot = null
                snapshot.close()
                replacing = false
                val (matches, lines) = result.getOrElse { error ->
                    tvRegexError.text = error.message?.substringAfterLast("error: ")?.take(180)
                        ?: "Search failed"
                    tvRegexError.visibility = View.VISIBLE
                    findReplaceBar.showError(key.regex)
                    tvMatchCount.text = ""
                    return@submit
                }
                moreMatches = matches.size > navigationLimit
                if (moreMatches) findViewById<View>(R.id.searchLimit).visibility = View.VISIBLE
                currentMatches = if (moreMatches) matches.take(navigationLimit) else matches
                editorView.searchMatches = currentMatches
                results.bind(key.document, key.revision, lines)
                if (selectFirst && matches.isNotEmpty()) {
                    val next = advance?.let { offset -> currentMatches.indexOfFirst { it.startUtf16 >= offset } }
                    selectMatch(next?.coerceAtLeast(0) ?: 0)
                } else updateMatchCount()
            }
        }, if (replacement == null) 100L else 0L)
    }

    private fun canPublish(key: SearchKey, replacement: String): Boolean {
        val tab = tabManager.activeTab ?: return false
        return !isFinishing && !isDestroyed && isReplaceModeExpanded && tab.editable && !tab.isReadOnly &&
            editorView.canEdit && editorView.validDocument === key.document &&
            key == currentSearch() && replacement == etReplaceQuery.text.toString()
    }

    private fun confirmReplacement(
        key: SearchKey, replacement: String, snapshot: DocumentWrapper, preview: DocumentWrapper.Preview
    ) {
        val deletion = replacement.isEmpty()
        val action = if (deletion) "Delete all" else "Replace all"
        val doc = key.document
        fun position(offset: Int): String {
            val (line, col) = doc.offsetToLineCol(offset)
            return "${line + 1}:${col + 1}"
        }
        fun display(text: String) = if (text.isEmpty()) "(empty)" else
            "“" + text.replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t") + "”"
        val message = buildString {
            appendLine(tabManager.activeTab!!.title)
            appendLine(key.scope?.let { "Selection ${position(it.startUtf16)} – ${position(it.endUtf16)}" }
                ?: "Entire file")
            append(if (preview.count == 1) "1 match" else "${preview.count} matches")
            for (example in preview.examples) {
                append("\n\nLine ${example.line}   ${display(example.before)} → ${display(example.after)}")
            }
            val remaining = preview.count - preview.examples.size
            if (remaining > 0) append("\n\n+ $remaining more " + if (remaining == 1) "match" else "matches")
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("$action?")
            .setMessage(message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(action) { clicked, _ ->
                if (replacementDialog !== clicked || searchSnapshot !== snapshot) return@setPositiveButton
                replacementDialog = null
                replacing = false
                val length = doc.takeIf { it.isValid }?.getUtf16Length() ?: 0
                val applied = canPublish(key, replacement) && doc.publishReplacement(key.revision, snapshot)
                searchSnapshot = null
                snapshot.close()
                if (!applied) {
                    Toast.makeText(this, "Search or document changed. Replacement cancelled.", Toast.LENGTH_SHORT).show()
                    requestSearch(currentSearch(), null)
                    return@setPositiveButton
                }
                resizeScope(doc, doc.getUtf16Length() - length)
                val selection = editorView.selectionManager
                selection.setCursor(selection.minOffset, doc.getUtf16Length())
                editorView.onTextOrSelectionChanged()
                executeSearch()
                offerReplacementUndo(key, preview.count, deletion)
            }.create()
        replacementDialog = dialog
        dialog.setOnDismissListener {
            if (replacementDialog === dialog) {
                replacementDialog = null
                replacing = false
                requestSearch(currentSearch(), null)
            }
        }
        dialog.show()
    }

    private fun offerReplacementUndo(key: SearchKey, count: Int, deletion: Boolean) {
        val doc = key.document
        if (doc.getRevision() == key.revision) return
        val scope = frozenSelection
        replacementUndo.show(count, deletion) {
            val restoreScope = withinSelection && scope != null && frozenSelection === scope
            if (editorView.undo() && restoreScope && key.scope != null) {
                frozenSelection = scope.copy(revision = doc.getRevision(), range = key.scope)
                executeSearch()
            }
        }
    }

    private fun updateMatchCount() {
        val total = when {
            moreMatches -> "1,000+"
            currentMatches.size == navigationLimit -> "1,000"
            else -> currentMatches.size.toString()
        }
        tvMatchCount.text = when {
            currentMatches.isEmpty() -> "No matches"
            currentMatchIndex < 0 -> if (currentMatches.size == 1) "1 match" else "$total matches"
            else -> "${currentMatchIndex + 1} of $total"
        }
        updateSearchActions()
        results.sync(currentMatchIndex)
    }

    fun findNext() = navigateMatch(1)

    fun findPrev() = navigateMatch(-1)

    private fun navigateMatch(step: Int) {
        if (searchKey != currentSearch()) return executeSearch()
        if (currentMatches.isEmpty()) return
        val next = currentMatchIndex + step
        if (currentMatchIndex >= 0 && next !in currentMatches.indices) {
            val message = if (step > 0) "Wrapped to beginning" else "Wrapped to end"
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
        selectMatch(when {
            next < 0 -> currentMatches.lastIndex
            next > currentMatches.lastIndex -> 0
            else -> next
        })
    }

    private fun selectMatch(index: Int) {
        if (searchKey != currentSearch()) return executeSearch()
        if (index !in currentMatches.indices) return
        currentMatchIndex = index
        updateMatchCount()
        editorView.activeSearchMatchIndex = currentMatchIndex
        editorView.scrollToMatch(currentMatches[currentMatchIndex])
    }

    private fun resizeScope(doc: DocumentWrapper, delta: Int) {
        val frozen = frozenSelection ?: return
        if (!withinSelection || frozen.document !== doc) return
        frozenSelection = frozen.copy(revision = doc.getRevision(),
            range = frozen.range.copy(endUtf16 = frozen.range.endUtf16 + delta))
    }

    fun replaceActive() {
        if (searchKey != currentSearch()) return executeSearch()
        val currentTab = tabManager.activeTab ?: return
        if (!editorView.canEdit) {
            Toast.makeText(this, "File is read-only", Toast.LENGTH_SHORT).show()
            return
        }
        if (currentMatches.isEmpty() || currentMatchIndex < 0 || currentMatchIndex >= currentMatches.size) {
            return
        }

        val key = searchKey ?: return
        val activeMatch = currentMatches[currentMatchIndex]
        val query = etFindQuery.text.toString()
        val replacement = etReplaceQuery.text.toString()

        val replaced = try {
            currentTab.document.replaceMatch(
                startUtf16 = activeMatch.startUtf16,
                endUtf16 = activeMatch.endUtf16,
                replacement = replacement,
                query = query,
                matchCase = searchMatchCase,
                isRegex = searchIsRegex
            )
        } catch (error: Exception) {
            tvRegexError.text = error.message?.take(180) ?: "Could not replace this match"
            tvRegexError.visibility = View.VISIBLE
            return
        }

        if (replaced != null) {
            if (key.revision == currentTab.document.getRevision()) return findNext()
            advanceFrom = activeMatch.startUtf16 + replaced.length +
                if (activeMatch.startUtf16 == activeMatch.endUtf16) 1 else 0
            resizeScope(currentTab.document, replaced.length - (activeMatch.endUtf16 - activeMatch.startUtf16))
            editorView.selectionManager.setCursor(
                activeMatch.startUtf16 + replaced.length, currentTab.document.getUtf16Length()
            )
            editorView.onTextOrSelectionChanged()
            updateTitleUI()
            updateStatusUI()
            executeSearch()
            offerReplacementUndo(key, 1, replacement.isEmpty())
        }
    }

    fun replaceAllMatches() {
        if (replacing || !isReplaceModeExpanded || !editorView.canEdit) return
        val key = currentSearch() ?: return
        requestSearch(key, etReplaceQuery.text.toString())
    }

    private fun indentKey(outdent: Boolean) {
        if (!editorView.canEdit) return
        editorView.currentInputConnection?.takeIf { it.hasComposingText }?.finishComposingText()
        if (editorView.changeListLevel(outdent)) return
        if (!outdent && !editorView.selectionManager.hasSelection) editorView.indentSelection()
        else textTools.run(if (outdent) ExtraKeyRow.KeyAction.OUTDENT else ExtraKeyRow.KeyAction.INDENT, isImeVisible)
    }

    private fun editorShortcut(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_TAB && !event.isCtrlPressed && editorView.isFocused && editorView.canEdit) {
            indentKey(event.isShiftPressed)
            return true
        }
        if (!event.isCtrlPressed) return false
        when (event.keyCode) {
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL -> {
                if (event.keyCode == KeyEvent.KEYCODE_DEL) editorView.deleteWordBackward()
                else editorView.deleteWordForward()
                return true
            }
            KeyEvent.KEYCODE_L -> {
                editorView.selectLine()
                return true
            }
            KeyEvent.KEYCODE_C -> {
                if (editorView.copySelection()) {
                    Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
                }
                return true
            }
            KeyEvent.KEYCODE_X -> {
                if (editorView.isEditable && (tabManager.activeTab?.isReadOnly != true) && editorView.cutSelection()) {
                    Toast.makeText(this, "Cut", Toast.LENGTH_SHORT).show()
                }
                return true
            }
            KeyEvent.KEYCODE_V -> {
                if (editorView.isEditable && (tabManager.activeTab?.isReadOnly != true) && editorView.pasteFromClipboard()) {
                    Toast.makeText(this, "Pasted", Toast.LENGTH_SHORT).show()
                }
                return true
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
            else -> return false
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (::manager.isInitialized && tabDropdownOverlay.isVisible) {
            if (event.keyCode == KeyEvent.KEYCODE_ESCAPE && event.action == KeyEvent.ACTION_DOWN) {
                manager.back()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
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
                    if (::gotoLineBar.isInitialized && gotoLineBar.isVisible) {
                        hideGotoLineBar()
                        return true
                    }
                    if (isFindBarOpen) {
                        if (!results.back()) hideFindBar()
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
            if (currentFocus !is EditText && editorShortcut(event)) return true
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
                        newDraft()
                        return true
                    }
                    KeyEvent.KEYCODE_O -> {
                        openDocumentLauncher.launch(arrayOf("*/*"))
                        return true
                    }
                    KeyEvent.KEYCODE_W -> {
                        tabManager.activeTab?.let { requestCloseTab(it) }
                        return true
                    }
                    KeyEvent.KEYCODE_S -> {
                        if (event.repeatCount == 0) saveActiveTabOrSaveAs(saveAs = event.isShiftPressed)
                        return true
                    }
                    KeyEvent.KEYCODE_TAB -> {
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
        pendingInput = null
        overflow?.dismiss()
        dismissModeHint()
        // A paused window can be destroyed without another chance to close its toolbar.
        editorView.hideSelectionActionMode()
        super.onPause()
        flushDrafts()
    }

    override fun onStop() {
        super.onStop()
        flushDrafts()
    }

    override fun onDestroy() {
        editorView.hideSelectionActionMode()
        cancelSearch()
        replacementUndo.dismiss()
        prompts.toList().forEach { it.dismiss() }
        manager.dispose()
        currentBottomSheet?.dismiss()
        fileInfo?.dialog?.dismiss()
        textTools.close()
        infoWorker.close()
        searchWorker.close()
        sourceDialog?.dismiss()
        reloadError?.dismiss()
        fileTasks.close()
        readerRequest++
        statusPopup?.dismiss()
        normalizeDialog?.dismiss()
        gotoController.close()
        positionWorker.close()
        readerNavigation.reset()
        readerWorker.close()
        draftSaveHandler.removeCallbacks(draftSaveRunnable)
        isReaderOpen = false
        readerContentContainer.removeAllViews()
        tabManager.onActiveTabChangedListener = null
        tabManager.onTabsChangedListener = null
        feedback.close()
        super.onDestroy()
        flushDrafts()
        editorView.document = null
        destroyCachedWebViewNow()
        tabManager.closeAllTabs()
    }

    private var externalHintTab: Tab? = null
    private var modeHint: PopupWindow? = null
    internal val modeHintText: CharSequence? get() = (modeHint?.contentView as? TextView)?.text
    private var pendingHint: Runnable? = null

    private fun dismissModeHint() {
        pendingHint?.let { btnModeToggleView.removeCallbacks(it) }
        pendingHint = null
        modeHint?.dismiss()
        modeHint = null
    }

    private fun scheduleModeHint(tab: Tab, external: Boolean) {
        if (tab.isReadOnly || tabDropdownOverlay.isVisible) return
        val edit = external && !editorView.isEditable && !settingsStore.hasShownEditHint
        val reader = isMarkdownEligible(tab.title) && !settingsStore.hasShownMarkdownHint
        if (!edit && !reader) return
        val hint = Runnable {
            pendingHint = null
            if (!btnModeToggleView.isShown || tabManager.activeTab !== tab || tab.isReadOnly ||
                isReaderOpen || isFinishing || isDestroyed) return@Runnable
            val palette = editorView.theme
            val label = TextView(this).apply {
                setText(when {
                    edit && reader -> R.string.hint_edit_reader
                    edit -> R.string.hint_edit
                    else -> R.string.hint_reader
                })
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                setTextColor(palette.textPrimary)
                maxWidth = minOf(dpToPx(300), btnModeToggleView.rootView.width)
                setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8))
            }
            val popup = PopupWindow(label, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            popup.isTouchable = false
            popup.setBackgroundDrawable(raisedSurface(8))
            popup.elevation = dpToPx(4).toFloat()
            popup.showAsDropDown(btnModeToggleView, 0, 0, android.view.Gravity.END)
            modeHint = popup
            if (edit) settingsStore.hasShownEditHint = true
            if (reader) settingsStore.hasShownMarkdownHint = true
            val timeout = if (android.os.Build.VERSION.SDK_INT >= 29) {
                getSystemService(android.view.accessibility.AccessibilityManager::class.java)
                    .getRecommendedTimeoutMillis(3000, android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT)
            } else 3000
            label.postDelayed({ if (modeHint === popup) dismissModeHint() }, timeout.toLong())
        }
        pendingHint = hint
        btnModeToggleView.post(hint)
    }

    private fun raisedSurface(radius: Int) = android.graphics.drawable.GradientDrawable().apply {
        cornerRadius = dpToPx(radius).toFloat()
        setColor(editorView.theme.surfacePopup)
    }

    fun getEffectiveReaderTheme(): EditorTheme {
        val pref = settingsStore.readerTheme
        return when (pref?.lowercase()) {
            "light" -> EditorTheme.LIGHT
            "dark" -> EditorTheme.DARK
            "amoled" -> EditorTheme.AMOLED
            else -> editorView.theme
        }
    }

    fun buildFullHtml(bodyHtml: String, hasMermaid: Boolean, theme: EditorTheme = getEffectiveReaderTheme()): String {
        return xyz.kalalokia.texto.markdown.MarkdownHtmlRenderer.generateHtml(
            bodyHtml = bodyHtml,
            hasMermaid = hasMermaid,
            theme = theme,
            fontSizeSp = settingsStore.readerSize.toFloat(),
            spacing = settingsStore.readerSpacing.multiplier,
            wrap = settingsStore.readerWrap
        )
    }

    fun openMarkdownReader() {
        if (isReaderOpen) return
        dismissModeHint()
        val currentTab = tabManager.activeTab ?: return
        if (!isMarkdownEligible(currentTab.title)) return

        // 5 MB cap check
        val byteLength = currentTab.document.getByteLength()
        if (byteLength > 5 * 1024 * 1024) {
            Toast.makeText(this, "Reader supports files up to 5 MiB. You can still read the source.", Toast.LENGTH_SHORT).show()
            return
        }

        val openStartTime = System.currentTimeMillis()

        val restoreKeyboard = isImeVisible && editorView.canEdit
        pendingInput = null
        editorView.hideKeyboard()

        // Save current editor state for exact restore
        savedEditorState = SavedEditorState(
            tabId = currentTab.id,
            isEditable = editorView.isEditable,
            keyboardVisible = restoreKeyboard,
            generation = currentTab.document.generation,
            selectionStart = editorView.selectionManager.start,
            selectionEnd = editorView.selectionManager.end,
            viewport = editorView.viewportAnchor(),
            scrollX = editorView.scrollXOffset,
            scrollY = editorView.scrollYOffset
        )

        isReaderOpen = true

        tvReaderTitle.text = if (currentTab.isModified) "● ${currentTab.title}" else currentTab.title

        val theme = getEffectiveReaderTheme()
        applyThemeToReader(theme)

        mainEditorContainer.visibility = View.GONE
        readerContainer.visibility = View.VISIBLE

        // Cancel any pending destroy runnable for cached WebView
        webViewDestroyRunnable?.let {
            webViewDestroyHandler.removeCallbacks(it)
            webViewDestroyRunnable = null
        }

        renderReader(currentTab, theme, openStartTime, opening = true)
    }

    private fun attachReader(theme: EditorTheme): WebView {
        readerStarted = true
        val webView = readerWebView ?: WebView(this).also { wv ->
            readerWebView = wv
            wv.setOnScrollChangeListener { _, _, _, _, _ ->
                wv.removeCallbacks(captureLocation)
                if (displayedSource != null) wv.postDelayed(captureLocation, 250)
            }
            wv.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
                val source = displayedSource ?: return@addOnLayoutChangeListener
                if (right - left != oldRight - oldLeft && oldRight > oldLeft) {
                    readerScrollMemory[source.tabId]?.takeIf { it.source == source }?.let {
                        restoreLocation(wv, it)
                    }
                }
            }
        }

        // Set WebView background and page background BEFORE loading to prevent white flash
        webView.setBackgroundColor(theme.editorBackground)

        if (webView.parent == null) {
            val lp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            readerContentContainer.addView(webView, 0, lp)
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
            defaultFontSize = settingsStore.readerSize
        }

        // A retained WebView may still contain a different tab's page.
        webView.visibility = View.INVISIBLE
        return webView
    }

    private fun renderReader(currentTab: Tab, theme: EditorTheme, openStartTime: Long, opening: Boolean = false) {
        val document = currentTab.document
        val source = ReaderSource(currentTab.id, document.generation, document.getRevision())
        val key = RenderKey(source, theme, settingsStore.readerPreferences)
        requestedPage = key
        displayedSource = null
        readerWebView?.removeCallbacks(captureLocation)
        readerNavigation.reset()
        val request = ++readerRequest
        readerWorker.cancel()
        fun valid(): Boolean {
            val tab = tabManager.activeTab ?: return false
            return request == readerRequest && isReaderOpen &&
                tab.id == source.tabId && tab.document === document && document.isValid &&
                document.getRevision() == source.revision && getEffectiveReaderTheme() == key.theme &&
                settingsStore.readerPreferences == key.prefs
        }

        tvReaderPlaceholder.visibility = View.GONE
        readerContentContainer.postDelayed({
            if (valid() && displayedSource == null) tvReaderPlaceholder.visibility = View.VISIBLE
        }, 500)

        // The worker and the first UI traversal can finish in either order.
        // Only the main thread joins their results.
        var page = cachedMarkdown?.takeIf { it.key == key }
        var target: WebView? = null
        val reuse = retainedDiagram == key && page != null
        // A detached WebView can paint its old page until the next navigation commits.
        if (opening && !reuse && retainedDiagram != null) {
            readerWebView?.destroy()
            readerWebView = null
        }
        retainedDiagram = null
        fun publish() {
            val view = target ?: return
            val ready = page ?: return
            if (view === readerWebView && valid()) {
                displayReader(view, ready, openStartTime, reuse, ::valid)
            }
        }
        if (page == null) {
            readerWorker.submit({
                val body = document.toMarkdownHtml()
                if (request != readerRequest) throw java.util.concurrent.CancellationException()
                val mermaid = MarkdownHtmlRenderer.hasMermaid(body)
                val html = MarkdownHtmlRenderer.generateHtml(body, mermaid, theme,
                    key.prefs.size.toFloat(), key.prefs.spacing.multiplier, key.prefs.wrap)
                CachedMarkdown(key, html, mermaid, MarkdownHtmlRenderer.hasHeadings(body))
            }) { result ->
                if (!valid()) return@submit
                result.onSuccess {
                    page = it
                    publish()
                }.onFailure {
                    closeMarkdownReader()
                    Toast.makeText(this, "Unable to render Markdown", Toast.LENGTH_SHORT).show()
                }
            }
        }

        fun attach() {
            if (!valid()) return
            target = if (opening) attachReader(theme) else readerWebView
            if (!reuse) target?.stopLoading()
            publish()
        }
        // Chromium initialization runs on the UI thread. Draw Back and Theme first.
        if (opening && !readerStarted) readerBar.doOnPreDraw { readerBar.post { attach() } }
        else attach()
    }

    private fun displayReader(
        webView: WebView, page: CachedMarkdown, openStartTime: Long,
        reuse: Boolean, valid: () -> Boolean
    ) {
        val source = page.key.source
        val headings = page.headings
        fun isCurrent() = readerWebView === webView && valid()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                if (view !== webView || !isCurrent()) return true
                val url = request?.url ?: return true
                val scheme = url.scheme?.lowercase() ?: ""
                val urlStr = url.toString()

                if (scheme == "texto-copy") {
                    val index = url.lastPathSegment?.toIntOrNull()
                    if (request.hasGesture() && request.isForMainFrame && url.host == "block" &&
                        index != null && index >= 0) {
                        webView.copyReaderCode(index, ::isCurrent)
                    }
                    return true
                }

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
                if (!isCurrent() || view !== webView) return
                if (displayedSource == source) return
                displayedSource = source
                tvReaderPlaceholder.visibility = View.GONE
                readerNavigation.ready(webView, headings)
                val memory = readerScrollMemory[source.tabId]
                if (memory?.source == source) {
                    webView.post {
                        if (!isCurrent()) return@post
                        restoreLocation(webView, memory)
                    }
                }
                lastReopenDurationMs = System.currentTimeMillis() - openStartTime
            }
        }

        cachedMarkdown = page
        if (reuse) {
            // Preserve the SVG, diagram zoom and scroll position on a quick reopen.
            displayedSource = source
            readerNavigation.ready(webView, headings)
            webView.doOnPreDraw {
                if (isCurrent()) lastReopenDurationMs = System.currentTimeMillis() - openStartTime
            }
        } else {
            webView.settings.javaScriptEnabled = page.hasMermaid
            webView.loadDataWithBaseURL("file:///android_asset/markdown/", page.html, "text/html", "UTF-8", null)
        }
        webView.visibility = View.VISIBLE
    }

    private fun restoreLocation(view: WebView, memory: ReadingLocation) {
        val anchor = memory.anchor
        if (anchor == null) {
            view.scrollTo(0, (memory.y * (view.contentHeight.toFloat() / memory.height)).toInt())
            return
        }
        val request = readerRequest
        anchor.restore(view) { y ->
            if (readerRequest == request && displayedSource == memory.source) {
                readerScrollMemory[memory.source.tabId] = memory.copy(y = y, height = view.contentHeight.coerceAtLeast(1))
            }
        }
    }

    private fun rememberReaderScroll() {
        val source = displayedSource ?: return
        val view = readerWebView ?: return
        view.removeCallbacks(captureLocation)
        val previous = readerScrollMemory[source.tabId]
        if (previous?.source != source || kotlin.math.abs(previous.y - view.scrollY) > 1) {
            readerScrollMemory[source.tabId] = ReadingLocation(source, view.scrollY, view.contentHeight.coerceAtLeast(1), null)
        }
    }

    private fun captureReaderLocation(after: () -> Unit = {}) {
        val source = displayedSource ?: return after()
        val view = readerWebView ?: return after()
        rememberReaderScroll()
        val request = readerRequest
        val y = view.scrollY
        if (y == 0) return after()
        ReaderPosition.capture(view) { anchor ->
            if (readerRequest != request || !isReaderOpen) return@capture
            if (view.scrollY == y && anchor != null) {
                readerScrollMemory[source.tabId] = ReadingLocation(source, y, view.contentHeight.coerceAtLeast(1), anchor)
            }
            after()
        }
    }

    fun closeMarkdownReader() {
        if (!isReaderOpen) return

        readerNavigation.reset()
        isReaderOpen = false
        applyBarContrast(editorView.theme)
        readerRequest++
        readerWorker.cancel()
        rememberReaderScroll()
        retainedDiagram = cachedMarkdown?.takeIf {
            it.hasMermaid && it.key == requestedPage && it.key.source == displayedSource
        }?.key
        displayedSource = null
        requestedPage = null
        if (retainedDiagram == null) readerWebView?.stopLoading()

        tvReaderPlaceholder.visibility = View.GONE
        readerContainer.visibility = View.GONE
        mainEditorContainer.visibility = View.VISIBLE

        val wv = readerWebView
        if (wv != null) {
            readerContentContainer.removeView(wv)
            if (retainedDiagram != null) {
                val destroyRunnable = Runnable {
                    // The callback itself captures the detached WebView.
                    webViewDestroyRunnable = null
                    wv.destroy()
                    if (readerWebView === wv) {
                        retainedDiagram = null
                        readerWebView = null
                    }
                }
                webViewDestroyRunnable = destroyRunnable
                webViewDestroyHandler.postDelayed(destroyRunnable, 15_000L)
            } else {
                wv.destroy()
                readerWebView = null
            }
        }

        val state = savedEditorState
        savedEditorState = null

        if (state != null) {
            val target = tabManager.tabs.find {
                it.id == state.tabId && it.document.generation == state.generation
            } ?: return
            tabManager.selectTab(target)
            if (state.isEditable && !target.isReadOnly) {
                switchToEditMode(showKeyboard = state.keyboardVisible)
            } else switchToViewMode()
            editorView.bindPosition(state.selectionStart, state.selectionEnd, state.viewport,
                state.scrollX, state.scrollY)
        }
    }

    fun applyThemeToReader(theme: EditorTheme = getEffectiveReaderTheme()) {
        applyBarContrast(theme)
        readerContainer.setBackgroundColor(theme.pageBackground)
        readerBar.setBackgroundColor(theme.surface)
        readerDivider.setBackgroundColor(theme.outline)
        tvReaderTitle.setTextColor(theme.textPrimary)
        readerNavigation.applyTheme(theme)
        btnReaderClose.setColorFilter(theme.textPrimary)
        btnReaderTheme.setColorFilter(theme.textPrimary)

        btnReaderTheme.setImageResource(if (theme == EditorTheme.LIGHT) R.drawable.ic_theme_dark else R.drawable.ic_theme_light)
        btnReaderTheme.contentDescription = "Reader appearance"

        readerContentContainer.setBackgroundColor(theme.editorBackground)
        readerWebView?.setBackgroundColor(theme.editorBackground)
        tvReaderPlaceholder.setTextColor(theme.textMuted)
    }

    private var lastDarkReaderTheme = EditorTheme.DARK

    fun toggleReaderTheme() {
        val currentTheme = getEffectiveReaderTheme()
        if (currentTheme != EditorTheme.LIGHT) lastDarkReaderTheme = currentTheme
        val newTheme = if (currentTheme == EditorTheme.LIGHT) lastDarkReaderTheme else EditorTheme.LIGHT
        settingsStore.readerTheme = newTheme.id
        refreshReader()
    }

    private fun refreshReader() {
        if (!isReaderOpen) return
        val tab = tabManager.activeTab ?: return
        val theme = getEffectiveReaderTheme()
        val key = RenderKey(ReaderSource(tab.id, tab.document.generation, tab.document.getRevision()),
            theme, settingsStore.readerPreferences)
        if (requestedPage == key) return
        captureReaderLocation {
            if (settingsStore.readerPreferences != key.prefs || getEffectiveReaderTheme() != theme) return@captureReaderLocation
            applyThemeToReader(theme)
            renderReader(tab, theme, System.currentTimeMillis(), opening = readerWebView == null)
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
        retainedDiagram = null
        cachedMarkdown = null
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
