package com.campuseats.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.campuseats.storage.MealHomeSection
import com.campuseats.storage.MealPlanningPreferences
import com.campuseats.storage.MealPlanningScene
import com.campuseats.storage.MealPlanningSource
import com.campuseats.storage.MealSlot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MealPlanningPreferencesScreen(
    initial: MealPlanningPreferences,
    onUpdate: (MealPlanningPreferences) -> Unit,
    onBack: () -> Unit,
) {
    var preferences by remember(initial) { mutableStateOf(initial) }
    var timePickerSlot by remember { mutableStateOf<MealSlot?>(null) }

    fun update(next: MealPlanningPreferences) {
        preferences = next.copy(onboardingCompleted = true)
        onUpdate(preferences)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("选餐习惯", fontWeight = FontWeight.Bold) },
            )
        },
    ) { insets ->
        Column(
            modifier = Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "常吃哪几顿会影响翻牌和帮我安排。场景控制功能入口，首页显示可单独调整。记餐的六种餐段、已关联来源、团餐活动和取餐提醒都会照常保留。你可以先按默认设置使用，之后随时回来修改。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PreferenceSection(title = "常用场景") {
                MealPlanningScene.entries.forEach { scene ->
                    ToggleRow(
                        title = scene.title,
                        description = scene.description,
                        checked = scene in preferences.enabledScenes,
                        tag = "meal_scene_${scene.name.lowercase()}",
                    ) { checked ->
                        update(preferences.copy(enabledScenes = preferences.enabledScenes.toggle(scene, checked)))
                    }
                }
            }
            PreferenceSection(title = "首页显示") {
                MealHomeSection.entries.forEach { section ->
                    ToggleRow(
                        title = section.title,
                        description = "关闭后只隐藏首页入口，相关数据和追踪仍会保留。",
                        checked = section in preferences.homeSections,
                        tag = "meal_home_section_${section.name.lowercase()}",
                    ) { checked ->
                        update(preferences.copy(homeSections = preferences.homeSections.toggle(section, checked)))
                    }
                }
            }
            PreferenceSection(title = "常吃餐次") {
                Text(
                    "夜宵可以在翻牌时临时加入，不会改动这里的长期习惯。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MealSlot.entries.filter { it != MealSlot.LATE_NIGHT }.forEach { slot ->
                    ToggleRow(
                        title = slot.displayName,
                        description = preferences.decisionTimes[slot]?.let { "通常在 $it 决定" } ?: "可选填通常决定时间",
                        checked = slot in preferences.usualMealSlots,
                        tag = "usual_meal_slot_${slot.name.lowercase()}",
                        trailing = {
                            TextButton(onClick = { timePickerSlot = slot }) {
                                Text(preferences.decisionTimes[slot] ?: "时间")
                            }
                        },
                    ) { checked ->
                        update(preferences.copy(usualMealSlots = preferences.usualMealSlots.toggle(slot, checked)))
                    }
                }
            }
            PreferenceSection(title = "优先考虑的来源") {
                MealPlanningSource.entries.forEach { source ->
                    ToggleRow(
                        title = source.title,
                        description = null,
                        checked = source in preferences.preferredSources,
                        tag = "preferred_meal_source_${source.name.lowercase()}",
                    ) { checked ->
                        update(preferences.copy(preferredSources = preferences.preferredSources.toggle(source, checked)))
                    }
                }
            }
            OutlinedButton(
                onClick = {
                    update(preferences.copy(onboardingCompleted = true))
                    onBack()
                },
                modifier = Modifier.fillMaxWidth().testTag("meal_preferences_done"),
            ) {
                Text("完成设置")
            }
        }
    }

    timePickerSlot?.let { slot ->
        val current = preferences.decisionTimes[slot]?.split(":")
        val picker = rememberTimePickerState(
            initialHour = current?.getOrNull(0)?.toIntOrNull() ?: 8,
            initialMinute = current?.getOrNull(1)?.toIntOrNull() ?: 0,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { timePickerSlot = null },
            title = { Text("通常几点决定${slot.displayName}") },
            text = { TimePicker(state = picker) },
            confirmButton = {
                TextButton(onClick = {
                    val time = "%02d:%02d".format(picker.hour, picker.minute)
                    update(preferences.copy(decisionTimes = preferences.decisionTimes + (slot to time)))
                    timePickerSlot = null
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { timePickerSlot = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun PreferenceSection(title: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    description: String?,
    checked: Boolean,
    tag: String,
    trailing: (@Composable () -> Unit)? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            description?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing?.invoke()
        Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = Modifier.testTag(tag))
    }
}

private fun <T> Set<T>.toggle(value: T, checked: Boolean): Set<T> =
    if (checked) this + value else this - value
