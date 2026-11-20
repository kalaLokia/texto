package com.texto.editor

import android.content.Context
import android.graphics.Color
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

    init {
        isHorizontalScrollBarEnabled = false
        setBackgroundColor(Color.parseColor("#1E1E1E"))
        addView(
            container,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        )
        configureKeys(com.texto.data.SettingsStore.DEFAULT_KEY_ROW_KEYS)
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
                        ctrlState = nextModifierState(ctrlState)
                        updateModifierButtonStyles()
                    }
                }
                "Alt" -> {
                    btnAlt = addKeyButton("Alt") {
                        altState = nextModifierState(altState)
                        updateModifierButtonStyles()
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
            setTextColor(Color.parseColor("#DDDDDD"))
            setBackgroundColor(Color.parseColor("#2A2A2A"))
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

    private fun nextModifierState(current: ModifierState): ModifierState {
        return if (current == ModifierState.OFF) ModifierState.ONCE else ModifierState.OFF
    }

    private fun updateModifierButtonStyles() {
        btnCtrl?.let { btn ->
            val isActive = ctrlState != ModifierState.OFF
            btn.setBackgroundColor(
                if (isActive) Color.parseColor("#B69CFF") else Color.parseColor("#2A2A2A")
            )
            btn.setTextColor(
                if (isActive) Color.parseColor("#1C1233") else Color.parseColor("#DDDDDD")
            )
        }

        btnAlt?.let { btn ->
            val isActive = altState != ModifierState.OFF
            btn.setBackgroundColor(
                if (isActive) Color.parseColor("#B69CFF") else Color.parseColor("#2A2A2A")
            )
            btn.setTextColor(
                if (isActive) Color.parseColor("#1C1233") else Color.parseColor("#DDDDDD")
            )
        }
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
