package com.campuseats.testutil

import com.campuseats.parser.L2ParserClient
import com.campuseats.parser.ParseInput

/**
 * L2 客户端 Fake：记录每次调用的 [ParseInput]，用于断言「未手动触发时零调用」
 * 以及外发载荷已彻底脱敏。可按调用顺序给出脚本化结果，耗尽后回落到固定 [response]。
 */
class FakeL2ParserClient(
    var response: Result<String> = Result.success(""),
    /** 可选脚本：按调用顺序返回对应结果；未命中时回落到 [response]。 */
    var script: List<Result<String>> = emptyList(),
) : L2ParserClient {
    val calls = mutableListOf<ParseInput>()
    val callCount: Int get() = calls.size

    override suspend fun parse(input: ParseInput): Result<String> {
        calls += input
        return script.getOrNull(calls.size - 1) ?: response
    }
}
