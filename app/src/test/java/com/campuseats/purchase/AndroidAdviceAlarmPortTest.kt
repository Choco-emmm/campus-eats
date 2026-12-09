package com.campuseats.purchase

import android.app.AlarmManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidAdviceAlarmPortTest {

    private lateinit var context: Context
    private lateinit var alarmManager: AlarmManager
    private lateinit var port: AndroidAdviceAlarmPort

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        port = AndroidAdviceAlarmPort(context)
    }

    @Test
    fun scheduleDaily_registersOneWakeupAlarmAtTriggerTime() {
        val triggerAt = 1_760_100_000_000L

        port.scheduleDaily(triggerAt)

        val alarms = shadowOf(alarmManager).scheduledAlarms
        assertThat(alarms).hasSize(1)
        val alarm = alarms.single()
        assertThat(alarm.type).isEqualTo(AlarmManager.RTC_WAKEUP)
        assertThat(alarm.triggerAtMs).isEqualTo(triggerAt)
        assertThat(alarm.operation).isNotNull()
    }

    @Test
    fun cancelAll_removesScheduledAlarm() {
        port.scheduleDaily(1_760_100_000_000L)
        assertThat(shadowOf(alarmManager).scheduledAlarms).hasSize(1)

        port.cancelAll()

        assertThat(shadowOf(alarmManager).scheduledAlarms).isEmpty()
    }
}
