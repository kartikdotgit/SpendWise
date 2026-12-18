package com.spendtrack.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled

@Immutable
data class SkeletonColors(
    val base: Color,
    val highlight: Color,
)

/**
 * Shared shimmer progress in `[0f, 1f]` so all skeleton placeholders sweep in unison,
 * or `-1f` when reduced motion is enabled and placeholders should remain static.
 */
val LocalSkeletonShimmerProgress = compositionLocalOf { -1f }

private val StaticReducedShimmerState: State<Float> = mutableFloatStateOf(-1f)

/**
 * Draw-phase state handle for skeleton shimmer so sweeping frames invalidate draw only
 * without recomposing the entire skeleton tree.
 */
internal val LocalSkeletonShimmerState = staticCompositionLocalOf<State<Float>> { StaticReducedShimmerState }

object ExpressiveSkeletonDefaults {
    @Composable
    fun neutralColors(): SkeletonColors {
        val scheme = MaterialTheme.colorScheme
        val isDark = scheme.background.luminance() < 0.5f
        return SkeletonColors(
            base = scheme.surfaceContainerHigh,
            highlight = if (isDark) scheme.surfaceContainerHighest else scheme.surfaceContainerLowest,
        )
    }

    @Composable
    fun heroContainerColor(): Color {
        val scheme = MaterialTheme.colorScheme
        return lerp(scheme.surfaceContainer, scheme.primaryContainer, 0.30f)
    }

    @Composable
    fun onHeroTonalColors(): SkeletonColors {
        val scheme = MaterialTheme.colorScheme
        return SkeletonColors(
            base = scheme.onPrimaryContainer.copy(alpha = 0.14f),
            highlight = scheme.onPrimaryContainer.copy(alpha = 0.24f),
        )
    }
}

@Composable
fun ProvideSkeletonShimmer(
    reducedMotion: Boolean = rememberReducedMotionEnabled(),
    content: @Composable () -> Unit,
) {
    if (reducedMotion) {
        CompositionLocalProvider(
            LocalSkeletonShimmerProgress provides -1f,
            LocalSkeletonShimmerState provides StaticReducedShimmerState,
            content = content,
        )
    } else {
        val transition = rememberInfiniteTransition(label = "ExpressiveSkeletonShimmer")
        val progressState = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = 1250,
                    easing = LinearEasing,
                ),
                repeatMode = RepeatMode.Restart,
            ),
            label = "ShimmerSweepProgress",
        )
        CompositionLocalProvider(
            LocalSkeletonShimmerProgress provides 0f,
            LocalSkeletonShimmerState provides progressState,
            content = content,
        )
    }
}

/**
 * Theme-token-driven skeleton bone placeholder.
 * Sweeps smoothly using Material 3 tonal tokens or stays static under reduced motion.
 */
@Composable
fun SkeletonPlaceholder(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(100),
    colors: SkeletonColors = ExpressiveSkeletonDefaults.neutralColors(),
) {
    val progressState = LocalSkeletonShimmerState.current
    Box(
        modifier = modifier.drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val emptySize = size.width <= 0f || size.height <= 0f
            val shimmerSpan = maxOf(size.width * 1.35f, 160.dp.toPx())
            val travel = size.width + shimmerSpan * 2f
            val endY = size.height * 0.65f
            val shimmerColors = listOf(colors.base, colors.highlight, colors.base)

            onDrawBehind {
                val progress = progressState.value
                if (progress < 0f || emptySize) {
                    drawOutline(outline = outline, color = colors.base)
                } else {
                    val startX = -shimmerSpan + travel * progress
                    val brush = Brush.linearGradient(
                        colors = shimmerColors,
                        start = Offset(startX, 0f),
                        end = Offset(startX + shimmerSpan, endY),
                    )
                    drawOutline(outline = outline, brush = brush)
                }
            }
        }
    )
}

/**
 * Occupies the exact line height of [textStyle] so replacing a skeleton with real text
 * causes zero vertical layout shift even under custom system font scaling.
 */
@Composable
fun SkeletonTextLine(
    textStyle: TextStyle,
    modifier: Modifier = Modifier,
    width: Dp = Dp.Unspecified,
    widthFraction: Float? = null,
    barHeightRatio: Float = 0.66f,
    shape: Shape = RoundedCornerShape(100),
    colors: SkeletonColors = ExpressiveSkeletonDefaults.neutralColors(),
) {
    val lineHeightDp = with(LocalDensity.current) { textStyle.lineHeight.toDp() }
    val barHeightDp = (lineHeightDp * barHeightRatio).coerceAtLeast(8.dp)
    val slotModifier = modifier
        .height(lineHeightDp)
        .let { m ->
            when {
                width.isSpecified -> m.width(width)
                widthFraction != null -> m.fillMaxWidth(widthFraction)
                else -> m.fillMaxWidth()
            }
        }

    Box(
        modifier = slotModifier,
        contentAlignment = Alignment.CenterStart,
    ) {
        SkeletonPlaceholder(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeightDp),
            shape = shape,
            colors = colors,
        )
    }
}
