package com.runwear.wear

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.runwear.shared.domain.model.ComfortPreference
import com.runwear.shared.domain.model.WeatherCode
import com.runwear.shared.domain.model.WeatherConditions
import com.runwear.shared.domain.usecase.GetOutfitRecommendationUseCase
import com.runwear.wear.presentation.screens.HeroWeatherPage
import com.runwear.wear.presentation.screens.HeroWearMainScreen
import com.runwear.wear.presentation.screens.OutfitPage
import com.runwear.wear.presentation.screens.TipsPage
import com.runwear.wear.presentation.screens.WearColumnScrollHost
import com.runwear.wear.presentation.theme.RunWearWatchTheme
import com.runwear.wear.presentation.viewmodel.WearUiState
import java.io.File
import kotlin.math.abs
import kotlinx.datetime.toKotlinLocalDateTime
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * F-0427 gate evidence (Dec 16, 2026): every scrollable Wear surface
 * must SHOW a scrollbar while the user interacts with it.
 *
 * Why this file exists: Google Play rejected 1.2.41 (vc10056) under
 * Wear App Quality Guidelines — "Missing scrollbar" — because the
 * five scrollable surfaces (Hero, Outfit, Tips, Error, Permission)
 * were composed with no scaffold and no scroll indicator at all.
 * The fix hosts each surface in the shared M2 Scaffold +
 * PositionIndicator wrapper (WearScrollHost.kt, the stack AccliMate
 * ships). These tests close the blindness that let it ship:
 *
 * - For each surface, on the smallest face (384 × 384) at Wear OS's
 *   largest font scale (1.3) — and at the default scale for the two
 *   list surfaces — a REAL swipe is driven through the compose test
 *   pipeline and the MID-SCROLL capture must show (a) the content
 *   actually moved and (b) bright indicator pixels in the right
 *   bezel strip, where no surface content can reach (every surface
 *   insets its content ≥ 24 dp = 48 px; the strip is 20 px).
 * - The Outfit and Tips list surfaces repeat the gate on a SQUARE
 *   face (notround), where the indicator draws straight.
 * - At rest, the two list surfaces also assert the JG-56-style chord
 *   gate (no lit content pixel outside the round chord in the top
 *   72% of the frame, the indicator's own strip excluded) so the
 *   fix cannot trade the scrollbar citation for a WATCH SHAPES one.
 *   The rest-state sweep for ALL surfaces at both font scales is
 *   the pre-existing WearComplianceTest, which runs in the same CI
 *   gate.
 * - The Permission surface's content (a title line and one button)
 *   fits unscrolled on every real geometry — its gate proves the
 *   full content is inside the frame at max font on the smallest
 *   face, and separately proves the SAME production composable
 *   shows its indicator when its content genuinely overflows (a
 *   height-constrained render, labelled as the wiring proof it is).
 * - [ScrollbarBrightBackdropTest] proves the indicator stays
 *   visible over a bright backdrop: the hero photo is always
 *   darkened by the page's own overlays (temperature tint at 15%
 *   plus a black gradient of 30–70%), so the brightest the bezel
 *   edge can ever get behind the indicator is ≈ 50% luminance.
 *   The test hosts the production scroll host over a flat 54%
 *   field — brighter than that bound — and requires the white
 *   thumb to stand out against it mid-scroll.
 *
 * Harness notes: scrolling is driven by the compose test rule's
 * touch injection with the compose clock advanced past the swipe —
 * the mechanism AccliMate's WearScrollbarTest proved in this
 * environment (synthetic MotionEvents dispatched to the decor view
 * never reach the list under Robolectric). Captures are drawn from
 * the decor view exactly as AccliMate's gate does, and land in
 * build/wear-compliance/ alongside the Addendum 10 renders, so the
 * Android Tests workflow's render-evidence artefact carries them.
 * One class per surface/geometry: wear/build.gradle.kts forks the
 * test JVM per class (the render harnesses' contract).
 */
abstract class WearScrollbarGateHarness {

    protected abstract val gateFontScale: Float

    protected val engine = GetOutfitRecommendationUseCase()

    /** Sets the class's font scale BEFORE the activity launches. */
    @get:Rule(order = 0)
    val fontScaleRule = object : ExternalResource() {
        override fun before() = RuntimeEnvironment.setFontScale(gateFontScale)
        override fun after() = RuntimeEnvironment.setFontScale(1.0f)
    }

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    protected fun weather(
        tempF: Double,
        feelsF: Double,
        code: WeatherCode
    ) = WeatherConditions(
        dateTime = LocalDateTime.now().toKotlinLocalDateTime(),
        temperature = tempF,
        feelsLike = feelsF,
        humidity = 55,
        windSpeed = 12.0,
        windGusts = 18.0,
        precipitationProbability = 20,
        precipitation = 0.0,
        isRaining = false,
        isSnowing = false,
        cloudCover = 40,
        uvIndex = 3.0,
        weatherCode = code,
    )

    protected val coldWeather = weather(30.0, 24.0, WeatherCode.OVERCAST)
    protected val hotWeather = weather(91.0, 96.0, WeatherCode.CLEAR_SKY)

    protected fun setContent(content: @Composable () -> Unit) {
        composeRule.setContent {
            RunWearWatchTheme { content() }
        }
        composeRule.waitForIdle()
        // The ordered font-scale rule must have taken effect before
        // the activity was created — fail loudly rather than
        // silently gate at the wrong scale.
        assertEquals(
            "font scale $gateFontScale not in effect for the launched activity",
            gateFontScale,
            composeRule.activity.resources.configuration.fontScale,
            0.01f,
        )
    }

    protected fun capture(fileName: String): Bitmap {
        composeRule.mainClock.advanceTimeBy(1_000)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val decor: View = composeRule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        decor.draw(canvas)
        decor.draw(canvas)
        val outDir = File("build/wear-compliance").apply { mkdirs() }
        File(outDir, fileName).outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return bitmap
    }

    /** A real swipe through the test pipeline, then the mid-scroll capture. */
    protected fun swipeAndCapture(fileName: String): Bitmap {
        composeRule.onRoot().performTouchInput { swipeUp() }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.waitForIdle()
        return capture(fileName)
    }

    protected fun lum(px: Int) = (Color.red(px) + Color.green(px) + Color.blue(px)) / 3

    /**
     * (a) The swipe really scrolled: the content region must differ.
     * The default region is the full-screen surfaces' content area;
     * a caller rendering into a sub-region of the frame (the
     * permission overflow proof) passes that region so the static
     * frame around it cannot dilute the measurement.
     */
    protected fun assertContentMoved(
        before: Bitmap,
        after: Bitmap,
        yFrom: Float = 0.20f,
        yTo: Float = 0.92f,
    ) {
        val w = before.width
        val h = before.height
        var differing = 0
        var sampled = 0
        var y = (h * yFrom).toInt()
        while (y < (h * yTo).toInt()) {
            var x = (w * 0.08f).toInt()
            while (x < (w * 0.92f).toInt()) {
                val d = abs(lum(before.getPixel(x, y)) - lum(after.getPixel(x, y)))
                if (d > 30) differing++
                sampled++
                x += 2
            }
            y += 2
        }
        assertTrue(
            "captures barely differ ($differing/$sampled samples) — the swipe did not scroll the surface",
            sampled > 0 && differing > sampled / 20,
        )
    }

    /**
     * (b) The indicator is visible mid-scroll: bright pixels in the
     * 20 px right bezel strip, where no surface content can reach
     * (content insets are ≥ 24 dp = 48 px on every surface; the hero
     * card is width-capped to 84% of the display).
     */
    protected fun assertIndicatorVisible(frame: Bitmap, surface: String) {
        val w = frame.width
        val h = frame.height
        var bright = 0
        var y = 0
        while (y < h) {
            var x = w - 20
            while (x < w) {
                if (lum(frame.getPixel(x, y)) > 80) bright++
                x++
            }
            y++
        }
        assertTrue(
            "no indicator pixels in the right bezel strip of the $surface mid-scroll capture " +
                "(bright=$bright) — the scrollbar is not visible while scrolling",
            bright >= 12,
        )
    }

    /**
     * The JG-56-style chord gate at rest: no lit content pixel
     * outside the inscribed circle in the visible region (top 72%),
     * the indicator's own right strip excluded (it rides the bezel
     * by design). Saves the circular-masked copy for human review.
     *
     * Two exclusions inside the region, both proven harness chrome
     * rather than app content (run 49797407347 pixel evidence):
     * the top band (y < 20% of the frame) carries the Robolectric
     * decor view's window TITLE — the app label "RunWear" rendered
     * at the top-left by the harness activity's window decor. It is
     * pixel-identical (383 px at x 34–62, y 43–71) across the
     * outfit, tips, hero, error and permission captures, and absent
     * from the ComposeView-drawn WearComplianceTest captures in the
     * same run; a real Wear window has no title bar. This mirrors
     * AccliMate's gate, which excludes its TimeText band for the
     * same reason. Rest-state chord safety INSIDE the top band is
     * covered by WearComplianceTest (ComposeView-drawn, no decor),
     * which runs in the same CI gate.
     */
    protected fun assertChordSafe(frame: Bitmap, maskedName: String) {
        val w = frame.width
        val h = frame.height
        val masked = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cx = w / 2.0
        val cy = h / 2.0
        val r = minOf(w, h) / 2.0
        var outsideLit = 0
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val dx = x - cx
                val dy = y - cy
                val px = frame.getPixel(x, y)
                if (dx * dx + dy * dy > r * r) {
                    masked.setPixel(x, y, Color.BLACK)
                    val aboveFold = y < h * 0.72
                    val inTitleBand = y < h * 0.20
                    val inIndicatorStrip = x >= w - 20
                    if (aboveFold && !inTitleBand && !inIndicatorStrip && lum(px) > 40) {
                        outsideLit++
                    }
                } else {
                    masked.setPixel(x, y, px)
                }
                x++
            }
            y++
        }
        val outDir = File("build/wear-compliance").apply { mkdirs() }
        File(outDir, maskedName).outputStream().use { out ->
            masked.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue(
            "$outsideLit lit content pixels fall outside the round chord in the " +
                "visible region (below the harness title band, top 72%) at rest",
            outsideLit == 0,
        )
    }
}

