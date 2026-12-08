package com.campuseats.parser

/**
 * 脱敏后被替换掉的一类敏感字段（只保留类别与占位符，绝不回存原文）。
 */
data class RedactedField(
    val category: String,
    val masked: String,
)

/**
 * 本地正则脱敏结果：[redactedText] 是允许离开本机、进入 L2 请求载荷的唯一文本。
 */
data class RedactionResult(
    val redactedText: String,
    val fields: List<RedactedField>,
) {
    val replacedCount: Int get() = fields.size
}

/**
 * 纯 Kotlin 本地隐私脱敏器（ADR-0002）。
 *
 * 在「构造任何外网请求之前」执行：自动替换 11 位手机号、长串订单号与常见楼栋 / 宿舍 / 门牌，
 * 其余业务文本（商家名、品名、时间、金额）原样保留。本类无 Android 依赖，可 JVM 直跑单测。
 *
 * 注意：脱敏器只做规则兜底，不承诺覆盖所有地址写法；发送前界面会展示脱敏预览供人工确认。
 */
object Redactor {

    const val PHONE_MASK = "[手机号已隐藏]"
    const val ORDER_MASK = "[订单号已隐藏]"
    const val ADDRESS_MASK = "[住址已隐藏]"

    /** 11 位大陆手机号，前后不得再拼接数字，避免误伤长串订单号。 */
    private val PHONE = Regex("""(?<!\d)1[3-9]\d{9}(?!\d)""")

    /** 12 位及以上连续数字：订单号 / 物流单号 / 长流水号。 */
    private val ORDER_NUMBER = Regex("""(?<!\d)\d{12,}(?!\d)""")

    /** 房间号：3~4 位数字 + 室。 */
    private val ROOM = Regex("""(?<!\d)\d{3,4}\s*室""")

    /** 街道门牌：xx路/街/大道/巷/弄 + 门牌号，常出现在收货地址里。 */
    private val STREET = Regex(
        """[一-龥]{2,15}(?:路|街|大道|巷|弄)\s*\d{1,4}\s*号(?:\s*[一-龥A-Za-z0-9]{1,10}\s*(?:室|楼|层))?""",
    )

    /** 楼栋 / 单元：可选宿舍 / 公寓 / 学苑前缀 + 1~3 位汉字字母数字 + 栋 / 号楼 / 单元。 */
    private val BUILDING = Regex(
        """(?:宿舍|寝室|公寓|学苑|校区)?\s*[一-龥A-Za-z0-9]{1,3}\s*(?:号楼|栋|单元)""",
    )

    fun redact(text: String): RedactionResult {
        if (text.isBlank()) return RedactionResult(text, emptyList())

        val fields = mutableListOf<RedactedField>()
        var current = text

        current = PHONE.replace(current) {
            fields += RedactedField("phone", PHONE_MASK)
            PHONE_MASK
        }
        current = ORDER_NUMBER.replace(current) {
            fields += RedactedField("order", ORDER_MASK)
            ORDER_MASK
        }
        current = STREET.replace(current) {
            fields += RedactedField("address", ADDRESS_MASK)
            ADDRESS_MASK
        }
        current = ROOM.replace(current) {
            fields += RedactedField("address", ADDRESS_MASK)
            ADDRESS_MASK
        }
        current = BUILDING.replace(current) {
            fields += RedactedField("address", ADDRESS_MASK)
            ADDRESS_MASK
        }

        return RedactionResult(redactedText = current, fields = fields)
    }
}
