package com.zhou.kebiao.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private fun buildDynamicPalette(context: Context, dark: Boolean): Pair<AppPalette, ColorScheme> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        val fallback = if (dark) IceBlueDarkPalette else IceBlueLightPalette
        return fallback to fallback.toMaterialColorScheme()
    }
    val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    val base = if (dark) IceBlueDarkPalette else IceBlueLightPalette
    val palette = base.copy(
        isDark = dark,
        canvas = scheme.surfaceContainerLowest.takeIf { !dark } ?: scheme.background,
        surface = if (dark) scheme.surfaceContainer else Color.White,
        surfaceMuted = scheme.surfaceContainerHigh,
        navBarSurface = if (dark) scheme.surfaceContainerLow else Color.White,
        inkPrimary = scheme.onSurface,
        inkSecondary = scheme.onSurfaceVariant,
        inkTertiary = scheme.outline,
        dividerLine = scheme.outlineVariant,
        rowLine = scheme.outlineVariant.copy(alpha = 0.65f),
        coralSoft = scheme.primaryContainer,
        coral = scheme.primary,
        coralDeep = scheme.primary,
        semanticBlue = scheme.primary,
        nextCourseFill = scheme.primaryContainer,
        todayBadge = scheme.primary,
        onTodayBadge = scheme.onPrimary,
        todayColumnTint = scheme.primaryContainer.copy(alpha = if (dark) 0.25f else 0.45f),
        heroStart = scheme.primary,
        heroEnd = scheme.tertiary,
        heroOnBg = scheme.onPrimary,
    )
    return palette to scheme
}

private fun AppPalette.toMaterialColorScheme(): ColorScheme = if (isDark) {
    darkColorScheme(
        primary = semanticBlue,
        onPrimary = Color.White,
        primaryContainer = nextCourseFill,
        onPrimaryContainer = inkPrimary,
        secondary = coral,
        onSecondary = Color.White,
        tertiary = coralDeep,
        onTertiary = onTodayBadge,
        background = canvas,
        onBackground = inkPrimary,
        surface = surface,
        onSurface = inkPrimary,
        surfaceVariant = surfaceMuted,
        onSurfaceVariant = inkSecondary,
        surfaceContainerHigh = surface,
        surfaceContainer = surface,
        outline = dividerLine,
        outlineVariant = rowLine,
        error = errorRed,
        onError = Color.White,
        scrim = Color(0x88000000),
    )
} else {
    lightColorScheme(
        primary = semanticBlue,
        onPrimary = Color.White,
        primaryContainer = nextCourseFill,
        onPrimaryContainer = inkPrimary,
        secondary = coral,
        onSecondary = Color.White,
        tertiary = coralDeep,
        onTertiary = onTodayBadge,
        background = canvas,
        onBackground = inkPrimary,
        surface = surface,
        onSurface = inkPrimary,
        surfaceVariant = surfaceMuted,
        onSurfaceVariant = inkSecondary,
        surfaceContainerHigh = surface,
        surfaceContainer = surface,
        outline = dividerLine,
        outlineVariant = rowLine,
        error = errorRed,
        onError = Color.White,
        scrim = Color(0x660F172A),
    )
}

@Composable
fun 课表Theme(
    style: AppThemeStyle = AppThemeStyle.ICE_BLUE,
    darkMode: DarkModeOption = DarkModeOption.SYSTEM,
    onDarkResolved: (Boolean) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (darkMode) {
        DarkModeOption.SYSTEM -> systemDark
        DarkModeOption.LIGHT -> false
        DarkModeOption.DARK -> true
    }
    onDarkResolved(dark)

    val context = LocalContext.current
    val (palette, scheme) = when (style) {
        AppThemeStyle.ICE_BLUE -> {
            val p = if (dark) IceBlueDarkPalette else IceBlueLightPalette
            p to p.toMaterialColorScheme()
        }
        AppThemeStyle.DYNAMIC -> buildDynamicPalette(context, dark)
        AppThemeStyle.WARM_CREAM -> {
            val p = if (dark) WarmCreamDarkPalette else WarmCreamLightPalette
            p to p.toMaterialColorScheme()
        }
    }

    if (ActivePaletteState.value != palette) {
        ActivePaletteState.value = palette
    }

    MaterialTheme(
        colorScheme = scheme,
        typography = Typography,
        content = content,
    )
}
