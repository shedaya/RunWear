package com.runwear.app.ui.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * RW-EMU-1: the two routing decisions the first-look fix turns on.
 *
 * The defect (diagnosis §3): a first look that failed for location
 * reasons — permission granted, no fix — recorded the failure in
 * state and NO surface rendered it: the root router's only
 * non-onboarding branch was gated on the permission flag, so the
 * failed state fell through to the home screen, whose catch-all
 * rendered the loading skeleton forever. These tables pin the
 * route that state now takes, and what the 30-second deadline does
 * when it fires in each chain position.
 */
class FirstLookPolicyTest {

    // ── Root route ─────────────────────────────────────────────────

    @Test
    fun `onboarding incomplete routes to onboarding`() {
        assertEquals(
            HomeRootRoute.ONBOARDING,
            FirstLookPolicy.rootRoute(
                hasCompletedOnboarding = false,
                hasLocationPermission = true,
                isLoading = false,
                showLocationSetup = true
            )
        )
    }

    @Test
    fun `permission missing and not loading routes to the permission screen`() {
        assertEquals(
            HomeRootRoute.PERMISSION,
            FirstLookPolicy.rootRoute(
                hasCompletedOnboarding = true,
                hasLocationPermission = false,
                isLoading = false,
                showLocationSetup = true
            )
        )
    }

    @Test
    fun `permission granted with a recorded location failure routes to the failure form`() {
        // The emulator case of record: grant given, fix failed,
        // failure recorded in state — this state previously had no
        // surface at all.
        assertEquals(
            HomeRootRoute.LOCATION_FAILURE,
            FirstLookPolicy.rootRoute(
                hasCompletedOnboarding = true,
                hasLocationPermission = true,
                isLoading = false,
                showLocationSetup = true
            )
        )
    }

    @Test
    fun `a retry in flight leaves the failure form for main`() {
        assertEquals(
            HomeRootRoute.MAIN,
            FirstLookPolicy.rootRoute(
                hasCompletedOnboarding = true,
                hasLocationPermission = true,
                isLoading = true,
                showLocationSetup = true
            )
        )
    }

    @Test
    fun `the ordinary loaded state routes to main`() {
        assertEquals(
            HomeRootRoute.MAIN,
            FirstLookPolicy.rootRoute(
                hasCompletedOnboarding = true,
                hasLocationPermission = true,
                isLoading = false,
                showLocationSetup = false
            )
        )
    }

    @Test
    fun `permission missing while loading routes to main, as before`() {
        assertEquals(
            HomeRootRoute.MAIN,
            FirstLookPolicy.rootRoute(
                hasCompletedOnboarding = true,
                hasLocationPermission = false,
                isLoading = true,
                showLocationSetup = false
            )
        )
    }

    // ── Deadline action ────────────────────────────────────────────

    @Test
    fun `deadline does nothing once content exists`() {
        assertEquals(
            FirstLookPolicy.DeadlineAction.NONE,
            FirstLookPolicy.deadlineAction(
                hasContent = true, failureAlreadyShown = false, hasPlace = false
            )
        )
    }

    @Test
    fun `deadline does nothing when a failure form is already shown`() {
        assertEquals(
            FirstLookPolicy.DeadlineAction.NONE,
            FirstLookPolicy.deadlineAction(
                hasContent = false, failureAlreadyShown = true, hasPlace = false
            )
        )
    }

    @Test
    fun `deadline with no place routes to the location failure form`() {
        assertEquals(
            FirstLookPolicy.DeadlineAction.TO_LOCATION_FAILURE,
            FirstLookPolicy.deadlineAction(
                hasContent = false, failureAlreadyShown = false, hasPlace = false
            )
        )
    }

    @Test
    fun `deadline with a place but no weather routes to the weather failure`() {
        assertEquals(
            FirstLookPolicy.DeadlineAction.TO_WEATHER_FAILURE,
            FirstLookPolicy.deadlineAction(
                hasContent = false, failureAlreadyShown = false, hasPlace = true
            )
        )
    }
}
