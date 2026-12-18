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
    const val DurationDialog = 140
    const val DurationSubscreen = 180
    const val DurationSubscreenExit = 110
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
        fadeIn(animationSpec = tween(110, easing = EaseOut)) togetherWith
            fadeOut(animationSpec = tween(DurationExit, easing = EaseOut))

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

        // Subtle opacity + minimal directional translation (~6-10dp), no scale reveal or overshoot
        val enter = fadeIn(animationSpec = tween(DurationSubscreen, easing = EaseOut)) +
            slideInHorizontally(animationSpec = tween(DurationSubscreen, easing = EaseOut)) {
                val shift = (it / 64).coerceAtLeast(1)
                if (forward) shift else -shift
            }

        val exit = fadeOut(animationSpec = tween(DurationSubscreenExit, easing = EaseOut)) +
            slideOutHorizontally(animationSpec = tween(DurationSubscreenExit, easing = EaseOut)) {
                val shift = (it / 96).coerceAtLeast(1)
                if (forward) -shift else shift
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
     * Restrained overlay transition emphasizing immediate responsiveness and subtle fades
     * paired with minimal directional offset (~6-10dp), without zoom/scale reveals.
     */
    fun overlayTransition(
        fromOverlayName: String = "NONE",
        toOverlayName: String = "TRANSACTION",
        reducedMotion: Boolean = false,
    ): ContentTransform {
        if (reducedMotion) return reducedFadeTransition()
        return when (classifyOverlayTransition(fromOverlayName, toOverlayName)) {
            OverlayTransitionType.OPEN -> ContentTransform(
                targetContentEnter = fadeIn(animationSpec = tween(DurationSubscreen, easing = EaseOut)) +
                    slideInVertically(animationSpec = tween(DurationSubscreen, easing = EaseOut)) {
                        (it / 88).coerceAtLeast(1)
                    },
                initialContentExit = fadeOut(animationSpec = tween(DurationSubscreenExit, easing = EaseOut)),
                targetContentZIndex = 1f,
            )
            OverlayTransitionType.DISMISS -> ContentTransform(
                targetContentEnter = fadeIn(animationSpec = tween(DurationDialog, easing = EaseOut)),
                initialContentExit = fadeOut(animationSpec = tween(DurationSubscreenExit, easing = EaseOut)) +
                    slideOutVertically(animationSpec = tween(DurationSubscreenExit, easing = EaseOut)) {
                        (it / 96).coerceAtLeast(1)
                    },
                targetContentZIndex = -1f,
            )
            OverlayTransitionType.PUSH -> ContentTransform(
                targetContentEnter = fadeIn(animationSpec = tween(DurationSubscreen, easing = EaseOut)) +
                    slideInHorizontally(animationSpec = tween(DurationSubscreen, easing = EaseOut)) {
                        (it / 56).coerceAtLeast(1)
                    },
                initialContentExit = fadeOut(animationSpec = tween(DurationSubscreenExit, easing = EaseOut)) +
                    slideOutHorizontally(animationSpec = tween(DurationSubscreenExit, easing = EaseOut)) {
                        -(it / 96).coerceAtLeast(1)
                    },
                targetContentZIndex = 1f,
            )
            OverlayTransitionType.POP -> ContentTransform(
                targetContentEnter = fadeIn(animationSpec = tween(DurationSubscreen, easing = EaseOut)) +
                    slideInHorizontally(animationSpec = tween(DurationSubscreen, easing = EaseOut)) {
                        -(it / 80).coerceAtLeast(1)
                    },
                initialContentExit = fadeOut(animationSpec = tween(DurationSubscreenExit, easing = EaseOut)) +
                    slideOutHorizontally(animationSpec = tween(DurationSubscreenExit, easing = EaseOut)) {
                        (it / 64).coerceAtLeast(1)
                    },
                targetContentZIndex = -1f,
            )
        }
    }

    fun chromeEnter(reducedMotion: Boolean = false): EnterTransition =
        if (reducedMotion) {
            fadeIn(animationSpec = tween(DurationDialog, easing = EaseOut))
        } else {
            fadeIn(animationSpec = tween(150, easing = EaseOut)) +
                slideInVertically(animationSpec = tween(150, easing = EaseOut)) { (it / 5).coerceAtLeast(1) }
        }

    fun chromeExit(reducedMotion: Boolean = false): ExitTransition =
        if (reducedMotion) {
            fadeOut(animationSpec = tween(DurationExit, easing = EaseOut))
        } else {
            fadeOut(animationSpec = tween(100, easing = EaseOut)) +
                slideOutVertically(animationSpec = tween(100, easing = EaseOut)) { (it / 5).coerceAtLeast(1) }
        }

    fun fabEnter(reducedMotion: Boolean = false): EnterTransition =
        fadeIn(animationSpec = tween(if (reducedMotion) 110 else DurationDialog, easing = EaseOut))

    fun fabExit(reducedMotion: Boolean = false): ExitTransition =
        fadeOut(animationSpec = tween(DurationExit, easing = EaseOut))

    /** Subtle numeric transition: quick 120ms fade with minimal vertical settle. */
    fun numberTransition(reducedMotion: Boolean = false): ContentTransform {
        if (reducedMotion) return reducedFadeTransition()
        val enter = fadeIn(animationSpec = tween(DurationPress, easing = EaseOut)) +
            slideInVertically(animationSpec = tween(DurationPress, easing = EaseOut)) { (it / 8).coerceAtLeast(1) }

        val exit = fadeOut(animationSpec = tween(DurationExit, easing = EaseOut)) +
            slideOutVertically(animationSpec = tween(DurationExit, easing = EaseOut)) { -(it / 8).coerceAtLeast(1) }

        return enter togetherWith exit
    }

    fun expandEnter(reducedMotion: Boolean = false): EnterTransition =
        if (reducedMotion) {
            fadeIn(animationSpec = tween(DurationDialog, easing = EaseOut))
        } else {
            fadeIn(animationSpec = tween(DurationDialog, easing = EaseOut)) +
                expandVertically(animationSpec = tween(160, easing = EaseOut))
        }

    fun expandExit(reducedMotion: Boolean = false): ExitTransition =
        if (reducedMotion) {
            fadeOut(animationSpec = tween(DurationExit, easing = EaseOut))
        } else {
            fadeOut(animationSpec = tween(DurationExit, easing = EaseOut)) +
                shrinkVertically(animationSpec = tween(110, easing = EaseOut))
        }

    fun sizeSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<IntSize> =
        if (reducedMotion) snap() else tween(durationMillis = 160, easing = EaseOut)
}

/**
 * Restrained tactile press feedback without decorative bounce or overshoot.
 * Disabled automatically when system reduced-motion is active.
 */
@Composable
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    targetScale: Float = SpendTrackMotion.ScaleButton
): Modifier {
    val reducedMotion = LocalReducedMotion.current
    if (reducedMotion) return this
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) targetScale else 1.0f,
        animationSpec = if (isPressed) {
            tween(durationMillis = 90, easing = SpendTrackMotion.EaseOut)
        } else {
            spring(dampingRatio = 1.0f, stiffness = 700f)
        },
        label = "PressScale"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
