package com.campuseats.capture

import com.campuseats.storage.CaptureLeadSource

/**
 * 只有通知监听来源的线索才属于 AI 托管通知的纠偏样本。
 * 截屏离线 OCR、主动识图 / 主动文本导入都由用户主动发起，不能作为后台学习外发依据。
 */
fun CaptureLeadSource.feedsMerchantLearning(): Boolean = this == CaptureLeadSource.NOTIFICATION