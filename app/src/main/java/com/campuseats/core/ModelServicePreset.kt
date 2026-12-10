package com.campuseats.core

/**
 * 服务商预设：只提示接入地址与默认模型名，不声明文本 / 识图等任何能力。
 * 模型是否支持识图以「测试识图」的实测结果为准；预设改动不覆盖实测缓存。
 */
data class ModelServicePreset(
    val id: String,
    val label: String,
    val baseUrl: String,
    val defaultModel: String,
)

object ModelServicePresets {
    const val CUSTOM_ID = "custom"

    val ALL: List<ModelServicePreset> = listOf(
        ModelServicePreset(
            id = "deepseek",
            label = "DeepSeek",
            baseUrl = "https://api.deepseek.com/v1",
            defaultModel = "deepseek-chat",
        ),
        ModelServicePreset(
            id = "zhipu",
            label = "智谱",
            baseUrl = "https://open.bigmodel.cn/api/paas/v4",
            defaultModel = "glm-4-flash",
        ),
        ModelServicePreset(
            id = "qwen",
            label = "通义",
            baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
            defaultModel = "qwen-plus",
        ),
        ModelServicePreset(
            id = "kimi",
            label = "Kimi",
            baseUrl = "https://api.moonshot.cn/v1",
            defaultModel = "moonshot-v1-8k",
        ),
        ModelServicePreset(
            id = "openai",
            label = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            defaultModel = "gpt-4o-mini",
        ),
        ModelServicePreset(
            id = CUSTOM_ID,
            label = "自定义",
            baseUrl = "",
            defaultModel = "",
        ),
    )

    val CUSTOM: ModelServicePreset = ALL.first { it.id == CUSTOM_ID }

    fun byId(id: String?): ModelServicePreset =
        ALL.firstOrNull { it.id == id } ?: CUSTOM
}
