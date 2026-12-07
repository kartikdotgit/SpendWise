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
import com.spendtrack.app.ui.TOP_LEVEL_PAGER_ROUTE
import com.spendtrack.app.ui.defaultNavBarDestinationRoutes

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

    internal fun isForwardRouteNavigation(
        from: String,
        to: String,
        orderedRoutes: List<String> = defaultNavBarDestinationRoutes,
    ): Boolean {
        if (from == to) return true
        val fromPinnedIndex = orderedRoutes.indexOf(from)
        val toPinnedIndex = orderedRoutes.indexOf(to)
        if (fromPinnedIndex >= 0 && toPinnedIndex >= 0) {
            return toPinnedIndex >= fromPinnedIndex
        }
        if (from == TOP_LEVEL_PAGER_ROUTE) return true
        if (to == TOP_LEVEL_PAGER_ROUTE) return false
        if (fromPinnedIndex >= 0 && toPinnedIndex < 0) return true
        if (toPinnedIndex >= 0 && fromPinnedIndex < 0) return false
        return true
    }

    /** Gentle opacity-only transition used when system reduced-motion is active. */
    fun reducedFadeTransition(): ContentTransform =
        fadeIn(animationSpec = tween(DurationFast, easing = EaseOut)) togetherWith
            fadeOut(animationSpec = tween(100, easing = EaseOut))

    fun routeTransition(
        from: String,
        to: String,
        reducedMotion: Boolean = false,
        orderedRoutes: List<String> = defaultNavBarDestinationRoutes,
    ): ContentTransform {
        if (reducedMotion) return reducedFadeTransition()
        val forward = isForwardRouteNavigation(
            from = from,
            to = to,
            orderedRoutes = orderedRoutes,
        )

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

    enum class OverlayTransitionType {
        OPEN,
        DISMISS,
        PUSH,
        POP,
    }

    private fun overlayDepth(overlayName: String): Int = when (overlayName) {
        "NONE" -> 0
        "AUTH_EMAIL_OTP",
        "TEST_PARSER_SANDBOX",
        "EDIT_DRAFT",
        "CARD_PAYMENT" -> 3
        "AUTH_LOGIN",
        "AUTH_SIGN_UP",
        "NOTIFICATION_AUTO_DRAFT",
        "DATA_HEALTH_AUDIT",
        "IMPORT_STATEMENT",
        "EDIT_ACCOUNT" -> 2
        else -> 1
    }

    internal fun classifyOverlayTransition(
        fromOverlayName: String,
        toOverlayName: String,
    ): OverlayTransitionType = when {
        fromOverlayName == toOverlayName -> {
            if (fromOverlayName == "NONE") OverlayTransitionType.DISMISS else OverlayTransitionType.OPEN
        }
        fromOverlayName == "NONE" && toOverlayName != "NONE" -> OverlayTransitionType.OPEN
        fromOverlayName != "NONE" && toOverlayName == "NONE" -> OverlayTransitionType.DISMISS
        fromOverlayName == "RECURRING_TRANSACTIONS" && toOverlayName == "TRANSACTION" -> OverlayTransitionType.PUSH
        fromOverlayName == "TRANSACTION" && toOverlayName == "RECURRING_TRANSACTIONS" -> OverlayTransitionType.POP
        overlayDepth(toOverlayName) >= overlayDepth(fromOverlayName) -> OverlayTransitionType.PUSH
        else -> OverlayTransitionType.POP
    }

    /**
     * Overlay transition distinguishing open (modal rises over anchored base),
     * dismiss (modal exits off anchored base without scaling base from 0.95f),
     * and horizontal push/pop between stacked overlays.
     */
    fun overlayTransition(
        fromOverlayName: String = "NONE",
        toOverlayName: String = "TRANSACTION",
        reducedMotion: Boolean = false,
    ): ContentTransform {
        if (reducedMotion) return reducedFadeTransition()
        return when (classifyOverlayTransition(fromOverlayName, toOverlayName)) {
            OverlayTransitionType.OPEN -> ContentTransform(
                targetContentEnter = fadeIn(animationSpec = tween(DurationNormal, easing = EaseOut)) +
                    scaleIn(initialScale = 0.95f, animationSpec = tween(DurationNormal, easing = EaseOut)) +
                    slideInVertically(animationSpec = tween(DurationNormal, easing = EaseOut)) { it / 10 },
                initialContentExit = fadeOut(animationSpec = tween(DurationFast, easing = EaseOut)),
                targetContentZIndex = 1f,
            )
            OverlayTransitionType.DISMISS -> ContentTransform(
                targetContentEnter = fadeIn(animationSpec = tween(DurationFast, easing = EaseOut)),
                initialContentExit = fadeOut(animationSpec = tween(DurationFast, easing = EaseOut)) +
                    scaleOut(targetScale = 0.97f, animationSpec = tween(DurationFast, easing = EaseOut)) +
                    slideOutVertically(animationSpec = tween(DurationFast, easing = EaseOut)) { it / 12 },
                targetContentZIndex = -1f,
            )
            OverlayTransitionType.PUSH -> ContentTransform(
                targetContentEnter = fadeIn(animationSpec = tween(180, easing = EaseOut)) +
                    slideInHorizontally(animationSpec = tween(180, easing = EaseOut)) { it / 8 },
                initialContentExit = fadeOut(animationSpec = tween(DurationExit, easing = EaseOut)) +
                    slideOutHorizontally(animationSpec = tween(120, easing = EaseOut)) { -it / 12 },
                targetContentZIndex = 1f,
            )
            OverlayTransitionType.POP -> ContentTransform(
                targetContentEnter = fadeIn(animationSpec = tween(160, easing = EaseOut)) +
                    slideInHorizontally(animationSpec = tween(160, easing = EaseOut)) { -it / 12 },
                initialContentExit = fadeOut(animationSpec = tween(DurationFast, easing = EaseOut)) +
                    slideOutHorizontally(animationSpec = tween(DurationFast, easing = EaseOut)) { it / 8 },
                targetContentZIndex = -1f,
            )
        }
    }

    fun chromeEnter(reducedMotion: Boolean = false): EnterTransition =
        if (reducedMotion) {
            fadeIn(animationSpec = tween(DurationFast, easing = EaseOut))
        } else {
            fadeIn(animationSpec = tween(180, easing = EaseOut)) +
                slideInVertically(animationSpec = tween(180, easing = EaseOut)) { it / 2 }
        }

    fun chromeExit(reducedMotion: Boolean = false): ExitTransition =
        if (reducedMotion) {
            fadeOut(animationSpec = tween(100, easing = EaseOut))
        } else {
            fadeOut(animationSpec = tween(120, easing = EaseOut)) +
                slideOutVertically(animationSpec = tween(120, easing = EaseOut)) { it / 2 }
        }

    fun fabEnter(reducedMotion: Boolean = false): EnterTransition =
        if (reducedMotion) {
            fadeIn(animationSpec = tween(DurationFast, easing = EaseOut))
        } else {
            fadeIn(animationSpec = tween(160, easing = EaseOut)) +
                scaleIn(initialScale = 0.92f, animationSpec = tween(160, easing = EaseOut))
        }

    fun fabExit(reducedMotion: Boolean = false): ExitTransition =
        if (reducedMotion) {
            fadeOut(animationSpec = tween(100, easing = EaseOut))
        } else {
            fadeOut(animationSpec = tween(100, easing = EaseOut)) +
                scaleOut(targetScale = 0.92f, animationSpec = tween(100, easing = EaseOut))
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
