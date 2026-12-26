package xyz.kalalokia.texto.data

import android.net.Uri
import xyz.kalalokia.texto.core.DocumentWrapper

class TabManager(
    private val draftStore: DraftStore? = null,
    private val defaults: SettingsStore? = null
) {
    private val _tabs = mutableListOf<Tab>()
    val tabs: List<Tab> get() = _tabs

    var activeTabIndex: Int = -1
        private set

    val activeTab: Tab?
        get() = if (activeTabIndex in _tabs.indices) _tabs[activeTabIndex] else null

    var onTabsChangedListener: (() -> Unit)? = null
    var onActiveTabChangedListener: ((Tab?) -> Unit)? = null

    fun nextUntitledTitle(): String = firstFreeTitle(_tabs.mapTo(hashSetOf()) { it.title })

    private fun firstFreeTitle(taken: Set<String>): String {
        var number = 1
        while ("Untitled $number" in taken) number++
        return "Untitled $number"
    }

    fun addTab(tab: Tab, makeActive: Boolean = true): Tab {
        _tabs.add(tab)
        if (makeActive || activeTabIndex == -1) {
            activeTabIndex = _tabs.lastIndex
            onActiveTabChangedListener?.invoke(tab)
        }
        onTabsChangedListener?.invoke()
        return tab
    }

    fun createNewTab(
        title: String = nextUntitledTitle(),
        initialText: String? = null,
        uri: Uri? = null,
        isReadOnly: Boolean = false
    ): Tab {
        val doc = if (initialText != null) {
            DocumentWrapper.fromText(initialText)
        } else {
            DocumentWrapper.createEmpty()
        }
        if (initialText == null && uri == null && !isReadOnly && defaults != null) {
            doc.setEncoding(defaults.defaultEncoding)
            doc.setLineEnding(defaults.defaultLineEnding)
            doc.setModified(false)
        }
        doc.autoDetectLanguage(title)
        if (isReadOnly) {
            doc.setReadOnly(true)
        }
        val tab = Tab(
            document = doc,
            title = title,
            uri = uri,
            isReadOnly = isReadOnly
        )
        return addTab(tab, makeActive = true)
    }

    fun selectTab(index: Int): Boolean {
        if (index in _tabs.indices && index != activeTabIndex) {
            activeTabIndex = index
            onActiveTabChangedListener?.invoke(activeTab)
            onTabsChangedListener?.invoke()
            return true
        }
        return false
    }

    fun selectTab(tab: Tab): Boolean {
        val index = _tabs.indexOf(tab)
        return if (index != -1) selectTab(index) else false
    }

    fun nextTab(): Boolean {
        if (_tabs.size <= 1) return false
        val nextIdx = (activeTabIndex + 1) % _tabs.size
        return selectTab(nextIdx)
    }

    fun prevTab(): Boolean {
        if (_tabs.size <= 1) return false
        val prevIdx = if (activeTabIndex - 1 < 0) _tabs.size - 1 else activeTabIndex - 1
        return selectTab(prevIdx)
    }

    fun setPinned(ids: Set<String>, pinned: Boolean) {
        val active = activeTab
        _tabs.filter { it.id in ids }.forEach { it.pinned = pinned }
        _tabs.sortByDescending { it.pinned }
        activeTabIndex = _tabs.indexOfFirst { it === active }
        onTabsChangedListener?.invoke()
    }

    fun moveTab(fromIndex: Int, toIndex: Int): Boolean {
        if (fromIndex !in _tabs.indices || toIndex !in _tabs.indices || fromIndex == toIndex) return false
        if (_tabs[fromIndex].pinned != _tabs[toIndex].pinned) return false
        val tab = _tabs.removeAt(fromIndex)
        _tabs.add(toIndex, tab)
        if (activeTabIndex == fromIndex) {
            activeTabIndex = toIndex
        } else if (fromIndex < activeTabIndex && toIndex >= activeTabIndex) {
            activeTabIndex--
        } else if (fromIndex > activeTabIndex && toIndex <= activeTabIndex) {
            activeTabIndex++
        }
        onTabsChangedListener?.invoke()
        return true
    }

    fun getTabForUri(uri: Uri): Tab? {
        return _tabs.find { it.uri == uri }
    }

    fun checkCloseAction(tab: Tab): CloseAction = when {
        tab.uri != null -> if (tab.isModified) CloseAction.PromptSave(tab) else CloseAction.CloseSilently
        // Shared and restored text can start clean. An edited draft can also be empty.
        tab.isModified || tab.document.getUtf16Length() > 0 -> CloseAction.PromptSaveAs(tab)
        else -> CloseAction.CloseSilently
    }

    fun closeTab(tab: Tab, force: Boolean = false): Boolean {
        val action = checkCloseAction(tab)
        if (!force && action !is CloseAction.CloseSilently) {
            return false
        }
        forceCloseTab(tab)
        return true
    }

    fun forceCloseTab(tab: Tab) {
        val index = _tabs.indexOf(tab)
        if (index == -1) return

        draftStore?.deleteDraft(tab.id)
        _tabs.removeAt(index)

        if (_tabs.isEmpty()) {
            activeTabIndex = -1
            onActiveTabChangedListener?.invoke(null)
        } else if (index < activeTabIndex) {
            // Preserve the active document when a preceding tab is removed.
            activeTabIndex--
        } else if (activeTabIndex >= _tabs.size) {
            activeTabIndex = _tabs.size - 1
            onActiveTabChangedListener?.invoke(activeTab)
        } else if (index == activeTabIndex) {
            onActiveTabChangedListener?.invoke(activeTab)
        }
        onTabsChangedListener?.invoke()

        tab.close()
    }

    internal fun insertRestored(tab: Tab, order: Map<String, Int>, provisional: Set<String> = emptySet()) {
        // A user can type or open another draft while the file worker is still restoring.
        // Only generated names from this launch may move to make room for saved titles.
        if (provisional.isNotEmpty()) {
            val (fresh, fixed) = _tabs.partition { it.id in provisional && it.uri == null && !it.saving }
            val taken = fixed.mapTo(hashSetOf(tab.title)) { it.title }
            for (draft in fresh) {
                draft.title = firstFreeTitle(taken)
                taken.add(draft.title)
            }
        }
        // The active file arrives first. Compare saved positions, even across gaps or
        // a draft created while recovery is running. Within each pin group, live tabs follow saved tabs.
        val index = order.getValue(tab.id)
        val position = _tabs.indexOfFirst { existing ->
            if (existing.pinned != tab.pinned) tab.pinned
            else (order[existing.id] ?: Int.MAX_VALUE) > index
        }.let { if (it < 0) _tabs.size else it }
        _tabs.add(position, tab)
        if (activeTabIndex == -1) {
            activeTabIndex = position
            onActiveTabChangedListener?.invoke(tab)
        } else if (position <= activeTabIndex) {
            activeTabIndex++
        }
        onTabsChangedListener?.invoke()
    }

    fun restoreDrafts(store: DraftStore): Int {
        val before = _tabs.size
        val order = mutableMapOf<String, Int>()
        store.restoreEach { meta, tab ->
            order[tab.id] = meta.orderIndex
            insertRestored(tab, order)
        }
        return _tabs.size - before
    }

    fun closeAllTabs() {
        for (tab in _tabs) {
            tab.close()
        }
        _tabs.clear()
        activeTabIndex = -1
        onActiveTabChangedListener?.invoke(null)
        onTabsChangedListener?.invoke()
    }
}
