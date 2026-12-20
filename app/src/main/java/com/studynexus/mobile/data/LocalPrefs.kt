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
    val autoBackupDriveMode: String = "off", // "off" | "after_session" | "daily"
    val localBackupTreeUri: String? = null,
    val localBackupAuto: Boolean = false,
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
        autoBackupDriveMode = prefs.getString(KEY_DRIVE_AUTO_MODE, "off") ?: "off",
        localBackupTreeUri = prefs.getString(KEY_LOCAL_TREE_URI, null),
        localBackupAuto = prefs.getBoolean(KEY_LOCAL_AUTO, false),
    )

    fun update(transform: (LocalAppPrefs) -> LocalAppPrefs) {
        val next = transform(_flow.value)
        prefs.edit()
            .putBoolean(KEY_SHOW_STREAK, next.showStreakAndFreezes)
            .putBoolean(KEY_CHIME, next.chimeEnabled)
            .putBoolean(KEY_VIBRATE, next.vibrateEnabled)
            .putBoolean(KEY_REMINDER_ON, next.dailyReminderEnabled)
            .putString(KEY_REMINDER_TIME, next.dailyReminderTime)
            .putString(KEY_DRIVE_AUTO_MODE, next.autoBackupDriveMode)
            .putString(KEY_LOCAL_TREE_URI, next.localBackupTreeUri)
            .putBoolean(KEY_LOCAL_AUTO, next.localBackupAuto)
            .apply()
        _flow.value = next
    }

    fun getLastAutoDriveBackupDate(): String? = prefs.getString(KEY_LAST_DRIVE_AUTO_DATE, null)
    fun setLastAutoDriveBackupDate(date: String) {
        prefs.edit().putString(KEY_LAST_DRIVE_AUTO_DATE, date).apply()
    }

    companion object {
        private const val KEY_SHOW_STREAK = "show_streak_and_freezes"
        private const val KEY_CHIME = "chime_enabled"
        private const val KEY_VIBRATE = "vibrate_enabled"
        private const val KEY_REMINDER_ON = "daily_reminder_enabled"
        private const val KEY_REMINDER_TIME = "daily_reminder_time"
        private const val KEY_DRIVE_AUTO_MODE = "auto_backup_drive_mode"
        private const val KEY_LAST_DRIVE_AUTO_DATE = "last_drive_auto_date"
        private const val KEY_LOCAL_TREE_URI = "local_backup_tree_uri"
        private const val KEY_LOCAL_AUTO = "local_backup_auto"
    }
}
