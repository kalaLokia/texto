package xyz.kalalokia.texto.ui

import androidx.core.net.toUri
import android.content.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.*
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.core.view.*
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.*
import com.google.android.material.snackbar.Snackbar
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.data.*
import xyz.kalalokia.texto.theme.EditorTheme

internal class TabPage(
    val host: MainActivity, private val root: FrameLayout, val history: RecentFilesStore,
    private val pick: () -> Unit, private val create: () -> Unit, private val focus: (View) -> Unit
) {
    val model get() = host.tabManager
    val prefs get() = host.settingsStore
    var colors = palette()
    private fun palette() = EditorTheme.resolve(host, prefs.theme, prefs.systemDarkAmoled)
    fun dp(n: Int) = (n * root.resources.displayMetrics.density).toInt()
    private val page = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
    private val top = LinearLayout(host).apply { gravity = Gravity.CENTER_VERTICAL }
    private val bottom = LinearLayout(host)
    private val list = RecyclerView(host).apply {
        id = R.id.rvDropdownTabs
        setPadding(0, 0, 0, dp(72))
        clipToPadding = false
        itemAnimator = null
    }
    private val emptyRecent = TextView(host).apply {
        setText(R.string.recent_empty)
        gravity = Gravity.CENTER
        setPadding(0, 0, 0, dp(72))
    }
    private val adapter = TabsAdapter(this)
    private var recent = false
    var searching = false
        private set
    private var scroll: android.os.Parcelable? = null
    private var query = ""
    var selecting = false
        private set
    val checked = mutableSetOf<String>()
    val grid get() = prefs.gridTabs && !recent && !searching
    private var moving = false
    val drag = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
        ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT, 0
    ) {
        override fun isLongPressDragEnabled() = false
        override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) {}
        override fun onMove(rv: RecyclerView, holder: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            val from = holder.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            moving = true
            try {
                if (!model.moveTab(from, to)) return false
                adapter.move(from, to)
                return true
            } finally { moving = false }
        }
    })
    fun shape(color: Int, radius: Int = 8) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }
    fun button(symbol: String, label: String, action: (View) -> Unit) = TextView(host).apply {
        text = symbol
        gravity = Gravity.CENTER
        textSize = 20f
        contentDescription = label
        setTextColor(colors.textPrimary)
        minimumWidth = dp(48)
        minimumHeight = dp(48)
        isFocusable = true
        setOnClickListener(action)
    }
    private val plus = button("+", "New draft") { draft() }.apply { id = R.id.btnDropdownNewTab }
    private fun draft() { host.hideTabSwitcher(); create() }
    init {
        root.addView(page, -1, -1)
        page.addView(top, -1, -2)
        page.addView(FrameLayout(host).apply {
            addView(list, -1, -1)
            addView(emptyRecent, -1, -1)
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        page.addView(bottom, -1, -2)
        root.addView(plus, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = dp(12)
            bottomMargin = dp(12)
        })
        list.adapter = adapter
        drag.attachToRecyclerView(list)
    }

    private fun keyboardOff() {
        WindowCompat.getInsetsController(host.window, root).hide(WindowInsetsCompat.Type.ime())
    }

    fun show() {
        root.isFocusableInTouchMode = true
        root.requestFocus()
        keyboardOff()
        colors = palette()
        root.setBackgroundColor(colors.pageBackground)
        plus.background = android.graphics.drawable.InsetDrawable(shape(colors.accent), dp(4))
        plus.setTextColor(colors.onAccent)
        recent = false
        refresh()
        list.scrollToPosition(model.activeTabIndex.coerceAtLeast(0))
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
            root.translationY = -dp(40).toFloat()
            root.animate().translationY(0f).setDuration(150).start()
        }
    }

    private var activePopup: PopupMenu? = null

    fun popup(anchor: View, configure: PopupMenu.() -> Unit) {
        activePopup?.dismiss()
        val popup = PopupMenu(host, anchor).apply(configure)
        if (!popup.menu.hasVisibleItems()) return
        activePopup = popup
        popup.setOnDismissListener { if (activePopup === popup) activePopup = null }
        popup.show()
    }

    fun dispose() {
        activePopup?.dismiss()
        adapter.close()
    }

    fun hide() {
        activePopup?.dismiss()
        if (searching) keyboardOff()
        searching = false
        selecting = false
        checked.clear()
        query = ""
        root.animate().cancel()
        root.translationY = 0f
    }

    fun back() {
        when {
            searching -> {
                root.requestFocus()
                keyboardOff()
                searching = false
                query = ""
                refresh()
                list.layoutManager?.onRestoreInstanceState(scroll)
            }
            selecting -> { selecting = false; checked.clear(); refresh() }
            else -> host.hideTabSwitcher()
        }
    }

    fun search() {
        scroll = list.layoutManager?.onSaveInstanceState()
        searching = true
        top.removeAllViews()
        top.background = shape(colors.surfacePopup, 32)
        top.addView(button("←", "Back") { back() })
        val input = EditText(host).apply {
            hint = "Search files and paths"
            setSingleLine()
            background = null
            setTextColor(colors.textPrimary)
            setHintTextColor(colors.textSecondary)
        }
        top.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        val clear = icon(android.R.drawable.ic_menu_close_clear_cancel, "Clear") { input.text.clear() }
        clear.isVisible = false
        top.addView(clear)
        input.doAfterTextChanged {
            query = it.toString()
            clear.isVisible = query.isNotEmpty()
            refresh()
            list.scrollToPosition(0)
        }
        refresh()
        focus(input)
    }

    fun refresh() {
        if (!root.isVisible || moving) return
        val spans = if (grid) 2 else 1
        if ((list.layoutManager as? GridLayoutManager)?.spanCount != spans)
            list.layoutManager = GridLayoutManager(host, spans)
        checked.retainAll(model.tabs.map { it.id }.toSet())
        plus.isVisible = !selecting && !searching
        bottom.removeAllViews()
        if (!searching) {
            top.removeAllViews()
            top.background = null
            if (selecting) selectionBar() else toolbar()
        }
        adapter.update(recent, query.trim())
        emptyRecent.setTextColor(colors.textSecondary)
        emptyRecent.isVisible = recent && !searching && adapter.itemCount == 0
    }

    private fun icon(resource: Int, label: String, action: () -> Unit) = ImageButton(host).apply {
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        background = null
        setImageResource(resource)
        setColorFilter(colors.textPrimary)
        contentDescription = label
        setOnClickListener { action() }
    }

    private fun toolbar() {
        top.addView(icon(R.drawable.ic_open, "Open file") { picker() })
        top.addView(Space(host), LinearLayout.LayoutParams(0, 1, 1f))
        val count = model.tabs.size
        top.addView(button(count.toString(), "Open files, $count") { recent = false; refresh(); list.scrollToPosition(0) }.apply {
            id = R.id.tvTabCountHeader
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            val outline = shape(if (recent) colors.surface else colors.accentBg, 5).apply {
                setStroke(dp(1), this@TabPage.colors.accent)
            }
            background = android.graphics.drawable.InsetDrawable(outline, dp(12))
            setPadding(dp(13), dp(12), dp(13), dp(12))
            maxLines = 1
            includeFontPadding = false
            setAutoSizeTextTypeUniformWithConfiguration(4, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            isSelected = !recent
        })
        top.addView(icon(android.R.drawable.ic_menu_recent_history, "Recent files") {
            recent = true
            refresh()
            list.scrollToPosition(0)
        }.apply {
            isSelected = recent
            if (recent) background = shape(colors.accentBg)
        })
        top.addView(icon(R.drawable.ic_find, "Search") { search() })
        top.addView(Space(host), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(button("⋮", "More options") { anchor ->
            val saved = model.tabs.filter { !it.pinned && eligible(it) }
            popup(anchor) {
                action("New file") { draft() }
                action("Open file") { picker() }
                action("Reopen last closed", last != null) { last?.let { reopen(listOf(it)) } }
                action("Select tabs") { select(null) }
                action("Close saved tabs", saved.isNotEmpty()) { batch(saved, true) }
                action("Settings") {
                    host.hideTabSwitcher()
                    host.openSettings()
                }
            }
        })
    }

    private fun picker() { host.hideTabSwitcher(); pick() }
    private fun PopupMenu.action(label: String, enabled: Boolean = true, run: () -> Unit) {
        menu.add(label).setOnMenuItemClickListener { run(); true }.isEnabled = enabled
    }

    fun select(tab: Tab?) {
        recent = false
        selecting = true
        if (tab != null && !checked.add(tab.id)) checked.remove(tab.id)
        refresh()
    }

    private fun selectionBar() {
        val targets = model.tabs.filter { it.id in checked }
        val pin = targets.isEmpty() || targets.any { !it.pinned }
        top.addView(button("×", "Exit selection") { back() })
        top.addView(button("${targets.size} selected", "Selected count") {}.apply { textSize = 16f },
            LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(button("Select all", "Select all") { checked.addAll(model.tabs.map { it.id }); refresh() })
        val label = if (pin) "Pin" else "Unpin"
        bottom.addView(button(label, label) { model.setPinned(checked, pin); back() })
        bottom.addView(button("Close ${targets.size}", "Close ${targets.size}") { back(); batch(targets) },
            LinearLayout.LayoutParams(0, -2, 1f))
        bottom.children.forEach { it.isEnabled = targets.isNotEmpty() }
    }

    fun menu(anchor: View, tab: Tab) {
        popup(anchor) {
            action(if (tab.pinned) "Unpin tab" else "Pin tab") { model.setPinned(setOf(tab.id), !tab.pinned) }
            action("Select tabs") { select(tab) }
            action(host.getString(R.string.file_info)) { host.showFileInfo(tab) }
            val others = model.tabs.filter { it !== tab && !it.pinned }
            action("Close others", others.isNotEmpty()) { batch(others, excludePins = true) }
        }
    }

    fun activate(tab: Tab) {
        if (selecting) return select(tab)
        host.hideTabSwitcher()
        model.selectTab(tab)
        if (tab.editable && !tab.isReadOnly) focus(host.editorView)
    }

    fun open(item: RecentFile) {
        host.hideTabSwitcher()
        val uri = item.uriString.toUri()
        if (model.getTabForUri(uri) == null) missing[uri] = item
        else if (prefs.rememberRecents) history.addRecent(uri, item.title)
        host.openUriInTab(uri)
    }

    private val missing = mutableMapOf<Uri, RecentFile>()
    fun resolvedAlias(uri: Uri) {
        missing.remove(uri)
    }

    fun failed(uri: Uri): Boolean {
        val item = missing.remove(uri) ?: return false
        AlertDialog.Builder(host).setTitle("Cannot open ${item.title}")
            .setPositiveButton("Locate file") { _, _ -> picker() }
            .setNeutralButton("Remove from Recents") { _, _ -> remove(item) }
            .setNegativeButton("Cancel", null).create().also(host::showPrompt)
        return true
    }

    fun remove(item: RecentFile) {
        val restore = history.remove(item) ?: return
        refresh()
        undo("Removed from Recents") { restore(); refresh() }
    }

    fun recentMenu(view: View, item: RecentFile, path: String) {
        popup(view) {
            action("Open") { open(item) }
            action("Copy path") {
                host.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Location", path))
            }
            folderIntent(item.uriString.toUri())?.let { intent ->
                if (intent.resolveActivity(host.packageManager) != null) action("Open folder") {
                    host.openSourceFolder(intent)
                }
            }
            action("Remove from Recents") { remove(item) }
            menu[menu.size - 1].setIcon(android.R.drawable.ic_menu_recent_history)
            if (android.os.Build.VERSION.SDK_INT >= 29) setForceShowIcon(true)
        }
    }

    private fun undo(message: String, restore: () -> Unit) {
        Snackbar.make(root.parent as View, message, Snackbar.LENGTH_LONG).setAction("Undo") { restore() }.show()
    }

    private data class Closed(val uri: Uri, val index: Int, val pinned: Boolean)
    private var last: Closed? = null
    private var opening: Closed? = null
    fun closed(tab: Tab) {
        val entry = Closed(tab.uri ?: return, model.tabs.indexOf(tab), tab.pinned)
        last = entry
        if (!batchStep) undo("Closed ${tab.title}") { reopen(listOf(entry)) }
    }

    // Only one Undo open may occupy the shared FIFO. The next index depends
    // on the previous insertion, including when a source is already open.
    private val reopens = ArrayDeque<Closed>()

    private fun reopen(items: List<Closed>) {
        host.hideTabSwitcher()
        val idle = reopens.isEmpty()
        reopens.addAll(items)
        if (idle) openNext()
    }

    private fun openNext() {
        if (host.isFinishing || host.isDestroyed || opening != null) return
        val item = reopens.firstOrNull() ?: return
        opening = item
        if (model.getTabForUri(item.uri) != null) {
            if (last == item) last = null
            host.openUriInTab(item.uri)
            finishReopen(item.uri)
        } else {
            host.openUriInTab(item.uri)
        }
    }

    fun retryReopen(uri: Uri): Boolean {
        val item = opening?.takeIf { it.uri == uri } ?: return false
        root.postDelayed({
            if (opening === item) {
                opening = null
                openNext()
            }
        }, 200)
        return true
    }

    fun finishReopen(uri: Uri) {
        if (opening?.uri != uri) return
        opening = null
        reopens.removeFirst()
        if (reopens.isNotEmpty()) root.post { openNext() }
    }

    fun opened(tab: Tab) {
        missing.remove(tab.uri)
        val item = opening?.takeIf { it.uri == tab.uri } ?: return
        if (last == item) last = null
        if (item.pinned) model.setPinned(setOf(tab.id), true)
        val pins = model.tabs.count { it.pinned }
        val index = if (item.pinned) item.index.coerceIn(0, pins - 1)
            else item.index.coerceIn(pins, model.tabs.lastIndex)
        model.moveTab(model.tabs.indexOf(tab), index)
    }

    private fun eligible(tab: Tab) = tab.uri != null && !tab.isModified
    private var batchStep = false
    fun batch(tabs: List<Tab>, savedOnly: Boolean = false, excludePins: Boolean = savedOnly) {
        val saved = tabs.filter(::eligible)
        val changes = tabs.count { model.checkCloseAction(it) !is CloseAction.CloseSilently }
        fun run(targets: List<Tab>, onlySaved: Boolean) {
            val undoable = mutableListOf<Closed>()
            fun next(i: Int) {
                if (host.isDestroyed || host.isFinishing) return
                val tab = targets.getOrNull(i)
                if (tab == null) {
                    if (undoable.isNotEmpty()) undo("Closed ${undoable.size} files") { reopen(undoable.reversed()) }
                    return
                }
                fun advance() { root.postOnAnimation { next(i + 1) } }
                if (model.tabs.none { it === tab } || (excludePins && tab.pinned) || (onlySaved && !eligible(tab))) {
                    advance()
                    return
                }
                val clean = eligible(tab)
                batchStep = clean
                try {
                    host.requestCloseTab(tab) {
                        if (clean) last?.let { undoable.add(it) }
                        advance()
                    }
                } finally { batchStep = false }
            }
            next(0)
        }
        if (savedOnly || changes == 0) return run(tabs, savedOnly)
        AlertDialog.Builder(host).setTitle("Close ${tabs.size} tabs?")
            .setMessage("$changes with unsaved changes\n\n" + tabs.joinToString("\n") { it.title })
            .setPositiveButton("Review changes") { _, _ -> run(tabs, false) }
            .setNegativeButton("Cancel", null)
            .apply {
                if (saved.isNotEmpty()) setNeutralButton("Close saved tabs only (${saved.size})") { _, _ -> run(saved, true) }
            }.create().also(host::showPrompt)
    }
}
