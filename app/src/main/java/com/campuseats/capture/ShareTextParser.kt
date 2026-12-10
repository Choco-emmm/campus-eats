package com.campuseats.capture

import com.campuseats.core.PlatformSchemes
import com.campuseats.storage.ChannelPlatform

/**
 * 从系统分享文本里解析出的单个候选渠道入口。
 */
data class SharedChannelCandidate(
    val platform: ChannelPlatform,
    val rawTarget: String,
    val label: String,
    val candidateMerchantName: String?,
    /** 口令（非链接）需要先复制再拉起 App。 */
    val isCode: Boolean,
)

/**
 * 纯 Kotlin 分享文本解析：识别美团 / 淘宝闪购 / 微店 / 微信小程序，提取链接或口令与候选店名。
 * 不做网络展开短链——短链原样保留，交给 `ChannelLauncher` 在真机打开。
 */
object ShareTextParser {

    private val LINK_BODY_PATTERN = """[^\s，,、。）)】\]"'”]+"""
    private val URL_REGEX = Regex(
        """(?:https?://|${Regex.escape(PlatformSchemes.WECHAT_SCHEME_PREFIX)})$LINK_BODY_PATTERN""",
        RegexOption.IGNORE_CASE,
    )
    private val MINI_PROGRAM_TOKEN_REGEX = Regex(
        Regex.escape(PlatformSchemes.WECHAT_MINI_PROGRAM_TOKEN_PREFIX) + LINK_BODY_PATTERN,
    )
    private val CODE_REGEX = Regex("""[¥￥$][A-Za-z0-9]{5,}[¥￥$]""")
    private val PLATFORM_HINTS = listOf(
        ChannelPlatform.MEITUAN to listOf("美团", "外卖"),
        ChannelPlatform.TAOBAO_SHANGOU to listOf("淘宝", "闪购"),
        ChannelPlatform.WEIDIAN to listOf("微店"),
        ChannelPlatform.MINI_PROGRAM to listOf("微信小程序", "小程序"),
    )
    private val NOISE_LINE_HINTS = listOf(
        "复制", "打开", "点击", "分享", "口令", "领券", "优惠", "邀请你", "发现好物", "立即查看", "看看",
    )
    /** 店名行里要剥掉的平台词，避免「商家X 淘宝闪购链接」整行被当成店名或整行被丢弃。 */
    private val NAME_STRIP_WORDS = listOf(
        "美团外卖", "美团", "淘宝闪购", "淘宝", "闪购", "微店", "微信小程序", "快团团", "群接龙", "链接", "外卖",
    )

    fun parse(text: String): List<SharedChannelCandidate> {
        val normalized = text.replace('\u00A0', ' ').trim()
        if (normalized.isEmpty()) return emptyList()
        val fallbackName = candidateNameFrom(normalized)
        val candidates = mutableListOf<SharedChannelCandidate>()

        URL_REGEX.findAll(normalized).forEach { match ->
            val url = match.value.trimEnd('.', '。', '，', ',')
            val platform = platformOfUrl(url) ?: return@forEach
            candidates += SharedChannelCandidate(
                platform = platform,
                rawTarget = if (isTaobao(platform)) normalized else url,
                label = platform.displayName,
                candidateMerchantName = fallbackName,
                isCode = false,
            )
        }

        MINI_PROGRAM_TOKEN_REGEX.findAll(normalized).forEach { match ->
            val token = match.value.trimEnd('.', '。', '，', ',')
            candidates += SharedChannelCandidate(
                platform = ChannelPlatform.MINI_PROGRAM,
                rawTarget = token,
                label = ChannelPlatform.MINI_PROGRAM.displayName,
                candidateMerchantName = fallbackName,
                isCode = true,
            )
        }

        if (candidates.isEmpty()) {
            val platform = platformOfText(normalized)
            val code = CODE_REGEX.find(normalized)?.value
            if (platform != null && code != null) {
                candidates += SharedChannelCandidate(
                    platform = platform,
                    rawTarget = if (isTaobao(platform)) normalized else code,
                    label = "${platform.displayName}口令",
                    candidateMerchantName = fallbackName,
                    isCode = true,
                )
            }
        }

        return candidates.distinctBy { it.platform to it.rawTarget }
    }

    private fun isTaobao(platform: ChannelPlatform): Boolean =
        platform == ChannelPlatform.TAOBAO_SHANGOU || platform == ChannelPlatform.TAOBAO_TMALL

    fun platformOfUrl(url: String): ChannelPlatform? {
        val lower = url.lowercase()
        return when {
            "meituan" in lower || "dpurl" in lower || "imeituan" in lower -> ChannelPlatform.MEITUAN
            "taobao" in lower || "tb.cn" in lower || "tbopen" in lower || "tmall" in lower ->
                ChannelPlatform.TAOBAO_SHANGOU
            "weidian" in lower || "koudai" in lower -> ChannelPlatform.WEIDIAN
            lower.startsWith(PlatformSchemes.WECHAT_SCHEME_PREFIX) ||
                PlatformSchemes.WECHAT_BRIDGE_HOST in lower -> ChannelPlatform.MINI_PROGRAM
            else -> null
        }
    }

    private fun platformOfText(text: String): ChannelPlatform? {
        val lower = text.lowercase()
        return PLATFORM_HINTS.firstOrNull { (_, hints) -> hints.any { it in lower } }?.first
            ?: when {
                "weidian" in lower -> ChannelPlatform.WEIDIAN
                "taobao" in lower -> ChannelPlatform.TAOBAO_SHANGOU
                "meituan" in lower -> ChannelPlatform.MEITUAN
                "weixin" in lower -> ChannelPlatform.MINI_PROGRAM
                else -> null
            }
    }

    /**
     * 候选店名：去掉链接/口令后，取第一行「不像营销话术」的短文本（≤ 20 字）。
     */
    fun candidateNameFrom(text: String): String? {
        val cleaned = text
            .replace(URL_REGEX, " ")
            .replace(MINI_PROGRAM_TOKEN_REGEX, " ")
            .replace(CODE_REGEX, " ")
        return cleaned
            .lineSequence()
            .map { line -> stripNameNoise(line) }
            .firstOrNull { line ->
                line.length in 2..20 &&
                    NOISE_LINE_HINTS.none { it in line } &&
                    line.any { it.isLetterOrDigit() }
            }
    }

    private fun stripNameNoise(rawLine: String): String {
        var line = rawLine.replace(Regex("\\s+"), " ").trim()
        NAME_STRIP_WORDS.forEach { word -> line = line.replace(word, " ") }
        return line
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('「', '」', '"', '"', '\'', '。', '，', ',', '：', ':', '·', '-', '|')
            .trim()
    }
}
