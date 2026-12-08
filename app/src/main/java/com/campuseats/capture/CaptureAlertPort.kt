package com.campuseats.capture

/**
 * 高优先级捕获横幅：新开团活动 / 新线索立即提示，点击可直达记录。
 * 纯 JVM 测试注入 [FakeCaptureAlertPort]；生产实现见 [AndroidCaptureAlertPort]。
 */
data class CaptureAlert(
    val title: String,
    val body: String,
    val sourceKey: String,
    val activityId: String? = null,
)

interface CaptureAlertPort {
    fun show(alert: CaptureAlert)
}

object NoOpCaptureAlertPort : CaptureAlertPort {
    override fun show(alert: CaptureAlert) = Unit
}
