package com.texto.ui

import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.texto.R
import com.texto.core.DocumentWrapper
import com.texto.editor.EditorView

class MainActivity : AppCompatActivity() {

    private lateinit var editorView: EditorView
    private lateinit var titleText: TextView
    private lateinit var statusText: TextView

    private var activeDocument: DocumentWrapper? = null

    private val openDocumentLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri?.let { openUri(it) }
        }

    private val saveDocumentLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
            uri?.let { saveToUri(it) }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        editorView = findViewById(R.id.editorView)
        titleText = findViewById(R.id.titleText)
        statusText = findViewById(R.id.statusText)

        val btnOpen = findViewById<Button>(R.id.btnOpen)
        val btnSave = findViewById<Button>(R.id.btnSave)

        btnOpen.setOnClickListener {
            openDocumentLauncher.launch(arrayOf("*/*"))
        }

        btnSave.setOnClickListener {
            saveDocumentLauncher.launch("document.txt")
        }

        // Initialize with default welcoming document
        val initialDoc = DocumentWrapper.createEmpty()
        initialDoc.insert(
            0,
            """// Welcome to Texto!
// Fast, phone-first plain text editor powered by Rust.
//
// Features in Phase 2:
// - Custom Canvas-drawn EditorView
// - Monospace typography & dynamic line numbers gutter
// - Fast fling scrolling with OverScroller
// - Pinch-to-zoom font sizing (8sp - 36sp)
// - Only visible lines windowed per frame

fn main() {
    println!("Hello from Texto Viewer!");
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
                updateUI()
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
        updateUI()
    }

    private fun updateUI() {
        val doc = activeDocument ?: return
        val lineCount = doc.getLineCount()
        val encoding = doc.getEncoding()
        val lineEnding = if (doc.getLineEnding() == "\r\n") "CRLF" else "LF"
        val modified = if (doc.isModified()) " • Modified" else ""

        statusText.text = "Lines: $lineCount · $encoding · $lineEnding$modified"
    }

    override fun onDestroy() {
        super.onDestroy()
        editorView.document = null
        activeDocument?.close()
        activeDocument = null
    }
}
