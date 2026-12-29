package xyz.kalalokia.texto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LauncherIconTest {
    @Test fun adaptiveIconAndListingArtwork() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val icon = context.packageManager.getApplicationIcon(context.packageName) as AdaptiveIconDrawable
        assertEquals(R.mipmap.ic_launcher, context.applicationInfo.icon)
        if (Build.VERSION.SDK_INT >= 33) assertNotNull(icon.monochrome)

        // Render the launcher's visible square without a device-specific mask.
        val side = 512
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        icon.setBounds(0, 0, side, side)
        icon.background.draw(canvas)
        val background = bitmap.getPixel(0, 0)
        assertEquals(context.getColor(R.color.launcher_background), background)
        icon.foreground.draw(canvas)
        assertTrue(bitmap.getPixel(side / 2, side / 2) != background)

        if (InstrumentationRegistry.getArguments().getString("exportIcon") == "true") {
            File(context.cacheDir, "listing-icon.png").outputStream().use {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
    }
}
