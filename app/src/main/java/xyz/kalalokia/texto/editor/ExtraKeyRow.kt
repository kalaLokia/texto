package xyz.kalalokia.texto.editor

import android.content.Context
import xyz.kalalokia.texto.theme.EditorTheme
import android.util.AttributeSet
import android.view.Gravity
import xyz.kalalokia.texto.R
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatButton
import androidx.core.graphics.withTranslation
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

    private class Modifiers {
        val states = mutableMapOf("Ctrl" to ModifierState.OFF, "Alt" to ModifierState.OFF, "Shift" to ModifierState.OFF)
        var lastKey = ""
        var lastTap = 0L
        val rows = mutableListOf<ExtraKeyRow>()

        fun update(key: String, state: ModifierState) {
            if (states[key] == state) return
            states[key] = state
            rows.forEach { row -> row.buttons[key]?.let { row.styleKey(it, state) } }
        }
    }

    private var modifiers = Modifiers().also { it.rows.add(this) }
    internal var preview = false
    private val buttons = mutableMapOf<String, KeyButton>()

    // Overlay the lock so toggling a modifier never shifts neighboring keys.
    private inner class KeyButton(context: Context) : AppCompatButton(context, null, android.R.attr.buttonStyleSmall) {
        var lock: android.graphics.drawable.Drawable? = null

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            lock?.let { icon ->
                canvas.withTranslation((width - dp(13)).toFloat(), dp(2).toFloat()) { icon.draw(this) }
            }
        }
    }
    val ctrlState get() = modifiers.states.getValue("Ctrl")
    val altState get() = modifiers.states.getValue("Alt")
    val shiftState get() = modifiers.states.getValue("Shift")

    internal fun bindTo(main: ExtraKeyRow) {
        modifiers.rows.remove(this)
        modifiers = main.modifiers
        modifiers.rows.add(this)
        onKeyAction = { main.onKeyAction?.invoke(it) }
        onInsertText = { main.onInsertText?.invoke(it) }
    }

    private val container = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(2), 0, dp(2))
    }

    var currentKeys: List<String> = emptyList()
        private set

    enum class KeyAction(val label: String, val icon: Int = 0) {
        TAB("Tab", R.drawable.ic_tab_key),
        ARROW_LEFT("←"), ARROW_RIGHT("→"), ARROW_UP("↑"), ARROW_DOWN("↓"),
        HOME("Home"), END("End"), FORWARD_DELETE("Del"), PAGE_UP("PgUp"), PAGE_DOWN("PgDn"),
        UNDO("Undo", R.drawable.ic_undo), REDO("Redo", R.drawable.ic_redo), FIND("Find", R.drawable.ic_find),
        INDENT("Indent", R.drawable.ic_indent), OUTDENT("Outdent", R.drawable.ic_outdent),
        SELECT_LINE("Select line", R.drawable.ic_select_line), COPY("Copy", R.drawable.ic_copy_value),
        PASTE("Paste", R.drawable.ic_paste),
        REPLACE("Replace"), GOTO("Go to line"), READER("Markdown Reader"), WRAP("Toggle word wrap"),
        BOOKMARK("Toggle bookmark"), PREVIOUS("Previous tab"), NEXT("Next tab"), MANAGER("Tab manager"),
        UP("Move up", R.drawable.ic_move_up), DOWN("Move down", R.drawable.ic_move_down),
        DUPLICATE("Duplicate", R.drawable.ic_duplicate),
        COPY_LINES("Copy lines", R.drawable.ic_copy_value), ABOVE("Insert above", R.drawable.ic_above),
        BELOW("Insert below", R.drawable.ic_below), JOIN("Join lines", R.drawable.ic_join),
        COMMENT("Toggle comment", R.drawable.ic_comment), TRIM("Trim line ends", R.drawable.ic_trim),
        CASE("Change case", R.drawable.ic_case), SORT("Sort lines", R.drawable.ic_sort),
        UNIQUE("Remove duplicates", R.drawable.ic_unique), CONVERT("Tabs and spaces", R.drawable.ic_spaces),
        DELETE("Delete lines", R.drawable.ic_delete_lines)
    }

    private var palette = EditorTheme.DARK
    private val alternatives = mapOf(
        "(" to ")", ")" to "(", "[" to "]", "]" to "[", "{" to "}", "}" to "{",
        "<" to ">", ">" to "<", "/" to "\\", "\\" to "/", "'" to "\"", "\"" to "'",
        ":" to ";", ";" to ":"
    )
    private var repeating: KeyButton? = null
    private val repeatKey = object : Runnable {
        override fun run() {
            val button = repeating ?: return
            if (!button.isPressed || !button.isShown || !button.isEnabled || dragging) return
            button.performClick()
            if (repeating === button) postDelayed(this, 75)
        }
    }

    private fun stopRepeat() {
        repeating = null
        removeCallbacks(repeatKey)
    }

    // All rows share one editor. A held gesture must never follow a tab
    // switch, even when it hasn't reached Android's long-press timeout yet.
    internal fun cancelInputGestures() {
        for (row in modifiers.rows) {
            row.stopRepeat()
            row.cancelPendingInputEvents()
            row.buttons.values.forEach { it.isPressed = false }
        }
    }

    override fun onDetachedFromWindow() {
        stopRepeat()
        super.onDetachedFromWindow()
    }

    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var dragging = false

    init {
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(14))
        setBackgroundColor(palette.surface)
        addView(container, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        configureKeys(xyz.kalalokia.texto.data.SettingsStore.DEFAULT_KEY_ROW_KEYS)
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                stopRepeat()
                downX = event.x
                dragging = false
            }
            android.view.MotionEvent.ACTION_MOVE -> if (!dragging && kotlin.math.abs(event.x - downX) > slop) {
                stopRepeat()
                dragging = true
                // Also suppress the tap on short rows that cannot scroll.
                container.cancelPendingInputEvents()
            }
        }
        if (event.actionMasked == android.view.MotionEvent.ACTION_UP ||
            event.actionMasked == android.view.MotionEvent.ACTION_CANCEL) stopRepeat()
        return super.dispatchTouchEvent(event)
    }

    override fun onInterceptTouchEvent(event: android.view.MotionEvent): Boolean {
        val intercepted = super.onInterceptTouchEvent(event)
        return intercepted || (dragging && event.actionMasked == android.view.MotionEvent.ACTION_MOVE)
    }

    fun applyPalette(value: EditorTheme) {
        palette = value
        setBackgroundColor(value.surface)
        buttons.forEach { (key, button) -> styleKey(button, state(key)) }
    }

    fun configureKeys(keys: List<String>) {
        if (keys == currentKeys) return
        stopRepeat()
        currentKeys = keys.toList()
        container.removeAllViews()
        buttons.clear()
        for (key in keys) {
            val action = KeyAction.entries.firstOrNull { it.label == key }
            val icon = if (key == "Shift") R.drawable.ic_shift else action?.icon ?: 0
            val button = KeyButton(context).apply {
                tag = key
                text = if (icon == 0) key else ""
                textSize = if (key in listOf("←", "↑", "↓", "→")) 19f else 13f
                isAllCaps = false
                isSingleLine = true
                minHeight = 0
                minimumHeight = 0
                minWidth = dp(44)
                minimumWidth = dp(44)
                gravity = Gravity.CENTER
                isFocusable = true
                isFocusableInTouchMode = false
                setPadding(dp(8), 0, dp(8), 0)
                tooltipText = name(key)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)).apply {
                    marginEnd = dp(4)
                }
                setOnClickListener {
                    if (preview) return@setOnClickListener
                    when {
                        key in modifiers.states -> tapModifier(key)
                        action != null -> onKeyAction?.invoke(action)
                        else -> onInsertText?.invoke(key)
                    }
                }
                val alternate = alternatives[key]
                val repeatable = key in listOf("←", "↑", "↓", "→", "PgUp", "PgDn", "Del")
                if (repeatable || alternate != null) {
                    tooltipText = null
                    setOnLongClickListener {
                        if (!preview && !dragging) {
                            if (alternate != null) onInsertText?.invoke(alternate)
                            else {
                                stopRepeat()
                                repeating = this
                                repeatKey.run()
                            }
                        }
                        true
                    }
                }
                setOnFocusChangeListener { v, focused ->
                    styleKey(this, state(key))
                    if (focused) v.requestRectangleOnScreen(android.graphics.Rect(0, 0, v.width, v.height))
                }
            }
            buttons[key] = button
            styleKey(button, state(key))
            container.addView(button)
        }
    }

    private fun name(key: String) = when (key) {
        "←" -> "Left"
        "→" -> "Right"
        "↑" -> "Up"
        "↓" -> "Down"
        "PgUp" -> "Page up"
        "PgDn" -> "Page down"
        "Del" -> "Delete forward"
        else -> key
    }

    private fun state(key: String) = modifiers.states[key] ?: ModifierState.OFF

    private fun tapModifier(key: String) {
        val now = android.os.SystemClock.uptimeMillis()
        val next = when {
            state(key) == ModifierState.OFF -> ModifierState.ONCE
            state(key) == ModifierState.ONCE && modifiers.lastKey == key &&
                now - modifiers.lastTap <= 500L -> ModifierState.LOCKED
            else -> ModifierState.OFF
        }
        modifiers.lastKey = key
        modifiers.lastTap = now
        modifiers.update(key, next)
    }

    private fun styleKey(button: KeyButton, state: ModifierState) {
        val key = button.tag as String
        val active = state != ModifierState.OFF
        val tint = when {
            active -> palette.onAccent
            key == KeyAction.DELETE.label -> palette.danger
            else -> palette.textPrimary
        }
        val shape = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(9).toFloat()
            setColor(if (active) palette.accent else palette.surfacePopup)
            if (button.isFocused) setStroke(dp(2), if (active) tint else palette.accent)
        }
        button.background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x33888888), shape, null)
        button.setTextColor(tint)
        button.isSelected = active
        button.contentDescription = name(key) + alternatives[key]?.let { ", hold for $it" }.orEmpty() + when (state) {
            ModifierState.OFF -> ""
            ModifierState.ONCE -> ", active"
            ModifierState.LOCKED -> ", locked"
        }
        val icon = if (key == "Shift") R.drawable.ic_shift else KeyAction.entries.firstOrNull { it.label == key }?.icon ?: 0
        fun drawable(id: Int, size: Int) = AppCompatResources.getDrawable(context, id)!!.mutate().apply {
            setTint(tint)
            setBounds(0, 0, dp(size), dp(size))
        }
        button.lock = if (state == ModifierState.LOCKED) drawable(R.drawable.ic_lock, 11) else null
        if (icon != 0) {
            button.setPadding(dp(11), 0, dp(11), 0)
            button.setCompoundDrawables(drawable(icon, 22), null, null, null)
        }
        button.invalidate()
    }

    internal fun available(key: String, enabled: Boolean) {
        val button = buttons[key] ?: return
        if (button.isEnabled == enabled) return
        button.isEnabled = enabled
        button.alpha = if (enabled) 1f else 0.38f
    }

    fun setCtrlState(state: ModifierState) = modifiers.update("Ctrl", state)
    fun setAltState(state: ModifierState) = modifiers.update("Alt", state)
    fun isCtrlActive() = ctrlState != ModifierState.OFF
    fun isAltActive() = altState != ModifierState.OFF
    fun isShiftActive() = shiftState != ModifierState.OFF

    fun consumeModifiersAfterKey() {
        if (modifiers.lastKey.isEmpty() && ctrlState != ModifierState.ONCE && altState != ModifierState.ONCE &&
            shiftState != ModifierState.ONCE) return
        modifiers.lastKey = ""
        modifiers.states.forEach { (key, state) ->
            if (state == ModifierState.ONCE) modifiers.update(key, ModifierState.OFF)
        }
    }

    internal fun clearModifiers() {
        modifiers.states.keys.forEach { modifiers.update(it, ModifierState.OFF) }
    }

    private fun dp(dp: Int) = (dp * resources.displayMetrics.density).toInt()
}
