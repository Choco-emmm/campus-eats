package com.campuseats.capture

import com.campuseats.core.VisionDecision
import com.campuseats.core.VisionEnvironment
import com.campuseats.core.VisionRecognitionPolicy
import com.campuseats.order.OrderRecognition
import com.campuseats.order.OrderRecognitionService
import com.campuseats.parser.AiModule
import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.ParseInput
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 智能捕获可识别的四类目标意图（ADR-0017 §3）：开团活动 / 跟团订单 / 用餐记录 / 店铺收藏。
 */
enum class CaptureKind {
    /** 开团活动公告、菜单、截单通知。 */
    GROUP_BUY,

    /** 已付款的跟团订单截图 / 物流信息。 */
    ORDER,

    /** 外卖小票、账单、一餐记录。 */
    MEAL,

    /** 收藏店铺清单、多家店名罗列。 */
    FAVORITES,
}

/**
 * 调用方所在 Tab 的场景先验；[NONE] 表示无先验（系统分享、顶栏全局「+」入口）。
 * 先验只作为模型判别与离线降级的提示，不强制锁定目标类型。
 */
enum class ContextHint {
    NONE,
    GROUP_BUY,
    ORDER,
    MEAL,
    FAVORITES,
}

/** 待路由的原始输入：图片 URI（可多张）或粘贴文本，二者其一非空。 */
data class PendingCaptureInput(
    val imageUri: String? = null,
    val imageUris: List<String> = emptyList(),
    val text: String? = null,
) {
    val isImage: Boolean get() = imageUri != null
}

/**
 * 跨类型自动纠偏提示条状态：当前草稿为 [target]，可一键切回 [originalHint] 对应类型。
 */
data class CaptureRedirect(
    val target: CaptureKind,
    val originalHint: ContextHint,
)

/** 各类型服务产出的结构化载荷；按路由目标类型取用，其余字段保持 null。 */
data class SmartCapturePayload(
    val groupBuy: GroupBuyActiveOutcome? = null,
    val meal: MealCaptureResult? = null,
    val order: OrderRecognition? = null,
    val favorites: FavoritesImportAnalysis? = null,
)

/**
 * 智能捕获路由结果。
 */
sealed interface SmartCaptureResult {

    /**
     * 已确定目标类型，直达对应草稿 / 已落库结果。
     *
     * @property kind 路由目标类型。
     * @property redirected AI 判出的意图与先验不一致且高置信时为 true：当前草稿已纠偏到 [kind]，
     *   顶部轻提示条点击后可一键切回 [originalHint] 对应类型。
     * @property originalHint 被纠偏前的先验类型；未纠偏时与 [kind] 对应先验一致。
     * @property origin 结果真实来源（AI 直出 / 本地规则）。
     * @property payload 目标类型服务产出的草稿或落库结果；服务失败时为 null，由上层回退既有表单链路。
     */
    data class Routed(
        val kind: CaptureKind,
        val redirected: Boolean,
        val originalHint: ContextHint,
        val origin: ParseOrigin,
        val payload: SmartCapturePayload?,
    ) : SmartCaptureResult

    /**
     * 离线 / 无先验且无法确定目标类型：上层渲染紧凑类型切换条，不阻断主流程、不退化离线能力。
     */
    data class NeedsKindSelection(
        val hint: ContextHint,
        val reason: String?,
    ) : SmartCaptureResult
}

/**
 * 统一「智能捕获」意图路由（ADR-0017 §3）：纯 Kotlin 编排，不持有 Android 依赖。
 *
 * 职责边界：
 * - 先按 [VisionRecognitionPolicy] 判定本轮是否允许走大模型链路；
 * - AI 可用时先做一次轻量意图分类，高置信跨类型结果自动纠偏并记录可切回的先验；
 * - 未配置模型 / 「仅本地」档位 / 分类失败时，按 [ContextHint] 走既有离线 OCR / 本地规则链路；
 * - 四类结构化解析分别复用既有服务，不在本路由内重写解析规则。
 *
 * @param groupBuyService 开团活动主动导入编排。
 * @param mealService 用餐记录截屏识别编排。
 * @param orderService 跟团订单截图识别编排。
 * @param favoritesService 店铺收藏批量导入编排。
 * @param l2Client 可注入的 L2 分类客户端；测试注入假实现，生产取装配后的 [L2ParserClient]。
 * @param resolveVision 解析当前识图档位环境（偏好档位 + BYOK 配置 + 能力判定 + 联网状态）。
 */
