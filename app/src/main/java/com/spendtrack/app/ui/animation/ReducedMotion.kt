package com.spendtrack.app.ui.animation

import android.animation.ValueAnimator
import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

/**
 * Checks whether system animations or reduced-motion accessibility preferences are active.
 * Returns true when ANIMATOR_DURATION_SCALE == 0f or system animators are disabled.
 */
fun isReducedMotionEnabled(context: Context): Boolean {
    val animatorScale = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
    }.getOrDefault(1f)
    if (animatorScale <= 0f) return true

    val transitionScale = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.TRANSITION_ANIMATION_SCALE,
            1f
        )
    }.getOrDefault(1f)
    if (transitionScale <= 0f) return true

    val reduceMotionSetting = runCatching {
        Settings.Secure.getInt(context.contentResolver, "reduce_motion", 0)
    }.getOrDefault(0)
    if (reduceMotionSetting == 1) return true

    val animatorsEnabled = runCatching { ValueAnimator.areAnimatorsEnabled() }.getOrDefault(true)
    return !animatorsEnabled
}

val LocalReducedMotion = compositionLocalOf { false }

@Composable
fun rememberReducedMotionEnabled(): Boolean = LocalReducedMotion.current
