package com.campuseats.storage

import com.campuseats.core.Money
import java.time.LocalDate

/** 囤货条目存放方式：常温 / 冷藏 / 冷冻。 */
enum class PantryStorageType(val displayName: String) {
    ROOM_TEMP("常温"),
    FRIDGE("冷藏"),
    FREEZER("冷冻"),
    ;

    companion object {
        /** 备份 / 旧数据回退：未知枚举值回退到常温，不抛异常。 */
        fun fromRaw(raw: String?): PantryStorageType =
            runCatching { valueOf(raw ?: "") }.getOrDefault(ROOM_TEMP)
    }
}

/**
 * 保质期状态（纯领域规则，接 Clock 当天日期）：
 * - 无到期日：仅展示生产日期与已存放天数，绝不判临期 / 过期；
 * - 已过期：到期日早于今天；
 * - 临期：距到期日 0..reminderDaysBefore 天；
 * - 其余为正常。
 */
enum class PantryFreshness(val displayName: String) {
    EXPIRED("已过期"),
    EXPIRING("临期"),
    FRESH("正常"),
    NO_EXPIRY("无到期日"),
    ;
}

/** 无商家私人来源条目未填来源说明时的兜底展示文案。 */
const val PRIVATE_SOURCE_FALLBACK = "私人来源"

/**
 * 囤货条目：一批具体实物存货，按独立批次存储，允许同商家、同品名存在多个不同
 * 生产日期 / 到期日的独立批次；也可标记为无商家私人来源，此时可选填一句话来源说明。
 */
data class PantryItem(
    val id: String,
    val merchantId: String?,
    val itemName: String,
    val quantity: Int,
    val unit: String,
    val storageType: PantryStorageType,
    val producedOnEpochDay: Int?,
    val expiresOnEpochDay: Int?,
    val reminderDaysBefore: Int = DEFAULT_REMINDER_DAYS_BEFORE,
    val referencePriceCents: Long?,
    /** 来源跟团订单 ID：跟团订单一键入库时回填，用于标记该囤货条目所对应的原订单。 */
    val sourceOrderId: String?,
    val note: String?,
    /** 无商家私人来源的一句话说明；绑定商家时恒为空。 */
    val sourceLabel: String? = null,
    val depletedAtEpochMillis: Long?,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
) {
    /** 归零或显式写入耗尽时间后即移出现货列表。 */
    val isDepleted: Boolean
        get() = depletedAtEpochMillis != null || quantity <= 0

    val referencePriceText: String
        get() = Money.formatYuan(referencePriceCents)

    fun freshness(todayEpochDay: Int): PantryFreshness = when {
        expiresOnEpochDay == null -> PantryFreshness.NO_EXPIRY
        expiresOnEpochDay < todayEpochDay -> PantryFreshness.EXPIRED
        expiresOnEpochDay - todayEpochDay in 0..reminderDaysBefore -> PantryFreshness.EXPIRING
        else -> PantryFreshness.FRESH
    }

    /** 距到期日的天数；无到期日返回 null。 */
    fun daysUntilExpiry(todayEpochDay: Int): Int? =
        expiresOnEpochDay?.let { it - todayEpochDay }

    /** 已存放天数；无生产日期返回 null。 */
    fun storedDays(todayEpochDay: Int): Int? =
        producedOnEpochDay?.let { todayEpochDay - it }

    companion object {
        const val DEFAULT_REMINDER_DAYS_BEFORE = 7
    }
}

/** 囤货条目录入草稿；生产日期与到期日完全解耦，可只填其一。merchantId 为空表示无商家私人来源。 */
data class PantryItemDraft(
    val id: String? = null,
    val merchantId: String? = null,
    val itemName: String,
    val quantity: Int,
    val unit: String,
    val storageType: PantryStorageType,
    val producedOnEpochDay: Int? = null,
    val expiresOnEpochDay: Int? = null,
    val reminderDaysBefore: Int = PantryItem.DEFAULT_REMINDER_DAYS_BEFORE,
    val referencePriceCents: Long? = null,
    val sourceOrderId: String? = null,
    val note: String? = null,
    val sourceLabel: String? = null,
)

/** 一次扣减前的快照：撤销时据此恢复原数量与原耗尽状态。 */
data class PantryConsumeSnapshot(
    val id: String,
    val previousQuantity: Int,
    val previousDepletedAtEpochMillis: Long?,
)

/**
 * 由生产日期 + 保质期推算到期日：天数直接叠加；月数按真实日历月推进
 * （月末日期自动收敛到目标月最后一天），不用「每月 30 天」近似。
 */
fun expiryFromProducedOn(
    producedOnEpochDay: Int,
    shelfLifeAmount: Int,
    shelfLifeInMonths: Boolean,
): Int {
    val produced = LocalDate.ofEpochDay(producedOnEpochDay.toLong())
    val expiry = if (shelfLifeInMonths) {
        produced.plusMonths(shelfLifeAmount.toLong())
    } else {
        produced.plusDays(shelfLifeAmount.toLong())
    }
    return expiry.toEpochDay().toInt()
}

/**
 * 统一的到期日相对文案：daysUntilExpiry 为 null 表示无到期日；
 * 其余按「已过期 N 天 / 今天到期 / N 天后到期」同一口径输出。
 */
fun expiryRelativeLabel(daysUntilExpiry: Int?): String {
    val days = daysUntilExpiry ?: return "无到期日"
    return when {
        days < 0 -> "已过期 ${-days} 天"
        days == 0 -> "今天到期"
        else -> "${days} 天后到期"
    }
}
