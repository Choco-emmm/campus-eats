package com.campuseats.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class CampusEatsSemanticColors(
    val urgent: Color = AccentUrgent,
    val urgentContainer: Color = AccentUrgentContainer,
    val amber: Color = AccentAmber,
    val amberContainer: Color = AccentAmberContainer,
    val blue: Color = AccentBlue,
    val blueContainer: Color = AccentBlueContainer,
    val purple: Color = AccentPurple,
    val purpleContainer: Color = AccentPurpleContainer,
)

val LocalSemanticColors = staticCompositionLocalOf { CampusEatsSemanticColors() }

private val WarmFoodDarkSemanticColors = CampusEatsSemanticColors(
    urgent = DarkAccentUrgent,
    urgentContainer = DarkAccentUrgentContainer,
    amber = DarkAccentAmber,
    amberContainer = DarkAccentAmberContainer,
    blue = DarkAccentBlue,
    blueContainer = DarkAccentBlueContainer,
    purple = DarkAccentPurple,
    purpleContainer = DarkAccentPurpleContainer,
)

private val WarmFoodLightColorScheme = lightColorScheme(
    primary = WarmPrimary,
    onPrimary = WarmOnPrimary,
    primaryContainer = WarmPrimaryContainer,
    onPrimaryContainer = WarmOnPrimaryContainer,
    secondary = WarmSecondary,
    onSecondary = WarmOnSecondary,
    secondaryContainer = WarmSecondaryContainer,
    onSecondaryContainer = WarmOnSecondaryContainer,
    background = WarmBackground,
    onBackground = WarmOnSurface,
    surface = WarmSurface,
    onSurface = WarmOnSurface,
    surfaceVariant = WarmSurfaceVariant,
    onSurfaceVariant = WarmOnSurfaceVariant,
    surfaceContainer = WarmSurfaceContainer,
    outline = WarmOutline,
    error = AccentUrgent,
    errorContainer = AccentUrgentContainer,
    onErrorContainer = AccentUrgent,
)

private val WarmFoodDarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainer = DarkSurfaceContainer,
    outline = DarkOutline,
    error = DarkAccentUrgent,
    errorContainer = DarkAccentUrgentContainer,
    onErrorContainer = DarkAccentUrgent,
)

/**
 * 暖食主题：默认跟随系统深浅色，[darkTheme] 供确定性测试固定主题。
 */
@Composable
fun CampusEatsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) WarmFoodDarkColorScheme else WarmFoodLightColorScheme
    val semanticColors = if (darkTheme) WarmFoodDarkSemanticColors else CampusEatsSemanticColors()
    CompositionLocalProvider(LocalSemanticColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}
