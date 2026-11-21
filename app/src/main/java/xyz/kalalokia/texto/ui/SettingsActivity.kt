package xyz.kalalokia.texto.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.materialswitch.MaterialSwitch
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.data.SettingsStore

class SettingsActivity : AppCompatActivity() {

    private lateinit var settingsStore: SettingsStore

    private lateinit var switchLineNumbers: MaterialSwitch
    private lateinit var switchStatusBar: MaterialSwitch
    private lateinit var switchWordWrap: MaterialSwitch
    private lateinit var switchHighlightCurrentLine: MaterialSwitch
    private lateinit var switchShowWhitespace: MaterialSwitch
    private lateinit var tvFontSizeValue: TextView
    private lateinit var tvFontFamilyValue: TextView
    private lateinit var tvThemeValue: TextView
    private lateinit var switchTabStrip: MaterialSwitch
    private lateinit var switchFullscreen: MaterialSwitch

    private lateinit var switchOpenInViewMode: MaterialSwitch
    private lateinit var tvTabWidthValue: TextView
    private lateinit var switchUseSpaces: MaterialSwitch
    private lateinit var switchKeepScreenOn: MaterialSwitch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_settings)

        val root = findViewById<View>(R.id.settingsRoot)
        val topBar = findViewById<View>(R.id.settingsTopBar)
        val topBarBaseHeight = (52 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val sysInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            topBar.setPadding(
                topBar.paddingLeft,
                sysInsets.top,
                topBar.paddingRight,
                topBar.paddingBottom
            )
            topBar.layoutParams.height = topBarBaseHeight + sysInsets.top
            root.setPadding(sysInsets.left, 0, sysInsets.right, sysInsets.bottom)
            insets
        }

        settingsStore = SettingsStore(this)

        val btnBack = findViewById<ImageButton>(R.id.btnSettingsBack)
        btnBack.setOnClickListener { finish() }

        // Display
        switchLineNumbers = findViewById(R.id.switchLineNumbers)
        switchStatusBar = findViewById(R.id.switchStatusBar)
        switchWordWrap = findViewById(R.id.switchWordWrap)
        switchHighlightCurrentLine = findViewById(R.id.switchHighlightCurrentLine)
        switchShowWhitespace = findViewById(R.id.switchShowWhitespace)
        tvFontSizeValue = findViewById(R.id.tvFontSizeValue)
        tvFontFamilyValue = findViewById(R.id.tvFontFamilyValue)
        tvThemeValue = findViewById(R.id.tvThemeValue)
        switchTabStrip = findViewById(R.id.switchTabStrip)
        switchFullscreen = findViewById(R.id.switchFullscreen)

        // Editing
        switchOpenInViewMode = findViewById(R.id.switchOpenInViewMode)
        tvTabWidthValue = findViewById(R.id.tvTabWidthValue)
        switchUseSpaces = findViewById(R.id.switchUseSpaces)
        switchKeepScreenOn = findViewById(R.id.switchKeepScreenOn)

        bindCurrentValues()
        setupListeners()
    }

    override fun onResume() {
        super.onResume()
        bindCurrentValues()
    }

    private fun bindCurrentValues() {
        switchLineNumbers.isChecked = settingsStore.showLineNumbers
        switchStatusBar.isChecked = settingsStore.showStatusBar
        switchWordWrap.isChecked = settingsStore.wordWrap
        switchHighlightCurrentLine.isChecked = settingsStore.highlightCurrentLine
        switchShowWhitespace.isChecked = settingsStore.showWhitespace
        tvFontSizeValue.text = "${settingsStore.fontSizeSp.toInt()} sp"
        tvFontFamilyValue.text = settingsStore.fontFamily
        tvThemeValue.text = when (settingsStore.theme.uppercase()) {
            "DARK" -> "Dark"
            "AMOLED" -> "AMOLED Black"
            "LIGHT" -> "Light"
            else -> "Follow System"
        }
        switchTabStrip.isChecked = settingsStore.tabStripEnabled
        switchFullscreen.isChecked = settingsStore.fullscreenMode

        switchOpenInViewMode.isChecked = settingsStore.openInViewMode
        tvTabWidthValue.text = settingsStore.tabWidth.toString()
        switchUseSpaces.isChecked = settingsStore.useSpacesForTab
        switchKeepScreenOn.isChecked = settingsStore.keepScreenOn
    }

    private fun setupListeners() {
        switchLineNumbers.setOnCheckedChangeListener { _, isChecked ->
            settingsStore.showLineNumbers = isChecked
        }
        switchStatusBar.setOnCheckedChangeListener { _, isChecked ->
            settingsStore.showStatusBar = isChecked
        }
        switchWordWrap.setOnCheckedChangeListener { _, isChecked ->
            settingsStore.wordWrap = isChecked
        }
        switchHighlightCurrentLine.setOnCheckedChangeListener { _, isChecked ->
            settingsStore.highlightCurrentLine = isChecked
        }
        switchShowWhitespace.setOnCheckedChangeListener { _, isChecked ->
            settingsStore.showWhitespace = isChecked
        }
        switchTabStrip.setOnCheckedChangeListener { _, isChecked ->
            settingsStore.tabStripEnabled = isChecked
        }
        switchFullscreen.setOnCheckedChangeListener { _, isChecked ->
            settingsStore.fullscreenMode = isChecked
        }

        switchOpenInViewMode.setOnCheckedChangeListener { _, isChecked ->
            settingsStore.openInViewMode = isChecked
        }
        switchUseSpaces.setOnCheckedChangeListener { _, isChecked ->
            settingsStore.useSpacesForTab = isChecked
        }
        switchKeepScreenOn.setOnCheckedChangeListener { _, isChecked ->
            settingsStore.keepScreenOn = isChecked
        }

        findViewById<android.view.View>(R.id.rowFontSize).setOnClickListener {
            showFontSizeDialog()
        }
        findViewById<android.view.View>(R.id.rowFontFamily).setOnClickListener {
            showFontFamilyDialog()
        }
        findViewById<android.view.View>(R.id.rowTheme).setOnClickListener {
            showThemeDialog()
        }
        findViewById<android.view.View>(R.id.rowTabWidth).setOnClickListener {
            showTabWidthDialog()
        }
        findViewById<android.view.View>(R.id.rowKeyRowCustomizer).setOnClickListener {
            startActivity(Intent(this, KeyRowCustomizerActivity::class.java))
        }
    }

    private fun showFontSizeDialog() {
        val sizes = arrayOf(10f, 12f, 14f, 16f, 18f, 20f, 24f)
        val display = sizes.map { "${it.toInt()} sp" }.toTypedArray()
        val currentIdx = sizes.indexOfFirst { it == settingsStore.fontSizeSp }.coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("Font size")
            .setSingleChoiceItems(display, currentIdx) { dialog, which ->
                settingsStore.fontSizeSp = sizes[which]
                tvFontSizeValue.text = display[which]
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showFontFamilyDialog() {
        val families = arrayOf("Monospace", "Sans-Serif", "Serif")
        val currentIdx = families.indexOfFirst { it.equals(settingsStore.fontFamily, ignoreCase = true) }.coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("Font family")
            .setSingleChoiceItems(families, currentIdx) { dialog, which ->
                settingsStore.fontFamily = families[which]
                tvFontFamilyValue.text = families[which]
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showThemeDialog() {
        val themes = arrayOf("FOLLOW_SYSTEM", "DARK", "AMOLED", "LIGHT")
        val display = arrayOf("Follow System", "Dark", "AMOLED Black", "Light")
        val currentIdx = themes.indexOfFirst { it.equals(settingsStore.theme, ignoreCase = true) }.coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("Theme")
            .setSingleChoiceItems(display, currentIdx) { dialog, which ->
                settingsStore.theme = themes[which]
                tvThemeValue.text = display[which]
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showTabWidthDialog() {
        val widths = arrayOf(2, 4, 8)
        val display = arrayOf("2 spaces", "4 spaces", "8 spaces")
        val currentIdx = widths.indexOfFirst { it == settingsStore.tabWidth }.coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("Tab width")
            .setSingleChoiceItems(display, currentIdx) { dialog, which ->
                settingsStore.tabWidth = widths[which]
                tvTabWidthValue.text = widths[which].toString()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
