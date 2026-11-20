package com.texto.core

object NativeLib {
    init {
        System.loadLibrary("editor_core")
    }

    external fun stringFromJNI(): String
    external fun coreVersion(): String
}
