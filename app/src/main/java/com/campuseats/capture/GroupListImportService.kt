package com.campuseats.capture

import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionRecognitionPolicy
import com.campuseats.core.VisionSupport
import com.campuseats.parser.AiModule
import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.ParseInput
import com.campuseats.parser.StoredKeywordList
import com.campuseats.storage.GroupListSourceDraft
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.WatchSourceRepository
import kotlinx.coroutines.flow.first

/**
 * 微信群列表截图批量归属 / 绑定来源编排。
 *
 * 识图路径决策统一走 [VisionRecognitionPolicy]：离线只经 [OcrEngine]，AI 兜底只经 [L2ParserClient]，
 * 不另起直连模型的路径。OCR 只产出候选会话名；是否纳入、归属商家、是否建为发团来源，
 * 以用户在预览页的逐条确认为准。落库前在事务外完成校验，单事务整体写入；未确认不落库，
 * 同名同商家重复导入复用既有来源，不产生重复记录，也不改动商家资料与印象。
 */
class GroupListImportService(
    private val ocrEngine: OcrEngine,
    private val merchants: MerchantRepository,
    private val watchSources: WatchSourceRepository,
    private val l2Client: L2ParserClient,
    private val resolveVision: (suspend () -> VisionEnvironment)? = null,
    private val imageDataUrlProvider: suspend (String) -> String? = { null },
) {

    suspend fun analyze(imageUris: List<String>): Result<GroupListAnalysis> {
        if (imageUris.isEmpty()) {
            return Result.failure(IllegalArgumentException("请先选择微信群列表截图"))
        }
        val env = resolveVision?.invoke()
            ?: VisionEnvironment(VisionMode.OFFLINE_ONLY, configured = false, VisionSupport.UNKNOWN, isOnline = false)
        val decision = VisionRecognitionPolicy.decide(env.mode, env.configured, env.support, env.isOnline)
        return when (decision) {
            is VisionDecision.EntryDisabled ->
                Result.failure(VisionEntryDisabledException(decision.reason))

            VisionDecision.OfflineOcr -> runOcr(imageUris)

            is VisionDecision.DirectUpload -> {
                val ai = parseImage(imageUris)
                if (ai.isSuccess) return ai
                if (!decision.fallbackToOffline) return ai
                runOcr(imageUris).map { it.copy(fallbackHint = AI_FALLBACK_HINT) }
            }
        }
    }

    private suspend fun runOcr(imageUris: List<String>): Result<GroupListAnalysis> {
        val texts = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        imageUris.forEachIndexed { index, uri ->
            // 任何 OCR 实现的异常（含 content:// 授权失效）都只降级为「这张失败」，不能让整页崩掉。
            runCatching { ocrEngine.recognizeText(uri) }
                .getOrElse { Result.failure(it) }
                .onSuccess { text -> if (text.isNotBlank()) texts += text }
                .onFailure { warnings += "第 ${index + 1} 张截图识别失败" }
        }
        if (texts.isEmpty()) {
            return Result.failure(IllegalStateException("没有识别到任何文字，请换一张清晰截图"))
        }
        val parsed = GroupListParser.parse(texts)
        return Result.success(parsed.copy(warnings = warnings + parsed.warnings))
    }

    private suspend fun parseImage(imageUris: List<String>): Result<GroupListAnalysis> {
        // 多图直传取首张作为主图；其余截图由离线 OCR 兜底路径覆盖。
        val dataUrl = imageDataUrlProvider(imageUris.first())
            ?: return Result.failure(IllegalStateException("图片读取失败"))
        val parsed = runCatching {
            val result = l2Client.parse(
                ParseInput(
                    systemPrompt = GROUP_LIST_SYSTEM_PROMPT,
                    imageUri = dataUrl,
                    text = "",
                    module = AiModule.VISION,
                ),
            )
            GroupListParser.parse(listOf(result.getOrThrow()))
        }.getOrElse { return Result.failure(it) }
        return Result.success(parsed)
    }

    /** 用库内商家名称与别名给出归属建议；不自动合并，用户可改选或快建。 */
    suspend fun buildPreview(analysis: GroupListAnalysis): List<GroupListPreviewItem> {
        val existing = merchants.observeMerchants().first()
        return analysis.candidates.map { candidate ->
            val normalized = GroupListParser.normalizeName(candidate.name)
            val match = existing.firstOrNull { profile ->
                GroupListParser.normalizeName(profile.merchant.name) == normalized ||
                    profile.merchant.aliases.any {
                        GroupListParser.normalizeName(it) == normalized
                    }
            }
            GroupListPreviewItem(
                key = GroupListParser.candidateKey(candidate.name),
                name = candidate.name,
                existingMerchantId = match?.merchant?.id,
                existingMerchantName = match?.merchant?.name,
                existingStance = match?.merchant?.stance,
            )
        }
    }

    /**
     * 批量落库：只处理勾选且有归属商家的行；勾选但不绑定来源的行本轮不产生记录。
     * 保存前重新校验商家存在，整批在单个事务内写入；同名同商家复用既有来源，
     * 已有的启停态、群词表与商家资料 / 印象一律保留，不被导入决定覆盖。
     */
    suspend fun save(
        decisions: List<GroupListDecision>,
        globalKeywords: StoredKeywordList,
    ): GroupListImportSummary {
        val entries = mutableListOf<GroupListSourceDraft>()
        val seen = HashSet<String>()
        var skipped = 0
        decisions.forEach { decision ->
            val name = decision.name.trim()
            if (!decision.selected || name.isEmpty()) {
                skipped += 1
                return@forEach
            }
            val merchantId = decision.merchantId?.takeIf { it.isNotBlank() }
            requireNotNull(merchantId) { "请为「$name」选择归属商家" }
            requireNotNull(merchants.observeMerchant(merchantId).first()) { "商家不存在：$name" }
            if (!decision.bindAsSource) {
                skipped += 1
                return@forEach
            }
            val dedupKey = "$merchantId|${GroupListParser.normalizeName(name)}"
            if (seen.add(dedupKey)) {
                entries += GroupListSourceDraft(merchantId = merchantId, sourceName = name)
            } else {
                skipped += 1
            }
        }
        if (entries.isEmpty()) {
            return GroupListImportSummary(bound = 0, skipped = skipped)
        }
        val bound = watchSources.bindGroupListSources(entries, globalKeywords)
        return GroupListImportSummary(bound = bound.size, skipped = skipped)
    }

    companion object {
        const val AI_FALLBACK_HINT = "AI 不可用，已回退离线识别"

        const val GROUP_LIST_SYSTEM_PROMPT =
            "你是微信群列表截图解析器。只输出群聊 / 会话名称，每行一个，" +
                "不要编号、不要解释、不要输出时间、最后一条预览消息、人数、按钮或标签文字。" +
                "截图里看不清或没有的会话名直接省略，绝不猜测或编造。"
    }
}
