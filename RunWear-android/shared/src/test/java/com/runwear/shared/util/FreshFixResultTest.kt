package com.runwear.shared.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RW-EMU-1: the fresh-fix outcome mapping.
 *
 * The pre-fix chain conflated two different failures into TIMEOUT:
 * "the provider never answered" and "the provider answered but
 * there is no fix" (the indoor / cold-GPS / emulator case — the
 * diagnosis's trigger). They are different states of the world and
 * the failure surface says different things about them, so the
 * mapping is pinned here: an answered request with no fix maps to
 * NO_FIX; only a request that never completed maps to TIMEOUT.
 */
class FreshFixResultTest {

    @Test
    fun `a fix maps to success`() {
        val location = UserLocation(40.7, -74.0)
        val result = freshFixResult(FreshFixOutcome.Fix(location))
        assertTrue(result is LocationFetchResult.Success)
        assertEquals(location, (result as LocationFetchResult.Success).location)
    }

    @Test
    fun `an answered request with no fix maps to NO_FIX, not TIMEOUT`() {
        val result = freshFixResult(FreshFixOutcome.AnsweredNoFix)
        assertTrue(result is LocationFetchResult.Error)
        assertEquals(
            LocationErrorReason.NO_FIX,
            (result as LocationFetchResult.Error).reason
        )
    }

    @Test
    fun `a request that never completed maps to TIMEOUT`() {
        val result = freshFixResult(null)
        assertTrue(result is LocationFetchResult.Error)
        assertEquals(
            LocationErrorReason.TIMEOUT,
            (result as LocationFetchResult.Error).reason
        )
    }
}
