package xyz.kalalokia.texto.ui

import android.content.res.ColorStateList
import com.google.android.material.materialswitch.MaterialSwitch
import xyz.kalalokia.texto.theme.EditorTheme
import kotlin.reflect.KMutableProperty0

/** Bind without publishing a preference write during inflation or refresh. */
internal fun MaterialSwitch.bindSetting(
    preference: KMutableProperty0<Boolean>, palette: EditorTheme, changed: () -> Unit = {}
) {
    setOnCheckedChangeListener(null)
    isChecked = preference.get()
    setTextColor(palette.textPrimary)
    setOnCheckedChangeListener { _, checked ->
        if (preference.get() != checked) {
            preference.set(checked)
            changed()
        }
    }
    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    trackTintList = ColorStateList(states, intArrayOf(palette.accent, palette.outline))
    thumbTintList = ColorStateList(states, intArrayOf(palette.onAccent, palette.textSecondary))
}
