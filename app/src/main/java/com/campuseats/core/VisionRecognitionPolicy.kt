package com.campuseats.core

/**
 * 全局解析偏好三档：主动识图与主动文本导入两条链路共用同一套判定。
 */
enum class VisionMode {
    /** 自动：联网且能力支持时直传 AI；离线 / 不支持 / 未知 / 失败回退本地规则。 */
    AUTO,

    /** 仅本地：只走离线 OCR / 本地规则，不发起 AI 请求。 */
    OFFLINE_ONLY,

    /** 仅 AI：不跑本地规则；未配置或明确不支持时入口禁用并引导去配置。 */
    AI_ONLY;

    val label: String
        get() = when (this) {
            AUTO -> "自动"
            OFFLINE_ONLY -> "仅本地"
            AI_ONLY -> "仅 AI"
        }
}

/** 入口禁用原因：未配齐 BYOK 端点 / 模型名 / Key，或实测与手改标记都判定模型不支持图片。 */
enum class VisionEntryDisabledReason {
    NOT_CONFIGURED,
    NOT_SUPPORTED;

    /** 入口禁用时的用户可见文案；离线 OCR 仍可通过切回自动 / 离线档使用，不锁死整条链路。 */
    val disabledMessage: String
        get() = when (this) {
            NOT_CONFIGURED -> "尚未配置 AI 模型：当前档位不能直传，可去配置或切回离线识别。"
            NOT_SUPPORTED -> "当前模型不支持图片输入：可去配置或切回离线识别。"
        }
}

/**
 * 识图链路一次决策的结果：
 * - [DirectUpload]：压缩图片直传 AI；[DirectUpload.fallbackToOffline] 为 true 时 AI 失败可回退离线 OCR。
 * - [OfflineOcr]：只走离线 OCR，不发起 AI 请求。
 * - [EntryDisabled]：当前档位下入口不可用，界面给「去配置」引导；离线 OCR 仍可经切换档位使用。
 */
sealed interface VisionDecision {
    data class DirectUpload(val fallbackToOffline: Boolean) : VisionDecision

    data object OfflineOcr : VisionDecision

    data class EntryDisabled(val reason: VisionEntryDisabledReason) : VisionDecision
}

/** 链路在入口禁用态下抛出；UI 捕获后展示禁用态与「去配置」引导。 */
class VisionEntryDisabledException(
    val reason: VisionEntryDisabledReason,
) : RuntimeException("识图入口当前不可用：${reason.name}")

/** 决策所需的当前环境快照；由链路编排层从偏好、密钥、能力探测与联网状态解析。 */
data class VisionEnvironment(
    val mode: VisionMode,
    val configured: Boolean,
    val support: VisionSupport,
    val isOnline: Boolean,
)

/**
 * 主动识图 / 主动文本导入路径决策纯函数：两条链路都调这里，不允许各自复制 if-else 分支。
 *
 * 能力判定优先级沿用探测编排：手改标记 > 预设提示 > 实测缓存。仅 AI 档下能力为未知时
 * 仍直接尝试直传，不静默回落本地规则；只有明确不支持或配置不全才禁用并引导配置。
 */
object VisionRecognitionPolicy {

    fun decide(
        mode: VisionMode,
        configured: Boolean,
        support: VisionSupport,
        isOnline: Boolean,
    ): VisionDecision {
        if (mode == VisionMode.OFFLINE_ONLY) return VisionDecision.OfflineOcr

        // 入口禁用只发生在「仅 AI」档：未配置或明确不支持时给「去配置」引导；
        // 自动档遇到未配置 / 不支持 / 未知 / 离线一律回落本地规则，不阻断链路。
        if (!configured) {
            return if (mode == VisionMode.AI_ONLY) {
                VisionDecision.EntryDisabled(VisionEntryDisabledReason.NOT_CONFIGURED)
            } else {
                VisionDecision.OfflineOcr
            }
        }
        return when (support) {
            VisionSupport.NOT_SUPPORTED ->
                if (mode == VisionMode.AI_ONLY) {
                    VisionDecision.EntryDisabled(VisionEntryDisabledReason.NOT_SUPPORTED)
                } else {
                    VisionDecision.OfflineOcr
                }

            // 仅 AI 档：能力未知仍直传尝试，不悄悄回退本地规则；自动档未知回落本地。
            VisionSupport.UNKNOWN ->
                if (mode == VisionMode.AI_ONLY) {
                    VisionDecision.DirectUpload(fallbackToOffline = false)
                } else {
                    VisionDecision.OfflineOcr
                }

            VisionSupport.SUPPORTED ->
                if (isOnline) {
                    VisionDecision.DirectUpload(fallbackToOffline = mode == VisionMode.AUTO)
                } else if (mode == VisionMode.AI_ONLY) {
                    // 仅 AI 档离线不静默跑本地规则：直传失败后由编排层把网络错误如实上抛。
                    VisionDecision.DirectUpload(fallbackToOffline = false)
                } else {
                    VisionDecision.OfflineOcr
                }
        }
    }
}
