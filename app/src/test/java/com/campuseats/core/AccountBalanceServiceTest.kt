package com.campuseats.core

import com.campuseats.storage.UserPreferencesRepository
import com.campuseats.testutil.FakeAccountBalanceTransport
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.TestFixtures
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class AccountBalanceServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val clock = FakeClock(1_760_000_000_000L)

    private val fakeKey = "sk-fake-test-key"

    private fun build(): Triple<AccountBalanceService, FakeAccountBalanceTransport, CoroutineScope> {
        val scope = TestScope(UnconfinedTestDispatcher())
        val dataStore = TestFixtures.newTestDataStore(
            directory = tempFolder.newFolder("balance_prefs"),
            scope = scope,
        )
        val transport = FakeAccountBalanceTransport()
        val service = AccountBalanceService(transport, UserPreferencesRepository(dataStore, clock), clock)
        return Triple(service, transport, scope)
    }

    private val deepseekBody = """
        {
          "is_available": true,
          "balance_infos": [
            {"currency": "CNY", "total_balance": "110.00", "granted_balance": "10.00", "topped_up_balance": "100.00"},
            {"currency": "USD", "total_balance": "15.00"}
          ]
        }
    """.trimIndent()

    private val kimiBody = """
        {
          "code": 123,
          "data": {"available_balance": 49.58894, "voucher_balance": 46.58893, "cash_balance": 3.00001},
          "scode": "0x0",
          "status": true
        }
    """.trimIndent()

    @Test
    fun providerLookup_matchesOfficialBaseUrls_andUnknownIsNull() {
        assertThat(BalanceProviders.forBaseUrl("https://api.deepseek.com")!!.presetId).isEqualTo("deepseek")
        assertThat(BalanceProviders.forBaseUrl("https://api.moonshot.cn/v1")!!.presetId).isEqualTo("kimi")
        assertThat(BalanceProviders.forBaseUrl("https://open.bigmodel.cn/api/paas/v4")).isNull()
        assertThat(BalanceProviders.forBaseUrl("")).isNull()
        assertThat(BalanceProviders.forBaseUrl(null)).isNull()
    }

    @Test
    fun refresh_deepseekSuccess_parsesCnyBalance_andRecordsRefreshEpoch() = runTest {
        val (service, transport, scope) = build()
        transport.setResult(Result.success(deepseekBody))
        val provider = BalanceProviders.forPresetId("deepseek")!!

        val state = service.refresh(provider, fakeKey)

        assertThat(state).isInstanceOf(BalanceRefreshState.Success::class.java)
        val balance = (state as BalanceRefreshState.Success).balance
        assertThat(balance.currency).isEqualTo("CNY")
        assertThat(balance.totalBalance).isEqualTo("110.00")
        assertThat(transport.callCount).isEqualTo(1)
        assertThat(transport.calls.single().first).isEqualTo("https://api.deepseek.com/user/balance")
        assertThat(transport.calls.single().second).isEqualTo(fakeKey)
        scope.cancel()
    }

    @Test
    fun refresh_kimiSuccess_parsesAvailableBalance() = runTest {
        val (service, transport, scope) = build()
        transport.setResult(Result.success(kimiBody))
        val provider = BalanceProviders.forPresetId("kimi")!!

        val state = service.refresh(provider, fakeKey)

        assertThat(state).isInstanceOf(BalanceRefreshState.Success::class.java)
        val balance = (state as BalanceRefreshState.Success).balance
        assertThat(balance.currency).isEqualTo("CNY")
        assertThat(balance.totalBalance).isEqualTo("49.58894")
        assertThat(transport.calls.single().first).isEqualTo("https://api.moonshot.cn/v1/users/me/balance")
        scope.cancel()
    }

    @Test
    fun refresh_withinCooldown_returnsCooldown_withoutCallingTransport() = runTest {
        val (service, transport, scope) = build()
        transport.setResult(Result.success(deepseekBody))
        val provider = BalanceProviders.forPresetId("deepseek")!!

        service.refresh(provider, fakeKey)
        val second = service.refresh(provider, fakeKey)

        assertThat(second).isEqualTo(BalanceRefreshState.Cooldown)
        assertThat(transport.callCount).isEqualTo(1)
        scope.cancel()
    }

    @Test
    fun refresh_afterCooldownWindow_canRefreshAgain() = runTest {
        val (service, transport, scope) = build()
        transport.setResult(Result.success(deepseekBody))
        val provider = BalanceProviders.forPresetId("deepseek")!!

        service.refresh(provider, fakeKey)
        clock.advanceByMillis(61_000)
        val second = service.refresh(provider, fakeKey)

        assertThat(second).isInstanceOf(BalanceRefreshState.Success::class.java)
        assertThat(transport.callCount).isEqualTo(2)
        scope.cancel()
    }

    @Test
    fun refresh_unsupportedProvider_returnsUnsupported_withoutCallingTransport() = runTest {
        val (service, transport, scope) = build()

        val state = service.refresh(null, fakeKey)

        assertThat(state).isEqualTo(BalanceRefreshState.Unsupported)
        assertThat(transport.callCount).isEqualTo(0)
        scope.cancel()
    }

    @Test
    fun refresh_transportFailure_showsFallbackHint() = runTest {
        val (service, transport, scope) = build()
        transport.setResult(Result.failure(IOException("network unreachable")))
        val provider = BalanceProviders.forPresetId("deepseek")!!

        val state = service.refresh(provider, fakeKey)

        assertThat(state).isInstanceOf(BalanceRefreshState.Failure::class.java)
        assertThat((state as BalanceRefreshState.Failure).message.isNotBlank()).isTrue()
        assertThat(state.message).doesNotContain(fakeKey)
        scope.cancel()
    }

    @Test
    fun refresh_missingKey_showsFallback_withoutCallingTransport() = runTest {
        val (service, transport, scope) = build()
        val provider = BalanceProviders.forPresetId("kimi")!!

        val state = service.refresh(provider, null)

        assertThat(state).isInstanceOf(BalanceRefreshState.Failure::class.java)
        assertThat(transport.callCount).isEqualTo(0)
        scope.cancel()
    }
}
