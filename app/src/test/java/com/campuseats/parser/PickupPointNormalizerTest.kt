package com.campuseats.parser

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PickupPointNormalizerTest {

    @Test
    fun normalize_trimsLowercasesStripsWhitespaceAndPunctuation() {
        assertNormalizes(null, "")
        assertNormalizes("   ", "")
        assertNormalizes(" 三饭 ", "三饭")
        assertNormalizes("SAN MEN", "sanmen")
        assertNormalizes("三饭·南门", "三饭南门")
        assertNormalizes("南门 门口", "南门")
    }

    @Test
    fun normalize_stripsCommonSuffixesRepeatedly() {
        assertNormalizes("三饭自提点", "三饭")
        assertNormalizes("A栋楼下门口", "a栋")
        assertNormalizes("宿舍楼下自提", "宿舍")
        assertNormalizes("南门自取点", "南门")
        assertNormalizes("三饭食堂", "三饭")
        assertNormalizes("一饭饭堂", "一饭")
    }

    private fun assertNormalizes(raw: String?, expected: String) {
        assertThat(PickupPointNormalizer.normalize(raw)).isEqualTo(expected)
    }

    @Test
    fun normalize_unifiesFullWidthLatinAndDigits() {
        assertThat(PickupPointNormalizer.normalize("ＳＡＭ楼")).isEqualTo("sam楼")
        assertThat(PickupPointNormalizer.normalize("1 号楼下")).isEqualTo("1号")
    }
}
