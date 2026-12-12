package com.campuseats.core

import com.campuseats.parser.AiModule
import com.campuseats.parser.L2ChatRequest
import com.campuseats.parser.L2HttpException
import com.campuseats.parser.L2Transport
import java.io.IOException
import java.net.SocketTimeoutException
import java.security.MessageDigest
import kotlin.math.max

/** 设置页待探测的表单字段（用户尚未保存的当前输入）。 */
data class ModelProbeForm(
    val baseUrl: String,
    val modelName: String,
    val apiKey: String?,
) {
    val normalizedBaseUrl: String get() = baseUrl.trim().trimEnd('/')
    val normalizedModel: String get() = modelName.trim()
    val hasRequiredFields: Boolean get() = normalizedBaseUrl.isNotEmpty() && normalizedModel.isNotEmpty()
}

/** 测试连接失败原因分类；文案只面向用户解释，不回显 API Key。 */
enum class ConnectionFailureReason {
    AUTH_FAILED,
    MODEL_NOT_FOUND,
    RATE_LIMITED,
    NETWORK_UNREACHABLE,
    TIMEOUT,
    OTHER,
}

sealed interface ConnectionTestResult {
    /** 一次连通性探测成功；[elapsedMillis] 为本次请求耗时（毫秒）。 */
    data class Success(
        val elapsedMillis: Long,
    ) : ConnectionTestResult

    data class Failure(
        val reason: ConnectionFailureReason,
        val message: String,
        val elapsedMillis: Long,
    ) : ConnectionTestResult
}

/** 识图能力三态：实测支持 / 实测不支持 / 无法判定（未知）。 */
enum class VisionSupport {
    SUPPORTED,
    NOT_SUPPORTED,
    UNKNOWN,
}

/** 一次识图探测结果；[cached] 为 true 表示命中手改标记（用户明确判定），而非本次实测。 */
data class VisionProbeOutcome(
    val support: VisionSupport,
    val cached: Boolean,
)

/** 识图实测缓存端口：非敏感的「配置键 → 能力标记」落 DataStore，不落 Room。 */
interface VisionProbeCache {
    suspend fun get(key: String): VisionSupport?
    suspend fun put(key: String, support: VisionSupport)
}

/**
 * 识图能力手改标记端口：用户手动判定结果优先级最高，高于预设提示与实测缓存；
 * 传 null 表示清除标记，结论回落到实测结果。
 */
interface VisionOverrideStore {
    suspend fun get(key: String): VisionSupport?
    suspend fun set(key: String, support: VisionSupport?)
}

/**
 * 设置页探测编排：
 * - [testConnection] 用表单当前未保存的字段发一次极简文本请求，按鉴权 / 模型不存在 /
 *   限流 / 网络不可达 / 超时 / 其他分类失败原因，并记录耗时；
 * - [testVision] 发一张内置 128×128 PNG 探测识图能力，结果分三态并按配置键（含探测版本）缓存；
 *   用户手动点击时始终真实重测，不被缓存挡住；
 * - 所有对外文案与异常消息都不携带 API Key。
 */
