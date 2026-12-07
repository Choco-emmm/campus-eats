package com.campuseats.testutil

import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.ParseInput

/**
 * L2 客户端 Fake：记录每次调用的 [ParseInput]，用于断言「未手动触发时零调用」
 * 以及外发载荷已彻底脱敏。
 */
class FakeL2ParserClient(
    var response: Result<String> = Result.success(""),
) : L2ParserClient {
    val calls = mutableListOf<ParseInput>()
    val callCount: Int get() = calls.size

    override suspend fun parse(input: ParseInput): Result<String> {
        calls += input
        return response
    }
}