// ── OUTFIT (ScalingLazyColumn) — round, max font ─────────────────

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-round-xhdpi")
class ScrollbarOutfitRoundMaxFontTest : WearScrollbarGateHarness() {
    override val gateFontScale = 1.3f

    @Test
    fun outfit_showsScrollbarMidScroll_round_maxFont() {
        // Cold weather: the full outfit (base + mid + outer + bottom
        // + head + hands + accessories) — the longest list the page
        // ever shows.
        val outfit = engine.execute(coldWeather, ComfortPreference.NEUTRAL)
        setContent {
            OutfitPage(outfit = outfit, onRefresh = {}, isVisible = false)
        }
        val before = capture("scrollbar-outfit-round-fs1.3-pos0.png")
        assertChordSafe(before, "scrollbar-outfit-round-fs1.3-masked.png")
        val after = swipeAndCapture("scrollbar-outfit-round-fs1.3-mid.png")
        assertContentMoved(before, after)
        assertIndicatorVisible(after, "outfit")
    }
}

// ── OUTFIT — round, default font ─────────────────────────────────

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-round-xhdpi")
class ScrollbarOutfitRoundDefaultFontTest : WearScrollbarGateHarness() {
    override val gateFontScale = 1.0f

    @Test
    fun outfit_showsScrollbarMidScroll_round_defaultFont() {
        val outfit = engine.execute(coldWeather, ComfortPreference.NEUTRAL)
        setContent {
            OutfitPage(outfit = outfit, onRefresh = {}, isVisible = false)
        }
        val before = capture("scrollbar-outfit-round-fs1.0-pos0.png")
        val after = swipeAndCapture("scrollbar-outfit-round-fs1.0-mid.png")
        assertContentMoved(before, after)
        assertIndicatorVisible(after, "outfit")
    }
}