class ModelSettingsProbeService(
    private val transport: L2Transport,
    private val cache: VisionProbeCache,
    private val overrideStore: VisionOverrideStore,
) {

    /**
     * 配置键：归一化后的接口地址 + 模型名 + Key 指纹；地址 / 模型 / Key 任一字段改动都会得到不同键，旧结论自然失效。
     * Key 本身不落存储，只取单向摘要的前若干位做指纹。
     */
    fun cacheKey(baseUrl: String, modelName: String, apiKey: String? = null): String {
        val base = "${baseUrl.trim().trimEnd('/')}|${modelName.trim()}"
        val fingerprint = apiKey?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { "|fp:${keyFingerprint(it)}" }
            .orEmpty()
        return base + fingerprint
    }

    /**
     * 实测缓存键：在配置键后附探测算法版本。
     * 版本号变更会自然隔离旧结论（例如历史误判的 NOT_SUPPORTED），而手改标记键不带版本、用户标记不失效。
     */
    fun measuredCacheKey(baseUrl: String, modelName: String, apiKey: String? = null): String =
        cacheKey(baseUrl, modelName, apiKey) + PROBE_CACHE_VERSION_SUFFIX

    /**
     * 生效识图能力判定顺序：手改标记 > 预设提示（当前预设不声明能力，恒为未知）> 实测缓存。
     * 三者冲突时以靠前的层级为准。
     */
    suspend fun effectiveVision(baseUrl: String, modelName: String, apiKey: String?): VisionSupport {
        overrideStore.get(cacheKey(baseUrl, modelName, apiKey))?.let { marked ->
            if (marked != VisionSupport.UNKNOWN) return marked
        }
        cache.get(measuredCacheKey(baseUrl, modelName, apiKey))?.let { measured ->
            if (measured != VisionSupport.UNKNOWN) return measured
        }
        return VisionSupport.UNKNOWN
    }

    /** 读取当前配置的手改标记；未标记返回 null（区别于实测未知）。 */
    suspend fun currentOverride(
        baseUrl: String,
        modelName: String,
        apiKey: String?,
    ): VisionSupport? = overrideStore.get(cacheKey(baseUrl, modelName, apiKey))

    /** 记录或清除当前配置的手改标记；[support] 传 null 清除。 */
    suspend fun setVisionOverride(
        baseUrl: String,
        modelName: String,
        apiKey: String?,
        support: VisionSupport?,
    ) {
        overrideStore.set(cacheKey(baseUrl, modelName, apiKey), support)
    }

    suspend fun testConnection(form: ModelProbeForm): ConnectionTestResult {
        if (!form.hasRequiredFields) {
            return ConnectionTestResult.Failure(ConnectionFailureReason.OTHER, "请填写接口地址与模型名", 0L)
        }
        val key = form.apiKey?.trim()
        if (key.isNullOrEmpty()) {
            return ConnectionTestResult.Failure(ConnectionFailureReason.OTHER, "请填写 API Key，或先保存后再测试", 0L)
        }

        val request = L2ChatRequest(
            endpoint = "${form.normalizedBaseUrl}/chat/completions",
            apiKey = key,
            model = form.normalizedModel,
            systemPrompt = CONNECTION_SYSTEM_PROMPT,
            userText = CONNECTION_USER_TEXT,
            imageDataUrl = null,
            module = AiModule.MANUAL_TEXT,
        )

        val startedNano = System.nanoTime()
        val result = transport.postChatCompletion(request)
        val elapsed = elapsedMillis(startedNano)
        return if (result.isSuccess) {
            ConnectionTestResult.Success(elapsed)
        } else {
            classifyConnection(result.exceptionOrNull(), elapsed)
        }
    }

    suspend fun testVision(form: ModelProbeForm): VisionProbeOutcome {
        val key = form.apiKey?.trim()
        if (!form.hasRequiredFields || key.isNullOrEmpty()) {
            return VisionProbeOutcome(VisionSupport.UNKNOWN, cached = false)
        }

        val configKey = cacheKey(form.baseUrl, form.modelName, key)
        // 手改标记优先：已标记则直接命中，不再发起实测请求。
        overrideStore.get(configKey)?.let { marked ->
            if (marked != VisionSupport.UNKNOWN) return VisionProbeOutcome(marked, cached = true)
        }

        // 用户明确点「测试识图」时一律真实重测：实测缓存只服务运行时的 effectiveVision，
        // 不能挡住手动复测——否则一次误判（或模型后来新增识图能力）会让入口永久失效。
        val request = L2ChatRequest(
            endpoint = "${form.normalizedBaseUrl}/chat/completions",
            apiKey = key,
            model = form.normalizedModel,
            systemPrompt = VISION_SYSTEM_PROMPT,
            userText = VISION_USER_TEXT,
            imageDataUrl = PROBE_IMAGE_DATA_URL,
            module = AiModule.VISION,
        )

        val result = transport.postChatCompletion(request)
        val support = when {
            result.isSuccess -> VisionSupport.SUPPORTED
            isVisionUnsupported(result.exceptionOrNull()) -> VisionSupport.NOT_SUPPORTED
            else -> VisionSupport.UNKNOWN
        }
        // 未知态多为探测自身故障（鉴权 / 网络 / 超时 / 探测图无法解码），不写缓存，下次点击重新实测。
        if (support != VisionSupport.UNKNOWN) {
            cache.put(measuredCacheKey(form.baseUrl, form.modelName, key), support)
        }
        return VisionProbeOutcome(support, cached = false)
    }

    private fun classifyConnection(throwable: Throwable?, elapsedMillis: Long): ConnectionTestResult.Failure {
        val reason = when (throwable) {
            is L2HttpException -> when (throwable.httpStatus) {
                401, 403 -> ConnectionFailureReason.AUTH_FAILED
                404 -> ConnectionFailureReason.MODEL_NOT_FOUND
                429 -> ConnectionFailureReason.RATE_LIMITED
                else -> if (mentionsModelMissing(throwable.message)) {
                    ConnectionFailureReason.MODEL_NOT_FOUND
                } else {
                    ConnectionFailureReason.OTHER
                }
            }
            is SocketTimeoutException -> ConnectionFailureReason.TIMEOUT
            is IOException -> ConnectionFailureReason.NETWORK_UNREACHABLE
            else -> when {
                mentionsTimeout(throwable?.message) -> ConnectionFailureReason.TIMEOUT
                mentionsNetworkUnreachable(throwable?.message) -> ConnectionFailureReason.NETWORK_UNREACHABLE
                else -> ConnectionFailureReason.OTHER
            }
        }
        val detail = throwable?.message?.take(200).orEmpty()
        val message = if (detail.isEmpty()) {
            reasonLabel(reason)
        } else {
            "${reasonLabel(reason)}：$detail"
        }
        return ConnectionTestResult.Failure(reason, message, elapsedMillis)
    }

    private fun reasonLabel(reason: ConnectionFailureReason): String = when (reason) {
        ConnectionFailureReason.AUTH_FAILED -> "鉴权失败"
        ConnectionFailureReason.MODEL_NOT_FOUND -> "模型不存在"
        ConnectionFailureReason.RATE_LIMITED -> "请求限流"
        ConnectionFailureReason.NETWORK_UNREACHABLE -> "网络不可达"
        ConnectionFailureReason.TIMEOUT -> "连接超时"
        ConnectionFailureReason.OTHER -> "连接失败"
    }

    /**
     * 只把「模型明确不接受图片输入」判为不支持；
     * 探测图自身无法解码 / 格式损坏属于探测侧故障，归 UNKNOWN 且不缓存，下次重试。
     */
    private fun isVisionUnsupported(throwable: Throwable?): Boolean {
        val text = throwable?.message?.lowercase().orEmpty()
        if (text.isBlank()) return false
        if (PROBE_IMAGE_FAULT_MARKERS.any { text.contains(it) }) return false
        return VISION_UNSUPPORTED_MARKERS.any { text.contains(it) }
    }

    private fun mentionsModelMissing(message: String?): Boolean {
        val text = message?.lowercase().orEmpty()
        return MODEL_MISSING_MARKERS.any { text.contains(it) }
    }

    private fun mentionsTimeout(message: String?): Boolean {
        val text = message?.lowercase().orEmpty()
        return TIMEOUT_MARKERS.any { text.contains(it) }
    }

    private fun mentionsNetworkUnreachable(message: String?): Boolean {
        val text = message?.lowercase().orEmpty()
        return NETWORK_MARKERS.any { text.contains(it) }
    }

    private fun elapsedMillis(startedNano: Long): Long =
        max(0L, (System.nanoTime() - startedNano) / 1_000_000L)

    private fun keyFingerprint(secret: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(secret.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(8)
    }

    companion object {
        private const val CONNECTION_SYSTEM_PROMPT = "你是一个连通性测试助手，只回复 pong。"
        private const val CONNECTION_USER_TEXT = "ping"

        private const val VISION_SYSTEM_PROMPT = "你是识图测试助手，用一句话描述收到的图片。"
        private const val VISION_USER_TEXT = "请描述这张测试图片。"

        /** 实测缓存键版本；探测图或判定规则变更时递增，旧结论自动隔离。 */
        private const val PROBE_CACHE_VERSION = 2
        private const val PROBE_CACHE_VERSION_SUFFIX = "|probe:v$PROBE_CACHE_VERSION"

        /**
         * 内置 128×128 白底黑字 PNG（实测可被 OpenAI 兼容端点正常解码）。
         * 早期版本用过 1×1 PNG，DeepSeek 等端点会返回「invalid image / could not be decoded」，
         * 曾被误判成「模型不支持识图」并永久缓存，禁止再退回极小占位图。
         */
        private const val PROBE_IMAGE_DATA_URL =
            "data:image/png;base64," +
                "iVBORw0KGgoAAAANSUhEUgAAAIAAAACACAYAAADDPmHLAAAAAXNSR0IArs4c6QAAAARnQU1BAACxjwv8YQUAAAAJcEhZcwAADsMAAA7DAcdvqGQAAAMoSURBVHhe7drrbeMwEABhl6eCXI57cSvuREFypyCSdyWSWhswZj6Afw5JSK0n8iN3mYV22f6DWAwAzgDgDADOAOAMAM4A4AwAzgDgDADOAOAMAM4A4AwAzgDgDADOAOAMAM4A4AwAzgDgDADOAOAMAM4A4AwAzgDgDADOAOAMAM4A4AwAzgDgDADOAOAMAM4A4AwAzgDgDADOAOAMAM4A4AwAzgDgDACuLYD7db5cLq9b021+rDecr9uvKVvX+b7a69jjNgU/Z72m2/oKDr19pjEDyDxu8/T0vS1rmptaePtMYwYQuF+33zOwrge7vH2mMQPYKHnwl7UXwdtnGjOAv15wnWkDL9hrtZ5mGmsLoEX2nNl4kLU8gHSgpz3m2/S83+9KN87P+m/tBHekdKYxA1hk5298Ubf31DF85uxMQzONGcAiuyU3b5ifufst4qJ0pjEDWGQBdJw/vQuMHrp0pjEDWGTn/14v2/RAdqahmcYM4Fe+57lrOaF0pjED+CO9hSdr+Lm9VelMYx8XwKl1eJYz+554u5cpnWnMALay6+hZVbep7Cwt19HIACLZtXSu0x1k52i9jgYGsCd7a9ixTkVQOtOYATQ5+Jh4d7V9khgqnWns4wI49RtVJbvWbI0eOttnaKYxAyhw/D+GBu8CpTONGUChvc8Rhs5dOtOYAWysfpu7N8vPPfShUelMYwawfdBPnj27CxhAl/cGkJ69+7k7f7dgAF3eHMDOfl3nz2Yweu7s5/Wc6YAB/Jfdun9W06b5mYf/TlA605gBLLLzN+ydvoZYVvaNR7IzDc009nEBVKzs+fjwgRxava8j/iidacwANnafCgbW6C//j9KZxgwgUBXBqQf/W+lMYwaQya6nZQ1dcyA7Q9XPN4BGTX8WHnylv6d0prG6APSRDADOAOAMAM4A4AwAzgDgDADOAOAMAM4A4AwAzgDgDADOAOAMAM4A4AwAzgDgDADOAOAMAM4A4AwAzgDgDADOAOAMAM4A4AwAzgDgDADOAOAMAM4A4AwAzgDgDADOAOAMAM4A4AwAzgDgDADOAOAMAM4A4AwAzgDgDADuC1rtnBe/6TEAAAAAAElFTkSuQmCC"

        /** 明确表达「模型不接受图片输入」的报文特征。 */
        private val VISION_UNSUPPORTED_MARKERS = listOf(
            "does not support image", "doesn't support image", "do not support image",
            "not support image", "not supported image",
            "only supports text", "only support text", "text-only", "text only",
            "unsupported content type", "invalid content type", "content type is not supported",
            "不支持图片", "不支持图像", "不支持视觉", "不支持多模态", "不支持识图",
            "仅支持文本", "只支持文本",
        )

        /** 探测图自身故障：与模型能力无关，必须归 UNKNOWN。 */
        private val PROBE_IMAGE_FAULT_MARKERS = listOf(
            "invalid image", "corrupted", "could not be decoded", "cannot be decoded",
            "failed to decode", "truncated", "image too small", "image format",
        )

        private val MODEL_MISSING_MARKERS = listOf(
            "model", "not found", "does not exist", "not exist", "不存在",
        )
        private val TIMEOUT_MARKERS = listOf("timeout", "timed out", "超时")
        private val NETWORK_MARKERS = listOf(
            "unknownhost", "connect", "unreachable", "network", "网络", "主机",
        )
    }
}
