package xyz.kalalokia.texto.data

import android.net.Uri
import xyz.kalalokia.texto.core.DocumentWrapper

class TabManager(
    private val draftStore: DraftStore? = null
) {
    private val _tabs = mutableListOf<Tab>()
    val tabs: List<Tab> get() = _tabs

    var activeTabIndex: Int = -1
        private set

    val activeTab: Tab?
        get() = if (activeTabIndex in _tabs.indices) _tabs[activeTabIndex] else null

    private var untitledCounter = 1

    var onTabsChangedListener: (() -> Unit)? = null
    var onActiveTabChangedListener: ((Tab?) -> Unit)? = null

    fun nextUntitledTitle(): String = "Untitled ${untitledCounter++}"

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

    fun moveTab(fromIndex: Int, toIndex: Int): Boolean {
        if (fromIndex !in _tabs.indices || toIndex !in _tabs.indices || fromIndex == toIndex) return false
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

    /**
     * Determine close action for tabs:
     * - Unmodified file -> closes silently
     * - Modified file -> prompt: Save / Discard / Cancel
     * - Untitled tab that is empty or only whitespace/blank lines -> closes silently
     * - Untitled tab with real content -> prompt: Save As / Discard / Cancel
     */
    fun checkCloseAction(tab: Tab): CloseAction {
        return if (tab.uri == null) {
            if (tab.isEmptyOrWhitespace) {
                CloseAction.CloseSilently
            } else {
                CloseAction.PromptSaveAs(tab)
            }
        } else {
            if (!tab.isModified) {
                CloseAction.CloseSilently
            } else {
                CloseAction.PromptSave(tab)
            }
        }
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

    fun restoreDrafts(store: DraftStore): Int {
        val drafts = store.restore()
        if (drafts.isEmpty()) return 0

        var restoredCount = 0
        for ((meta, doc) in drafts) {
            try {
                meta.encoding?.let { doc.setEncoding(it) }
                meta.ending?.let { doc.setLineEnding(it) }
                if (meta.language == null) doc.autoDetectLanguage(meta.title)
                else doc.setLanguage(meta.language.replace(" / ", "/"))
                doc.setModified(meta.isModified)
                doc.setReadOnly(meta.isReadOnly)
                val uri = meta.uriString?.let { Uri.parse(it) }
                val tab = Tab(
                    id = meta.id,
                    document = doc,
                    title = meta.title,
                    uri = uri,
                    cursorOffset = meta.cursorOffset,
                    scrollY = meta.scrollY,
                    scrollX = meta.scrollX,
                    isReadOnly = meta.isReadOnly
                )
                if (meta.active) activeTabIndex = _tabs.size
                _tabs.add(tab)
                restoredCount++
            } catch (e: Exception) {
                doc.close()
            }
        }

        if (_tabs.isNotEmpty()) {
            if (activeTabIndex < 0) activeTabIndex = 0
            onActiveTabChangedListener?.invoke(activeTab)
            onTabsChangedListener?.invoke()
        }
        return restoredCount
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
