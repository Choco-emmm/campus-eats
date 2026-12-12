package com.campuseats.core

import com.campuseats.storage.UserPreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.SocketTimeoutException

/** 账户余额薄端口：测试注入假传输 / 假响应；真机实现用 HttpURLConnection 走官方接口。 */
interface AccountBalanceTransport {
    /** GET 官方余额接口，返回原始响应报文；失败以 [Result.failure] 携带异常。 */
    suspend fun getBalance(endpoint: String, apiKey: String): Result<String>
}

/** 解析后的账户余额；[totalBalance] 保留官方返回的原始数值字符串供界面展示。 */
data class AccountBalance(
    val currency: String,
    val totalBalance: String,
)

/** 支持用推理 Key 直查余额的服务商：绑定官方余额接口地址与响应解析。 */
class BalanceProvider(
    val presetId: String,
    val label: String,
    val balanceEndpoint: String,
    private val parser: (String) -> AccountBalance?,
) {
    fun parse(responseBody: String): AccountBalance? = parser(responseBody)
}

object BalanceProviders {

    /** 已知官方接入前缀，用于从已保存接口地址反查余额服务商。 */
    private val KNOWN_BASE_URLS: Map<String, BalanceProvider> = run {
        val deepseek = BalanceProvider(
            presetId = "deepseek",
            label = "DeepSeek",
            balanceEndpoint = "https://api.deepseek.com/user/balance",
            parser = ::parseDeepSeekBalance,
        )
        val kimi = BalanceProvider(
            presetId = "kimi",
            label = "Kimi",
            balanceEndpoint = "https://api.moonshot.cn/v1/users/me/balance",
            parser = ::parseKimiBalance,
        )
        mapOf(
            "https://api.deepseek.com" to deepseek,
            "https://api.moonshot.cn" to kimi,
        )
    }

    val ALL: List<BalanceProvider> = KNOWN_BASE_URLS.values.distinct()

    fun forPresetId(id: String?): BalanceProvider? =
        ALL.firstOrNull { it.presetId == id }

    /** 按已保存接口地址反查；未注册官方余额接口的服务商返回 null（界面隐藏余额栏）。 */
    fun forBaseUrl(baseUrl: String?): BalanceProvider? {
        val normalized = baseUrl?.trim()?.trimEnd('/').orEmpty()
        if (normalized.isEmpty()) return null
        return KNOWN_BASE_URLS.entries.firstOrNull { (prefix, _) ->
            normalized == prefix || normalized.startsWith("$prefix/")
        }?.value
    }

    private val balanceJson = Json { ignoreUnknownKeys = true }

    /** DeepSeek：`balance_infos` 优先取 CNY，读 `total_balance`。 */
    private fun parseDeepSeekBalance(body: String): AccountBalance? {
        val root = runCatching { balanceJson.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val infos = root["balance_infos"]?.jsonArray ?: return null
        val preferred = infos.map { it.jsonObject }
            .firstOrNull { it["currency"]?.jsonPrimitive?.content == "CNY" }
            ?: infos.firstOrNull()?.jsonObject ?: return null
        val total = preferred["total_balance"]?.jsonPrimitive?.content ?: return null
        return AccountBalance(
            currency = preferred["currency"]?.jsonPrimitive?.content.orEmpty(),
            totalBalance = total,
        )
    }

    /** Kimi（Moonshot）：`data.available_balance` 为可用余额。 */
    private fun parseKimiBalance(body: String): AccountBalance? {
        val root = runCatching { balanceJson.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val data = root["data"]?.jsonObject ?: return null
        val available = data["available_balance"]?.jsonPrimitive?.content ?: return null
        return AccountBalance(currency = "CNY", totalBalance = available)
    }
}

/** 余额刷新界面状态。 */
sealed interface BalanceRefreshState {
    /** 尚未查询。 */
    data object Idle : BalanceRefreshState

    /** 正在查询。 */
    data object Loading : BalanceRefreshState

    /** 成功拿到账户余额。 */
    data class Success(val balance: AccountBalance) : BalanceRefreshState

    /** 查询失败：展示降级提示，不影响卡片其余本地数据。 */
    data class Failure(val message: String) : BalanceRefreshState

    /** 60 秒冷却内重复点击，不发请求。 */
    data object Cooldown : BalanceRefreshState

    /** 当前服务商未注册官方余额接口，余额栏整体隐藏。 */
    data object Unsupported : BalanceRefreshState
}

/**
 * 余额查询编排：
 * - 只对 [BalanceProviders] 注册的服务商发官方接口请求；未注册直接返回 [BalanceRefreshState.Unsupported]；
 * - 手动刷新带 60 秒冷却，冷却判定走注入 [Clock]，上次成功刷新时间落 DataStore；
 * - 失败只给降级提示文案，不回显 API Key，也不影响本地 Token 与预估花销展示。
 */
class AccountBalanceService(
    private val transport: AccountBalanceTransport,
    private val preferences: UserPreferencesRepository,
    private val clock: Clock,
) {

    suspend fun refresh(provider: BalanceProvider?, apiKey: String?): BalanceRefreshState {
        if (provider == null) return BalanceRefreshState.Unsupported

        val key = apiKey?.trim().orEmpty()
        if (key.isEmpty()) return BalanceRefreshState.Failure("未配置 API Key，无法查询余额")

        val lastRefresh = preferences.readLastBalanceRefreshEpochMillis()
        if (lastRefresh != null && clock.nowEpochMillis() - lastRefresh < COOLDOWN_MILLIS) {
            return BalanceRefreshState.Cooldown
        }

        return transport.getBalance(provider.balanceEndpoint, key)
            .fold(
                onSuccess = { body ->
                    val balance = provider.parse(body)
                        ?: return BalanceRefreshState.Failure("余额响应解析失败，请稍后重试")
                    preferences.markBalanceRefreshEpochMillis(clock.nowEpochMillis())
                    BalanceRefreshState.Success(balance)
                },
                onFailure = { error ->
                    BalanceRefreshState.Failure(fallbackMessage(error))
                },
            )
    }

    private fun fallbackMessage(error: Throwable): String = when (error) {
        is SocketTimeoutException -> "查询余额超时，请检查网络后重试"
        is IOException -> "网络不可达，余额暂不可用"
        else -> "查询余额失败，请稍后重试"
    }

    private companion object {
        const val COOLDOWN_MILLIS = 60_000L
    }
}

/** 真机余额查询传输：GET 官方接口，Bearer 鉴权；不解析报文，解析归服务层。 */
class HttpUrlConnectionAccountBalanceTransport : AccountBalanceTransport {

    override suspend fun getBalance(endpoint: String, apiKey: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val connection = (java.net.URL(endpoint).openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MILLIS
                    readTimeout = READ_TIMEOUT_MILLIS
                    setRequestProperty("Authorization", "Bearer $apiKey")
                }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val responseBody = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                connection.disconnect()
                if (status !in 200..299) {
                    val detail = responseBody.replace(Regex("""\s+"""), " ").trim().take(300)
                    throw IOException("余额接口返回 HTTP $status${if (detail.isEmpty()) "" else "：$detail"}")
                }
                responseBody
            }
        }

    private companion object {
        const val CONNECT_TIMEOUT_MILLIS = 10_000
        const val READ_TIMEOUT_MILLIS = 30_000
    }
}
