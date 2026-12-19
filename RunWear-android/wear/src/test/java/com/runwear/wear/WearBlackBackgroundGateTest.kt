package com.runwear.wear

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.runwear.shared.domain.model.ComfortPreference
import com.runwear.wear.presentation.screens.HeroWearMainScreen
import com.runwear.wear.presentation.viewmodel.WearUiState
import java.io.File
import org.junit.Assert.assertTrue
import org.robolectric.Shadows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Black-background gate (Dec 19, 2026): every Wear surface's
 * full-screen background must render PURE BLACK (#000000).
 *
 * Why this file exists: Google Play rejected RunWear 1.2.42
 * (vc10057, submission #12) under Wear App Quality Guidelines —
 * "Background not black" — with the "Your Outfit" screen as the
 * evidence screenshot. The Wear theme's full-screen ground was
 * the warm charcoal #16130F (RunWearColors.Background, in place
 * since the Nov 5, 2026 design pass and unflagged in earlier
 * releases). The fix makes the ground pure black (cards stay
 * charcoal) and pins the Scaffold backdrop in WearScrollHost to
 * Color.Black.
 *
 * The gate renders each of the five scrollable surfaces through
 * the PRODUCTION composition (HeroWearMainScreen — its root Box
 * is what paints the ground behind the pager pages; Hero, Error
 * and Permission render directly under it), on a round AND a
 * square face at the largest font scale, and asserts at the
 * pixel level that the frame's border ring — corners and edges,
 * outside every card and content inset — is pure black in every
 * sampled pixel. One exclusion, documented rather than hidden:
 * the right edge's middle band, where the M2 PositionIndicator
 * rides the bezel BY DESIGN while a surface scrolls (its white
 * thumb is the F-0427 scrollbar fix, not background). The strip's
 * ground is judged at its top and bottom segments instead.
 *
 * Captures land in build/wear-compliance/ alongside the F-0427
 * gate's, so the render-evidence artefact carries them. One
 * class per surface/geometry: wear/build.gradle.kts forks the
 * test JVM per class (the render harnesses' contract).
 *
 * What "background" means at the pixel level, per surface:
 * Outfit, Tips and Permission inset all content ≥ 24 dp from
 * every edge, so their FULL border ring must be pure black.
 * Hero and Error legitimately put CONTENT on parts of the
 * ring — proven by pixel analysis of run 50479649896's
 * captures, not assumed: the Hero page's temperature tint and
 * readability gradient are display-shape-clipped overlays that
 * touch the top edge (residual ≈ (8,8,18) over the black
 * ground), and the Error screen's scrollable text column
 * reaches the bottom edge at max font (glyphs in TextSecondary
 * #B8AEA0). For those two surfaces the gate asserts the four
 * CORNER patches instead: no production content can reach a
 * corner (content insets ≥ 24 dp; the hero overlays are
 * shape-clipped away from corners), and the ground behind all
 * five surfaces is a single paint — HeroWearMainScreen's root
 * Box in RunWearColors.Background — so black corners are the
 * ground's signature. A plain unit assertion on the constant
 * itself (BlackBgThemeConstantTest) pins the value even if
 * the render harness changes.
 *
 * Capture surface: the activity's ComposeView, NOT the decor
 * view. The first gate run (50477856334) captured the decor view
 * and every surface failed identically: the top ~112 px of the
 * decor frame is the Robolectric harness activity's window
 * chrome (#1A1B20, pixel-identical across all ten captures,
 * carrying the window title the F-0427 gate already documented
 * at y 43–71) — window furniture a real Wear window does not
 * have, drawn ABOVE the app's content area. The ComposeView is
 * the app's own drawing surface (the same surface
 * WearComplianceTest draws), so its border ring is the app's
 * background and nothing else.
 */
abstract class WearBlackBackgroundHarness : WearScrollbarGateHarness() {

    override val gateFontScale = 1.3f

    /**
     * Every pixel on the frame's border ring (inset 2 px) must be
     * pure black — RGB exactly (0,0,0). The right edge's middle
     * band (30%–70% of height) is excluded: the scroll position
     * indicator rides there by design (see class doc).
     */
    protected fun assertBackgroundPureBlack(frame: Bitmap, surface: String) {
        val w = frame.width
        val h = frame.height
        val inset = 2
        var sampled = 0
        var nonBlack = 0
        var firstBad = ""
        fun check(x: Int, y: Int) {
            val px = frame.getPixel(x, y)
            sampled++
            if (Color.red(px) != 0 || Color.green(px) != 0 || Color.blue(px) != 0) {
                nonBlack++
                if (firstBad.isEmpty()) {
                    firstBad = "first non-black at ($x,$y): " +
                        "argb=${Integer.toHexString(px)}"
                }
            }
        }
        var x = inset
        while (x < w - inset) {
            check(x, inset)             // top edge
            check(x, h - 1 - inset)     // bottom edge
            x++
        }
        var y = inset
        while (y < h - inset) {
            check(inset, y)             // left edge
            val inIndicatorBand = y > h * 0.30 && y < h * 0.70
            if (!inIndicatorBand) {
                check(w - 1 - inset, y) // right edge, outside the indicator band
            }
            y++
        }
        assertTrue(
            "$surface: $nonBlack of $sampled border-ring pixels are not pure black " +
                "(Wear background must be #000000) — $firstBad",
            sampled > 0 && nonBlack == 0,
        )
    }

    /**
     * Draws the activity's ComposeView (the app's full drawing
     * surface) to a bitmap and saves it beside the F-0427 gate
     * captures. See the class doc for why the decor view is the
     * wrong surface for a background pixel gate.
     */
    protected fun captureSurface(fileName: String): Bitmap {
        composeRule.mainClock.advanceTimeBy(1_000)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val decor: View = composeRule.activity.window.decorView
        val composeView = findComposeView(decor)
            ?: error("no ComposeView in the activity's view hierarchy")
        val bitmap = Bitmap.createBitmap(
            composeView.width, composeView.height, Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        composeView.draw(canvas)
        composeView.draw(canvas)
        val outDir = File("build/wear-compliance").apply { mkdirs() }
        File(outDir, fileName).outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return bitmap
    }

    private fun findComposeView(view: View): ComposeView? {
        if (view is ComposeView) return view
        if (view is ViewGroup) {
            var i = 0
            while (i < view.childCount) {
                findComposeView(view.getChildAt(i))?.let { return it }
                i++
            }
        }
        return null
    }

    /**
     * The four corner patches (12×12 px, inset 2) must be 100%
     * pure black. Used for the surfaces whose content can
     * legitimately reach a ring midpoint (Hero, Error — see the
     * class doc); corners are unreachable by any content on any
     * surface in this app.
     */
    protected fun assertCornersPureBlack(frame: Bitmap, surface: String) {
        val w = frame.width
        val h = frame.height
        val inset = 2
        val patch = 12
        var sampled = 0
        var nonBlack = 0
        var firstBad = ""
        val origins = listOf(
            inset to inset,
            (w - inset - patch) to inset,
            inset to (h - inset - patch),
            (w - inset - patch) to (h - inset - patch)
        )
        for ((ox, oy) in origins) {
            var y = oy
            while (y < oy + patch) {
                var x = ox
                while (x < ox + patch) {
                    val px = frame.getPixel(x, y)
                    sampled++
                    if (Color.red(px) != 0 || Color.green(px) != 0 || Color.blue(px) != 0) {
                        nonBlack++
                        if (firstBad.isEmpty()) {
                            firstBad = "first non-black at ($x,$y): " +
                                "argb=${Integer.toHexString(px)}"
                        }
                    }
                    x++
                }
                y++
            }
        }
        assertTrue(
            "$surface: $nonBlack of $sampled corner-patch pixels are not pure black " +
                "(Wear background must be #000000) — $firstBad",
            sampled > 0 && nonBlack == 0,
        )
    }

    protected fun outfitState(): WearUiState {
        val outfit = engine.execute(coldWeather, ComfortPreference.NEUTRAL)
        return WearUiState(
            isLoading = false,
            error = null,
            outfit = outfit,
            weather = coldWeather,
            heroImageUrl = null,
            locationName = "Overland Park, Kansas",
            hasLocationPermission = true
        )
    }

    protected fun setMainScreen(state: WearUiState) {
        setContent {
            HeroWearMainScreen(
                uiState = state,
                onRefresh = {}, onToggleUnit = {},
                onRequestPermission = {}
            )
        }
    }

    /** Swipes the production pager one page left and returns the surface capture. */
    protected fun swipePagerAndCapture(fileName: String): Bitmap {
        composeRule.onRoot().performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.waitForIdle()
        return captureSurface(fileName)
    }
}

// ── ROUND face ───────────────────────────────────────────────────

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-round-xhdpi")
class BlackBgHeroRoundTest : WearBlackBackgroundHarness() {
    @Test
    fun hero_backgroundIsPureBlack_round() {
        setMainScreen(outfitState())
        val frame = captureSurface("blackbg-hero-round-fs1.3.png")
        assertCornersPureBlack(frame, "hero (round)")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-round-xhdpi")
class BlackBgOutfitRoundTest : WearBlackBackgroundHarness() {
    @Test
    fun outfit_backgroundIsPureBlack_round() {
        setMainScreen(outfitState())
        val hero = captureSurface("blackbg-outfit-round-fs1.3-page0.png")
        val outfit = swipePagerAndCapture("blackbg-outfit-round-fs1.3.png")
        // The pager really turned: page 1 (Your Outfit — the
        // reviewer's evidence screen) differs from the hero page.
        assertContentMoved(hero, outfit)
        assertBackgroundPureBlack(outfit, "outfit (round)")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-round-xhdpi")
class BlackBgTipsRoundTest : WearBlackBackgroundHarness() {
    @Test
    fun tips_backgroundIsPureBlack_round() {
        setMainScreen(outfitState())
        val hero = captureSurface("blackbg-tips-round-fs1.3-page0.png")
        swipePagerAndCapture("blackbg-tips-round-fs1.3-page1.png")
        val tips = swipePagerAndCapture("blackbg-tips-round-fs1.3.png")
        assertContentMoved(hero, tips)
        assertBackgroundPureBlack(tips, "tips (round)")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-round-xhdpi")
class BlackBgErrorRoundTest : WearBlackBackgroundHarness() {
    @Test
    fun error_backgroundIsPureBlack_round() {
        setMainScreen(
            WearUiState(
                isLoading = false,
                error = "Could not load weather for your location. The phone " +
                    "reported a network error while refreshing conditions " +
                    "for Overland Park, Kansas (request timed out after " +
                    "30 seconds). Check the connection on your phone and " +
                    "try again.",
                hasLocationPermission = true
            )
        )
        val frame = captureSurface("blackbg-error-round-fs1.3.png")
        assertCornersPureBlack(frame, "error (round)")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-round-xhdpi")
class BlackBgPermissionRoundTest : WearBlackBackgroundHarness() {
    @Test
    fun permission_backgroundIsPureBlack_round() {
        setMainScreen(WearUiState(isLoading = false, hasLocationPermission = false))
        val frame = captureSurface("blackbg-permission-round-fs1.3.png")
        assertBackgroundPureBlack(frame, "permission (round)")
    }
}

// ── SQUARE face ──────────────────────────────────────────────────

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-notround-xhdpi")
class BlackBgHeroSquareTest : WearBlackBackgroundHarness() {
    @Test
    fun hero_backgroundIsPureBlack_square() {
        setMainScreen(outfitState())
        val frame = captureSurface("blackbg-hero-square-fs1.3.png")
        assertCornersPureBlack(frame, "hero (square)")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-notround-xhdpi")
class BlackBgOutfitSquareTest : WearBlackBackgroundHarness() {
    @Test
    fun outfit_backgroundIsPureBlack_square() {
        setMainScreen(outfitState())
        val hero = captureSurface("blackbg-outfit-square-fs1.3-page0.png")
        val outfit = swipePagerAndCapture("blackbg-outfit-square-fs1.3.png")
        assertContentMoved(hero, outfit)
        assertBackgroundPureBlack(outfit, "outfit (square)")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-notround-xhdpi")
class BlackBgTipsSquareTest : WearBlackBackgroundHarness() {
    @Test
    fun tips_backgroundIsPureBlack_square() {
        setMainScreen(outfitState())
        val hero = captureSurface("blackbg-tips-square-fs1.3-page0.png")
        swipePagerAndCapture("blackbg-tips-square-fs1.3-page1.png")
        val tips = swipePagerAndCapture("blackbg-tips-square-fs1.3.png")
        assertContentMoved(hero, tips)
        assertBackgroundPureBlack(tips, "tips (square)")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-notround-xhdpi")
class BlackBgErrorSquareTest : WearBlackBackgroundHarness() {
    @Test
    fun error_backgroundIsPureBlack_square() {
        setMainScreen(
            WearUiState(
                isLoading = false,
                error = "Could not load weather for your location. The phone " +
                    "reported a network error while refreshing conditions " +
                    "for Overland Park, Kansas (request timed out after " +
                    "30 seconds). Check the connection on your phone and " +
                    "try again.",
                hasLocationPermission = true
            )
        )
        val frame = captureSurface("blackbg-error-square-fs1.3.png")
        assertCornersPureBlack(frame, "error (square)")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-notround-xhdpi")
class BlackBgPermissionSquareTest : WearBlackBackgroundHarness() {
    @Test
    fun permission_backgroundIsPureBlack_square() {
        setMainScreen(WearUiState(isLoading = false, hasLocationPermission = false))
        val frame = captureSurface("blackbg-permission-square-fs1.3.png")
        assertBackgroundPureBlack(frame, "permission (square)")
    }
}

// ── THEME CONSTANT — the value itself, pinned ────────────────────

class BlackBgThemeConstantTest {
    @Test
    fun wearBackgroundConstantIsPureBlack() {
        assertTrue(
            "RunWearColors.Background must be pure black #000000 " +
                "(Wear App Quality 'Background not black')",
            com.runwear.wear.presentation.theme.RunWearColors.Background ==
                androidx.compose.ui.graphics.Color.Black,
        )
    }
}
