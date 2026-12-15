package com.campuseats.parser

/**
 * 调用外部模型的功能维度（ADR-0015）：审计日志与 Token 统计按此维度拆分。
 */
enum class AiModule(val label: String) {
    /** 后台通知 AI 托管（已绑定发团来源的 AI_HOSTED 链路）。 */
    NOTIFY_HOSTED("通知托管"),

    /** 主动 / 后台截图识图（订单、记一餐、识团、收藏导入等多模态直传）。 */
    VISION("识图"),

    /** 主动文本导入与手动 L2 辅助解析。 */
    MANUAL_TEXT("主动文本"),

    /** AI 每日推荐。 */
    DAILY_RECOMMENDATION("每日推荐"),

    /** AI 采购建议。 */
    PURCHASE_ADVICE("采购建议"),

    /** 商家规律提炼（反馈样本增量归纳，写入 AI 推测规律区）。 */
    MERCHANT_LEARNING("规律提炼"),

    SOURCE_CONFIG_SUGGEST("智能配置"),
}
