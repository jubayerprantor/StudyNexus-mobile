package com.studynexus.mobile.timer

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.studynexus.mobile.MainActivity
import com.studynexus.mobile.data.LocalPrefs
import com.studynexus.mobile.data.StudyNexusAppContainer
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class DailyReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val localPrefs = LocalPrefs(context)
        val state = localPrefs.flow.value
        if (!state.dailyReminderEnabled) return

        val container = StudyNexusAppContainer.get(context)
        val settings = container.settingsRepo.settingsFlow.value
        val zone = runCatching { ZoneId.of(settings.timezone) }.getOrDefault(ZoneId.systemDefault())
        val today = LocalDate.now(zone)
        val streak = container.sessionRepo.streakSummary(today, container.settingsRepo.listStreakPolicyRules())

        if (!streak.todayQualified) {
            ensureChannel(context)
            val nm = context.getSystemService(NotificationManager::class.java)
            val openIntent = PendingIntent.getActivity(
                context,
                201,
                Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notif = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("Keep your StudyNexus streak alive")
                .setContentText("Log ${streak.minDailyMinutes - streak.todayMinutes}m more today to protect your streak.")
                .setContentIntent(openIntent)
                .setAutoCancel(true)
                .build()
            nm?.notify(REMINDER_NOTIF_ID, notif)
        }

        // Schedule next day
        schedule(context, state.dailyReminderTime, true)
    }

    companion object {
        private const val CHANNEL_REMINDERS = "studynexus_reminders"
        private const val REMINDER_NOTIF_ID = 4402
        private const val REQ_CODE = 4403

        fun schedule(context: Context, hhMm: String, enabled: Boolean) {
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            val pi = PendingIntent.getBroadcast(
                context,
                REQ_CODE,
                Intent(context, DailyReminderReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            am.cancel(pi)
            if (!enabled) return

            val parsed = runCatching { LocalTime.parse(hhMm) }.getOrElse { LocalTime.of(20, 0) }
            val now = ZonedDateTime.now()
            var target = now.withHour(parsed.hour).withMinute(parsed.minute).withSecond(0).withNano(0)
            if (!target.isAfter(now)) {
                target = target.plusDays(1)
            }
            val triggerMs = target.toInstant().toEpochMilli()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            }
        }

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            val ch = NotificationChannel(
                CHANNEL_REMINDERS,
                "Daily Study Reminders",
                NotificationManager.IMPORTANCE_DEFAULT,
            )
            nm.createNotificationChannel(ch)
        }
    }
}
