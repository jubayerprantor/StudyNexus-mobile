package com.studynexus.mobile.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class LocalAppPrefs(
    val showStreakAndFreezes: Boolean = true,
    val chimeEnabled: Boolean = true,
    val vibrateEnabled: Boolean = true,
    val dailyReminderEnabled: Boolean = false,
    val dailyReminderTime: String = "20:00",
    val classReminderMins: Int = 10, // 0 | 5 | 10 | 15
    val taskRemindersEnabled: Boolean = true,
    val autoBackupDriveMode: String = "off", // "off" | "after_session" | "daily"
    val localBackupTreeUri: String? = null,
    val localBackupAuto: Boolean = false,
    val updateNotificationsEnabled: Boolean = true,
)

class LocalPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("studynexus_local_prefs", Context.MODE_PRIVATE)

    private val _flow = MutableStateFlow(read())
    val flow: StateFlow<LocalAppPrefs> = _flow.asStateFlow()

    private fun read(): LocalAppPrefs = LocalAppPrefs(
        showStreakAndFreezes = prefs.getBoolean(KEY_SHOW_STREAK, true),
        chimeEnabled = prefs.getBoolean(KEY_CHIME, true),
        vibrateEnabled = prefs.getBoolean(KEY_VIBRATE, true),
        dailyReminderEnabled = prefs.getBoolean(KEY_REMINDER_ON, false),
        dailyReminderTime = prefs.getString(KEY_REMINDER_TIME, "20:00") ?: "20:00",
        classReminderMins = prefs.getInt(KEY_CLASS_REMINDER_MINS, 10),
        taskRemindersEnabled = prefs.getBoolean(KEY_TASK_REMINDERS_ON, true),
        autoBackupDriveMode = prefs.getString(KEY_DRIVE_AUTO_MODE, "off") ?: "off",
        localBackupTreeUri = prefs.getString(KEY_LOCAL_TREE_URI, null),
        localBackupAuto = prefs.getBoolean(KEY_LOCAL_AUTO, false),
        updateNotificationsEnabled = prefs.getBoolean(KEY_UPDATE_NOTIFICATIONS, true),
    )

    fun update(transform: (LocalAppPrefs) -> LocalAppPrefs) {
        val next = transform(_flow.value)
        prefs.edit()
            .putBoolean(KEY_SHOW_STREAK, next.showStreakAndFreezes)
            .putBoolean(KEY_CHIME, next.chimeEnabled)
            .putBoolean(KEY_VIBRATE, next.vibrateEnabled)
            .putBoolean(KEY_REMINDER_ON, next.dailyReminderEnabled)
            .putString(KEY_REMINDER_TIME, next.dailyReminderTime)
            .putInt(KEY_CLASS_REMINDER_MINS, next.classReminderMins)
            .putBoolean(KEY_TASK_REMINDERS_ON, next.taskRemindersEnabled)
            .putString(KEY_DRIVE_AUTO_MODE, next.autoBackupDriveMode)
            .putString(KEY_LOCAL_TREE_URI, next.localBackupTreeUri)
            .putBoolean(KEY_LOCAL_AUTO, next.localBackupAuto)
            .putBoolean(KEY_UPDATE_NOTIFICATIONS, next.updateNotificationsEnabled)
            .apply()
        _flow.value = next
    }

    fun getLastAutoDriveBackupDate(): String? = prefs.getString(KEY_LAST_DRIVE_AUTO_DATE, null)
    fun setLastAutoDriveBackupDate(date: String) {
        prefs.edit().putString(KEY_LAST_DRIVE_AUTO_DATE, date).apply()
    }

    fun getLocalDataRevision(): Long = prefs.getLong(KEY_LOCAL_DATA_REV, 0L)
    fun bumpLocalDataRevision(): Long {
        val next = getLocalDataRevision() + 1L
        prefs.edit().putLong(KEY_LOCAL_DATA_REV, next).apply()
        return next
    }

    fun getLastUploadedRevision(): Long = prefs.getLong(KEY_LAST_UPLOADED_REV, 0L)
    fun setLastUploadedRevision(rev: Long) {
        prefs.edit().putLong(KEY_LAST_UPLOADED_REV, rev).apply()
    }

    fun getLastIcsRefreshMs(): Long = prefs.getLong(KEY_LAST_ICS_REFRESH_MS, 0L)
    fun setLastIcsRefreshMs(ms: Long) {
        prefs.edit().putLong(KEY_LAST_ICS_REFRESH_MS, ms).apply()
    }

    fun getFiredReminderKeys(): Set<String> = prefs.getStringSet(KEY_FIRED_REMINDERS, emptySet())?.toSet() ?: emptySet()
    fun markReminderFired(key: String, dateStr: String) {
        // Keys start with their date. A class just after midnight fires the evening before, so keep a day more.
        val oldest = runCatching { java.time.LocalDate.parse(dateStr).minusDays(1).toString() }.getOrDefault(dateStr)
        val updated = (getFiredReminderKeys().filter { it.substringBefore('|') >= oldest } + key).toSet()
        prefs.edit().putStringSet(KEY_FIRED_REMINDERS, updated).apply()
    }

    /** The newest version the user was told about. */
    fun getLastNotifiedUpdate(): String? = prefs.getString(KEY_LAST_NOTIFIED_UPDATE, null)
    fun setLastNotifiedUpdate(tag: String?) {
        prefs.edit().putString(KEY_LAST_NOTIFIED_UPDATE, tag).apply()
    }

    fun wasNotificationPermissionAsked(): Boolean = prefs.getBoolean(KEY_NOTIFICATION_ASKED, false)
    fun markNotificationPermissionAsked() {
        prefs.edit().putBoolean(KEY_NOTIFICATION_ASKED, true).apply()
    }

    fun getScheduledReminderReqs(): Set<String> = prefs.getStringSet(KEY_SCHEDULED_REMINDER_REQS, emptySet())?.toSet() ?: emptySet()
    fun setScheduledReminderReqs(reqs: Set<String>) {
        prefs.edit().putStringSet(KEY_SCHEDULED_REMINDER_REQS, reqs).apply()
    }

    /** Finished routines that were cleared from Today's list on [day]. A new day starts empty. */
    fun getClearedRoutines(day: String): Set<String> =
        prefs.getStringSet(KEY_CLEARED_ROUTINES, emptySet()).orEmpty()
            .filter { it.startsWith("$day ") }.map { it.substringAfter(' ') }.toSet()

    fun setClearedRoutines(day: String, keys: Set<String>) {
        prefs.edit().putStringSet(KEY_CLEARED_ROUTINES, keys.map { "$day $it" }.toSet()).apply()
    }

    companion object {
        private const val KEY_SHOW_STREAK = "show_streak_and_freezes"
        private const val KEY_UPDATE_NOTIFICATIONS = "update_notifications_enabled"
        private const val KEY_LAST_NOTIFIED_UPDATE = "last_notified_update"
        private const val KEY_CHIME = "chime_enabled"
        private const val KEY_VIBRATE = "vibrate_enabled"
        private const val KEY_REMINDER_ON = "daily_reminder_enabled"
        private const val KEY_REMINDER_TIME = "daily_reminder_time"
        private const val KEY_CLASS_REMINDER_MINS = "class_reminder_mins"
        private const val KEY_TASK_REMINDERS_ON = "task_reminders_enabled"
        private const val KEY_DRIVE_AUTO_MODE = "auto_backup_drive_mode"
        private const val KEY_LAST_DRIVE_AUTO_DATE = "last_drive_auto_date"
        private const val KEY_LOCAL_TREE_URI = "local_backup_tree_uri"
        private const val KEY_LOCAL_AUTO = "local_backup_auto"
        private const val KEY_LOCAL_DATA_REV = "local_data_revision"
        private const val KEY_LAST_UPLOADED_REV = "last_uploaded_revision"
        private const val KEY_LAST_ICS_REFRESH_MS = "last_ics_refresh_ms"
        private const val KEY_NOTIFICATION_ASKED = "notification_permission_asked"
        private const val KEY_CLEARED_ROUTINES = "cleared_routines"
        private const val KEY_FIRED_REMINDERS = "fired_reminder_keys"
        private const val KEY_SCHEDULED_REMINDER_REQS = "scheduled_reminder_reqs"
    }
}
