package com.campuseats.ui.pantry

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.campuseats.storage.TrackedItem

/**
 * 关注单品编辑器协调器：在路由层（滚动容器之外）持有弹窗打开态与正在编辑的单品，
 * 区块宿主只负责列表渲染与点击回调，不自行发射弹窗。
 */
@Stable
class TrackedItemsEditorController {
    var isOpen by mutableStateOf(false)
        private set
    var editing by mutableStateOf<TrackedItem?>(null)
        private set

    fun openNew() {
        editing = null
        isOpen = true
    }

    fun openEdit(item: TrackedItem) {
        editing = item
        isOpen = true
    }

    fun close() {
        isOpen = false
        editing = null
    }
}
