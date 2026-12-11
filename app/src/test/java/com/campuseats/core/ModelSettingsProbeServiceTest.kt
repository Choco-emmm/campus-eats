package com.campuseats.core

import com.campuseats.parser.L2HttpException
import com.campuseats.testutil.FakeL2Transport
import com.campuseats.testutil.FakeVisionOverrideStore
import com.campuseats.testutil.FakeVisionProbeCache
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ModelSettingsProbeServiceTest {

    private val probeKey = "sk-secret-key-123"

    private fun form(
        baseUrl: String = "https://api.example.com/v1/",
        modelName: String = "demo-model",
        apiKey: String? = probeKey,
    ) = ModelProbeForm(baseUrl = baseUrl, modelName = modelName, apiKey = apiKey)

    private fun service(
        transport: FakeL2Transport,
        cache: FakeVisionProbeCache = FakeVisionProbeCache(),
        overrides: FakeVisionOverrideStore = FakeVisionOverrideStore(),
    ) = ModelSettingsProbeService(transport = transport, cache = cache, overrideStore = overrides)

    // ---------- 测试连接：未保存字段 ----------

    @Test
    fun connection_success_postsCurrentUnsavedFormFields() = runTest {
        val transport = FakeL2Transport(Result.success("""{"choices":[{"message":{"content":"ok"}}]}"""))
        val underTest = service(transport)

        val result = underTest.testConnection(form())

        assertThat(result).isInstanceOf(ConnectionTestResult.Success::class.java)
        assertThat(transport.callCount).isEqualTo(1)
        val request = transport.requests.single()
        assertThat(request.endpoint).isEqualTo("https://api.example.com/v1/chat/completions")
        assertThat(request.model).isEqualTo("demo-model")
        assertThat(request.apiKey).isEqualTo(probeKey)
        assertThat(request.imageDataUrl).isNull()
        assertThat(request.userText.isNotBlank()).isTrue()
    }

    @Test
    fun connection_failureReasons_areClassifiedByTable() = runTest {
        val cases = listOf(
            FailureCase(
                "鉴权失败-401",
                L2HttpException(401, "L2 端点返回 HTTP 401"),
                ConnectionFailureReason.AUTH_FAILED,
            ),
            FailureCase(
                "鉴权失败-403",
                L2HttpException(403, "L2 端点返回 HTTP 403"),
                ConnectionFailureReason.AUTH_FAILED,
            ),
            FailureCase(
                "模型不存在-404",
                L2HttpException(404, "L2 端点返回 HTTP 404"),
                ConnectionFailureReason.MODEL_NOT_FOUND,
            ),
            FailureCase(
                "模型不存在-报文提示",
                L2HttpException(400, "Model deepseek-flash does not exist"),
                ConnectionFailureReason.MODEL_NOT_FOUND,
            ),
            FailureCase(
                "超时",
                SocketTimeoutException("read timed out"),
                ConnectionFailureReason.TIMEOUT,
            ),
            FailureCase(
                "网络不可达",
                UnknownHostException("api.example.com"),
                ConnectionFailureReason.NETWORK_UNREACHABLE,
            ),
            FailureCase(
                "其他",
                IllegalStateException("boom"),
                ConnectionFailureReason.OTHER,
            ),
        )

        cases.forEach { case ->
            val transport = FakeL2Transport(Result.failure(case.throwable))
            val underTest = service(transport)

            val result = underTest.testConnection(form())

            val failure = result as? ConnectionTestResult.Failure
            assertThat(failure).isNotNull()
            assertThat(failure!!.reason).isEqualTo(case.expectedReason)
            // 任何失败文案都不得回显 API Key
            assertThat(failure.message).doesNotContain(probeKey)
        }
    }

    @Test
    fun connection_blankFields_failLocallyWithoutTransportCall() = runTest {
        val transport = FakeL2Transport()
        val underTest = service(transport)

        val missingUrl = underTest.testConnection(form(baseUrl = "  "))
        assertThat(missingUrl).isInstanceOf(ConnectionTestResult.Failure::class.java)
        assertThat((missingUrl as ConnectionTestResult.Failure).message).doesNotContain(probeKey)

        val missingModel = underTest.testConnection(form(modelName = ""))
        assertThat(missingModel).isInstanceOf(ConnectionTestResult.Failure::class.java)

        assertThat(transport.callCount).isEqualTo(0)
    }

    @Test
    fun connection_missingKey_failsLocallyWithoutTransportCall() = runTest {
        val transport = FakeL2Transport()
        val underTest = service(transport)

        val result = underTest.testConnection(form(apiKey = null))

        assertThat(result).isInstanceOf(ConnectionTestResult.Failure::class.java)
        assertThat(transport.callCount).isEqualTo(0)
    }

    // ---------- 测试识图：三态与缓存 ----------

    @Test
    fun vision_supportedOnSuccess_andExplicitRetestAlwaysReprobes() = runTest {
        val transport = FakeL2Transport(Result.success("""{"choices":[{"message":{"content":"蓝色"}}]}"""))
        val cache = FakeVisionProbeCache()
        val underTest = service(transport, cache)

        val first = underTest.testVision(form())
        assertThat(first.support).isEqualTo(VisionSupport.SUPPORTED)
        assertThat(first.cached).isFalse()
        assertThat(transport.callCount).isEqualTo(1)
        val visionRequest = transport.requests.single()
        assertThat(visionRequest.imageDataUrl).startsWith("data:image/png;base64,")
        assertThat(visionRequest.imageDataUrl!!.removePrefix("data:image/png;base64,").isNotBlank()).isTrue()
        // 探测图必须是完整可解码的 PNG：1×1/截断占位图曾被端点判为 invalid image，导致误判不支持。
        val imageBytes = java.util.Base64.getDecoder()
            .decode(visionRequest.imageDataUrl!!.removePrefix("data:image/png;base64,"))
        assertThat(imageBytes.take(8).map { it.toInt() and 0xFF })
            .isEqualTo(listOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val header = java.nio.ByteBuffer.wrap(imageBytes, 16, 8)
        assertThat(header.int).isEqualTo(128)
        assertThat(header.int).isEqualTo(128)
        // PNG 必须以 IEND 块完整收尾，防止 base64 常量被截断。
        assertThat(imageBytes.takeLast(8).map { it.toInt() and 0xFF })
            .isEqualTo(listOf(0x49, 0x45, 0x4E, 0x44, 0xAE, 0x42, 0x60, 0x82))

        // 用户再次点击「测试识图」必须真实重测，而不是拿缓存打发。
        val second = underTest.testVision(form())
        assertThat(second.support).isEqualTo(VisionSupport.SUPPORTED)
        assertThat(second.cached).isFalse()
        assertThat(transport.callCount).isEqualTo(2)
        assertThat(cache.entries).hasSize(1)
        assertThat(underTest.effectiveVision("https://api.example.com/v1", "demo-model", probeKey))
            .isEqualTo(VisionSupport.SUPPORTED)
    }

    @Test
    fun vision_invalidProbeImageError_isUnknownAndNotCached() = runTest {
        val transport = FakeL2Transport(
            Result.failure(
                L2HttpException(
                    400,
                    "L2 端点返回 HTTP 400：{\"error\":{\"message\":\".messages[0].content[1]: You have uploaded an invalid image. The image data is corrupted or truncated and could not be decoded.\"}}",
                ),
            ),
        )
        val cache = FakeVisionProbeCache()
        val underTest = service(transport, cache)

        val first = underTest.testVision(form(modelName = "deepseek-flash"))
        assertThat(first.support).isEqualTo(VisionSupport.UNKNOWN)
        assertThat(first.cached).isFalse()
        assertThat(cache.entries).isEmpty()

        // 未知态不缓存，下次点击继续重试。
        val second = underTest.testVision(form(modelName = "deepseek-flash"))
        assertThat(second.support).isEqualTo(VisionSupport.UNKNOWN)
        assertThat(transport.callCount).isEqualTo(2)
    }

    @Test
    fun vision_notSupported_whenModelExplicitlyRejectsImage_andCached() = runTest {
        val transport = FakeL2Transport(
            Result.failure(L2HttpException(400, "This model does not support image_url input")),
        )
        val cache = FakeVisionProbeCache()
        val underTest = service(transport, cache)

        val first = underTest.testVision(form(modelName = "deepseek-flash"))
        assertThat(first.support).isEqualTo(VisionSupport.NOT_SUPPORTED)
        assertThat(first.cached).isFalse()

        val second = underTest.testVision(form(modelName = "deepseek-flash"))
        assertThat(second.support).isEqualTo(VisionSupport.NOT_SUPPORTED)
        assertThat(second.cached).isFalse()
        assertThat(transport.callCount).isEqualTo(2)
        assertThat(cache.entries).hasSize(1)
    }

    @Test
    fun vision_legacyUnversionedCacheResult_isIgnored() = runTest {
        val transport = FakeL2Transport(Result.success("""{"choices":[{"message":{"content":"ok"}}]}"""))
        val cache = FakeVisionProbeCache()
        val underTest = service(transport, cache)

        // 旧版本把误判写在无版本后缀的键上；升级后不得再被它挡住。
        cache.put(underTest.cacheKey("https://api.example.com/v1", "demo-model", probeKey), VisionSupport.NOT_SUPPORTED)

        assertThat(underTest.effectiveVision("https://api.example.com/v1", "demo-model", probeKey))
            .isEqualTo(VisionSupport.UNKNOWN)

        val outcome = underTest.testVision(form())
        assertThat(outcome.support).isEqualTo(VisionSupport.SUPPORTED)
        assertThat(transport.callCount).isEqualTo(1)
        assertThat(underTest.effectiveVision("https://api.example.com/v1", "demo-model", probeKey))
            .isEqualTo(VisionSupport.SUPPORTED)
    }

    @Test
    fun vision_unknownOnAuthFailure_isNotCachedAndReProbedNextTime() = runTest {
        val transport = FakeL2Transport(Result.failure(L2HttpException(401, "HTTP 401")))
        val cache = FakeVisionProbeCache()
        val underTest = service(transport, cache)

        val first = underTest.testVision(form())
        assertThat(first.support).isEqualTo(VisionSupport.UNKNOWN)
        assertThat(first.cached).isFalse()

        val second = underTest.testVision(form())
        assertThat(second.support).isEqualTo(VisionSupport.UNKNOWN)
        assertThat(second.cached).isFalse()
        assertThat(transport.callCount).isEqualTo(2)
        assertThat(cache.entries).isEmpty()
    }

    @Test
    fun vision_cacheInvalidates_whenBaseUrlChanges() = runTest {
        val transport = FakeL2Transport(Result.success("""{"choices":[{"message":{"content":"ok"}}]}"""))
        val underTest = service(transport)

        val first = underTest.testVision(form(baseUrl = "https://api.a.com/v1"))
        assertThat(first.cached).isFalse()

        val second = underTest.testVision(form(baseUrl = "https://api.b.com/v1"))
        assertThat(second.cached).isFalse()
        assertThat(transport.callCount).isEqualTo(2)
    }

    @Test
    fun vision_cacheInvalidates_whenModelChanges() = runTest {
        val transport = FakeL2Transport(Result.success("""{"choices":[{"message":{"content":"ok"}}]}"""))
        val underTest = service(transport)

        underTest.testVision(form(modelName = "model-a"))
        val second = underTest.testVision(form(modelName = "model-b"))

        assertThat(second.cached).isFalse()
        assertThat(transport.callCount).isEqualTo(2)
    }

    @Test
    fun vision_cacheKey_normalizesTrailingSlashAndWhitespace() = runTest {
        val transport = FakeL2Transport(Result.success("""{"choices":[{"message":{"content":"ok"}}]}"""))
        val underTest = service(transport)

        underTest.testVision(form(baseUrl = "https://api.example.com/v1/", modelName = " demo-model "))
        val second = underTest.testVision(form(baseUrl = "https://api.example.com/v1", modelName = "demo-model"))

        assertThat(second.cached).isFalse()
        assertThat(transport.callCount).isEqualTo(2)
        // 归一化后两次实测写同一个缓存键，运行时判定命中同一条结论。
        assertThat(
            underTest.measuredCacheKey("https://api.example.com/v1/", " demo-model ", probeKey),
        ).isEqualTo(underTest.measuredCacheKey("https://api.example.com/v1", "demo-model", probeKey))
        assertThat(underTest.effectiveVision("https://api.example.com/v1", "demo-model", probeKey))
            .isEqualTo(VisionSupport.SUPPORTED)
    }

    @Test
    fun vision_unknownModel_usesMeasuredResult_notPresetCapability() = runTest {
        // deepseek-flash 这类能力未知的模型：预设不带能力标记，支持与否完全按实测报文判定。
        val transport = FakeL2Transport(
            Result.failure(L2HttpException(400, "当前模型不支持图片输入，请更换视觉模型")),
        )
        val underTest = service(transport)

        val outcome = underTest.testVision(form(modelName = "deepseek-flash"))

        assertThat(outcome.support).isEqualTo(VisionSupport.NOT_SUPPORTED)
    }

    // ---------- 手改标记：优先级 标记 > 预设 > 实测缓存 ----------

    @Test
    fun override_manualSupported_overridesMeasuredNotSupported() = runTest {
        val transport = FakeL2Transport(Result.success("""{"choices":[{"message":{"content":"ok"}}]}"""))
        val cache = FakeVisionProbeCache()
        val overrides = FakeVisionOverrideStore()
        val underTest = service(transport, cache, overrides)

        // 实测缓存为不支持，手改标记为支持 → 以手改标记为准，且不再发实测请求。
        cache.put(underTest.measuredCacheKey("https://api.example.com/v1", "demo-model", probeKey), VisionSupport.NOT_SUPPORTED)
        underTest.setVisionOverride("https://api.example.com/v1", "demo-model", probeKey, VisionSupport.SUPPORTED)

        val effective = underTest.effectiveVision("https://api.example.com/v1", "demo-model", probeKey)
        assertThat(effective).isEqualTo(VisionSupport.SUPPORTED)

        val outcome = underTest.testVision(form())
        assertThat(outcome.support).isEqualTo(VisionSupport.SUPPORTED)
        assertThat(outcome.cached).isTrue()
        assertThat(transport.callCount).isEqualTo(0)
    }

    @Test
    fun override_manualNotSupported_overridesMeasuredSupported() = runTest {
        val transport = FakeL2Transport(Result.success("""{"choices":[{"message":{"content":"ok"}}]}"""))
        val cache = FakeVisionProbeCache()
        val overrides = FakeVisionOverrideStore()
        val underTest = service(transport, cache, overrides)

        cache.put(underTest.measuredCacheKey("https://api.example.com/v1", "demo-model", probeKey), VisionSupport.SUPPORTED)
        underTest.setVisionOverride("https://api.example.com/v1", "demo-model", probeKey, VisionSupport.NOT_SUPPORTED)

        val effective = underTest.effectiveVision("https://api.example.com/v1", "demo-model", probeKey)
        assertThat(effective).isEqualTo(VisionSupport.NOT_SUPPORTED)

        val outcome = underTest.testVision(form())
        assertThat(outcome.support).isEqualTo(VisionSupport.NOT_SUPPORTED)
        assertThat(transport.callCount).isEqualTo(0)
    }

    @Test
    fun override_cleared_fallsBackToMeasuredCache() = runTest {
        val transport = FakeL2Transport(Result.success("""{"choices":[{"message":{"content":"ok"}}]}"""))
        val cache = FakeVisionProbeCache()
        val overrides = FakeVisionOverrideStore()
        val underTest = service(transport, cache, overrides)

        cache.put(underTest.measuredCacheKey("https://api.example.com/v1", "demo-model", probeKey), VisionSupport.SUPPORTED)
        underTest.setVisionOverride("https://api.example.com/v1", "demo-model", probeKey, VisionSupport.NOT_SUPPORTED)
        assertThat(underTest.effectiveVision("https://api.example.com/v1", "demo-model", probeKey))
            .isEqualTo(VisionSupport.NOT_SUPPORTED)

        underTest.setVisionOverride("https://api.example.com/v1", "demo-model", probeKey, null)
        assertThat(underTest.currentOverride("https://api.example.com/v1", "demo-model", probeKey)).isNull()
        assertThat(underTest.effectiveVision("https://api.example.com/v1", "demo-model", probeKey))
            .isEqualTo(VisionSupport.SUPPORTED)
    }

    @Test
    fun effectiveVision_unknown_whenNoOverrideAndNoCache() = runTest {
        val transport = FakeL2Transport()
        val underTest = service(transport)

        assertThat(underTest.effectiveVision("https://api.example.com/v1", "demo-model", probeKey))
            .isEqualTo(VisionSupport.UNKNOWN)
    }

    // ---------- 测试连接：耗时与失败分类 ----------

    @Test
    fun connection_success_recordsElapsedMillis() = runTest {
        val transport = FakeL2Transport(Result.success("""{"choices":[{"message":{"content":"ok"}}]}"""))
        val underTest = service(transport)

        val result = underTest.testConnection(form())

        assertThat(result).isInstanceOf(ConnectionTestResult.Success::class.java)
        assertThat((result as ConnectionTestResult.Success).elapsedMillis).isAtLeast(0L)
    }

    @Test
    fun connection_failure_recordsElapsedMillis() = runTest {
        val transport = FakeL2Transport(Result.failure(L2HttpException(401, "HTTP 401")))
        val underTest = service(transport)

        val result = underTest.testConnection(form())

        assertThat(result).isInstanceOf(ConnectionTestResult.Failure::class.java)
        assertThat((result as ConnectionTestResult.Failure).elapsedMillis).isAtLeast(0L)
    }

    @Test
    fun connection_rateLimited_classifiedFor429() = runTest {
        val transport = FakeL2Transport(Result.failure(L2HttpException(429, "Too Many Requests")))
        val underTest = service(transport)

        val result = underTest.testConnection(form())

        val failure = result as ConnectionTestResult.Failure
        assertThat(failure.reason).isEqualTo(ConnectionFailureReason.RATE_LIMITED)
        assertThat(failure.message).doesNotContain(probeKey)
    }

    @Test
    fun vision_cacheInvalidates_whenApiKeyChanges() = runTest {
        val transport = FakeL2Transport(Result.success("""{"choices":[{"message":{"content":"ok"}}]}"""))
        val underTest = service(transport)

        underTest.testVision(form(apiKey = "sk-key-a"))
        val second = underTest.testVision(form(apiKey = "sk-key-b"))

        assertThat(second.cached).isFalse()
        assertThat(transport.callCount).isEqualTo(2)
    }

    private data class FailureCase(
        val description: String,
        val throwable: Throwable,
        val expectedReason: ConnectionFailureReason,
    )
}
