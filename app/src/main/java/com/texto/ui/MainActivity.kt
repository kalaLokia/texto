package com.texto.ui

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.texto.R
import com.texto.core.DocumentWrapper
import com.texto.editor.EditorView
import com.texto.editor.ExtraKeyRow
import com.texto.editor.ViewportMath
import kotlin.math.max

class MainActivity : AppCompatActivity() {

    private lateinit var editorView: EditorView
    private lateinit var extraKeyRow: ExtraKeyRow
    private lateinit var titleText: TextView
    private lateinit var statusText: TextView
    private lateinit var btnModeToggle: Button

    private var activeDocument: DocumentWrapper? = null
    private var isImeVisible: Boolean = false

    private val openDocumentLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri?.let { openUri(it) }
        }

    private val saveDocumentLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
            uri?.let { saveToUri(it) }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val rootLayout = findViewById<View>(R.id.rootLayout)
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { view, insets ->
            val imeInsets = insets.getInsets(WindowInsetsCompat.Type.ime())
            val sysInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            isImeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            updateExtraKeyRowVisibility()

            view.setPadding(
                sysInsets.left,
                sysInsets.top,
                sysInsets.right,
                max(sysInsets.bottom, imeInsets.bottom)
            )
            insets
        }

        editorView = findViewById(R.id.editorView)
        extraKeyRow = findViewById(R.id.extraKeyRow)
        titleText = findViewById(R.id.titleText)
        statusText = findViewById(R.id.statusText)
        btnModeToggle = findViewById(R.id.btnModeToggle)

        val btnOpen = findViewById<Button>(R.id.btnOpen)
        val btnSave = findViewById<Button>(R.id.btnSave)

        btnOpen.setOnClickListener {
            openDocumentLauncher.launch(arrayOf("*/*"))
        }

        btnSave.setOnClickListener {
            saveDocumentLauncher.launch("document.txt")
        }

        btnModeToggle.setOnClickListener {
            val doc = activeDocument
            if (doc != null && doc.isReadOnly()) {
                Toast.makeText(this, "File is read-only", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            editorView.isEditable = !editorView.isEditable
            if (editorView.isEditable) {
                editorView.requestFocus()
                editorView.showKeyboard()
            }
            updateModeToggleUI()
        }

        editorView.onSelectionChangedListener = { line, col, selectionLen ->
            updateStatusUI(line, col, selectionLen)
        }

        editorView.onDocumentModifiedListener = {
            updateStatusUI()
        }

        extraKeyRow.onKeyAction = { action ->
            when (action) {
                ExtraKeyRow.KeyAction.TAB -> editorView.insertTextAtCursor("    ")
                ExtraKeyRow.KeyAction.ARROW_LEFT -> editorView.moveCursorLeft()
                ExtraKeyRow.KeyAction.ARROW_RIGHT -> editorView.moveCursorRight()
                ExtraKeyRow.KeyAction.ARROW_UP -> editorView.moveCursorUp()
                ExtraKeyRow.KeyAction.ARROW_DOWN -> editorView.moveCursorDown()
                ExtraKeyRow.KeyAction.HOME -> editorView.moveCursorHome()
                ExtraKeyRow.KeyAction.END -> editorView.moveCursorEnd()
                ExtraKeyRow.KeyAction.FORWARD_DELETE -> editorView.deleteForward()
                ExtraKeyRow.KeyAction.PAGE_UP -> {
                    val currentLine = ViewportMath.computeFirstVisibleLine(editorView.scrollYOffset, editorView.lineHeight)
                    editorView.scrollToLine((currentLine - 20).coerceAtLeast(0))
                }
                ExtraKeyRow.KeyAction.PAGE_DOWN -> {
                    val currentLine = ViewportMath.computeFirstVisibleLine(editorView.scrollYOffset, editorView.lineHeight)
                    editorView.scrollToLine(currentLine + 20)
                }
                ExtraKeyRow.KeyAction.UNDO -> editorView.undo()
                ExtraKeyRow.KeyAction.REDO -> editorView.redo()
                ExtraKeyRow.KeyAction.FIND -> {
                    Toast.makeText(this, "Find will be available in Phase 5", Toast.LENGTH_SHORT).show()
                }
            }
            extraKeyRow.consumeModifiersAfterKey()
        }

        // Initialize with default document
        val initialDoc = DocumentWrapper.createEmpty()
        initialDoc.insert(
            0,
            """// Welcome to Texto!
// Fast, phone-first plain text editor powered by Rust.
//
// Phase 3 Editing Features:
// - Interactive typing & backspace via Android IME
// - Blinking cursor & line/col tracking in status bar
// - Extra key row: Tab, Arrows, Home, End, Del, PgUp, PgDn, Undo, Redo
// - View mode / Edit mode one-tap toggle

fn main() {
    println!("Type anywhere to edit this file!");
}
"""
        )
        setActiveDocument(initialDoc, "Welcome.rs")
    }

    fun openUri(uri: Uri) {
        try {
            val doc = DocumentWrapper.openUri(this, uri)
            val fileName = uri.lastPathSegment ?: "Document"
            setActiveDocument(doc, fileName)
            Toast.makeText(this, "Opened ${doc.getLineCount()} lines", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Failed to open: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    fun saveToUri(uri: Uri) {
        try {
            val doc = activeDocument ?: return
            val success = doc.saveToUri(this, uri)
            if (success) {
                updateStatusUI()
                Toast.makeText(this, "Saved successfully", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Save failed", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Failed to save: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    fun setActiveDocument(doc: DocumentWrapper, title: String = "Untitled") {
        activeDocument?.close()
        activeDocument = doc
        editorView.document = doc
        editorView.scrollToLine(0)
        titleText.text = title
        updateModeToggleUI()
        updateStatusUI()
    }

    private fun updateExtraKeyRowVisibility() {
        val shouldShow = isImeVisible && editorView.isEditable && (activeDocument?.isReadOnly() != true)
        extraKeyRow.visibility = if (shouldShow) View.VISIBLE else View.GONE
    }

    private fun updateModeToggleUI() {
        val doc = activeDocument
        if (doc != null && doc.isReadOnly()) {
            btnModeToggle.text = "Locked"
            btnModeToggle.isEnabled = false
        } else if (editorView.isEditable) {
            btnModeToggle.text = "View"
            btnModeToggle.isEnabled = true
        } else {
            btnModeToggle.text = "Edit"
            btnModeToggle.isEnabled = true
        }
        updateExtraKeyRowVisibility()
    }

    private fun updateStatusUI(line: Int = 0, col: Int = 0, selectionLen: Int = 0) {
        val doc = activeDocument ?: return
        val encoding = doc.getEncoding()
        val lineEnding = if (doc.getLineEnding() == "\r\n") "CRLF" else "LF"
        val modified = if (doc.isModified()) " • Modified" else ""

        val posText = if (selectionLen > 0) {
            "$selectionLen chars selected"
        } else {
            "Ln ${line + 1}, Col ${col + 1}"
        }

        statusText.text = "$posText · $encoding · $lineEnding · Plain Text$modified"
    }

    override fun onDestroy() {
        super.onDestroy()
        editorView.document = null
        activeDocument?.close()
        activeDocument = null
    }
}
