package xyz.kalalokia.texto.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import xyz.kalalokia.texto.core.LatestTask
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.isEmpty
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlin.math.roundToInt
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.data.SettingsStore
import xyz.kalalokia.texto.theme.EditorTheme

internal fun Context.copyHelpText(label: String, value: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, value))
}

class OfflineHelpActivity : AppCompatActivity() {
    companion object {
        const val TIPS = "tips"
        const val LICENSES = "licenses"
    }

    private val store by lazy { SettingsStore(this) }
    private val palette by lazy { EditorTheme.resolve(this, store.theme, store.systemDarkAmoled) }
    private val launcher by lazy { resources.openRawResource(R.raw.texto_launcher).bufferedReader().use { it.readText() } }
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private var preview: BottomSheetDialog? = null
    private var expanded = false
    private var noticesWorker: LatestTask? = null
    private var noticeDialog: androidx.appcompat.app.AlertDialog? = null
    private var noticeSource: String? = null

    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun panel(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(14).toFloat()
    }

    private fun LinearLayout.label(value: String, size: Float = 16f, color: Int = palette.textPrimary) =
        TextView(this@OfflineHelpActivity).apply {
            text = value
            textSize = size
            setTextColor(color)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            this@label.addView(this, MATCH_PARENT, WRAP_CONTENT)
        }

    private fun LinearLayout.section(value: String) = label(value, 15f, palette.accent).apply {
        setPadding(dp(12), dp(22), dp(12), dp(6))
        setTypeface(typeface, Typeface.BOLD)
        ViewCompat.setAccessibilityHeading(this, true)
    }

    private fun LinearLayout.action(value: String, key: Int, click: ((TextView) -> Unit)? = null) =
        label(value, 16f, palette.accent).apply {
            id = key
            minHeight = dp(48)
            gravity = Gravity.CENTER
            isFocusable = true
            setBackgroundResource(android.R.drawable.list_selector_background)
            if (click != null) setOnClickListener { click(this) }
        }

