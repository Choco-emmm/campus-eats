package com.campuseats.storage

/**
 * 群列表截图批量导入时，一条已确认归属、需要建为发团来源的会话草稿。
 * 词表快照由仓储在绑定时从全局词表整份复制，此后该来源独立维护。
 */
data class GroupListSourceDraft(
    val merchantId: String,
    val sourceName: String,
)
