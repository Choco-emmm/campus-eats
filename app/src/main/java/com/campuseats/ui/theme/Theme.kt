package com.campuseats.ui.theme

import androidx.compose.material3.MaterialTheme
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

@Composable
fun CampusEatsTheme(
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalSemanticColors provides CampusEatsSemanticColors()) {
        MaterialTheme(
            colorScheme = WarmFoodLightColorScheme,
            content = content,
        )
    }
}
