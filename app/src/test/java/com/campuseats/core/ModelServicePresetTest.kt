package com.campuseats.core

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ModelServicePresetTest {

    @Test
    fun presets_coverRequiredVendorsAndCustom() {
        val ids = ModelServicePresets.ALL.map { it.id }
        assertThat(ids).containsExactly("deepseek", "zhipu", "qwen", "kimi", "openai", "custom")
    }

    @Test
    fun vendorPresetsFillBaseUrlAndDefaultModel_onlyCustomLeavesBlank() {
        ModelServicePresets.ALL.filter { it.id != ModelServicePresets.CUSTOM_ID }.forEach { preset ->
            assertThat(preset.baseUrl.trim()).isNotEmpty()
            assertThat(preset.defaultModel.trim()).isNotEmpty()
        }
        val custom = ModelServicePresets.CUSTOM
        assertThat(custom.baseUrl).isEmpty()
        assertThat(custom.defaultModel).isEmpty()
    }

    @Test
    fun preset_labelsAreUserFacingAndDoNotHardcodeCapability() {
        ModelServicePresets.ALL.forEach { preset ->
            assertThat(preset.label.trim()).isNotEmpty()
        }
        // 预设只提示接入地址与默认模型；是否支持识图一律以实测结果为准，预设不带能力标记。
        val presetFields = ModelServicePreset::class.java.declaredFields
            .map { it.name }
            .filterNot { it.startsWith("$") }
        assertThat(presetFields).containsExactly("id", "label", "baseUrl", "defaultModel")
    }

    @Test
    fun deepseekPreset_pointsAtCurrentOpenAiCompatibleEndpoint() {
        // deepseek-flash 为当前多模态模型；base_url 不带 /v1（官方示例同为 https://api.deepseek.com）。
        val preset = ModelServicePresets.byId("deepseek")!!
        assertThat(preset.baseUrl).isEqualTo("https://api.deepseek.com")
        assertThat(preset.defaultModel).isEqualTo("deepseek-flash")
    }

    @Test
    fun preset_lookupByIdFallsBackToCustomForUnknown() {
        assertThat(ModelServicePresets.byId("deepseek")?.label).isEqualTo("DeepSeek")
        assertThat(ModelServicePresets.byId("custom")?.id).isEqualTo(ModelServicePresets.CUSTOM_ID)
        assertThat(ModelServicePresets.byId(null)?.id).isEqualTo(ModelServicePresets.CUSTOM_ID)
        assertThat(ModelServicePresets.byId("does-not-exist")?.id).isEqualTo(ModelServicePresets.CUSTOM_ID)
    }
}