// ── TIPS (ScalingLazyColumn) — round, max font ───────────────────

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-round-xhdpi")
class ScrollbarTipsRoundMaxFontTest : WearScrollbarGateHarness() {
    override val gateFontScale = 1.3f

    @Test
    fun tips_showsScrollbarMidScroll_round_maxFont() {
        // Hot weather yields three real tips (heat, hydration, UV).
        val outfit = engine.execute(hotWeather, ComfortPreference.NEUTRAL)
        setContent {
            TipsPage(tips = outfit.tips, locationName = "Overland Park, Kansas", isVisible = false)
        }
        val before = capture("scrollbar-tips-round-fs1.3-pos0.png")
        assertChordSafe(before, "scrollbar-tips-round-fs1.3-masked.png")
        val after = swipeAndCapture("scrollbar-tips-round-fs1.3-mid.png")
        assertContentMoved(before, after)
        assertIndicatorVisible(after, "tips")
    }
}

// ── TIPS — round, default font ───────────────────────────────────

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-round-xhdpi")
class ScrollbarTipsRoundDefaultFontTest : WearScrollbarGateHarness() {
    override val gateFontScale = 1.0f

    @Test
    fun tips_showsScrollbarMidScroll_round_defaultFont() {
        val outfit = engine.execute(hotWeather, ComfortPreference.NEUTRAL)
        setContent {
            TipsPage(tips = outfit.tips, locationName = "Overland Park, Kansas", isVisible = false)
        }
        val before = capture("scrollbar-tips-round-fs1.0-pos0.png")
        val after = swipeAndCapture("scrollbar-tips-round-fs1.0-mid.png")
        assertContentMoved(before, after)
        assertIndicatorVisible(after, "tips")
    }
}

