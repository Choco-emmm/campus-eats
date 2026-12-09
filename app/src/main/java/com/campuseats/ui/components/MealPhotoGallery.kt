package com.campuseats.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * 回看图全屏预览：支持左右切换（滑动或箭头）与双指缩放；点图只用于预览，不触发删除。
 * 以组合内覆盖层呈现，挂在宿主内容之上。
 */
@Composable
fun MealPhotoPreviewDialog(
    paths: List<String>,
    initialIndex: Int = 0,
    onDismiss: () -> Unit,
) {
    if (paths.isEmpty()) return
    var index by remember(paths) {
        mutableIntStateOf(initialIndex.coerceIn(0, paths.lastIndex))
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim)
            .testTag("photo_preview_dialog"),
    ) {
            val path = paths[index]
            val bitmap = remember(path) {
                runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
            }
            var scale by remember(path) { mutableFloatStateOf(1f) }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(path) {
                        detectTransformGestures { _, _, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 5f)
                        }
                    }
                    .pointerInput(path) {
                        detectHorizontalDragGestures { _, dragAmount ->
                            when {
                                dragAmount < -SWIPE_DPX && index < paths.lastIndex -> index++
                                dragAmount > SWIPE_DPX && index > 0 -> index--
                            }
                        }
                    },
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "回看图 ${index + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(scaleX = scale, scaleY = scale)
                            .testTag("photo_preview_image_$index"),
                    )
                } else {
                    Text(
                        text = "图片已不可读，可能已被系统清理",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("photo_preview_close")) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "关闭预览",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    text = "第 ${index + 1} / ${paths.size} 张",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("photo_preview_caption"),
                )
                Box(Modifier.size(48.dp))
            }

            if (index > 0) {
                IconButton(
                    onClick = { index-- },
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .testTag("photo_preview_prev"),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "上一张",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            if (index < paths.lastIndex) {
                IconButton(
                    onClick = { index++ },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .testTag("photo_preview_next"),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "下一张",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }

/**
 * 回看图缩略图。[delete] 不为空时展示角标删除按钮；缩略图本体点击只触发 [onClick]（预览）。
 */
@Composable
fun MealPhotoThumbnail(
    path: String,
    index: Int,
    tagPrefix: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    delete: (() -> Unit)? = null,
) {
    Box(
        modifier = modifier
            .size(56.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick)
            .testTag("${tagPrefix}_$index"),
    ) {
        val bitmap = remember(path) {
            runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
        }
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "回看图 ${index + 1}",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = "图 ${index + 1}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        if (delete != null) {
            IconButton(
                onClick = delete,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(20.dp)
                    .testTag("${tagPrefix}_delete_$index"),
            ) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "移除第 ${index + 1} 张图",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

private const val SWIPE_DPX = 40f
