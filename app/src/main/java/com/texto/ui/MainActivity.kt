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

class MainActivity : AppCompatActivity() {

    private var activeDocument: DocumentWrapper? = null
    private lateinit var statusTextView: TextView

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

        statusTextView = findViewById(R.id.sampleText)
        val btnOpen = findViewById<Button>(R.id.btnOpen)
        val btnSave = findViewById<Button>(R.id.btnSave)

        btnOpen.setOnClickListener {
            openDocumentLauncher.launch(arrayOf("*/*"))
        }

        btnSave.setOnClickListener {
            saveDocumentLauncher.launch("document.txt")
        }

        val initialDoc = DocumentWrapper.createEmpty()
        initialDoc.insert(0, "Welcome to Texto!\nA fast, phone-first plain text editor powered by Rust.\n")
        setActiveDocument(initialDoc)
    }

    fun openUri(uri: Uri) {
        try {
            val doc = DocumentWrapper.openUri(this, uri)
            setActiveDocument(doc)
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

    private fun setActiveDocument(doc: DocumentWrapper) {
        activeDocument?.close()
        activeDocument = doc
        updateUI()
    }

    private fun updateUI() {
        val doc = activeDocument ?: return
        val lineCount = doc.getLineCount()
        val encoding = doc.getEncoding()
        val lineEnding = if (doc.getLineEnding() == "\r\n") "CRLF" else "LF"
        val modified = if (doc.isModified()) " [Modified]" else ""
        val previewLines = doc.getLines(0, (lineCount - 1).coerceAtMost(5), trimNewline = true)

        val sb = StringBuilder()
        sb.append("Document Info: $encoding | $lineEnding | Lines: $lineCount$modified\n\n")
        sb.append("--- Preview ---\n")
        for ((idx, line) in previewLines.withIndex()) {
            sb.append("${idx + 1}: $line\n")
        }

        statusTextView.text = sb.toString()
    }

    override fun onDestroy() {
        super.onDestroy()
        activeDocument?.close()
        activeDocument = null
    }
}