// ── HERO (verticalScroll Column) — round, max font ───────────────

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-round-xhdpi")
class ScrollbarHeroRoundMaxFontTest : WearScrollbarGateHarness() {
    override val gateFontScale = 1.3f

    @Test
    fun hero_showsScrollbarMidScroll_round_maxFont() {
        // At the largest font scale on the smallest round face the
        // hero's stacked blocks exceed the display height and the
        // column scrolls (the Addendum 10 LARGE FONT finding).
        val outfit = engine.execute(coldWeather, ComfortPreference.NEUTRAL)
        setContent {
            HeroWeatherPage(
                weather = coldWeather,
                heroImageUrl = null,
                locationName = "Overland Park, Kansas",
                outfitItemCount = outfit.allItems.size,
                onToggleUnit = {}
            )
        }
        val before = capture("scrollbar-hero-round-fs1.3-pos0.png")
        val after = swipeAndCapture("scrollbar-hero-round-fs1.3-mid.png")
        assertContentMoved(before, after)
        assertIndicatorVisible(after, "hero")
    }
}

// ── ERROR (verticalScroll Column) — round, max font ──────────────

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-round-xhdpi")
class ScrollbarErrorRoundMaxFontTest : WearScrollbarGateHarness() {
    override val gateFontScale = 1.3f

    @Test
    fun error_showsScrollbarMidScroll_round_maxFont() {
        // A long, realistic error string: the screen renders the
        // data layer's message verbatim, and long messages are the
        // case that scrolls (Addendum 10).
        val state = WearUiState(
            isLoading = false,
            error = "Could not load weather for your location. The phone " +
                "reported a network error while refreshing conditions " +
                "for Overland Park, Kansas (request timed out after " +
                "30 seconds). Check the connection on your phone and " +
                "try again.",
            hasLocationPermission = true
        )
        setContent {
            HeroWearMainScreen(
                uiState = state,
                onRefresh = {}, onToggleUnit = {},
                onRequestPermission = {}
            )
        }
        val before = capture("scrollbar-error-round-fs1.3-pos0.png")
        val after = swipeAndCapture("scrollbar-error-round-fs1.3-mid.png")
        assertContentMoved(before, after)
        assertIndicatorVisible(after, "error")
    }
}

