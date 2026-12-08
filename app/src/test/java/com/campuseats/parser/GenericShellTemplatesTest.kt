package com.campuseats.parser

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GenericShellTemplatesTest {

    @Test
    fun bareTemplatePhrases_areRecognizedAsShell() {
        assertThat(GenericShellTemplates.isGenericShellBody("商品上新通知")).isTrue()
        assertThat(GenericShellTemplates.isGenericShellBody("上新通知")).isTrue()
        assertThat(GenericShellTemplates.isGenericShellBody("商品上新通知！")).isTrue()
        assertThat(GenericShellTemplates.isGenericShellBody("  新品上架通知 ")).isTrue()
    }

    @Test
    fun bodyWithResidualMerchantOrOpenDetail_isNotShell() {
        assertThat(GenericShellTemplates.isGenericShellBody("甜品商家A：明天 11:40 开团下单")).isFalse()
        assertThat(GenericShellTemplates.isGenericShellBody("栗子泥面包：商品上新通知")).isFalse()
        assertThat(GenericShellTemplates.isGenericShellBody("")).isFalse()
    }
}