class SmartCaptureRouter(
    private val groupBuyService: GroupBuyActiveImportService,
    private val mealService: MealCaptureService,
    private val orderService: OrderRecognitionService,
    private val favoritesService: FavoritesImportService,
    private val l2Client: L2ParserClient?,
    private val resolveVision: suspend () -> VisionEnvironment,
) {

    /** 图片输入路由：选图 / 拍照 / 系统分享图片统一经此入口。 */
    suspend fun routeImage(uri: String, hint: ContextHint = ContextHint.NONE): SmartCaptureResult {
        val env = resolveVision()
        val decision = VisionRecognitionPolicy.decide(env.mode, env.configured, env.support, env.isOnline)
        val aiAllowed = decision is VisionDecision.DirectUpload
        val classified = if (aiAllowed) classify(uri = uri, text = null) else null
        return resolveTarget(aiAllowed, classified, hint) { kind ->
            when (kind) {
                CaptureKind.GROUP_BUY ->
                    groupBuyService.analyzeImage(uri).map { SmartCapturePayload(groupBuy = it) }
                CaptureKind.MEAL ->
                    mealService.analyze(uri).map { SmartCapturePayload(meal = it.copy(fromAi = true)) }
                CaptureKind.ORDER ->
                    orderService.recognize(uri).map { SmartCapturePayload(order = it) }
                CaptureKind.FAVORITES ->
                    favoritesService.analyze(listOf(uri)).map { SmartCapturePayload(favorites = it) }
            }
        }
    }

    /** 多图输入路由：店铺收藏清单一次可选多张截图；其余类型取首图识别。 */
    suspend fun routeImages(uris: List<String>, hint: ContextHint = ContextHint.NONE): SmartCaptureResult {
        val first = uris.firstOrNull()
            ?: return SmartCaptureResult.NeedsKindSelection(hint, "没有可识别的图片")
        val env = resolveVision()
        val decision = VisionRecognitionPolicy.decide(env.mode, env.configured, env.support, env.isOnline)
        val aiAllowed = decision is VisionDecision.DirectUpload
        val classified = if (aiAllowed) classify(uri = first, text = null) else null
        return resolveTarget(aiAllowed, classified, hint) { kind ->
            when (kind) {
                CaptureKind.FAVORITES ->
                    favoritesService.analyze(uris).map { SmartCapturePayload(favorites = it) }
                CaptureKind.GROUP_BUY ->
                    groupBuyService.analyzeImage(first).map { SmartCapturePayload(groupBuy = it) }
                CaptureKind.MEAL ->
                    mealService.analyze(first).map { SmartCapturePayload(meal = it.copy(fromAi = true)) }
                CaptureKind.ORDER ->
                    orderService.recognize(first).map { SmartCapturePayload(order = it) }
            }
        }
    }

    /** 文本输入路由：粘贴群文本 / 系统分享文本经此入口。 */
    suspend fun routeText(text: String, hint: ContextHint = ContextHint.NONE): SmartCaptureResult {
        val env = resolveVision()
        val decision = VisionRecognitionPolicy.decide(env.mode, env.configured, env.support, env.isOnline)
        val aiAllowed = decision is VisionDecision.DirectUpload
        val classified = if (aiAllowed) classify(uri = null, text = text) else null
        return resolveTarget(aiAllowed, classified, hint) { kind ->
            when (kind) {
                CaptureKind.GROUP_BUY ->
                    groupBuyService.analyzeText(text).map { SmartCapturePayload(groupBuy = it) }
                CaptureKind.MEAL ->
                    mealService.analyzeText(text).map { SmartCapturePayload(meal = it.copy(fromAi = true)) }
                CaptureKind.ORDER ->
                    orderService.parseOfflineText(text).map { SmartCapturePayload(order = it) }
                CaptureKind.FAVORITES ->
                    favoritesService.assistWithAi(text, platformHint = null)
                        .map { SmartCapturePayload(favorites = FavoritesImportAnalysis(it, emptyList(), text)) }
            }
        }
    }

    private suspend fun resolveTarget(
        aiAllowed: Boolean,
        classified: ClassifiedIntent?,
        hint: ContextHint,
        dispatch: suspend (CaptureKind) -> Result<SmartCapturePayload>,
    ): SmartCaptureResult {
        val hintKind = hint.asKind()
        // 高置信跨类型结果才纠偏；低置信保留先验，避免把用户带进错误表单。
        val redirected = aiAllowed && classified != null &&
            hintKind != null && classified.kind != hintKind &&
            classified.confidence >= REDIRECT_CONFIDENCE
        val target = when {
            aiAllowed && classified != null -> if (redirected) classified.kind else (hintKind ?: classified.kind)
            else -> hintKind
                ?: return SmartCaptureResult.NeedsKindSelection(
                    hint = hint,
                    reason = if (aiAllowed) "意图分类未返回可用结果" else "当前为离线 / 仅本地档位且无先验类型",
                )
        }

        val outcome = dispatch(target).getOrNull()
        return SmartCaptureResult.Routed(
            kind = target,
            redirected = redirected,
            originalHint = hint,
            origin = originFor(target, outcome, aiAllowed),
            payload = outcome,
        )
    }

    private suspend fun classify(uri: String?, text: String?): ClassifiedIntent? {
        val client = l2Client ?: return null
        val response = runCatching {
            client.parse(
                ParseInput(
                    text = text.orEmpty(),
                    imageUri = uri,
                    systemPrompt = CLASSIFY_PROMPT,
                    module = AiModule.MANUAL_TEXT,
                ),
            )
        }.getOrNull() ?: return null
        val content = response.getOrNull() ?: return null
        return parseClassify(content)
    }

    private fun originFor(kind: CaptureKind, payload: SmartCapturePayload?, aiAllowed: Boolean): ParseOrigin {
        val local = ParseOrigin.local(
            reason = if (aiAllowed) GroupBuyActiveImportService.AI_FALLBACK_REASON else null,
        )
        return when (kind) {
            CaptureKind.GROUP_BUY -> payload?.groupBuy?.origin ?: local
            CaptureKind.MEAL -> when {
                !aiAllowed -> local
                payload?.meal?.fallbackHint != null -> ParseOrigin.local(GroupBuyActiveImportService.AI_FALLBACK_REASON)
                else -> ParseOrigin.ai()
            }
            CaptureKind.ORDER -> when {
                payload?.order?.offline == null -> ParseOrigin.ai()
                else -> local
            }
            CaptureKind.FAVORITES -> when {
                payload?.favorites?.fallbackHint != null ->
                    ParseOrigin.local(GroupBuyActiveImportService.AI_FALLBACK_REASON)
                else -> ParseOrigin.ai()
            }
        }
    }

    private data class ClassifiedIntent(val kind: CaptureKind, val confidence: Double)

    private fun parseClassify(raw: String): ClassifiedIntent? {
        val body = extractJsonObject(raw) ?: return null
        val element = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return null
        val obj = element as? JsonObject ?: return null
        val intent = (obj[FIELD_INTENT] as? JsonPrimitive)?.contentOrNull?.trim()?.uppercase()
        val kind = CaptureKind.entries.firstOrNull { it.name == intent } ?: return null
        // 置信度缺失 / 不可解析时按 0 处理：视为不足以支持跨类型纠偏，保持调用方 Tab 先验。
        val confidence = (obj[FIELD_CONFIDENCE] as? JsonPrimitive)?.contentOrNull
            ?.trim()?.toDoubleOrNull() ?: 0.0
        return ClassifiedIntent(kind, confidence.coerceIn(0.0, 1.0))
    }

    private fun extractJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return raw.substring(start, end + 1)
    }

    private companion object {
        const val REDIRECT_CONFIDENCE = 0.6
        const val FIELD_INTENT = "intent"
        const val FIELD_CONFIDENCE = "confidence"

        val json = Json { ignoreUnknownKeys = true; isLenient = true }

        const val CLASSIFY_PROMPT =
            "你是内容意图分类器。判断这张截图 / 这段文案属于哪一类，只输出一个宽容 JSON，不要解释、不要 Markdown：\n" +
                "{\"intent\":\"GROUP_BUY|ORDER|MEAL|FAVORITES\",\"confidence\":0.0到1.0之间的数值}\n" +
                "GROUP_BUY=开团活动公告、菜单、截单 / 成团通知；" +
                "ORDER=已付款跟团订单截图、物流 / 快递信息；" +
                "MEAL=外卖小票、账单、一餐花费记录；" +
                "FAVORITES=收藏店铺清单、多家店名罗列、店铺主页分享。\n" +
                "判断不出类别时 confidence 给低值（≤0.4），严禁编造字段。"
    }
}

