package com.campuseats.ui.pantry

import androidx.compose.runtime.Composable
import com.campuseats.storage.TrackedItem
import com.campuseats.storage.TrackedItemDraft
import com.campuseats.storage.TrackedItemTag

/**
 * 关注单品编辑器弹窗宿主：在路由层（滚动容器之外）挂载编辑器弹窗，
 * 区块宿主只负责列表渲染与点击回调。
 */
@Composable
fun TrackedItemsEditorDialogHost(
    merchantId: String,
    controller: TrackedItemsEditorController,
    onSaveDraft: (TrackedItemDraft) -> Unit,
) {
    if (!controller.isOpen) return
    TrackedItemEditorDialog(
        existing = controller.editing,
        onDismiss = controller::close,
        onSave = { draft ->
            onSaveDraft(draft.copy(merchantId = merchantId))
            controller.close()
        },
    )
}

/**
 * 商家详情页关注单品区块宿主：只渲染列表区块；编辑器弹窗由路由层控制器持有并在滚动容器之外发射。
 * 状态在三档间循环切换：想买 → 常回购 → 单品避雷 → 想买。
 */
@Composable
fun TrackedItemsSectionHost(
    merchantId: String,
    items: List<TrackedItem>,
    controller: TrackedItemsEditorController,
    onSaveDraft: (TrackedItemDraft) -> Unit,
    onSetTag: (String, TrackedItemTag) -> Unit,
    onDelete: (String) -> Unit,
) {
    TrackedItemsSection(
        items = items,
        onAdd = { controller.openNew() },
        onCycleTag = { item -> onSetTag(item.id, item.tag.nextInCycle()) },
        onEdit = { controller.openEdit(it) },
        onDelete = { onDelete(it.id) },
    )
}

private fun TrackedItemTag.nextInCycle(): TrackedItemTag = when (this) {
    TrackedItemTag.WANT_TO_TRY -> TrackedItemTag.STAPLE
    TrackedItemTag.STAPLE -> TrackedItemTag.AVOID
    TrackedItemTag.AVOID -> TrackedItemTag.WANT_TO_TRY
}