    private fun LinearLayout.copy(value: String, key: Int, caption: String) {
        val description = if (value.length < 100) "$caption, $value" else caption
        val button = action(caption, key)
        button.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        button.contentDescription = description
        val restore = Runnable {
            button.text = caption
            button.contentDescription = description
        }
        button.setOnClickListener {
            copyHelpText(caption, value)
            button.text = getString(R.string.help_copied)
            button.contentDescription = button.text
            button.removeCallbacks(restore)
            button.postDelayed(restore, 1600)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        expanded = savedInstanceState?.getBoolean("expanded") == true
        val tips = intent.getBooleanExtra(TIPS, false)
        val root = column()
        setContentView(root)
        root.setBackgroundColor(palette.pageBackground)
        WindowCompat.getInsetsController(window, root).apply {
            isAppearanceLightStatusBars = palette == EditorTheme.LIGHT
            isAppearanceLightNavigationBars = palette == EditorTheme.LIGHT
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val licenses = intent.getBooleanExtra(LICENSES, false)
        title = getString(when {
            licenses -> R.string.licenses_title
            tips -> R.string.tips_title
            else -> R.string.terminal_cli
        })
        val toolbar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            addView(ImageButton(context).apply {
                id = R.id.btnSettingsBack
                setImageResource(R.drawable.ic_arrow_back)
                setColorFilter(palette.textPrimary)
                contentDescription = getString(R.string.settings_back)
                setBackgroundResource(android.R.drawable.list_selector_background)
                setOnClickListener { finish() }
            }, dp(52), dp(52))
            ViewCompat.setAccessibilityHeading(label(title.toString(), 20f), true)
        }
        root.addView(toolbar)
        if (licenses) {
            notices(root, savedInstanceState)
            return
        }
        body = column().apply { setPadding(dp(16), dp(8), dp(16), dp(24)) }
        scroll = ScrollView(this).apply {
            id = R.id.settingsScroll
            addView(body)
        }
        if (tips) tips(root) else terminal(root)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        if (!tips && savedInstanceState?.getBoolean("preview") == true) showPreview(environment())
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("notice", noticeSource)
        outState.putBoolean("expanded", expanded)
        outState.putBoolean("preview", preview?.isShowing == true)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        noticesWorker?.close()
        noticeDialog?.dismiss()
        preview?.dismiss()
        super.onDestroy()
    }

    private fun tips(root: LinearLayout) {
        val topics = listOf(
            "Switch tabs" to "Swipe left or right on the filename in the header. Tap the filename to browse open files.",
            "Bookmark a line" to "Hold a line number to add or remove a bookmark. Turn on Line numbers in Editor settings if the gutter is hidden.",
            "Read Markdown" to "In a Markdown file, hold the pencil or eye to open Reader. Go Back to return to your previous mode.",
            "Lock modifier keys" to "Tap Ctrl, Alt or Shift once for the next key. Double-tap to lock it and tap again to release it.",
            "Copy version information" to "Open Settings → About and hold the version line to copy the version and build number."
        )
        fun filter(query: String) {
            body.removeAllViews()
            for ((task, detail) in topics) {
                if (!"$task $detail".contains(query.trim(), ignoreCase = true)) continue
                body.section(task)
                body.label(detail)
            }
            if (body.isEmpty()) body.label("No tips found. Try another keyword.")
            scroll.scrollTo(0, 0)
        }
        searchBox(root, R.id.tipsQuery, R.string.tips_search).doAfterTextChanged { filter(it.toString()) }
        filter("")
    }

    private fun searchBox(root: LinearLayout, key: Int, label: Int): EditText {
        val field = EditText(this).apply {
            id = key
            setHint(label)
            setSingleLine()
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textSecondary)
            background = panel(palette.surfacePopup)
            minHeight = dp(48)
            setPadding(dp(16), 0, dp(16), 0)
        }
        root.addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            setMargins(dp(16), dp(12), dp(16), 0)
        })
        return field
    }

    private fun notices(root: LinearLayout, state: Bundle?) {
        val list = ListView(this).apply {
            id = R.id.licenseList
            divider = null
        }
        val status = TextView(this).apply {
            id = R.id.licenseStatus
            gravity = Gravity.CENTER
            setTextColor(palette.textSecondary)
            setText(R.string.licenses_loading)
        }
        val field = searchBox(root, R.id.licenseQuery, R.string.licenses_search)
        root.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        root.addView(status, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        list.emptyView = status
        list.isVisible = false
        val worker = LatestTask { runOnUiThread(it) }
        noticesWorker = worker
        worker.submit({ LicenseNotice.read(assets) }) { result ->
            val entries = result.getOrElse {
                status.setText(R.string.licenses_error)
                return@submit
            }
            val adapter = NoticeAdapter(entries, palette)
            adapter.search(field.text.toString())
            status.setText(R.string.licenses_empty)
            list.adapter = adapter
            field.doAfterTextChanged {
                adapter.search(it.toString())
                list.setSelection(0)
            }
            list.setOnItemClickListener { _, _, index, _ ->
                WindowCompat.getInsetsController(window, field).hide(WindowInsetsCompat.Type.ime())
                field.clearFocus()
                showNotice(adapter.getItem(index))
            }
            val selected = state?.getString("notice")
            entries.firstOrNull { it.source == selected }?.let { showNotice(it) }
        }
    }

    private fun showNotice(notice: LicenseNotice) {
        val details = column().apply {
            setPadding(dp(12), dp(4), dp(12), dp(16))
            setBackgroundColor(palette.surfacePopup)
            section(notice.title)
            label(notice.summary, 14f, palette.textSecondary)
            label(notice.source, 14f, palette.textSecondary).setTextIsSelectable(true)
            label(notice.text, 15f).apply {
                id = R.id.licenseText
                setTextIsSelectable(true)
            }
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setView(ScrollView(this).apply { addView(details) })
            .setPositiveButton(android.R.string.ok, null)
            .create()
        noticeDialog = dialog
        noticeSource = notice.source
        dialog.setOnDismissListener {
            noticeSource = null
            noticeDialog = null
        }
        dialog.show()
        dialog.window?.setBackgroundDrawable(panel(palette.surfacePopup))
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setTextColor(palette.accent)
    }

    private fun environment() = if (store.adbInstructions) TerminalSetup.ADB else TerminalSetup.TERMUX

    private fun terminal(root: LinearLayout) {
        val selector = RadioGroup(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for ((key, name) in listOf(R.id.cliTermux to "Termux", R.id.cliAdb to "ADB shell")) {
                addView(RadioButton(context).apply {
                    id = key
                    text = name
                    setTextColor(palette.textPrimary)
                    minHeight = dp(48)
                    isSaveEnabled = false
                }, RadioGroup.LayoutParams(0, WRAP_CONTENT, 1f))
            }
            setPadding(dp(16), 0, dp(16), 0)
            check(if (store.adbInstructions) R.id.cliAdb else R.id.cliTermux)
            setOnCheckedChangeListener { _, selected ->
                store.adbInstructions = selected == R.id.cliAdb
                expanded = false
                instructions(environment())
                scroll.scrollTo(0, 0)
            }
        }
        root.addView(selector)
        instructions(environment())
    }

    private fun destination(env: TerminalSetup) = when (env) {
        TerminalSetup.TERMUX -> "Creates or replaces \$PREFIX/bin/texto. If the bin folder is missing, the launcher goes to \$PREFIX/texto instead. Use the printed path in that case."
        TerminalSetup.ADB -> "Creates or replaces ${env.destination}. The texto alias lasts only for this shell. In a new shell use the full path."
    }

    private fun instructions(env: TerminalSetup) = with(body) {
        removeAllViews()
        val adb = env == TerminalSetup.ADB
        label(if (adb) "1. On your computer, run adb shell to enter the device shell." else
            "1. Open Termux and choose a working folder.")
        label("2. Review and copy the setup script. Texto only copies it.")
        label(if (adb) "3. Paste into the device shell and press Enter. Run texto in that session." else
            "3. Paste into Termux, press Enter and run texto. Choose Texto when opening a file.")
        label(destination(env), 14f, palette.textSecondary)
        action("View script", R.id.cliPreview) { showPreview(env) }
        copy(env.script(launcher), R.id.cliCopy, "Copy setup script")
        section("Launcher location")
        label(env.destination).typeface = Typeface.MONOSPACE
        copy(env.destination, R.id.cliDestination, "Copy location")
        section("Examples")
        for ((command, description) in TerminalSetup.examples) {
            val card = column().apply { background = panel(palette.surfacePopup) }
            card.label(description, 14f, palette.textSecondary)
            card.label(command).typeface = Typeface.MONOSPACE
            card.copy(command, View.generateViewId(), "Copy command")
            addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(8) })
        }
        section("Update or remove")
        label("To update, review and paste the new setup script in the same environment. To remove, delete only the launcher at the printed path." +
            if (adb) " Close the shell to drop the alias." else "")
        val help = column()
        val toggle = action("Troubleshooting", R.id.cliTrouble)
        addView(help)
        help.section("Command missing")
        help.label(if (adb) "Try /data/local/tmp/texto in adb shell. The alias expires when the session ends."
            else "Try the printed path. Check that \$PREFIX/bin is in PATH and that Termux is up to date.")
        help.section("Permission denied")
        help.label("Check that the shell can write the launcher folder and that Texto has access to the file. Choose a writable folder for new files.")
        help.section("File inaccessible")
        help.label("Termux home is private. For a single private file, choose Texto when termux-open prompts. For folders, use shared Android storage such as Download. Grant the required storage access in both apps. ADB shell access does not grant Texto access.")
        fun updateHelp() {
            help.isVisible = expanded
            toggle.text = if (expanded) "Hide troubleshooting" else "Show troubleshooting"
        }
        toggle.setOnClickListener {
            expanded = !expanded
            updateHelp()
            if (expanded) help.post { scroll.smoothScrollTo(0, toggle.top) }
        }
        updateHelp()
    }

    private fun showPreview(env: TerminalSetup) {
        val script = env.script(launcher)
        val sheet = BottomSheetDialog(this)
        preview = sheet
        val page = column().apply {
            setBackgroundColor(palette.surface)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val details = column()
        details.section("Setup script")
        details.label(destination(env), 14f, palette.textSecondary)
        details.addView(HorizontalScrollView(this).apply {
            addView(TextView(context).apply {
                id = R.id.cliScript
                text = script
                typeface = Typeface.MONOSPACE
                textSize = 14f
                setTextColor(palette.textPrimary)
                setTextIsSelectable(true)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = panel(palette.pageBackground)
            })
        })
        page.addView(ScrollView(this).apply { addView(details) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        page.copy(script, R.id.cliSheetCopy, "Copy setup script")
        page.action("Close", View.NO_ID) { sheet.dismiss() }
        sheet.setContentView(page)
        sheet.setOnDismissListener { preview = null }
        sheet.show()
        sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.let {
            it.layoutParams = it.layoutParams.apply { height = MATCH_PARENT }
        }
        sheet.behavior.skipCollapsed = true
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
    }
}
