package com.runwear.app.ui.viewmodel

/**
 * RW-EMU-1: the first look's step + the two routing decisions the
 * fix turns on, as pure functions so they are unit-testable without
 * a composition.
 *
 * The defect (diagnosis §3/§5): the location chain finished with a
 * failure, the ViewModel recorded it in state, and NO surface
 * rendered that state — the root router gated the rescue screens on
 * the permission flag (already granted), and the home screen's
 * catch-all branch rendered the loading skeleton for the failed
 * state, forever. These decisions are the wiring that was missing.
 */

/** Which step of the first look the chain is actually in. */
enum class FirstLookStep {
    /** No first look in flight (content exists, or none started). */
    IDLE,

    /** Waiting on a location fix (or its failure). */
    LOCATING,

    /** A place is known; waiting on the forecast + recommendation. */
    WEATHER
}

/** The root destination MainActivity renders for a given state. */
enum class HomeRootRoute {
    ONBOARDING,
    PERMISSION,

    /** Permission granted, but the first look failed for location reasons. */
    LOCATION_FAILURE,
    MAIN
}

object FirstLookPolicy {

    /**
     * The first-look deadline: from the start of a first-look load,
     * whichever step is still outstanding after this long is replaced
     * by that step's failure form. The loading skeleton gets a
     * maximum lifetime instead of being a possible permanent state.
     */
    const val DEADLINE_MS = 30_000L

    /**
     * The root route. Order matters and mirrors the shipped router:
     * onboarding first; the permission screen next (it owns the
     * permission-denied state, including its manual-entry rescue);
     * then — NEW — the location-failure surface for "permission
     * granted but no fix", which previously fell through to the home
     * skeleton; then main.
     */
    fun rootRoute(
        hasCompletedOnboarding: Boolean,
        hasLocationPermission: Boolean,
        isLoading: Boolean,
        showLocationSetup: Boolean
    ): HomeRootRoute = when {
        !hasCompletedOnboarding -> HomeRootRoute.ONBOARDING
        !hasLocationPermission && !isLoading -> HomeRootRoute.PERMISSION
        showLocationSetup && !isLoading -> HomeRootRoute.LOCATION_FAILURE
        else -> HomeRootRoute.MAIN
    }

    /** What the first-look deadline does when it fires. */
    enum class DeadlineAction {
        /** Content arrived, or a failure form is already on screen. */
        NONE,

        /** Still no place: the location failure form is the honest surface. */
        TO_LOCATION_FAILURE,

        /** A place is known but its weather never landed: the error surface. */
        TO_WEATHER_FAILURE
    }

    fun deadlineAction(
        hasContent: Boolean,
        failureAlreadyShown: Boolean,
        hasPlace: Boolean
    ): DeadlineAction = when {
        hasContent || failureAlreadyShown -> DeadlineAction.NONE
        !hasPlace -> DeadlineAction.TO_LOCATION_FAILURE
        else -> DeadlineAction.TO_WEATHER_FAILURE
    }
}
