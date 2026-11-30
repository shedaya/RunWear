package com.runwear.app.ui.screens

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import com.runwear.app.ui.theme.RunWearColors
import com.runwear.app.ui.theme.RunWearTheme
import com.runwear.shared.util.LocationErrorReason
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * RW-EMU-1 (JG-15 visual gate): the location-failure surface,
 * rendered with real-shaped states — the NO_FIX state the emulator
 * walk produced (provider answered, no fix), the TIMEOUT state, and
 * the PERMISSION_DENIED state — at default type and at font scale
 * 1.3. Before this surface existed, the state these renders show
 * had NO rendering at all: the home skeleton masked it (diagnosis
 * §3). The tests assert the form's contract in the semantics tree
 * (title, the reason's own line, both doors) and capture PNGs +
 * text dumps to build/render-out-rwemu1/ for the visual review.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35], qualifiers = "w390dp-h844dp-xhdpi")
class RwEmu1LocationFailureRenderTest {

    private val outDir: File =
        File(System.getProperty("rwEmu1ShotsDir") ?: "build/render-out-rwemu1")

    private fun mergedRoot(view: View): SemanticsNode {
        var found: SemanticsNode? = null
        fun collect(v: View) {
            if (found == null && v is androidx.compose.ui.platform.ViewRootForTest) {
                found = v.semanticsOwner.rootSemanticsNode
            }
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) {
                    if (found == null) collect(v.getChildAt(i))
                }
            }
        }
        collect(view.rootView)
        return found ?: throw IllegalStateException("no ViewRootForTest")
    }

    private fun textsOf(view: ComposeView): List<String> {
        val lines = mutableListOf<String>()
        fun walk(node: SemanticsNode) {
            if (node.config.contains(SemanticsProperties.Text)) {
                for (t in node.config[SemanticsProperties.Text]) lines += t.text
            }
            node.children.forEach { walk(it) }
        }
        walk(mergedRoot(view))
        return lines
    }

    private fun hostAndShoot(
        name: String,
        fontScale: Float,
        content: @Composable () -> Unit
    ): List<String> {
        RunWearColors.setActivePalette(com.runwear.app.ui.theme.LightPalette)
        val controller = Robolectric.buildActivity(ComponentActivity::class.java)
        val activity = controller.create().start().resume().visible().get()
        val composeView = ComposeView(activity)
        activity.setContentView(composeView)
        composeView.setContent {
            RunWearTheme(darkTheme = false) {
                val base = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(base.density, fontScale)
                ) { content() }
            }
        }
        val w = composeView.resources.displayMetrics.widthPixels
        val h = composeView.resources.displayMetrics.heightPixels
        val wSpec = View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        val scheduler = Robolectric.getForegroundThreadScheduler()
        repeat(30) {
            Robolectric.flushForegroundThreadScheduler()
            scheduler.advanceBy(100, TimeUnit.MILLISECONDS)
            shadowOf(Looper.getMainLooper()).idle()
            composeView.measure(wSpec, hSpec)
            composeView.layout(0, 0, w, h)
            composeView.draw(Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
        }
        shadowOf(Looper.getMainLooper()).idle()
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        composeView.draw(Canvas(bitmap))
        outDir.mkdirs()
        File(outDir, "$name.png").outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        val texts = textsOf(composeView)
        File(outDir, "$name.txt").writeText(texts.joinToString("\n"))
        controller.pause().stop().destroy()
        return texts
    }

    private fun failure(name: String, reason: LocationErrorReason, fontScale: Float = 1.0f) =
        hostAndShoot(name, fontScale) {
            LocationFailureScreen(
                reason = reason,
                onRetry = {},
                onSetCity = {},
                onGrantPermission = {}
            )
        }

    @Test
    fun `no fix - the emulator state - shows its reason and both doors`() {
        val texts = failure("failure-nofix", LocationErrorReason.NO_FIX)
        assertTrue(texts.any { it.contains("couldn't get your location") })
        assertTrue(texts.any { it.contains("can't pin down where you are") })
        assertTrue(texts.any { it == "Try again" })
        assertTrue(texts.any { it == "Set a City Instead" })
    }

    @Test
    fun `no fix at font scale 1_3 keeps both doors`() {
        val texts = failure("failure-nofix-max", LocationErrorReason.NO_FIX, fontScale = 1.3f)
        assertTrue(texts.any { it == "Try again" })
        assertTrue(texts.any { it == "Set a City Instead" })
    }

    @Test
    fun `timeout shows the no-answer reason`() {
        val texts = failure("failure-timeout", LocationErrorReason.TIMEOUT)
        assertTrue(texts.any { it.contains("couldn't get a fix") })
        assertTrue(texts.any { it == "Try again" })
        assertTrue(texts.any { it == "Set a City Instead" })
    }

    @Test
    fun `permission denied leads with the grant`() {
        val texts = failure("failure-permission", LocationErrorReason.PERMISSION_DENIED)
        assertTrue(texts.any { it.contains("permission is off") })
        assertTrue(texts.any { it == "Grant Location Access" })
        assertTrue(texts.any { it == "Set a City Instead" })
    }
}
