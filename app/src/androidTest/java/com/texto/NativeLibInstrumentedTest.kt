package com.texto

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.texto.core.NativeLib
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeLibInstrumentedTest {

    @Test
    fun testNativeStringFromJNI() {
        val result = NativeLib.stringFromJNI()
        assertEquals("Hello from Texto Rust Core!", result)
    }

    @Test
    fun testNativeCoreVersion() {
        val version = NativeLib.coreVersion()
        assertEquals("0.1.0", version)
    }
}
