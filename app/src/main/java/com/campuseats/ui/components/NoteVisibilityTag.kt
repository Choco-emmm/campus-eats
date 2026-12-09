package com.campuseats.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.campuseats.storage.NoteKind
import com.campuseats.storage.NoteVisibility

/**
 * 备注 AI 可见性标签（ADR-0012）：按 [NoteKind] 渲染「会发给 AI」/「只在本机」胶囊。
 */
@Composable
fun NoteVisibilityTag(kind: NoteKind, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val (background, foreground) = when (kind.visibility) {
        NoteVisibility.SHARED_WITH_AI -> colors.secondaryContainer to colors.onSecondaryContainer
        NoteVisibility.LOCAL_ONLY -> colors.surfaceVariant to colors.onSurfaceVariant
    }
    StatusPill(
        text = kind.visibility.label,
        containerColor = background,
        contentColor = foreground,
        modifier = modifier,
    )
}
