package com.campuseats.testutil

import com.campuseats.parser.L2ChatRequest
import com.campuseats.parser.L2Transport

/** 外网传输 Fake：记录请求，断言 URL / 模型 / Key 与调用计数，不发真实网络。 */
class FakeL2Transport(
    var response: Result<String> = Result.success(
        """{"choices":[{"message":{"content":"商家：测试商家"}}]}""",
    ),
) : L2Transport {
    val requests = mutableListOf<L2ChatRequest>()
    val callCount: Int get() = requests.size

    override suspend fun postChatCompletion(request: L2ChatRequest): Result<String> {
        requests += request
        return response
    }
}
