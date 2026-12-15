package com.campuseats.capture

import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.MerchantSuspectedRuleRepository
import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.storage.WatchSourceRepository
import kotlinx.coroutines.flow.first

class SourceSmartConfigApplier(
    private val merchants: MerchantRepository,
    private val sources: WatchSourceRepository,
    private val suspected: MerchantSuspectedRuleRepository,
    private val preferences: UserPreferencesRepository,
) {
    suspend fun apply(plan: SourceSmartConfigPlan, selectedIds: Set<String>) {
        if (selectedIds.isEmpty()) return
        val global = preferences.observeGlobalKeywords().first()
        val windows = plan.bookingWindows.filter { it.id in selectedIds }
        val slots = windows.map { it.slot }
        val note = plan.ruleNote?.takeIf { "note" in selectedIds }
        val settings = plan.sourceSuggestion?.takeIf { "source" in selectedIds }
        val open = plan.addOpenKeywords.filter { "open:$it" in selectedIds }
        val block = plan.addBlockKeywords.filter { "block:$it" in selectedIds }
        val id = plan.merchant.id
        sources.applySmartConfig(plan.source.id) { current ->
            val merchant = checkNotNull(merchants.getMerchant(id)?.merchant) { "商家已删除" }
            check(current.merchantId == id && current.sourceName == plan.source.sourceName &&
                merchant.deletedAtEpochMillis == null && merchant.supplyMode == plan.merchant.supplyMode &&
                (settings == null || current.settings() == plan.source.settings()) &&
                (note == null || merchant.ruleNote == plan.merchant.ruleNote) &&
                merchant.bookingWindowRules.filter { it.slot in slots } ==
                    plan.merchant.bookingWindowRules.filter { it.slot in slots }
            ) { "配置已变化，请重新分析" }

            if (windows.isNotEmpty()) {
                merchants.updateBookingWindowRules(id, merchant.bookingWindowRules.filterNot { it.slot in slots } + windows)
            }
            if (note != null) merchants.updateRuleNote(id, note)

            // 仅按已采纳项的完整事实去重，避免删除只提及相同词语的其他纠偏。
            val adopted = (windows.map { it.describeRule() } + listOfNotNull(note) + open + block)
                .map { normalize(it) }.toSet()
            if (adopted.isNotEmpty()) {
                suspected.listActive(id).filter { rule ->
                    normalize(rule.text) in adopted || coveredByAdoptedWindow(rule.text, windows)
                }.forEach { suspected.remove(id, it.id) }
            }

            val next = if (settings == null) current else current.copy(
                triggerMode = settings.triggerMode,
                triggerAtAll = settings.triggerAtAll,
                parseMode = settings.parseMode,
            )
            if (open.isEmpty() && block.isEmpty()) return@applySmartConfig next
            val base = current.configKeywords(global)
            val words = base.copy(open = base.open + open, block = base.block + block).normalized()
            next.copy(keywordList = words, triggerKeywords = words.open)
        }
    }

    private fun normalize(text: String) = text.filterNot { it.isWhitespace() }.trimEnd('。', '.').lowercase()

    /**
     * 结构化覆盖判定：采纳了某餐段的预订窗口后，提到同餐段且命中窗口任一时刻
     * （开订 / 截单 / 取餐）的推测规律视为已被覆盖，例如「午餐通常 10 点截单」。
     * 只认完整时:分与「N 点」写法，避免误删仅共享词语的其他规律。
     */
    private fun coveredByAdoptedWindow(
        ruleText: String,
        windows: List<com.campuseats.storage.BookingWindowRule>,
    ): Boolean = windows.any { window ->
        val slot = window.slot.displayName
        val minutes = listOfNotNull(
            window.openMinuteOfDay,
            window.cutoffMinuteOfDay,
            window.pickupMinuteOfDay,
        )
        ruleText.contains(slot) &&
            minutes.any { ruleText.containsTime(it) } &&
            listOf("开订", "开团", "截单", "截团", "取餐", "开售").any { ruleText.contains(it) }
    }

    private fun String.containsTime(minuteOfDay: Int): Boolean {
        val hour = minuteOfDay / 60
        val minute = minuteOfDay % 60
        val compact = filterNot { it.isWhitespace() }
        val padded = "%02d:%02d".format(hour, minute)
        val plain = "$hour:$minute"
        val hourTexts = listOf("$hour 点", "${hour}点", "%02d 点".format(hour), "%02d点".format(hour))
        return compact.contains(padded) || compact.contains(plain) || hourTexts.any { contains(it) }
    }
}
