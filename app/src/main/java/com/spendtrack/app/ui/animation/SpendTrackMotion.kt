package com.spendtrack.app.ui.animation

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntSize

object SpendTrackMotion {
    const val DurationInstant = 0
    const val DurationPress = 120
    const val DurationFast = 140
    const val DurationExit = 80
    const val DurationNormal = 220
    const val DurationChart = 240

    // Restrained tactile scale steps across element sizes (Emil Kowalski press feedback: 0.95-0.99)
    const val ScaleRow = 0.99f
    const val ScaleButton = 0.97f
    const val ScaleIcon = 0.95f

    // Emil Kowalski custom curves: strong, intentional easing without weak platform defaults
    val EaseOut = CubicBezierEasing(0.23f, 1.0f, 0.32f, 1.0f)
    val EaseInOut = CubicBezierEasing(0.77f, 0.0f, 0.175f, 1.0f)
    val SheetCurve = CubicBezierEasing(0.32f, 0.72f, 0.0f, 1.0f)

    // DecelEasing points to EaseOut so all existing animation call sites automatically gain punchy easing
    val DecelEasing = EaseOut
    val StandardEasing = FastOutSlowInEasing

    private val routeOrder = mapOf(
        "home" to 0,
        "spending" to 1,
        "loans_owed" to 2,
        "accounts" to 3,
        "settings" to 4,
    )

    /** Gentle opacity-only transition used when system reduced-motion is active. */
    fun reducedFadeTransition(): ContentTransform =
        fadeIn(animationSpec = tween(DurationFast, easing = EaseOut)) togetherWith
            fadeOut(animationSpec = tween(100, easing = EaseOut))

    fun routeTransition(from: String, to: String, reducedMotion: Boolean = false): ContentTransform {
        if (reducedMotion) return reducedFadeTransition()
        val fromIndex = routeOrder[from] ?: 0
        val toIndex = routeOrder[to] ?: 0
        val forward = toIndex >= fromIndex

        // Composite-only opacity + gentle GPU translation with asymmetric faster exit
        val enter = fadeIn(animationSpec = tween(170, easing = EaseOut)) +
            slideInHorizontally(animationSpec = tween(170, easing = EaseOut)) {
                if (forward) it / 18 else -it / 18
            }

        val exit = fadeOut(animationSpec = tween(100, easing = EaseOut)) +
            slideOutHorizontally(animationSpec = tween(100, easing = EaseOut)) {
                if (forward) -it / 20 else it / 20
            }

        return enter togetherWith exit
    }

    /**
     * Overlay transition applying Emil's principle:
     * Never animate from scale(0); start from scale(0.95f) with opacity on unified EaseOut curve.
     * Exits are asymmetric and faster than entrances.
     */
    fun overlayTransition(reducedMotion: Boolean = false): ContentTransform {
        if (reducedMotion) return reducedFadeTransition()
        val enter = fadeIn(animationSpec = tween(DurationNormal, easing = EaseOut)) +
            scaleIn(initialScale = 0.95f, animationSpec = tween(DurationNormal, easing = EaseOut)) +
            slideInVertically(animationSpec = tween(DurationNormal, easing = EaseOut)) { it / 10 }

        val exit = fadeOut(animationSpec = tween(DurationFast, easing = EaseOut)) +
            scaleOut(targetScale = 0.97f, animationSpec = tween(DurationFast, easing = EaseOut)) +
            slideOutVertically(animationSpec = tween(DurationFast, easing = EaseOut)) { it / 12 }

        return enter togetherWith exit
    }

    /** Asymmetric numeric counter transition: crisp 140ms enter paired with fast 80ms exit. */
    fun numberTransition(reducedMotion: Boolean = false): ContentTransform {
        if (reducedMotion) return reducedFadeTransition()
        val enter = fadeIn(animationSpec = tween(DurationFast, easing = EaseOut)) +
            slideInVertically(animationSpec = tween(DurationFast, easing = EaseOut)) { it / 5 }

        val exit = fadeOut(animationSpec = tween(DurationExit, easing = EaseOut)) +
            slideOutVertically(animationSpec = tween(DurationExit, easing = EaseOut)) { -it / 5 }

        return enter togetherWith exit
    }

    fun expandEnter(reducedMotion: Boolean = false): EnterTransition =
        if (reducedMotion) {
            fadeIn(animationSpec = tween(DurationFast, easing = EaseOut))
        } else {
            fadeIn(animationSpec = tween(DurationFast, easing = EaseOut)) +
                expandVertically(animationSpec = tween(180, easing = EaseOut))
        }

    fun expandExit(reducedMotion: Boolean = false): ExitTransition =
        if (reducedMotion) {
            fadeOut(animationSpec = tween(100, easing = EaseOut))
        } else {
            fadeOut(animationSpec = tween(100, easing = EaseOut)) +
                shrinkVertically(animationSpec = tween(120, easing = EaseOut))
        }

    fun sizeSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<IntSize> =
        if (reducedMotion) snap() else tween(durationMillis = 180, easing = EaseOut)
}

/**
 * Tactile press scale modifier (Emil Kowalski principle: buttons must feel responsive).
 * Scales to [targetScale] (default 0.97f) on press with strong ease-out, returning with a snappy physical spring.
 * Disabled automatically when system reduced-motion is active.
 */
@Composable
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    targetScale: Float = SpendTrackMotion.ScaleButton
): Modifier {
    val reducedMotion = rememberReducedMotionEnabled()
    if (reducedMotion) return this
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) targetScale else 1.0f,
        animationSpec = if (isPressed) {
            tween(durationMillis = SpendTrackMotion.DurationPress, easing = SpendTrackMotion.EaseOut)
        } else {
            spring(dampingRatio = 0.80f, stiffness = 620f)
        },
        label = "PressScale"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
