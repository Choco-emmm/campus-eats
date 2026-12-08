package com.campuseats.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class NumeralsTest {

    @Test
    fun tabularNumerals_setsOpenTypeTnumTagAndKeepsOtherStyleProperties() {
        val base = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)

        val tabular = base.tabularNumerals()

        assertThat(tabular.fontFeatureSettings).isEqualTo("tnum")
        assertThat(base.fontFeatureSettings).isNull()
        assertThat(tabular.fontSize).isEqualTo(14.sp)
        assertThat(tabular.fontWeight).isEqualTo(FontWeight.Bold)
        assertThat(tabular.letterSpacing).isEqualTo(0.5.sp)
    }
}
