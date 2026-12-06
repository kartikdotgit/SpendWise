package com.spendtrack.app.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/** Builds an expressive Material 3 [Typography] scale using the native system font family. */
fun spendTrackTypography(): Typography {
    val family = FontFamily.Default
    val base = Typography()
    return Typography(
        displayLarge = base.displayLarge.copy(fontFamily = family),
        displayMedium = base.displayMedium.copy(fontFamily = family),
        displaySmall = base.displaySmall.copy(
            fontFamily = family,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.5).sp
        ),
        headlineLarge = base.headlineLarge.copy(
            fontFamily = family,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp
        ),
        headlineMedium = base.headlineMedium.copy(
            fontFamily = family,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.3).sp
        ),
        headlineSmall = base.headlineSmall.copy(
            fontFamily = family,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.25).sp
        ),
        titleLarge = base.titleLarge.copy(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.15).sp
        ),
        titleMedium = base.titleMedium.copy(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.sp
        ),
        titleSmall = base.titleSmall.copy(fontFamily = family),
        bodyLarge = base.bodyLarge.copy(fontFamily = family),
        bodyMedium = base.bodyMedium.copy(fontFamily = family),
        bodySmall = base.bodySmall.copy(fontFamily = family),
        labelLarge = base.labelLarge.copy(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold
        ),
        labelMedium = base.labelMedium.copy(fontFamily = family),
        labelSmall = base.labelSmall.copy(fontFamily = family),
    )
}

/** Expressive Material 3 typography scale with crisp display/headline hierarchy. */
val SpendTrackExpressiveTypography: Typography = spendTrackTypography()

/** Expressive Material 3 shape ramp across cards, dialogs, inputs, and hero surfaces. */
val SpendTrackExpressiveShapes = Shapes(
    extraSmall = ShapeDefaults.ExtraSmall,
    small = ShapeDefaults.Small,
    medium = RoundedCornerShape(16.dp),
    large = ShapeDefaults.LargeIncreased,
    largeIncreased = RoundedCornerShape(24.dp),
    extraLarge = ShapeDefaults.ExtraLarge,
    extraLargeIncreased = ShapeDefaults.ExtraLargeIncreased,
    extraExtraLarge = RoundedCornerShape(36.dp)
)

/** Resolves the active Material 3 [ColorScheme] consistently for both Compose UI and cold-start window styling. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun resolveSpendTrackColorScheme(
    context: Context,
    darkTheme: Boolean,
    dynamicColor: Boolean = true,
    trueBlack: Boolean = false
): ColorScheme {
    val colorScheme: ColorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme()
        else -> expressiveLightColorScheme()
    }

    return if (darkTheme && trueBlack) colorScheme.copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceDim = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = Color(0xFF090909),
        surfaceContainer = Color(0xFF101010),
        surfaceContainerHigh = Color(0xFF191919),
        surfaceContainerHighest = Color(0xFF222222),
    ) else colorScheme
}

@Immutable
data class SpendTrackSemanticColors(
    val positive: Color,
    val warning: Color,
)

private val LightSemanticColors = SpendTrackSemanticColors(
    positive = Color(0xFF146C2E),
    warning = Color(0xFFA63F00),
)

private val DarkSemanticColors = SpendTrackSemanticColors(
    positive = Color(0xFF7AD896),
    warning = Color(0xFFFFB86C),
)

private val LocalSpendTrackSemanticColors = staticCompositionLocalOf<SpendTrackSemanticColors?> { null }

object SpendTrackThemeTokens {
    val semanticColors: SpendTrackSemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalSpendTrackSemanticColors.current
            ?: if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) {
                LightSemanticColors
            } else {
                DarkSemanticColors
            }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SpendTrackTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    trueBlack: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val appliedColorScheme = resolveSpendTrackColorScheme(
        context = context,
        darkTheme = darkTheme,
        dynamicColor = dynamicColor,
        trueBlack = trueBlack
    )
    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        val backgroundArgb = appliedColorScheme.background.toArgb()
        SideEffect {
            val window = view.context.findActivity()?.window
            if (window != null) {
                window.setBackgroundDrawable(ColorDrawable(backgroundArgb))
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
    }

    CompositionLocalProvider(LocalSpendTrackSemanticColors provides semanticColors) {
        MaterialExpressiveTheme(
            colorScheme = appliedColorScheme,
            motionScheme = MotionScheme.expressive(),
            shapes = SpendTrackExpressiveShapes,
            typography = SpendTrackExpressiveTypography,
            content = content
        )
    }
}
