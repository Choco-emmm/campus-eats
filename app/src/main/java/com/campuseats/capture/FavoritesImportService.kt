package com.campuseats.capture

import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEntryDisabledException
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionMode
import com.campuseats.core.VisionRecognitionPolicy
import com.campuseats.core.VisionSupport
import com.campuseats.parser.AiModule
import com.campuseats.parser.ByokConfig
import com.campuseats.parser.L2NotConfiguredException
import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.ParseInput
import com.campuseats.parser.Redactor
import com.campuseats.parser.SecretStore
import com.campuseats.storage.ChannelEntryDraft
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.UserPreferencesRepository
import kotlinx.coroutines.flow.first
import java.util.UUID

/**
 * 美团 / 淘宝闪购收藏页截图的批量导入编排（ADR-0007）。
 *
 * 职责边界：OCR 只经 [OcrEngine]，AI 兜底只经 [L2ParserClient] 且必须先脱敏；
 * 默认按「待探」批量入库并挂载对应平台渠道入口，命中同名商家时补充入口而不是新建，
 * 且保留库内商家原印象，不被导入决定覆盖。
 */
class FavoritesImportService(
    private val ocrEngine: OcrEngine,
    private val merchants: MerchantRepository,
    private val preferences: UserPreferencesRepository,
    private val secretStore: SecretStore,
    private val l2Client: L2ParserClient,
    private val resolveVision: (suspend () -> VisionEnvironment)? = null,
    private val imageDataUrlProvider: suspend (String) -> String? = { null },
) {

    suspend fun analyze(imageUris: List<String>): Result<FavoritesImportAnalysis> {
        if (imageUris.isEmpty()) {
            return Result.failure(IllegalArgumentException("请先选择收藏页截图"))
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

    private suspend fun runOcr(imageUris: List<String>): Result<FavoritesImportAnalysis> {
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
        val parsed = FavoritesImportParser.parse(texts)
        return Result.success(parsed.copy(warnings = warnings + parsed.warnings))
    }

    private suspend fun parseImage(imageUris: List<String>): Result<FavoritesImportAnalysis> {
        // 多图直传取首张作为主图；其余截图由离线 OCR 兜底路径覆盖。
        val dataUrl = imageDataUrlProvider(imageUris.first())
            ?: return Result.failure(IllegalStateException("图片读取失败"))
        val parsed = runCatching {
            val result = l2Client.parse(
                ParseInput(
                    systemPrompt = FAVORITES_SYSTEM_PROMPT,
                    imageUri = dataUrl,
                    text = "",
                    module = AiModule.VISION,
                ),
            )
            FavoritesImportParser.parse(listOf(result.getOrThrow()))
        }.getOrElse { return Result.failure(it) }
        return Result.success(parsed)
    }

    /** 用库内商家名称与别名给出「合并补充平台入口」建议。 */
    suspend fun buildPreview(analysis: FavoritesImportAnalysis): List<FavoritesImportPreviewItem> {
        val existing = merchants.observeMerchants().first()
        return analysis.candidates.map { candidate ->
            val normalized = FavoritesImportParser.normalizeName(candidate.name)
            val match = existing.firstOrNull { profile ->
                FavoritesImportParser.normalizeName(profile.merchant.name) == normalized ||
                    profile.merchant.aliases.any {
                        FavoritesImportParser.normalizeName(it) == normalized
                    }
            }
            FavoritesImportPreviewItem(
                key = "${candidate.platform.name}|$normalized|${UUID.randomUUID()}",
                name = candidate.name,
                platform = candidate.platform,
                existingMerchantId = match?.merchant?.id,
                existingMerchantName = match?.merchant?.name,
                existingStance = match?.merchant?.stance,
            )
        }
    }

    /**
     * 批量落库：勾选项按决定新建或合并；未勾选与空名计入跳过。
     * 保存前重新按规范化店名查重，避免预览页停留期间库内新增同名商家造成重复建档。
     */
    suspend fun save(decisions: List<FavoritesImportDecision>): FavoritesImportSummary {
        var created = 0
        var merged = 0
        var skipped = 0
        for (decision in decisions) {
            val name = decision.name.trim()
            if (!decision.selected || name.isEmpty()) {
                skipped += 1
                continue
            }
            val target = decision.mergeIntoMerchantId ?: findExisting(name)?.merchant?.id
            if (target != null) {
                val changed = attachChannel(target, name, decision)
                if (changed) merged += 1 else skipped += 1
            } else {
                createMerchant(name, decision)
                created += 1
            }
        }
        return FavoritesImportSummary(created = created, merged = merged, skipped = skipped)
    }

    /** 可选 AI 兜底：只抽店名，先本地脱敏再请求；未配置时直接失败，不构造任何网络请求。 */
    suspend fun assistWithAi(rawText: String, platformHint: FavoritesPlatform?): Result<List<FavoritesCandidate>> {
        val prefs = preferences.observePreferences().first()
        val config = ByokConfig(
            baseUrl = prefs.l2BaseUrl.trim(),
            modelName = prefs.l2ModelName.trim(),
            apiKey = secretStore.read(),
        )
        if (!config.isConfigured) {
            return Result.failure(L2NotConfiguredException("尚未配置 AI 辅助解析端点、模型名或 API Key"))
        }
        if (rawText.isBlank()) {
            return Result.failure(IllegalArgumentException("没有可解析的截图文本"))
        }
        val redaction = if (prefs.aiRedactBeforeSend) Redactor.redact(rawText) else null
        val outboundText = redaction?.redactedText ?: rawText
        return l2Client.parse(
            ParseInput(
                text = outboundText,
                systemPrompt = FAVORITES_SYSTEM_PROMPT,
                module = AiModule.MANUAL_TEXT,
                redacted = prefs.aiRedactBeforeSend,
            )
        ).mapCatching { content ->
            FavoritesImportParser.parse(listOf(content), platformHint).candidates
        }
    }

    private suspend fun createMerchant(name: String, decision: FavoritesImportDecision) {
        merchants.createMerchant(
            MerchantDraft(
                name = name,
                supplyMode = SupplyMode.DELIVERY,
                stance = decision.stance,
                channels = listOf(
                    ChannelEntryDraft(
                        platform = decision.item.platform.channelPlatform,
                        label = name,
                        rawTarget = name,
                        isPreferred = true,
                    )
                ),
            )
        )
    }

    private suspend fun attachChannel(
        merchantId: String,
        name: String,
        decision: FavoritesImportDecision,
    ): Boolean {
        val existing = merchants.observeMerchant(merchantId).first() ?: return false
        val platform = decision.item.platform.channelPlatform
        val normalizedName = FavoritesImportParser.normalizeName(name)
        val alreadyLinked = existing.channels.any { channel ->
            channel.platform == platform &&
                FavoritesImportParser.normalizeName(channel.rawTarget) == normalizedName
        }
        if (alreadyLinked) return false

        val draft = MerchantDraft(
            id = existing.merchant.id,
            name = existing.merchant.name,
            aliases = existing.merchant.aliases,
            supplyMode = existing.merchant.supplyMode,
            stance = existing.merchant.stance,
            noteUrl = existing.merchant.noteUrl,
            notes = existing.merchant.notes,
            groupIds = existing.groups.map { it.id }.toSet(),
            channels = existing.channels.map { channel ->
                ChannelEntryDraft(
                    id = channel.id,
                    platform = channel.platform,
                    label = channel.label,
                    rawTarget = channel.rawTarget,
                    isPreferred = channel.isPreferred,
                )
            } + ChannelEntryDraft(
                platform = platform,
                label = name,
                rawTarget = name,
                isPreferred = existing.preferredChannel == null,
            ),
        )
        merchants.updateMerchant(draft)
        return true
    }

    private suspend fun findExisting(name: String): MerchantProfile? {
        val normalized = FavoritesImportParser.normalizeName(name)
        return merchants.observeMerchants().first().firstOrNull { profile ->
            FavoritesImportParser.normalizeName(profile.merchant.name) == normalized ||
                profile.merchant.aliases.any { FavoritesImportParser.normalizeName(it) == normalized }
        }
    }

    companion object {
        const val AI_FALLBACK_HINT = "AI 不可用，已回退离线识别"

        val FAVORITES_SYSTEM_PROMPT = """
            你是美团 / 淘宝闪购店铺收藏清单的解析器。输入是已经本地脱敏的 OCR 文本。
            请只输出店铺名称，每行一个，不要编号、不要解释、不要输出评分/销量/距离。
            若文本能判断平台，请在第一行输出「平台：美团」或「平台：淘宝闪购」。
        """.trimIndent()
    }
}
