package xyz.kalalokia.texto.editor

import android.content.Context
import xyz.kalalokia.texto.theme.EditorTheme
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout

enum class ModifierState {
    OFF,
    ONCE,
    LOCKED
}

class ExtraKeyRow @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : HorizontalScrollView(context, attrs, defStyleAttr) {

    var onKeyAction: ((KeyAction) -> Unit)? = null
    var onInsertText: ((String) -> Unit)? = null

    var ctrlState: ModifierState = ModifierState.OFF
        private set
    var altState: ModifierState = ModifierState.OFF
        private set

    private val container = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dpToPx(4), dpToPx(2), dpToPx(4), dpToPx(2))
    }

    private var btnCtrl: Button? = null
    private var btnAlt: Button? = null

    var currentKeys: List<String> = emptyList()
        private set

    enum class KeyAction {
        TAB,
        ARROW_LEFT,
        ARROW_RIGHT,
        ARROW_UP,
        ARROW_DOWN,
        HOME,
        END,
        FORWARD_DELETE,
        PAGE_UP,
        PAGE_DOWN,
        UNDO,
        REDO,
        FIND
    }

    private var lastCtrlClickTime = 0L
    private var lastAltClickTime = 0L
    val doubleTapTimeoutMs = 500L

    private var palette = EditorTheme.DARK

    fun applyPalette(value: EditorTheme) {
        palette = value
        setBackgroundColor(value.surface)
        for (index in 0 until container.childCount) {
            styleKey(container.getChildAt(index) as Button, ModifierState.OFF)
        }
        updateModifierButtonStyles()
    }

    init {
        isHorizontalScrollBarEnabled = false
        setBackgroundColor(palette.surface)
        addView(
            container,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        )
        configureKeys(xyz.kalalokia.texto.data.SettingsStore.DEFAULT_KEY_ROW_KEYS)
    }

    fun configureKeys(keys: List<String>) {
        currentKeys = keys
        container.removeAllViews()
        btnCtrl = null
        btnAlt = null

        for (key in keys) {
            when (key) {
                "Tab" -> addKeyButton("Tab") { onKeyAction?.invoke(KeyAction.TAB) }
                "Ctrl" -> {
                    btnCtrl = addKeyButton("Ctrl") {
                        handleCtrlClick()
                    }
                }
                "Alt" -> {
                    btnAlt = addKeyButton("Alt") {
                        handleAltClick()
                    }
                }
                "←" -> addKeyButton("←") { onKeyAction?.invoke(KeyAction.ARROW_LEFT) }
                "↑" -> addKeyButton("↑") { onKeyAction?.invoke(KeyAction.ARROW_UP) }
                "↓" -> addKeyButton("↓") { onKeyAction?.invoke(KeyAction.ARROW_DOWN) }
                "→" -> addKeyButton("→") { onKeyAction?.invoke(KeyAction.ARROW_RIGHT) }
                "Home" -> addKeyButton("Home") { onKeyAction?.invoke(KeyAction.HOME) }
                "End" -> addKeyButton("End") { onKeyAction?.invoke(KeyAction.END) }
                "Del" -> addKeyButton("Del") { onKeyAction?.invoke(KeyAction.FORWARD_DELETE) }
                "PgUp" -> addKeyButton("PgUp") { onKeyAction?.invoke(KeyAction.PAGE_UP) }
                "PgDn" -> addKeyButton("PgDn") { onKeyAction?.invoke(KeyAction.PAGE_DOWN) }
                "Undo" -> addKeyButton("Undo") { onKeyAction?.invoke(KeyAction.UNDO) }
                "Redo" -> addKeyButton("Redo") { onKeyAction?.invoke(KeyAction.REDO) }
                "Find" -> addKeyButton("Find") { onKeyAction?.invoke(KeyAction.FIND) }
                else -> {
                    // Symbol or custom key
                    addKeyButton(key) { onInsertText?.invoke(key) }
                }
            }
        }
        updateModifierButtonStyles()
    }

    private fun addKeyButton(label: String, onClick: (View) -> Unit): Button {
        val btn = Button(context, null, android.R.attr.buttonStyleSmall).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            styleKey(this, ModifierState.OFF)
            minHeight = 0
            minimumHeight = dpToPx(36)
            setPadding(dpToPx(10), 0, dpToPx(10), 0)
            isFocusable = false
            isFocusableInTouchMode = false

            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dpToPx(36)
            ).apply {
                marginEnd = dpToPx(4)
            }
            layoutParams = lp

            setOnClickListener(onClick)
        }
        container.addView(btn)
        return btn
    }

    private fun handleCtrlClick() {
        val now = android.os.SystemClock.uptimeMillis()
        ctrlState = when {
            ctrlState == ModifierState.OFF -> ModifierState.ONCE
            ctrlState == ModifierState.ONCE && (now - lastCtrlClickTime <= doubleTapTimeoutMs) -> ModifierState.LOCKED
            else -> ModifierState.OFF
        }
        lastCtrlClickTime = now
        updateModifierButtonStyles()
    }

    private fun handleAltClick() {
        val now = android.os.SystemClock.uptimeMillis()
        altState = when {
            altState == ModifierState.OFF -> ModifierState.ONCE
            altState == ModifierState.ONCE && (now - lastAltClickTime <= doubleTapTimeoutMs) -> ModifierState.LOCKED
            else -> ModifierState.OFF
        }
        lastAltClickTime = now
        updateModifierButtonStyles()
    }

    private fun updateModifierButtonStyles() {
        btnCtrl?.let { styleKey(it, ctrlState) }
        btnAlt?.let { styleKey(it, altState) }
    }

    private fun styleKey(button: Button, state: ModifierState) {
        val active = state != ModifierState.OFF
        button.setBackgroundColor(if (active) palette.accent else palette.surfacePopup)
        button.setTextColor(if (active) palette.onAccent else palette.textPrimary)
        button.paint.isUnderlineText = state == ModifierState.LOCKED
        button.invalidate()
    }

    fun setCtrlState(state: ModifierState) {
        ctrlState = state
        updateModifierButtonStyles()
    }

    fun setAltState(state: ModifierState) {
        altState = state
        updateModifierButtonStyles()
    }

    fun isCtrlActive(): Boolean = ctrlState != ModifierState.OFF
    fun isAltActive(): Boolean = altState != ModifierState.OFF

    fun consumeModifiersAfterKey() {
        if (ctrlState == ModifierState.ONCE) {
            ctrlState = ModifierState.OFF
        }
        if (altState == ModifierState.ONCE) {
            altState = ModifierState.OFF
        }
        updateModifierButtonStyles()
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }
}
