package com.campuseats.ui.theme

import androidx.compose.ui.text.TextStyle

/**
 * 等宽数字特性：金额、倒计时与计数在数值变化时保持同宽，避免横向抖动。
 */
const val TABULAR_NUMERALS = "tnum"

fun TextStyle.tabularNumerals(): TextStyle = copy(fontFeatureSettings = TABULAR_NUMERALS)