// ── PERMISSION (verticalScroll Column) — round, max font ────────

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-round-xhdpi")
class ScrollbarPermissionRoundMaxFontTest : WearScrollbarGateHarness() {
    override val gateFontScale = 1.3f

    @Test
    fun permission_fitsUnscrolled_round_maxFont() {
        // The real geometry: the permission content (title + one
        // button) fits inside the smallest face at the largest
        // font, so there is nothing to scroll and no indicator is
        // owed. The capture is the evidence; the assertion is that
        // the frame actually rendered the surface's content. The
        // overflow behaviour of the same composable is gated by
        // ScrollbarPermissionOverflowTest below.
        val state = WearUiState(isLoading = false, hasLocationPermission = false)
        setContent {
            HeroWearMainScreen(
                uiState = state,
                onRefresh = {}, onToggleUnit = {},
                onRequestPermission = {}
            )
        }
        val rest = capture("scrollbar-permission-round-fs1.3-rest.png")
        var opaque = 0
        var y = 0
        while (y < rest.height) {
            var x = 0
            while (x < rest.width) {
                if ((rest.getPixel(x, y) ushr 24) == 0xFF) opaque++
                x++
            }
            y++
        }
        assertTrue(
            "permission surface rendered only $opaque opaque px — nothing rendered?",
            opaque > rest.width * rest.height / 5,
        )
    }
}

// ── PERMISSION — overflow wiring proof ───────────────────────────

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-round-xhdpi")
class ScrollbarPermissionOverflowTest : WearScrollbarGateHarness() {
    override val gateFontScale = 1.3f

    @Test
    fun permission_showsScrollbarWhenContentOverflows() {
        // The wiring proof: the SAME production composable in a
        // height-constrained viewport (76 dp tall — not a device
        // geometry; it exists to force the overflow this surface's
        // defensive verticalScroll is built for: the content needs
        // ≈ 98 dp at this font scale) must scroll and show its
        // indicator, proving the host is bound on this surface too.
        val state = WearUiState(isLoading = false, hasLocationPermission = false)
        setContent {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(76.dp)
                    .testTag("permissionSurface")
            ) {
                HeroWearMainScreen(
                    uiState = state,
                    onRefresh = {}, onToggleUnit = {},
                    onRequestPermission = {}
                )
            }
        }
        val before = capture("scrollbar-permission-overflow-pos0.png")
        composeRule.onNodeWithTag("permissionSurface").performTouchInput { swipeUp() }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.waitForIdle()
        val after = capture("scrollbar-permission-overflow-mid.png")
        // The surface occupies the top 76 dp = 152 px of the 384 px
        // frame; judge movement inside that region only.
        assertContentMoved(before, after, yFrom = 0.02f, yTo = 0.38f)
        assertIndicatorVisible(after, "permission (overflow)")
    }
}

// ── SQUARE face (notround) — the indicator draws straight ────────

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-notround-xhdpi")
class ScrollbarOutfitSquareMaxFontTest : WearScrollbarGateHarness() {
    override val gateFontScale = 1.3f

