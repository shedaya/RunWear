package com.runwear.app.ui.components

import com.runwear.app.ui.viewmodel.FirstLookStep
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The branded startup loading state must say what the load is actually
 * waiting for — that line is the difference between "the app is working"
 * and the old near-black shimmer that read as a hang. These tests pin the
 * three phases of the first-run chain (permission/fix, naming, forecast).
 *
 * RW-EMU-1: during a first look the line follows the chain's step
 * state; outside one (IDLE) the legacy name-based inference stands,
 * pinned by the first three tests.
 */
class BrandedLoadingTest {

    @Test
    fun `no permission yet reads as getting location`() {
        assertEquals(
            "Getting your location…",
            loadingStatusText(
                step = FirstLookStep.IDLE,
                hasLocationPermission = false, locationName = "Getting location..."
            )
        )
    }

    @Test
    fun `permission granted but fix not named yet reads as finding location`() {
        assertEquals(
            "Finding your location…",
            loadingStatusText(
                step = FirstLookStep.IDLE,
                hasLocationPermission = true, locationName = "Getting location..."
            )
        )
    }

    @Test
    fun `named location reads as loading the forecast`() {
        assertEquals(
            "Loading your forecast…",
            loadingStatusText(
                step = FirstLookStep.IDLE,
                hasLocationPermission = true, locationName = "New York, New York"
            )
        )
    }

    // ── RW-EMU-1: the step state drives the first look's line ──────

    @Test
    fun `weather step reads as the forecast even before the place is named`() {
        assertEquals(
            "Loading your forecast…",
            loadingStatusText(
                step = FirstLookStep.WEATHER,
                hasLocationPermission = true, locationName = "Getting location..."
            )
        )
    }

    @Test
    fun `locating step reads as finding location even with a stale name in state`() {
        assertEquals(
            "Finding your location…",
            loadingStatusText(
                step = FirstLookStep.LOCATING,
                hasLocationPermission = true, locationName = "New York, New York"
            )
        )
    }

    @Test
    fun `locating step without permission reads as getting location`() {
        assertEquals(
            "Getting your location…",
            loadingStatusText(
                step = FirstLookStep.LOCATING,
                hasLocationPermission = false, locationName = "Getting location..."
            )
        )
    }
}
