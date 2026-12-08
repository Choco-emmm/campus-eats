package com.campuseats.ui.pantry

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import com.campuseats.storage.PantryFreshness
import com.campuseats.ui.components.StatusPill
import com.campuseats.ui.theme.CampusEatsSemanticColors

@Composable
fun PantryFreshnessPill(
    freshness: PantryFreshness,
    semantic: CampusEatsSemanticColors,
) {
    val (bg, fg) = when (freshness) {
        PantryFreshness.EXPIRED -> semantic.urgentContainer to semantic.urgent
        PantryFreshness.EXPIRING -> semantic.amberContainer to semantic.amber
        PantryFreshness.FRESH -> MaterialTheme.colorScheme.secondaryContainer to
            MaterialTheme.colorScheme.onSecondaryContainer
        PantryFreshness.NO_EXPIRY -> MaterialTheme.colorScheme.surfaceVariant to
            MaterialTheme.colorScheme.onSurfaceVariant
    }
    StatusPill(text = freshness.displayName, containerColor = bg, contentColor = fg)
}
