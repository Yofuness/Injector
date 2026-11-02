package dev.johann.injector

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders the launcher, themed and status-bar icons to src/test/screenshots for review. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IconRenderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun save(bitmap: Bitmap, name: String) {
        File("src/test/screenshots").mkdirs()
        File("src/test/screenshots/$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `launcher icon is adaptive with a monochrome layer`() {
        val icon = context.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        assertNotNull("themed-icon layer", icon.monochrome)

        val size = 432
        val full = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, size, size)
        icon.draw(Canvas(full).apply { drawColor(Color.parseColor("#F3F0F4")) })
        save(full, "icon_launcher")

        // Themed look: monochrome layer tinted like a launcher with themed icons on.
        val themed = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(themed).apply { drawColor(Color.parseColor("#D8E2EC")) }
        icon.monochrome!!.apply { setBounds(0, 0, size, size); setTint(Color.parseColor("#2E4A5C")) }.draw(c)
        save(themed, "icon_themed")

        val opaque = (0 until size step 8).count { full.getPixel(it, size / 2) != Color.parseColor("#F3F0F4") }
        assertTrue("icon actually drew something", opaque > 10)
    }

    @Test fun `status bar icon`() {
        val d = context.getDrawable(R.drawable.ic_stat_injector)!!
        val b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, 96, 96)
        d.draw(Canvas(b).apply { drawColor(Color.parseColor("#1D1B20")) })
        save(b, "icon_status_bar")
    }
}
