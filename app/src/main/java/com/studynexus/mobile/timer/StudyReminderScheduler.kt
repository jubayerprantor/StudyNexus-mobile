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
import com.studynexus.mobile.ui.components.TimeFormatter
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
    private const val REFRESH_REQUEST_CODE = 4501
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
        timeFormat: String = "24h",
    ): List<ScheduledReminder> {
        val out = mutableListOf<ScheduledReminder>()
        val todayStr = today.toString()

        if (classPreMinutes > 0) {
            schedules.forEach { item ->
                if (!item.completedToday && (item.kind == "class" || item.kind == "event")) {
                    val start = runCatching { LocalTime.parse(item.startTime) }.getOrNull() ?: return@forEach
                    // A class just after midnight is reminded the evening before.
                    val trigger = ZonedDateTime.of(today, start, zone).minusMinutes(classPreMinutes.toLong())
                    val triggerMs = trigger.toInstant().toEpochMilli()
                    val key = "$todayStr|${item.id}|${item.kind}|${trigger.toLocalTime()}"
                    if (triggerMs > nowMs && key !in firedKeys) {
                        out.add(
                            ScheduledReminder(
                                dedupKey = key,
                                title = "Upcoming ${item.kind}: ${item.title}",
                                body = "Starts in ${classPreMinutes}m (${TimeFormatter.formatTime(item.startTime, timeFormat)})",
                                triggerAtMs = triggerMs,
                                requestCode = key.hashCode(),
                            ),
                        )
                    }
                }
            }

            icsOccurrences.forEach { occ ->
                // An event over several days is reminded once, on the day it starts.
                if (!occ.isAllDay && !occ.isContinuation) {
                    val start = runCatching { LocalTime.parse(occ.startTime) }.getOrNull() ?: return@forEach
                    val trigger = ZonedDateTime.of(today, start, zone).minusMinutes(classPreMinutes.toLong())
                    val triggerMs = trigger.toInstant().toEpochMilli()
                    val key = "$todayStr|ics:${occ.uid}:${occ.startTime}|ics|${trigger.toLocalTime()}"
                    if (triggerMs > nowMs && key !in firedKeys) {
                        out.add(
                            ScheduledReminder(
                                dedupKey = key,
                                title = "Upcoming class: ${occ.title}",
                                body = "Starts in ${classPreMinutes}m (${TimeFormatter.formatTime(occ.startTime, timeFormat)})",
                                triggerAtMs = triggerMs,
                                requestCode = key.hashCode(),
                            ),
                        )
                    }
                }
            }
        }

        if (taskRemindersEnabled) {
            schedules.forEach { item ->
                if (!item.completedToday && item.kind != "class" && item.kind != "event") {
                    val start = runCatching { LocalTime.parse(item.startTime) }.getOrNull() ?: return@forEach
                    val triggerMs = ZonedDateTime.of(today, start, zone).toInstant().toEpochMilli()
                    val key = "$todayStr|${item.id}|${item.kind}|$start"
                    if (triggerMs > nowMs && key !in firedKeys) {
                        out.add(
                            ScheduledReminder(
                                dedupKey = key,
                                title = item.title,
                                body = "Starts now (${TimeFormatter.formatTime(item.startTime, timeFormat)})",
                                triggerAtMs = triggerMs,
                                requestCode = key.hashCode(),
                            ),
                        )
                    }
                }
            }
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
                                body = "Scheduled for ${TimeFormatter.formatTime(tm, timeFormat)}",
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

    /** Arms the reminders of today and tomorrow, and a refresh after midnight that keeps this going. */
    @Synchronized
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
            am.cancel(refreshIntent(appContext))
            return
        }

        val settings = container.settingsRepo.settingsFlow.value
        val zone = runCatching { ZoneId.of(settings.timezone) }.getOrDefault(ZoneId.systemDefault())
        val today = LocalDate.now(zone)
        val ics = container.timetableRepo.expandActiveIcsOccurrences(today, today.plusDays(1), settings.timezone)
        val firedKeys = localPrefs.getFiredReminderKeys()
        val nowMs = System.currentTimeMillis()
        val plan = listOf(today, today.plusDays(1)).flatMap { day ->
            buildDueReminderPlan(
                today = day,
                zone = zone,
                nowMs = nowMs,
                classPreMinutes = prefs.classReminderMins,
                taskRemindersEnabled = prefs.taskRemindersEnabled,
                schedules = container.todayRepo.listScheduleForDate(day),
                icsOccurrences = ics.filter { it.localDate == day },
                tasks = container.todayRepo.listOneOffTasks(day.toString()),
                firedKeys = firedKeys,
                timeFormat = settings.timeFormat,
            ).map { day to it }
        }
        // Tomorrow is already armed, so this one may run late.
        am.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            today.plusDays(1).atTime(0, 5).atZone(zone).toInstant().toEpochMilli(),
            refreshIntent(appContext),
        )

        val armedCodes = mutableSetOf<String>()
        plan.forEach { (day, rem) ->
            val pi = PendingIntent.getBroadcast(
                appContext,
                rem.requestCode,
                Intent(appContext, StudyReminderReceiver::class.java).apply {
                    putExtra(EXTRA_DEDUP_KEY, rem.dedupKey)
                    putExtra(EXTRA_TITLE, rem.title)
                    putExtra(EXTRA_BODY, rem.body)
                    putExtra(EXTRA_TODAY, day.toString())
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

    private fun refreshIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REFRESH_REQUEST_CODE,
        Intent(context, ReminderRefreshReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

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

/** Runs after midnight so that reminders keep coming when the app is not opened for days. */
class ReminderRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        Thread {
            try {
                StudyReminderScheduler.rescheduleAll(context)
            } finally {
                pending.finish()
            }
        }.start()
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
