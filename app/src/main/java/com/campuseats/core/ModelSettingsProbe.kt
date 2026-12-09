package com.campuseats.core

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

/** 一次识图探测结果；[cached] 为 true 表示命中手改标记或按「接口地址 + 模型名 + Key 指纹」缓存的旧结果。 */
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
 * - [testVision] 发一张内置最小 PNG 探测识图能力，结果分三态并按配置键缓存；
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
     * 生效识图能力判定顺序：手改标记 > 预设提示（当前预设不声明能力，恒为未知）> 实测缓存。
     * 三者冲突时以靠前的层级为准。
     */
    suspend fun effectiveVision(baseUrl: String, modelName: String, apiKey: String?): VisionSupport {
        val key = cacheKey(baseUrl, modelName, apiKey)
        overrideStore.get(key)?.let { marked ->
            if (marked != VisionSupport.UNKNOWN) return marked
        }
        cache.get(key)?.let { measured ->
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
        cache.get(configKey)?.let { measured ->
            return VisionProbeOutcome(measured, cached = true)
        }

        val request = L2ChatRequest(
            endpoint = "${form.normalizedBaseUrl}/chat/completions",
            apiKey = key,
            model = form.normalizedModel,
            systemPrompt = VISION_SYSTEM_PROMPT,
            userText = VISION_USER_TEXT,
            imageDataUrl = PROBE_IMAGE_DATA_URL,
        )

        val result = transport.postChatCompletion(request)
        val support = when {
            result.isSuccess -> VisionSupport.SUPPORTED
            isVisionRejection(result.exceptionOrNull()) -> VisionSupport.NOT_SUPPORTED
            else -> VisionSupport.UNKNOWN
        }
        // 未知态多为鉴权 / 网络 / 超时等暂时故障，不写缓存，下次点击重新实测。
        if (support != VisionSupport.UNKNOWN) {
            cache.put(configKey, support)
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

    private fun isVisionRejection(throwable: Throwable?): Boolean {
        val text = throwable?.message?.lowercase().orEmpty()
        return VISION_REJECTION_MARKERS.any { text.contains(it) }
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

        /** 内置最小 1x1 透明 PNG（base64），随包携带，不读任何用户相册图片。 */
        private const val PROBE_IMAGE_DATA_URL =
            "data:image/png;base64," +
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAAC0lEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="

        private val VISION_REJECTION_MARKERS = listOf(
            "image_url", "image", "vision", "multimodal", "图片", "图像", "视觉",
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
