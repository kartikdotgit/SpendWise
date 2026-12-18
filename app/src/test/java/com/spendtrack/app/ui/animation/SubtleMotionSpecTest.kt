package com.spendtrack.app.ui.animation

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.TweenSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtleMotionSpecTest {

    @Test
    fun subtleDurationTokensStayWithinCalmBounds() {
        assertEquals(140, SpendTrackMotion.DurationDialog)
        assertEquals(180, SpendTrackMotion.DurationSubscreen)
        assertEquals(110, SpendTrackMotion.DurationSubscreenExit)
        assertTrue(SpendTrackMotion.DurationDialog in 100..160)
        assertTrue(SpendTrackMotion.DurationSubscreen in 150..220)
        assertTrue(SpendTrackMotion.DurationSubscreenExit <= SpendTrackMotion.DurationSubscreen)
    }

    @Test
    fun overlayTransitionsExcludeDramaticScaleReveals() {
        val pairs = listOf(
            "NONE" to "TRANSACTION",
            "TRANSACTION" to "NONE",
            "RECURRING_TRANSACTIONS" to "TRANSACTION",
            "TRANSACTION" to "RECURRING_TRANSACTIONS",
        )
        for ((from, to) in pairs) {
            val spec = SpendTrackMotion.overlayTransition(
                fromOverlayName = from,
                toOverlayName = to,
                reducedMotion = false,
            )
            val enterStr = spec.targetContentEnter.toString()
            val exitStr = spec.initialContentExit.toString()
            assertFalse("Unexpected scale reveal in overlay enter ($from -> $to): $enterStr", enterStr.contains("Scale("))
            assertFalse("Unexpected scale reveal in overlay exit ($from -> $to): $exitStr", exitStr.contains("Scale("))
            assertTrue("Expected subtle fade in overlay enter ($from -> $to): $enterStr", enterStr.contains("Fade("))
            assertTrue("Expected subtle fade in overlay exit ($from -> $to): $exitStr", exitStr.contains("Fade("))
        }
    }

    @Test
    fun routeAndChromeTransitionsAvoidScaleReveals() {
        val routeSpec = SpendTrackMotion.routeTransition("home", "accounts", reducedMotion = false)
        assertFalse(routeSpec.targetContentEnter.toString().contains("Scale("))
        assertFalse(routeSpec.initialContentExit.toString().contains("Scale("))

        val fabIn = SpendTrackMotion.fabEnter(reducedMotion = false).toString()
        val fabOut = SpendTrackMotion.fabExit(reducedMotion = false).toString()
        assertFalse(fabIn.contains("Scale("))
        assertFalse(fabOut.contains("Scale("))
        assertTrue(fabIn.contains("Fade("))
        assertTrue(fabOut.contains("Fade("))

        assertTrue(SpendTrackMotion.sizeSpec(reducedMotion = true) is SnapSpec)
        assertTrue(SpendTrackMotion.sizeSpec(reducedMotion = false) is TweenSpec)
    }
}
