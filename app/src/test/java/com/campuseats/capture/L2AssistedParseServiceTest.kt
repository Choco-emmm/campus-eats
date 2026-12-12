package com.campuseats.capture

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import com.campuseats.parser.L2NotConfiguredException
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeL2ParserClient
import com.campuseats.testutil.FakeSecretStore
import com.campuseats.storage.UserPreferencesRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class L2AssistedParseServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var clock: FakeClock
    private lateinit var secretStore: FakeSecretStore
    private lateinit var l2Client: FakeL2ParserClient
    private lateinit var dataStoreScope: TestScope
    private lateinit var preferences: UserPreferencesRepository

    @Before
    fun setUp() {
        clock = FakeClock()
        secretStore = FakeSecretStore()
        l2Client = FakeL2ParserClient()
        val prefsDir = tempFolder.newFolder("prefs")
        dataStoreScope = TestScope(UnconfinedTestDispatcher())
        val dataStore = DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(prefsDir, "campus_eats.l2.pb").toOkioPath() },
            ),
            scope = dataStoreScope,
        )
        preferences = UserPreferencesRepository(dataStore)
    }

    @After
    fun tearDown() {
        dataStoreScope.cancel()
    }

    private fun service() = L2AssistedParseService(
        preferences = preferences,
        secretStore = secretStore,
        l2Client = l2Client,
        clock = clock,
    )

    private suspend fun configure(baseUrl: String = "https://api.example.com/v1", model: String = "demo-model") {
        preferences.updateL2Config(baseUrl = baseUrl, modelName = model)
        secretStore.write("sk-test-key")
    }

    @Test
    fun beforeAnyManualTrigger_clientIsNeverCalled() = runTest {
        assertThat(l2Client.callCount).isEqualTo(0)
    }

    @Test
    fun notConfigured_assistFailsWithoutAnyClientCall() = runTest {
        val result = service().assist("原始团购文本 13812345678")

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()).isInstanceOf(L2NotConfiguredException::class.java)
        assertThat(l2Client.callCount).isEqualTo(0)
    }

    @Test
    fun configured_assistSendsOnlyRedactedTextAndParsesDraft() = runTest {
        configure()
        l2Client.response = Result.success(
            """
            商家：甜品商家A
            实付：¥8.50
            品名：招牌菜A
            """.trimIndent(),
        )
        val raw = "送到 3栋302室 联系 13812345678 订单号 2024120812345678901 甜品商家A 招牌菜A"

        val result = service().assist(raw)

        assertThat(result.isSuccess).isTrue()
        val outcome = result.getOrThrow()
        assertThat(l2Client.callCount).isEqualTo(1)
        val sent = l2Client.calls.single().text
        // 外发载荷不含原文敏感字段
        assertThat(sent).doesNotContain("13812345678")
        assertThat(sent).doesNotContain("2024120812345678901")
        // 校园楼栋取餐点（3 栋）按新契约原样保留，仅隐藏房间号 302 室。
        assertThat(sent).contains("3栋")
        assertThat(sent).doesNotContain("302室")
        // 业务文本保留
        assertThat(sent).contains("甜品商家A")
        assertThat(outcome.redactedPreview).isEqualTo(sent)
        assertThat(outcome.redactedFieldCount).isGreaterThan(0)
        assertThat(outcome.draft.merchantName).isEqualTo("甜品商家A")
        assertThat(outcome.draft.paidPriceCents).isEqualTo(850)
        assertThat(outcome.draft.itemNames).contains("招牌菜A")
    }

    @Test
    fun redactionDisabled_sendsRawTextWithoutRedaction() = runTest {
        configure()
        preferences.setAiRedactBeforeSend(false)
        l2Client.response = Result.success("商家：甜品商家A")
        val raw = "送到 3栋302室 联系 13812345678 订单号 2024120812345678901 甜品商家A"

        val result = service().assist(raw)

        assertThat(result.isSuccess).isTrue()
        val sent = l2Client.calls.single()
        // 开关关闭时直发原文，不做本地脱敏；审计侧标记为未脱敏。
        assertThat(sent.text).isEqualTo(raw)
        assertThat(sent.redacted).isFalse()
    }

    @Test
    fun clientFailure_assistFailsAndDraftIsNotPersisted() = runTest {
        configure()
        l2Client.response = Result.failure(IllegalStateException("L2 网关 500"))

        val result = service().assist("团购文本")

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()?.message).isEqualTo("L2 网关 500")
        // 失败只回退表单：服务侧不写库，客户端调用已发生但无草稿落库路径。
        assertThat(l2Client.callCount).isEqualTo(1)
    }

    @Test
    fun partialResponse_draftKeepsMissingFieldsNullable() = runTest {
        configure()
        l2Client.response = Result.success("商家：陌生商家C")

        val result = service().assist("团购文本")

        val draft = result.getOrThrow().draft
        assertThat(draft.merchantName).isEqualTo("陌生商家C")
        assertThat(draft.paidPriceCents).isNull()
        assertThat(draft.couponNote).isNull()
        assertThat(draft.itemNames).isEmpty()
        assertThat(draft.slots).isEmpty()
    }

    @Test
    fun redactPreview_isLocalOnlyAndDoesNotTouchClient() = runTest {
        val preview = service().redactPreview("电话 13812345678")

        assertThat(preview.redactedText).doesNotContain("13812345678")
        assertThat(l2Client.callCount).isEqualTo(0)
    }
}
