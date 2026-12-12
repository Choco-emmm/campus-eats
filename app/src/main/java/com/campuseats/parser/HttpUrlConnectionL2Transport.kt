package com.campuseats.parser

import android.os.SystemClock
import android.util.Log
import com.campuseats.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL

/**
 * 真机外网传输实现：调用 OpenAI 兼容 `/chat/completions`。
 *
 * 只在 [OpenAiCompatibleL2Client] 校验 BYOK 配齐、且用户手动触发后被调用；
 * 请求体只含已脱敏文本，不在日志里打印 Key 或原文。
 *
 * 每次真实外发都会打一行 `L2CALL` 日志（模型名、是否带图、HTTP 状态、耗时），
 * 供真机验收用 `adb logcat -s L2CALL` 数调用次数：命中缓存时应当一行都没有。
 * 仅 debug 构建记录，release 不输出模型配置与调用轨迹。
 */
class HttpUrlConnectionL2Transport : L2Transport {

    override suspend fun postChatCompletion(request: L2ChatRequest): Result<String> =
        withContext(Dispatchers.IO) {
            val startedAt = SystemClock.elapsedRealtime()
            runCatching {
                val connection = (URL(request.endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = CONNECT_TIMEOUT_MILLIS
                    readTimeout = READ_TIMEOUT_MILLIS
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Authorization", "Bearer ${request.apiKey}")
                }

                val body = buildJsonObject {
                    put("model", request.model)
                    put(
                        "messages",
                        buildJsonArray {
                            add(buildJsonObject {
                                put("role", "system")
                                put("content", request.systemPrompt)
                            })
                            add(buildJsonObject {
                                put("role", "user")
                                val image = request.imageDataUrl
                                if (image == null) {
                                    put("content", request.userText)
                                } else {
                                    put(
                                        "content",
                                        buildJsonArray {
                                            add(buildJsonObject {
                                                put("type", "text")
                                                put("text", request.userText)
                                            })
                                            add(buildJsonObject {
                                                put("type", "image_url")
                                                put(
                                                    "image_url",
                                                    buildJsonObject { put("url", image) },
                                                )
                                            })
                                        },
                                    )
                                }
                            })
                        },
                    )
                    put("temperature", 0.1)
                }.toString()

                connection.outputStream.use { stream ->
                    stream.write(body.toByteArray(Charsets.UTF_8))
                }

                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val responseBody = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                connection.disconnect()

                logCall {
                    "model=${request.model} image=${request.imageDataUrl != null} " +
                        "status=$status elapsedMs=${SystemClock.elapsedRealtime() - startedAt}"
                }

                if (status !in 200..299) {
                    val detail = responseBody
                        .replace(Regex("""\s+"""), " ")
                        .trim()
                        .take(300)
                    throw L2HttpException(
                        httpStatus = status,
                        message = if (detail.isEmpty()) "L2 端点返回 HTTP $status"
                        else "L2 端点返回 HTTP $status：$detail",
                    )
                }
                responseBody
            }.onFailure { error ->
                logCall {
                    "model=${request.model} failed elapsedMs=${SystemClock.elapsedRealtime() - startedAt} " +
                        "error=${error.javaClass.simpleName}"
                }
            }
        }

    /** 真机验收日志只在 debug 包输出；条件内联，release 不构造字符串。 */
    private inline fun logCall(message: () -> String) {
        if (BuildConfig.DEBUG) Log.i(L2_CALL_TAG, message())
    }

    private companion object {
        const val L2_CALL_TAG = "L2CALL"
        const val CONNECT_TIMEOUT_MILLIS = 10_000
        const val READ_TIMEOUT_MILLIS = 30_000
    }
}
