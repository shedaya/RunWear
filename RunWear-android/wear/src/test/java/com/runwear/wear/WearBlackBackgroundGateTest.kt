package com.runwear.wear

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.runwear.shared.domain.model.ComfortPreference
import com.runwear.wear.presentation.screens.HeroWearMainScreen
import com.runwear.wear.presentation.viewmodel.WearUiState
import org.junit.Assert.assertTrue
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

    /** Swipes the production pager one page left and returns the capture. */
    protected fun swipePagerAndCapture(fileName: String): Bitmap {
        composeRule.onRoot().performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.waitForIdle()
        return capture(fileName)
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
        val frame = capture("blackbg-hero-round-fs1.3.png")
        assertBackgroundPureBlack(frame, "hero (round)")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-round-xhdpi")
class BlackBgOutfitRoundTest : WearBlackBackgroundHarness() {
    @Test
    fun outfit_backgroundIsPureBlack_round() {
        setMainScreen(outfitState())
        val hero = capture("blackbg-outfit-round-fs1.3-page0.png")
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
        val hero = capture("blackbg-tips-round-fs1.3-page0.png")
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
        val frame = capture("blackbg-error-round-fs1.3.png")
        assertBackgroundPureBlack(frame, "error (round)")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-round-xhdpi")
class BlackBgPermissionRoundTest : WearBlackBackgroundHarness() {
    @Test
    fun permission_backgroundIsPureBlack_round() {
        setMainScreen(WearUiState(isLoading = false, hasLocationPermission = false))
        val frame = capture("blackbg-permission-round-fs1.3.png")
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
        val frame = capture("blackbg-hero-square-fs1.3.png")
        assertBackgroundPureBlack(frame, "hero (square)")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-notround-xhdpi")
class BlackBgOutfitSquareTest : WearBlackBackgroundHarness() {
    @Test
    fun outfit_backgroundIsPureBlack_square() {
        setMainScreen(outfitState())
        val hero = capture("blackbg-outfit-square-fs1.3-page0.png")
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
        val hero = capture("blackbg-tips-square-fs1.3-page0.png")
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
        val frame = capture("blackbg-error-square-fs1.3.png")
        assertBackgroundPureBlack(frame, "error (square)")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = ShotApplication::class, sdk = [35], qualifiers = "w192dp-h192dp-notround-xhdpi")
class BlackBgPermissionSquareTest : WearBlackBackgroundHarness() {
    @Test
    fun permission_backgroundIsPureBlack_square() {
        setMainScreen(WearUiState(isLoading = false, hasLocationPermission = false))
        val frame = capture("blackbg-permission-square-fs1.3.png")
        assertBackgroundPureBlack(frame, "permission (square)")
    }
}