    @Test
    fun outfit_showsScrollbarMidScroll_square_maxFont() {
        val outfit = engine.execute(coldWeather, ComfortPreference.NEUTRAL)
        setContent {
            OutfitPage(outfit = outfit, onRefresh = {}, isVisible = false)
        }
        val before = capture("scrollbar-outfit-square-fs1.3-pos0.png")
        val after = swipeAndCapture("scrollbar-outfit-square-fs1.3-mid.png")
        assertContentMoved(before, after)
        assertIndicatorVisible(after, "outfit (square)")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-notround-xhdpi")
class ScrollbarTipsSquareMaxFontTest : WearScrollbarGateHarness() {
    override val gateFontScale = 1.3f

    @Test
    fun tips_showsScrollbarMidScroll_square_maxFont() {
        val outfit = engine.execute(hotWeather, ComfortPreference.NEUTRAL)
        setContent {
            TipsPage(tips = outfit.tips, locationName = "Overland Park, Kansas", isVisible = false)
        }
        val before = capture("scrollbar-tips-square-fs1.3-pos0.png")
        val after = swipeAndCapture("scrollbar-tips-square-fs1.3-mid.png")
        assertContentMoved(before, after)
        assertIndicatorVisible(after, "tips (square)")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-notround-xhdpi")
class ScrollbarHeroSquareMaxFontTest : WearScrollbarGateHarness() {
    override val gateFontScale = 1.3f

    @Test
    fun hero_showsScrollbarMidScroll_square_maxFont() {
        val outfit = engine.execute(coldWeather, ComfortPreference.NEUTRAL)
        setContent {
            HeroWeatherPage(
                weather = coldWeather,
                heroImageUrl = null,
                locationName = "Overland Park, Kansas",
                outfitItemCount = outfit.allItems.size,
                onToggleUnit = {}
            )
        }
        val before = capture("scrollbar-hero-square-fs1.3-pos0.png")
        val after = swipeAndCapture("scrollbar-hero-square-fs1.3-mid.png")
        assertContentMoved(before, after)
        assertIndicatorVisible(after, "hero (square)")
    }
}

// ── BRIGHT BACKDROP — the indicator over the hero photo stack ────

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-round-xhdpi")
class ScrollbarBrightBackdropTest : WearScrollbarGateHarness() {
    override val gateFontScale = 1.0f

    @Test
    fun indicator_visibleOverBrightBackdrop() {
        // The production hero stack guarantees the bezel edge is
        // never brighter than ≈ 50% luminance (white photo under a
        // black gradient of 30–70% plus the 15% temperature tint).
        // This stand-in field is 54% — brighter than that bound —
        // and the production scroll host + indicator must still
        // read against it. Content keeps 48 dp off the right edge,
        // like every production surface.
        setContent {
            val scrollState = rememberScrollState()
            WearColumnScrollHost(
                scrollState = scrollState,
                modifier = Modifier.fillMaxSize()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(androidx.compose.ui.graphics.Color(0xFF8A8A8A))
                        .verticalScroll(scrollState)
                ) {
                    repeat(14) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        )
                    }
                }
            }
        }
        val before = capture("scrollbar-bright-pos0.png")
        val after = swipeAndCapture("scrollbar-bright-mid.png")
        assertContentMovedBright(before, after)

        // The white thumb must stand out against the bright field:
        // near-white pixels (lum > 200, i.e. > 60 above the 138
        // backdrop) inside the right strip.
        val w = after.width
        val h = after.height
        var thumb = 0
        var y = 0
        while (y < h) {
            var x = w - 20
            while (x < w) {
                if (lum(after.getPixel(x, y)) > 200) thumb++
                x++
            }
            y++
        }
        assertTrue(
            "no near-white thumb pixels over the bright backdrop (thumb=$thumb) — " +
                "the indicator would vanish over a bright hero photo",
            thumb >= 8,
        )
    }

    /** The bright field is uniform, so "moved" is judged by the strip + lower region changing. */
    private fun assertContentMovedBright(before: Bitmap, after: Bitmap) {
        // The empty bright column scrolls without any visible content
        // change by design; the scroll's evidence here is the thumb's
        // POSITION changing between the two captures (rest position
        // vs mid-scroll position in the right strip).
        fun stripSignature(b: Bitmap): Int {
            var hash = 0
            var y = 0
            while (y < b.height) {
                var x = b.width - 20
                while (x < b.width) {
                    hash = hash * 31 + lum(b.getPixel(x, y))
                    x++
                }
                y++
            }
            return hash
        }
        assertTrue(
            "right-strip signature identical before/after the swipe — the scroll did not engage",
            stripSignature(before) != stripSignature(after),
        )
    }
}
