package com.spendtrack.app.ui.animation

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.TweenSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionAndTransitionTest {

    @Test
    fun motionTokens_preserveExpectedTimingsAndPressScales() {
        assertEquals(80, SpendTrackMotion.DurationExit)
        assertEquals(120, SpendTrackMotion.DurationPress)
        assertEquals(140, SpendTrackMotion.DurationFast)
        assertEquals(220, SpendTrackMotion.DurationNormal)
        assertTrue(SpendTrackMotion.ScaleRow > SpendTrackMotion.ScaleButton)
        assertTrue(SpendTrackMotion.ScaleButton > SpendTrackMotion.ScaleIcon)
    }

    @Test
    fun sizeSpecAndRouteTransition_respectReducedMotionToggle() {
        assertTrue(SpendTrackMotion.sizeSpec(reducedMotion = true) is SnapSpec)
        assertTrue(SpendTrackMotion.sizeSpec(reducedMotion = false) is TweenSpec)

        val orderedRoutes = listOf("home", "spending", "loans_owed")
        val forwardNormal = SpendTrackMotion.routeTransition(
            from = "home",
            to = "spending",
            reducedMotion = false,
            orderedRoutes = orderedRoutes,
        )
        val reducedTransition = SpendTrackMotion.routeTransition(
            from = "home",
            to = "spending",
            reducedMotion = true,
            orderedRoutes = orderedRoutes,
        )
        assertTrue(forwardNormal.targetContentEnter != reducedTransition.targetContentEnter)
        assertTrue(SpendTrackMotion.expandEnter(true) != SpendTrackMotion.expandEnter(false))
        assertTrue(SpendTrackMotion.expandExit(true) != SpendTrackMotion.expandExit(false))
    }
}
