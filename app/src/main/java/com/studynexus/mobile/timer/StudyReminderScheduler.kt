package com.studynexus.mobile.timer

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.studynexus.core.calendar.IcsOccurrence
import com.studynexus.mobile.MainActivity
import com.studynexus.mobile.data.StudyNexusAppContainer
import com.studynexus.mobile.data.repos.OneOffTaskRow
import com.studynexus.mobile.data.repos.ScheduleItemRow
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

data class ScheduledReminder(
    val dedupKey: String,
    val title: String,
    val body: String,
    val triggerAtMs: Long,
    val requestCode: Int,
)

object StudyReminderScheduler {
    private const val CHANNEL_ID = "studynexus_schedule_reminders"
    internal const val EXTRA_DEDUP_KEY = "dedup_key"
    internal const val EXTRA_TITLE = "title"
    internal const val EXTRA_BODY = "body"
    internal const val EXTRA_TODAY = "today"

    internal fun buildDueReminderPlan(
        today: LocalDate,
        zone: ZoneId,
        nowMs: Long,
        classPreMinutes: Int,
        taskRemindersEnabled: Boolean,
        schedules: List<ScheduleItemRow>,
        icsOccurrences: List<IcsOccurrence>,
        tasks: List<OneOffTaskRow>,
        firedKeys: Set<String>,
    ): List<ScheduledReminder> {
        val out = mutableListOf<ScheduledReminder>()
        val todayStr = today.toString()

        if (classPreMinutes > 0) {
            schedules.forEach { item ->
                if (!item.completedToday && (item.kind == "class" || item.kind == "event")) {
                    val start = runCatching { LocalTime.parse(item.startTime) }.getOrNull() ?: return@forEach
                    val triggerTime = start.minusMinutes(classPreMinutes.toLong())
                    if (triggerTime.isAfter(start)) return@forEach // wrapped past midnight
                    val triggerMs = ZonedDateTime.of(today, triggerTime, zone).toInstant().toEpochMilli()
                    val key = "$todayStr|${item.id}|${item.kind}|$triggerTime"
                    if (triggerMs > nowMs && key !in firedKeys) {
                        out.add(
                            ScheduledReminder(
                                dedupKey = key,
                                title = "Upcoming ${item.kind}: ${item.title}",
                                body = "Starts in ${classPreMinutes}m (${item.startTime})",
                                triggerAtMs = triggerMs,
                                requestCode = key.hashCode(),
                            ),
                        )
                    }
                }
            }

            icsOccurrences.forEach { occ ->
                if (!occ.isAllDay) {
                    val start = runCatching { LocalTime.parse(occ.startTime) }.getOrNull() ?: return@forEach
                    val triggerTime = start.minusMinutes(classPreMinutes.toLong())
                    if (triggerTime.isAfter(start)) return@forEach
                    val triggerMs = ZonedDateTime.of(today, triggerTime, zone).toInstant().toEpochMilli()
                    val key = "$todayStr|ics:${occ.uid}:${occ.startTime}|ics|$triggerTime"
                    if (triggerMs > nowMs && key !in firedKeys) {
                        out.add(
                            ScheduledReminder(
                                dedupKey = key,
                                title = "Upcoming class: ${occ.title}",
                                body = "Starts in ${classPreMinutes}m (${occ.startTime})",
                                triggerAtMs = triggerMs,
                                requestCode = key.hashCode(),
                            ),
                        )
                    }
                }
            }
        }

        if (taskRemindersEnabled) {
            tasks.forEach { task ->
                val tm = task.time
                if (task.completedAt == null && task.date == todayStr && !tm.isNullOrBlank()) {
                    val localTime = runCatching { LocalTime.parse(tm) }.getOrNull() ?: return@forEach
                    val triggerMs = ZonedDateTime.of(today, localTime, zone).toInstant().toEpochMilli()
                    val key = "$todayStr|${task.id}|task|$localTime"
                    if (triggerMs > nowMs && key !in firedKeys) {
                        out.add(
                            ScheduledReminder(
                                dedupKey = key,
                                title = "Task reminder: ${task.title}",
                                body = "Scheduled for ${task.time}",
                                triggerAtMs = triggerMs,
                                requestCode = key.hashCode(),
                            ),
                        )
                    }
                }
            }
        }

        return out.distinctBy { it.dedupKey }.sortedBy { it.triggerAtMs }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun rescheduleAll(context: Context) {
        val appContext = context.applicationContext
        val am = appContext.getSystemService(AlarmManager::class.java) ?: return
        val container = StudyNexusAppContainer.get(appContext)
        val localPrefs = container.localPrefs

        // Cancel previously armed alarms cleanly.
        localPrefs.getScheduledReminderReqs().forEach { reqStr ->
            val reqCode = reqStr.toIntOrNull() ?: return@forEach
            val cancelPi = PendingIntent.getBroadcast(
                appContext,
                reqCode,
                Intent(appContext, StudyReminderReceiver::class.java),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )
            if (cancelPi != null) {
                am.cancel(cancelPi)
                cancelPi.cancel()
            }
        }

        val prefs = localPrefs.flow.value
        if ((prefs.classReminderMins <= 0 && !prefs.taskRemindersEnabled) || !hasNotificationPermission(appContext)) {
            localPrefs.setScheduledReminderReqs(emptySet())
            return
        }

        val settings = container.settingsRepo.settingsFlow.value
        val zone = runCatching { ZoneId.of(settings.timezone) }.getOrDefault(ZoneId.systemDefault())
        val today = LocalDate.now(zone)
        val todayStr = today.toString()

        val schedules = container.todayRepo.listScheduleForDate(today)
        val ics = container.timetableRepo.expandActiveIcsOccurrences(today, today, settings.timezone)
        val tasks = container.todayRepo.listOneOffTasks(todayStr)
        val plan = buildDueReminderPlan(
            today = today,
            zone = zone,
            nowMs = System.currentTimeMillis(),
            classPreMinutes = prefs.classReminderMins,
            taskRemindersEnabled = prefs.taskRemindersEnabled,
            schedules = schedules,
            icsOccurrences = ics,
            tasks = tasks,
            firedKeys = localPrefs.getFiredReminderKeys(),
        )

        val armedCodes = mutableSetOf<String>()
        plan.forEach { rem ->
            val pi = PendingIntent.getBroadcast(
                appContext,
                rem.requestCode,
                Intent(appContext, StudyReminderReceiver::class.java).apply {
                    putExtra(EXTRA_DEDUP_KEY, rem.dedupKey)
                    putExtra(EXTRA_TITLE, rem.title)
                    putExtra(EXTRA_BODY, rem.body)
                    putExtra(EXTRA_TODAY, todayStr)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, rem.triggerAtMs, pi)
                } else {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, rem.triggerAtMs, pi)
                }
                armedCodes.add(rem.requestCode.toString())
            }
        }
        localPrefs.setScheduledReminderReqs(armedCodes)
    }

    internal fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(
            CHANNEL_ID,
            "Class & Task Reminders",
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        nm.createNotificationChannel(ch)
    }

    internal fun channelId(): String = CHANNEL_ID
}

class StudyReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val key = intent?.getStringExtra(StudyReminderScheduler.EXTRA_DEDUP_KEY) ?: return
        val title = intent.getStringExtra(StudyReminderScheduler.EXTRA_TITLE) ?: "StudyNexus Reminder"
        val body = intent.getStringExtra(StudyReminderScheduler.EXTRA_BODY) ?: ""
        val todayStr = intent.getStringExtra(StudyReminderScheduler.EXTRA_TODAY) ?: LocalDate.now().toString()

        if (!StudyReminderScheduler.hasNotificationPermission(context)) return

        val container = StudyNexusAppContainer.get(context)
        if (key in container.localPrefs.getFiredReminderKeys()) return
        container.localPrefs.markReminderFired(key, todayStr)

        StudyReminderScheduler.ensureChannel(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        val openIntent = PendingIntent.getActivity(
            context,
            key.hashCode(),
            Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(context, StudyReminderScheduler.channelId())
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .build()
        nm?.notify(key.hashCode(), notif)

        StudyReminderScheduler.rescheduleAll(context)
    }
}

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val container = StudyNexusAppContainer.get(context)
        val prefs = container.localPrefs.flow.value
        DailyReminderReceiver.schedule(context, prefs.dailyReminderTime, prefs.dailyReminderEnabled)
        StudyReminderScheduler.rescheduleAll(context)
    }
}
