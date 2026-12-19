package com.studynexus.mobile.data.repos

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.studynexus.core.streak.StreakPolicyMode
import com.studynexus.mobile.data.StudyNexusDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

data class AppSettings(
    val id: String = "",
    val nickname: String? = null,
    val timezone: String = "UTC",
    val timeFormat: String = "12h",
    val defaultTimerStyle: String = "focus",
    val focusDurationMins: Int = 25,
    val breakDurationMins: Int = 5,
    val strictFocus: Boolean = false,
    val timerIncrementMins: Int = 10,
    val autoConsumeFreeze: Boolean = true,
    val autoStartPomodoro: Boolean = false,
    val showQuote: Boolean = true,
    val dailyGoalMinutes: Int = 60,
    val yearlyGoalHours: Int = 500,
    val completedTaskRetention: String = "next_day",
    val streakMode: StreakPolicyMode = StreakPolicyMode.STANDARD,
    val minDailyMinutes: Int = 15,
    val activeThemeId: String = "dark",
    val syncThemes: Boolean = true,
)

class SettingsRepository(private val dbHelper: StudyNexusDatabase) {
    private val _settingsFlow = MutableStateFlow(loadFromDb())
    val settingsFlow: StateFlow<AppSettings> = _settingsFlow.asStateFlow()

    fun reload() {
        _settingsFlow.value = loadFromDb()
    }

    fun setActiveTheme(themeId: String) {
        _settingsFlow.value = _settingsFlow.value.copy(activeThemeId = themeId)
    }

    fun setSyncThemes(enabled: Boolean) {
        _settingsFlow.value = _settingsFlow.value.copy(syncThemes = enabled)
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val current = _settingsFlow.value
        val next = transform(current)
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("nickname", next.nickname)
            put("timezone", next.timezone)
            put("time_format", next.timeFormat)
            put("default_timer_style", next.defaultTimerStyle)
            put("focus_duration_mins", next.focusDurationMins.coerceAtLeast(1))
            put("break_duration_mins", next.breakDurationMins.coerceAtLeast(1))
            put("strict_focus", if (next.strictFocus) 1 else 0)
            put("timer_increment_mins", next.timerIncrementMins.coerceAtLeast(1))
            put("auto_consume_freeze", if (next.autoConsumeFreeze) 1 else 0)
            put("auto_start_pomodoro", if (next.autoStartPomodoro) 1 else 0)
            put("show_quote", if (next.showQuote) 1 else 0)
            put("daily_goal_minutes", next.dailyGoalMinutes.coerceAtLeast(0))
            put("yearly_goal_hours", next.yearlyGoalHours.coerceAtLeast(0))
            put("completed_task_retention", next.completedTaskRetention)
            put("updated_at", Instant.now().toString())
        }
        db.update("settings", values, "singleton_guard = 1", null)
        _settingsFlow.value = next
    }

    /**
     * Forward-only streak policy update: tightening applies today; loosening applies tomorrow.
     */
    fun updateStreakPolicy(mode: StreakPolicyMode, minDailyMinutes: Int, restWeekdaysJson: String = "[]") {
        val current = _settingsFlow.value
        val clampedMins = minDailyMinutes.coerceAtLeast(10)
        val tightening = mode.ordinal > current.streakMode.ordinal || clampedMins > current.minDailyMinutes
        val zone = runCatching { ZoneId.of(current.timezone) }.getOrDefault(ZoneId.of("UTC"))
        val today = LocalDate.now(zone)
        val effectiveFrom = if (tightening) today else today.plusDays(1)
        val modeStr = mode.name.lowercase()
        val now = Instant.now().toString()

        val db = dbHelper.writableDatabase
        db.execSQL(
            """
            INSERT INTO streak_policy_history (id, effective_from, streak_mode, min_daily_minutes, rest_weekdays_json, created_at)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT(effective_from) DO UPDATE SET
                streak_mode = excluded.streak_mode,
                min_daily_minutes = excluded.min_daily_minutes,
                rest_weekdays_json = excluded.rest_weekdays_json
            """.trimIndent(),
            arrayOf(UUID.randomUUID().toString(), effectiveFrom.toString(), modeStr, clampedMins, restWeekdaysJson, now),
        )
        _settingsFlow.value = current.copy(streakMode = mode, minDailyMinutes = clampedMins)
    }

    private fun loadFromDb(): AppSettings {
        val db: SQLiteDatabase = dbHelper.readableDatabase
        val base = db.rawQuery(
            """
            SELECT id, nickname, timezone, time_format, default_timer_style,
                   focus_duration_mins, break_duration_mins, strict_focus,
                   timer_increment_mins, auto_consume_freeze, auto_start_pomodoro,
                   show_quote, daily_goal_minutes, yearly_goal_hours, completed_task_retention
            FROM settings WHERE singleton_guard = 1 LIMIT 1
            """.trimIndent(),
            null,
        ).use { c ->
            if (c.moveToFirst()) {
                AppSettings(
                    id = c.getString(0),
                    nickname = c.getString(1),
                    timezone = c.getString(2),
                    timeFormat = c.getString(3),
                    defaultTimerStyle = c.getString(4),
                    focusDurationMins = c.getInt(5),
                    breakDurationMins = c.getInt(6),
                    strictFocus = c.getInt(7) == 1,
                    timerIncrementMins = c.getInt(8),
                    autoConsumeFreeze = c.getInt(9) == 1,
                    autoStartPomodoro = c.getInt(10) == 1,
                    showQuote = c.getInt(11) == 1,
                    dailyGoalMinutes = c.getInt(12),
                    yearlyGoalHours = c.getInt(13),
                    completedTaskRetention = c.getString(14),
                )
            } else {
                AppSettings()
            }
        }

        val (mode, minMins) = db.rawQuery(
            "SELECT streak_mode, min_daily_minutes FROM streak_policy_history ORDER BY effective_from DESC LIMIT 1",
            null,
        ).use { c ->
            if (c.moveToFirst()) {
                val parsedMode = when (c.getString(0)) {
                    "strict" -> StreakPolicyMode.STRICT
                    "flexible" -> StreakPolicyMode.FLEXIBLE
                    else -> StreakPolicyMode.STANDARD
                }
                parsedMode to c.getInt(1)
            } else {
                StreakPolicyMode.STANDARD to 15
            }
        }

        return base.copy(streakMode = mode, minDailyMinutes = minMins)
    }
}
