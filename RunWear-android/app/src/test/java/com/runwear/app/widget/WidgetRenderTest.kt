package com.runwear.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import androidx.glance.appwidget.AppWidgetId
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.runwear.shared.domain.model.ClothingItem
import com.runwear.shared.domain.model.OutfitRecommendation
import com.runwear.shared.domain.model.WeatherCode
import com.runwear.shared.domain.model.WeatherConditions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog
import java.io.File
import java.io.FileOutputStream
import kotlinx.datetime.LocalDateTime
import java.time.LocalDateTime as JavaLocalDateTime

/**
 * Genuine renders of the production widget (Robolectric native
 * graphics — this VM has no emulator), following the harness
 * established on the 2026-10-25 redesign branch:
 *
 *  - A plain android.app.Application (no Hilt app): provideGlance
 *    reads the seeded last-good store FIRST and only resolves the
 *    Hilt entry point when a reload is needed, so a fresh fixture
 *    renders the production fresh path with no DI graph, no network.
 *  - The widget is registered with the shadow AppWidgetManager by
 *    hand (putWidgetInfo + addBoundWidget), and the session is driven
 *    by a direct update() launched on Dispatchers.Default — running it
 *    under runBlocking on the test thread deadlocks the session
 *    against the paused main looper.
 *  - The production receiver's SizeMode is Exact, so the session
 *    composes the single reported size and the shadow materializes
 *    exactly that variant.
 *
 * The capture is drawn over a flat launcher-wallpaper color so
 * truncation, overlap, and dead space judge against a realistic
 * backdrop, and a blank-capture assertion guards the harness itself.
 *
 * RW-EMU-2 gate hardening: the blank guard alone certified Glance's
 * white "Can't show content" error layout as a render for weeks —
 * a white card on the blue wallpaper lights plenty of pixels. Every
 * capture now also has to prove it is the widget's own composition:
 * a majority-dark-surface check against the widget palette (the
 * error layout contains none of those surfaces) and a ShadowLog
 * check that Glance logged no "Error in Glance App Widget" during
 * the session. A fresh-install (unseeded) fixture renders the
 * never-loaded path the seeded fixtures cannot reach.
 *
 * PNGs land in build/render-out/ under the module dir.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [33], qualifiers = "xhdpi")
class WidgetRenderTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
    }

    private fun weather(
        at: LocalDateTime,
        temp: Double,
        feels: Double,
        wind: Double,
        code: WeatherCode
    ) = WeatherConditions(
        dateTime = at,
        temperature = temp,
        feelsLike = feels,
        humidity = 55,
        windSpeed = wind,
        windGusts = wind + 4,
        precipitationProbability = 10,
        precipitation = 0.0,
        isRaining = false,
        isSnowing = code == WeatherCode.SNOW_SLIGHT || code == WeatherCode.SNOW_MODERATE,
        cloudCover = 90,
        uvIndex = 2.0,
        weatherCode = code,
    )

    private fun fixture(
        weather: WeatherConditions,
        outfit: OutfitRecommendation,
        laterTodayLine: String?,
        savedAt: JavaLocalDateTime
    ) = WidgetLastGood(
        weather = weather,
        outfit = outfit,
        locationName = "New York, New York",
        latitude = 40.78,
        longitude = -73.95,
        laterTodayLine = laterTodayLine,
        savedAtLocal = savedAt,
        savedAtEpochMs = System.currentTimeMillis()
    )

    /** Sol's Oct 28 screenshot scenario: cold overcast morning, two pieces, daypart change. */
    @Test
    fun renderMildDayTile() {
        val at = LocalDateTime(2026, 10, 28, 10, 15)
        val w = weather(at, temp = 49.0, feels = 42.0, wind = 6.0, code = WeatherCode.OVERCAST)
        val lastGood = fixture(
            weather = w,
            outfit = OutfitRecommendation(
                weather = w,
                topBase = ClothingItem.LONG_SLEEVE_LIGHT,
                bottom = ClothingItem.LIGHT_TIGHTS
            ),
            laterTodayLine = "By 1 PM: drop the Light Long Sleeve \u00B7 add the Light Jacket",
            savedAt = JavaLocalDateTime.of(2026, 10, 28, 10, 25)
        )
        render(lastGood, "runwear-widget-121-mild.png")
    }

    /** Deep winter: seven pieces — garment rows, one chip, and the computed "+2 more". */
    @Test
    fun renderDeepWinterTile() {
        val at = LocalDateTime(2026, 1, 15, 7, 30)
        val w = weather(at, temp = 14.0, feels = 8.0, wind = 14.0, code = WeatherCode.SNOW_SLIGHT)
        val lastGood = fixture(
            weather = w,
            outfit = OutfitRecommendation(
                weather = w,
                topBase = ClothingItem.LONG_SLEEVE_THERMAL,
                topMid = ClothingItem.QUARTER_ZIP,
                topOuter = ClothingItem.INSULATED_JACKET,
                bottom = ClothingItem.THERMAL_TIGHTS,
                head = ClothingItem.THERMAL_BEANIE,
                hands = ClothingItem.THERMAL_GLOVES,
                accessories = listOf(ClothingItem.NECK_GAITER)
            ),
            laterTodayLine = "By 2 PM: drop the Insulated Jacket \u00B7 snow 40%",
            savedAt = JavaLocalDateTime.of(2026, 1, 15, 7, 32)
        )
        render(lastGood, "runwear-widget-121-winter.png")
    }

    /**
     * Fresh install: NO seeded last-good. The two-phase provider posts
     * Loading immediately, the reload then resolves (in this harness
     * the Hilt entry point cannot resolve against a plain Application,
     * which the provider now converts to its authored Error state
     * instead of throwing into Glance's error layout), and the settled
     * frame must be that authored card on the widget's own dark
     * ground — the exact state the QA lane's launcher showed as
     * "Can't show content" before the fix.
     */
    @Test
    fun renderFreshInstallTile() {
        runBlocking { WidgetLastGoodStore(context).clear() }
        // The settled frame is only meaningful once the provider's
        // reload phase has TERMINATED — content stability alone can
        // fire on the intermediate Loading frame while the swap to
        // the Error state is still in flight (observed in practice:
        // a "settled" capture of the Loading card). In this harness
        // the reload's terminal signal is the provider's own log
        // line for the entry-point failure it converts to the
        // authored Error state.
        val view = driveSession(
            settle = true,
            outName = "runwear-widget-fresh-install.png",
            terminal = {
                ShadowLog.getLogsForTag("OutfitWidget").any {
                    it.msg?.contains("reload failed before the loader") == true
                }
            }
        )
        assertTrue(
            "fresh-install session never reached the provider's terminal reload state",
            ShadowLog.getLogsForTag("OutfitWidget").any {
                it.msg?.contains("reload failed before the loader") == true
            }
        )
        captureAndAssert(view, "runwear-widget-fresh-install.png")
    }

    private var nextWidgetId = 7100

    private fun render(lastGood: WidgetLastGood, outName: String) {
        runBlocking { WidgetLastGoodStore(context).write(lastGood) }
        val view = driveSession(settle = false, outName = outName, terminal = null)
        captureAndAssert(view, outName)
    }

    /**
     * Registers a fresh widget id with the shadow manager, drives one
     * update() session, and returns the posted view. With [settle] the
     * poll continues until the drawn content stops changing (the
     * two-phase provider posts Loading before its final state); the
     * content hash, not the view instance, is the stability signal.
     * When [terminal] is given, stability only counts once it reports
     * true — an intermediate frame can be stable while the provider
     * is still working.
     */
    private fun driveSession(settle: Boolean, outName: String, terminal: (() -> Boolean)?): View {
        val manager = AppWidgetManager.getInstance(context)
        val shadow = Shadows.shadowOf(manager)
        val info = AppWidgetProviderInfo().apply {
            provider = ComponentName(context, OutfitWidgetReceiver::class.java)
        }
        val options = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, TILE_W_DP)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, TILE_W_DP)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, TILE_H_DP)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, TILE_H_DP)
            putParcelableArrayList(
                AppWidgetManager.OPTION_APPWIDGET_SIZES,
                arrayListOf(android.util.SizeF(TILE_W_DP.toFloat(), TILE_H_DP.toFloat()))
            )
        }

        var view: View? = null
        var attempt = 0
        while (view == null && attempt < 3) {
            attempt++
            val attemptId = nextWidgetId++
            shadow.putWidgetInfo(attemptId, info)
            shadow.addBoundWidget(attemptId, info)
            manager.updateAppWidgetOptions(attemptId, options)
            val job = CoroutineScope(Dispatchers.Default).launch {
                // The production widget's sizeMode is already Exact.
                OutfitWidget().update(context, AppWidgetId(attemptId))
            }
            var lastHash = Long.MIN_VALUE
            var stablePolls = 0
            repeat(400) {
                Robolectric.flushForegroundThreadScheduler()
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                val candidate = runCatching { shadow.getViewFor(attemptId) }.getOrNull()
                if (candidate != null) {
                    view = candidate
                    if (!settle) return@repeat
                    if (terminal != null && !terminal()) {
                        lastHash = Long.MIN_VALUE
                        stablePolls = 0
                        Thread.sleep(50)
                        return@repeat
                    }
                    val hash = contentHash(candidate)
                    if (hash == lastHash) {
                        stablePolls++
                        if (stablePolls >= 10) return@repeat
                    } else {
                        lastHash = hash
                        stablePolls = 0
                    }
                }
                Thread.sleep(50)
            }
            job.cancel()
        }
        assertNotNull("Glance session never posted a view for $outName", view)
        return view!!
    }

    /** Cheap sampled-content fingerprint of a posted view, drawn at tile size. */
    private fun contentHash(view: View): Long {
        val bitmap = drawTile(view)
        var hash = 0L
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val px = bitmap.getPixel(x, y)
                hash = hash * 31 + px
                x += 8
            }
            y += 8
        }
        return hash
    }

    private fun drawTile(rendered: View): Bitmap {
        val density = context.resources.displayMetrics.density
        val wPx = (TILE_W_DP * density).toInt()
        val hPx = (TILE_H_DP * density).toInt()
        if (rendered.parent == null) {
            FrameLayout(context).addView(rendered)
        }
        rendered.measure(
            View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY)
        )
        rendered.layout(0, 0, wPx, hPx)
        val bitmap = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(0x3D, 0x6E, 0x8C))
        rendered.draw(canvas)
        return bitmap
    }

    private fun captureAndAssert(rendered: View, outName: String) {
        val bitmap = drawTile(rendered)

        val outDir = File("build/render-out").apply { mkdirs() }
        FileOutputStream(File(outDir, outName)).use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }

        // Blank-capture guard (the redesign harness's check): a real
        // tile lights well over 1% of sampled pixels.
        var lit = 0
        var sampled = 0
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val px = bitmap.getPixel(x, y)
                val lum = (Color.red(px) + Color.green(px) + Color.blue(px)) / 3
                if (lum > 40) lit++
                sampled++
                x += 4
            }
            y += 4
        }
        assertTrue(
            "widget capture $outName looks blank ($lit/$sampled)",
            sampled > 0 && lit > sampled / 100
        )

        // RW-EMU-2 content gate: the frame must be the widget's own
        // dark surfaces (ground #16130F, panel #211D17, card #2A251E).
        // Glance's error layout — the white "Can't show content" card
        // this gate previously certified — contains none of them, so
        // it fails here even though it passes the blank guard above.
        var surface = 0
        var surfaceSampled = 0
        var sy = 0
        while (sy < bitmap.height) {
            var sx = 0
            while (sx < bitmap.width) {
                if (isWidgetSurface(bitmap.getPixel(sx, sy))) surface++
                surfaceSampled++
                sx += 2
            }
            sy += 2
        }
        assertTrue(
            "widget capture $outName is not the widget's own composition " +
                "(dark-surface pixels $surface/$surfaceSampled) — " +
                "it reads as Glance's error layout",
            surfaceSampled > 0 && surface > surfaceSampled / 4
        )

        // RW-EMU-2 log gate: Glance must not have logged its error
        // line during the session — that log IS the composition
        // failure, whatever the posted frame looks like.
        val glanceErrors = ShadowLog.getLogsForTag("GlanceAppWidget").filter {
            it.msg?.contains("Error in Glance App Widget") == true
        }
        assertTrue(
            "Glance logged a widget error during $outName: " +
                (glanceErrors.firstOrNull()?.msg ?: ""),
            glanceErrors.isEmpty()
        )
    }

    /** Within tolerance of one of the widget's three dark surfaces. */
    private fun isWidgetSurface(px: Int): Boolean {
        val r = Color.red(px)
        val g = Color.green(px)
        val b = Color.blue(px)
        fun near(sr: Int, sg: Int, sb: Int) =
            kotlin.math.abs(r - sr) <= 12 &&
                kotlin.math.abs(g - sg) <= 12 &&
                kotlin.math.abs(b - sb) <= 12
        return near(0x16, 0x13, 0x0F) || near(0x21, 0x1D, 0x17) || near(0x2A, 0x25, 0x1E)
    }

    companion object {
        // The size class of Sol's Oct 28, 2026 screenshot tile.
        const val TILE_W_DP = 232
        const val TILE_H_DP = 240
    }
}
