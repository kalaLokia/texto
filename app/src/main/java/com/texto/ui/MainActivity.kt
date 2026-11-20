package com.texto.ui

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.texto.R
import com.texto.core.NativeLib

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val textView = findViewById<TextView>(R.id.sampleText)
        val jniMessage = NativeLib.stringFromJNI()
        val version = NativeLib.coreVersion()
        textView.text = "$jniMessage (v$version)"
    }
}
