package com.runwear.wear

import com.runwear.wear.complications.complicationOutfitLine
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * RW-7.6 (P-15): the Wear long-text complication's outfit line
 * carries the FULL garment display names. The pre-fix rule
 * truncated by word count — top/bottom to two words, head to
 * one — so "Ear Warmer" rendered as "Ear" and "Long Sleeve
 * Shirt" lost its tail. The system may ellipsize whole text on
 * a small face; the data itself is never mutilated.
 */
class WearComplicationLineTest {

    @Test
    fun `full display names survive the complication line`() {
        assertEquals(
            "Long Sleeve Shirt, Wind Jacket, Running Tights, Ear Warmer",
            complicationOutfitLine(
                topBase = "Long Sleeve Shirt",
                topMid = "Wind Jacket",
                bottom = "Running Tights",
                head = "Ear Warmer"
            )
        )
    }

    @Test
    fun `absent layers are omitted, never blanked`() {
        assertEquals(
            "Tee, Shorts",
            complicationOutfitLine(
                topBase = "Tee",
                topMid = null,
                bottom = "Shorts",
                head = null
            )
        )
    }
}
