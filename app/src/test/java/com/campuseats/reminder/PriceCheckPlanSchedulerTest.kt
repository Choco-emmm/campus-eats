package com.campuseats.reminder

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.campuseats.storage.MealRecordDraft
import com.campuseats.storage.MealRecordRepository
import com.campuseats.storage.MealSentiment
import com.campuseats.storage.MerchantDraft
import com.campuseats.storage.MerchantProfile
import com.campuseats.storage.MerchantRepository
import com.campuseats.storage.PriceCheckPlan
import com.campuseats.storage.PriceCheckPlanDraft
import com.campuseats.storage.PriceCheckPlanRepository
import com.campuseats.storage.SupplyMode
import com.campuseats.storage.db.CampusEatsDatabase
import com.campuseats.testutil.FakeClock
import com.campuseats.testutil.FakeReminderPort
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PriceCheckPlanSchedulerTest {

    private lateinit var database: CampusEatsDatabase
    private lateinit var clock: FakeClock
    private lateinit var merchants: MerchantRepository
    private lateinit var meals: MealRecordRepository
    private lateinit var plans: PriceCheckPlanRepository
    private lateinit var reminderPort: FakeReminderPort
    private lateinit var scheduler: PriceCheckPlanScheduler
    private lateinit var trigger: PriceCheckTrigger

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CampusEatsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        // 2025-10-09 周四 10:00 CST
        clock = FakeClock(
            LocalDate.of(2025, 10, 9).atTime(10, 0).atZone(zone).toInstant().toEpochMilli(),
            zone,
        )
        merchants = MerchantRepository(database, clock)
        meals = MealRecordRepository(database, clock)
        plans = PriceCheckPlanRepository(database, clock)
        reminderPort = FakeReminderPort()
        scheduler = PriceCheckPlanScheduler(plans, reminderPort, clock)
        trigger = PriceCheckTrigger(plans, meals, merchants, reminderPort, scheduler, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun at(hour: Int, minute: Int, dayOffset: Long = 0): Long =
        LocalDate.of(2025, 10, 9).plusDays(dayOffset).atTime(hour, minute)
            .atZone(zone).toInstant().toEpochMilli()

    private suspend fun merchant(name: String, groupIds: Set<String> = emptySet()): MerchantProfile =
        merchants.createMerchant(
            MerchantDraft(
                name = name,
                supplyMode = SupplyMode.DELIVERY,
                groupIds = groupIds,
                channels = listOf(
                    com.campuseats.storage.ChannelEntryDraft(
                        platform = com.campuseats.storage.ChannelPlatform.MEITUAN,
                        label = "美团店",
                        rawTarget = "https://dpurl.cn/$name",
                        isPreferred = true,
                    )
                ),
            )
        )

    @Test
    fun nextTriggerAt_skipsPastTimeTodayAndHonoursRepeatDays() {
        val daily = plansTestPlan(triggerMinuteOfDay = 11 * 60 + 30, repeatDays = emptySet())
        assertThat(daily.nextTriggerAt(clock.nowEpochMillis(), zone)).isEqualTo(at(11, 30))

        // 已经 12:00 时，今天 11:30 已过期 → 明天
        assertThat(daily.nextTriggerAt(at(12, 0), zone)).isEqualTo(at(11, 30, dayOffset = 1))

        // 每周一 09:00，从周四算 → 下周一
        val monday = plansTestPlan(
            triggerMinuteOfDay = 9 * 60,
            repeatDays = setOf(DayOfWeek.MONDAY),
        )
        val nextMonday = monday.nextTriggerAt(clock.nowEpochMillis(), zone)
        assertThat(nextMonday).isEqualTo(
            LocalDate.of(2025, 10, 13).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        )
        // 周一 08:00 时当天就触发
        assertThat(monday.nextTriggerAt(at(8, 0, dayOffset = 4), zone))
            .isEqualTo(LocalDate.of(2025, 10, 13).atTime(9, 0).atZone(zone).toInstant().toEpochMilli())
    }

    @Test
    fun rescheduleAll_cancelsEverythingThenSchedulesOnlyEnabledPlans() = runTest {
        val enabledPlan = plans.upsert(
            PriceCheckPlanDraft(name = "午饭前比价", triggerMinuteOfDay = 11 * 60, enabled = true)
        )
        val disabledPlan = plans.upsert(
            PriceCheckPlanDraft(name = "下午比价", triggerMinuteOfDay = 15 * 60, enabled = false)
        )

        scheduler.rescheduleAll()

        assertThat(reminderPort.cancelAllCount).isEqualTo(1)
        assertThat(reminderPort.scheduled.map { it.message.id }).containsExactly(enabledPlan.id)
        assertThat(reminderPort.scheduledFor(enabledPlan.id).single().triggerAtEpochMillis)
            .isEqualTo(at(11, 0))
        assertThat(reminderPort.scheduledFor(disabledPlan.id)).isEmpty()
        assertThat(reminderPort.scheduled.single().message.body).contains("午饭前比价")
    }

    @Test
    fun saveAndToggle_rescheduleOrCancelTheMatchingAlarm() = runTest {
        val plan = plans.upsert(
            PriceCheckPlanDraft(name = "午饭前比价", triggerMinuteOfDay = 11 * 60, enabled = true)
        )
        scheduler.onPlanSaved(plan.id)
        assertThat(reminderPort.scheduledFor(plan.id)).hasSize(1)

        plans.setEnabled(plan.id, false)
        scheduler.onPlanSaved(plan.id)
        assertThat(reminderPort.cancelled).contains(plan.id)
        assertThat(reminderPort.scheduledFor(plan.id)).hasSize(1) // 没有新增

        scheduler.onPlanDeleted(plan.id)
        // 保存启用 + 保存停用 + 删除，各取消一次
        assertThat(reminderPort.cancelled.count { it == plan.id }).isEqualTo(3)
    }

    @Test
    fun trigger_notifiesWhenNoMealLoggedAndChainsNextAlarm() = runTest {
        clock.setMillis(at(11, 0))
        val target = merchant("甜品商家A")
        val plan = plans.upsert(
            PriceCheckPlanDraft(
                name = "午饭前比价",
                triggerMinuteOfDay = 11 * 60,
                merchantIds = listOf(target.merchant.id),
                silentWhenLogged = true,
            )
        )

        val result = trigger.onAlarm(plan.id)

        assertThat(result).isInstanceOf(PriceCheckTrigger.Result.Notified::class.java)
        val notified = result as PriceCheckTrigger.Result.Notified
        assertThat(notified.targets.map { it.merchant.id }).containsExactly(target.merchant.id)
        assertThat(notified.period.displayName).isEqualTo("午饭")
        assertThat(reminderPort.notified).hasSize(1)
        assertThat(reminderPort.notified.single().body).contains("1 家商家待比价")
        // 触发后要把下一次排上
        assertThat(reminderPort.scheduledFor(plan.id)).hasSize(1)
        assertThat(reminderPort.scheduledFor(plan.id).single().triggerAtEpochMillis)
            .isEqualTo(at(11, 0, dayOffset = 1))
    }

    @Test
    fun trigger_silencesWhenMealAlreadyLoggedInCurrentWindow() = runTest {
        clock.setMillis(at(11, 0))
        val target = merchant("甜品商家A")
        meals.upsert(
            MealRecordDraft(
                merchantId = target.merchant.id,
                paidPriceCents = 1380,
                sentiment = MealSentiment.GOOD,
                eatenAtEpochMillis = clock.nowEpochMillis() - 10 * 60_000L,
            )
        )
        val plan = plans.upsert(
            PriceCheckPlanDraft(
                name = "午饭前比价",
                triggerMinuteOfDay = 11 * 60,
                silentWhenLogged = true,
            )
        )

        val result = trigger.onAlarm(plan.id)

        assertThat(result).isInstanceOf(PriceCheckTrigger.Result.Silenced::class.java)
        assertThat(reminderPort.notified).isEmpty()
        assertThat(reminderPort.scheduledFor(plan.id)).hasSize(1)
    }

    @Test
    fun trigger_ignoresEarlierMealAndDisabledOrDeletedPlans() = runTest {
        val target = merchant("甜品商家A")
        // 昨天午饭的记录不该压制今天的提醒
        meals.upsert(
            MealRecordDraft(
                merchantId = target.merchant.id,
                eatenAtEpochMillis = clock.nowEpochMillis() - 24 * 3_600_000L,
                sentiment = MealSentiment.GOOD,
            )
        )
        val plan = plans.upsert(
            PriceCheckPlanDraft(name = "午饭比价", triggerMinuteOfDay = 11 * 60, silentWhenLogged = true)
        )
        assertThat(trigger.onAlarm(plan.id))
            .isInstanceOf(PriceCheckTrigger.Result.Notified::class.java)

        plans.setEnabled(plan.id, false)
        assertThat(trigger.onAlarm(plan.id)).isEqualTo(PriceCheckTrigger.Result.Disabled)

        plans.delete(plan.id)
        assertThat(trigger.onAlarm(plan.id)).isEqualTo(PriceCheckTrigger.Result.PlanMissing)
    }

    @Test
    fun silentSwitchOff_stillNotifiesEvenWhenLogged() = runTest {
        clock.setMillis(at(11, 0))
        val target = merchant("甜品商家A")
        meals.upsert(
            MealRecordDraft(
                merchantId = target.merchant.id,
                eatenAtEpochMillis = clock.nowEpochMillis() - 10 * 60_000L,
                sentiment = MealSentiment.GOOD,
            )
        )
        val plan = plans.upsert(
            PriceCheckPlanDraft(name = "不怕打扰", triggerMinuteOfDay = 11 * 60, silentWhenLogged = false)
        )

        val result = trigger.onAlarm(plan.id)

        assertThat(result).isInstanceOf(PriceCheckTrigger.Result.Notified::class.java)
        assertThat(reminderPort.notified).hasSize(1)
    }

    private fun plansTestPlan(
        triggerMinuteOfDay: Int,
        repeatDays: Set<DayOfWeek>,
    ): PriceCheckPlan = PriceCheckPlan(
        id = "test-plan",
        name = "测试计划",
        triggerMinuteOfDay = triggerMinuteOfDay,
        repeatDays = repeatDays,
        groupId = null,
        merchantIds = emptyList(),
        silentWhenLogged = true,
        enabled = true,
        couponUrl = null,
        createdAtEpochMillis = clock.nowEpochMillis(),
        updatedAtEpochMillis = clock.nowEpochMillis(),
    )
}
