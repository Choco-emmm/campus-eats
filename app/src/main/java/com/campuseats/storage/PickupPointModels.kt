package com.campuseats.storage

/**
 * 常用取餐点（GLOSSARY.md「常用取餐点」）：用户自建的取餐地点清单，
 * 每条含名称与一组别名；别名用于从团购原文里匹配取餐点描述。
 * 仅覆盖校园团餐 / 线上团购的自提点，不覆盖常驻外卖收餐地址。
 */
data class PickupPoint(
    val id: String,
    val name: String,
    val aliases: List<String>,
    /** 列表内排序序号，小的在前；新增点默认追加到末尾。 */
    val sortOrder: Int,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
)

/** 常用取餐点录入 / 编辑草稿。 */
data class PickupPointDraft(
    val id: String? = null,
    val name: String,
    val aliases: List<String> = emptyList(),
)