private fun ContextHint.asKind(): CaptureKind? = when (this) {
    ContextHint.NONE -> null
    ContextHint.GROUP_BUY -> CaptureKind.GROUP_BUY
    ContextHint.ORDER -> CaptureKind.ORDER
    ContextHint.MEAL -> CaptureKind.MEAL
    ContextHint.FAVORITES -> CaptureKind.FAVORITES
}

/** 反向映射：路由目标类型 → 场景先验（一键切回时复用）。 */
fun CaptureKind.asHint(): ContextHint = when (this) {
    CaptureKind.GROUP_BUY -> ContextHint.GROUP_BUY
    CaptureKind.ORDER -> ContextHint.ORDER
    CaptureKind.MEAL -> ContextHint.MEAL
    CaptureKind.FAVORITES -> ContextHint.FAVORITES
}

/** 类型在提示条 / 切换条上的中文名。 */
fun CaptureKind.displayName(): String = when (this) {
    CaptureKind.GROUP_BUY -> "开团活动"
    CaptureKind.ORDER -> "跟团订单"
    CaptureKind.MEAL -> "用餐记录"
    CaptureKind.FAVORITES -> "店铺收藏"
}

/** 纠偏提示条文案：「已自动识别为跟团订单，点此改回开团活动」。 */
fun CaptureRedirect.bannerMessage(): String =
    "已自动识别为${target.displayName()}，点此改回${originalHint.asKind()?.displayName() ?: "上一类型"}"
