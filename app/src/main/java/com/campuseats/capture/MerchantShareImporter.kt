package com.campuseats.capture

import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantStance
import com.campuseats.storage.SupplyMode
import kotlinx.coroutines.flow.first

/**
 * 系统分享导入的落地动作：挂到已有商家，或一键新建商家 + 渠道入口。
 */
class MerchantShareImporter(
    private val merchantRepository: MerchantRepository,
) {
    /**
     * 把候选入口追加到已有商家（保留原有渠道与自定义分组），新入口默认设为首选。
     */
    suspend fun attachToExisting(candidate: SharedChannelCandidate, merchantId: String): MerchantProfile {
        val existing = requireNotNull(merchantRepository.observeMerchant(merchantId).first()) { "商家不存在" }

        val duplicate = existing.channels.any { it.rawTarget == candidate.rawTarget }
        if (duplicate) return existing

        // 收藏截图批量导入只留下店名占位；后续分享到该店的口令/链接时补全同平台入口而不是新增重复渠道。
        val nameOnlyChannel = existing.channels.firstOrNull { channel ->
            channel.platform == candidate.platform &&
                FavoritesImportParser.normalizeName(channel.rawTarget) ==
                FavoritesImportParser.normalizeName(existing.merchant.name)
        }

        val draft = MerchantDraft(
            id = existing.merchant.id,
            name = existing.merchant.name,
            aliases = existing.merchant.aliases,
            supplyMode = existing.merchant.supplyMode,
            stance = existing.merchant.stance,
            noteUrl = existing.merchant.noteUrl,
            groupIds = existing.groups.map { it.id }.toSet(),
            channels = existing.channels.map { entry ->
                if (nameOnlyChannel != null && entry.id == nameOnlyChannel.id) {
                    ChannelEntryDraft(
                        id = entry.id,
                        platform = candidate.platform,
                        label = candidate.label.ifBlank { entry.label },
                        rawTarget = candidate.rawTarget,
                        isPreferred = true,
                    )
                } else {
                    ChannelEntryDraft(
                        id = entry.id,
                        platform = entry.platform,
                        label = entry.label,
                        rawTarget = entry.rawTarget,
                        isPreferred = false,
                    )
                }
            } + if (nameOnlyChannel == null) {
                listOf(
                    ChannelEntryDraft(
                        platform = candidate.platform,
                        label = candidate.label,
                        rawTarget = candidate.rawTarget,
                        isPreferred = true,
                    )
                )
            } else {
                emptyList()
            },
        )
        return merchantRepository.updateMerchant(draft)
    }

    /**
     * 一键新建商家：默认「外卖」供给形态、「待探索」立场，并把该入口设为首选。
     */
    suspend fun createMerchant(
        candidate: SharedChannelCandidate,
        name: String,
        supplyMode: SupplyMode = SupplyMode.DELIVERY,
    ): MerchantProfile {
        val cleaned = name.trim().ifEmpty { candidate.candidateMerchantName.orEmpty() }
        require(cleaned.isNotEmpty()) { "请先填写商家名" }
        return merchantRepository.createMerchant(
            MerchantDraft(
                name = cleaned,
                supplyMode = supplyMode,
                stance = MerchantStance.TO_EXPLORE,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = candidate.platform,
                        label = candidate.label,
                        rawTarget = candidate.rawTarget,
                        isPreferred = true,
                    )
                ),
            )
        )
    }
}
