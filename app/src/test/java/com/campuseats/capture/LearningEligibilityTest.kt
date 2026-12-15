package com.campuseats.capture

import com.campuseats.storage.CaptureLeadSource
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LearningEligibilityTest {

    @Test
    fun onlyNotificationLeadsFeedBackgroundLearning() {
        assertThat(CaptureLeadSource.NOTIFICATION.feedsMerchantLearning()).isTrue()
        // 截屏 OCR 与主动识图 / 文本导入都是用户主动发起，不能作为后台学习样本。
        assertThat(CaptureLeadSource.SCREENSHOT_OCR.feedsMerchantLearning()).isFalse()
        assertThat(CaptureLeadSource.SHARE_TEXT.feedsMerchantLearning()).isFalse()
        assertThat(CaptureLeadSource.MANUAL.feedsMerchantLearning()).isFalse()
    }
}