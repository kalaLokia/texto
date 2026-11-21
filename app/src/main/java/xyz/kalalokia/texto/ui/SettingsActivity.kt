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
        findViewById<android.view.View>(R.id.rowTerminalCli).setOnClickListener {
            showTerminalCliDialog()
        }
    }

    private fun showTerminalCliDialog() {
        val script = """
INSTALL_PATH="${'$'}{PREFIX:-/data/local/tmp}/bin/texto"
[ ! -d "${'$'}{PREFIX:-/data/local/tmp}/bin" ] && INSTALL_PATH="${'$'}{PREFIX:-/data/local/tmp}/texto"

cat << 'EOF' > "${'$'}INSTALL_PATH"
#!/bin/sh
# 'texto' CLI - Universal launcher for Android terminals & Termux
if [ ${'$'}# -eq 0 ]; then
  am start -n xyz.kalalokia.texto/.ui.MainActivity > /dev/null 2>&1
  exit 0
fi
for arg in "${'$'}@"; do
  if [ "${'$'}arg" = "." ]; then
    am start -a android.intent.action.VIEW -d "file://${'$'}(pwd)" -t "text/*" -n xyz.kalalokia.texto/.ui.MainActivity > /dev/null 2>&1
    continue
  fi
  TARGET=${'$'}(realpath "${'$'}arg" 2>/dev/null || echo "${'$'}(pwd)/${'$'}arg")
  if [ -d "${'$'}TARGET" ]; then
    am start -a android.intent.action.VIEW -d "file://${'$'}TARGET" -t "text/*" -n xyz.kalalokia.texto/.ui.MainActivity > /dev/null 2>&1
  else
    [ ! -e "${'$'}TARGET" ] && touch "${'$'}TARGET" 2>/dev/null
    which termux-open >/dev/null 2>&1 && termux-open --send "${'$'}TARGET" 2>/dev/null || \
    am start -a android.intent.action.VIEW -d "file://${'$'}TARGET" -t "text/*" -n xyz.kalalokia.texto/.ui.MainActivity > /dev/null 2>&1
  fi
done
EOF
chmod +x "${'$'}INSTALL_PATH"
[ -z "${'$'}PREFIX" ] && alias texto="${'$'}INSTALL_PATH"
        """.trimIndent()

        val message = """
Run 'texto' from any terminal (Termux, ADB, or local shell)!

Commands:
• texto <file>     Open or create file
• texto .          Open text files in current directory
• texto            Open Texto app

Installation:
• Termux: Tap 'Copy Script', paste, and hit Enter (installs to ${'$'}PREFIX/bin/texto).
• Standard Terminal / ADB: Tap 'Copy Script', paste, and hit Enter (installs to /data/local/tmp/texto with an alias).
        """.trimIndent()

        AlertDialog.Builder(this)
            .setTitle("Terminal CLI (Termux & ADB)")
            .setMessage(message)
            .setPositiveButton("Copy Script") { _, _ ->
                val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("texto CLI setup", script))
                android.widget.Toast.makeText(this, "CLI setup script copied to clipboard", android.widget.Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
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
