package com.campuseats.testutil

import com.campuseats.core.AccountBalanceTransport

/** 余额查询假传输：只记录请求并回灌预置假响应，绝不发真实外网请求。 */
class FakeAccountBalanceTransport(
    private var result: Result<String>? = null,
) : AccountBalanceTransport {

    val calls = mutableListOf<Pair<String, String>>()

    val callCount: Int get() = calls.size

    fun setResult(result: Result<String>) {
        this.result = result
    }

    override suspend fun getBalance(endpoint: String, apiKey: String): Result<String> {
        calls += endpoint to apiKey
        return result ?: Result.failure(IllegalStateException("FakeAccountBalanceTransport 未设置假响应"))
    }
}
