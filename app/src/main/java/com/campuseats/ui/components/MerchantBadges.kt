package com.campuseats.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import com.campuseats.ui.theme.LocalSemanticColors

@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    fontFeatureSettings: String? = null,
    textModifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(containerColor)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = fontFeatureSettings),
            fontWeight = FontWeight.Medium,
            color = contentColor,
            modifier = textModifier,
        )
    }
}

@Composable
fun SupplyModePill(mode: SupplyMode, modifier: Modifier = Modifier) {
    val semantic = LocalSemanticColors.current
    val colors = MaterialTheme.colorScheme
    val (bg, fg) = when (mode) {
        SupplyMode.DELIVERY -> semantic.blueContainer to semantic.blue
        SupplyMode.CAMPUS_GROUP_MEAL -> semantic.amberContainer to semantic.amber
        SupplyMode.ONLINE_BAKERY -> semantic.purpleContainer to semantic.purple
        SupplyMode.RETAIL_BRAND -> colors.secondaryContainer to colors.onSecondaryContainer
    }
    StatusPill(text = mode.displayName, containerColor = bg, contentColor = fg, modifier = modifier)
}

@Composable
fun StancePill(stance: MerchantStance, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val semantic = LocalSemanticColors.current
    val (bg, fg) = when (stance) {
        MerchantStance.TO_EXPLORE -> colors.surfaceVariant to colors.onSurfaceVariant
        MerchantStance.NEUTRAL -> colors.surfaceVariant to colors.onSurfaceVariant
        MerchantStance.FAVORITE -> colors.secondaryContainer to colors.onSecondaryContainer
        MerchantStance.AVOID -> semantic.urgentContainer to semantic.urgent
    }
    StatusPill(text = stance.displayName, containerColor = bg, contentColor = fg, modifier = modifier)
}
