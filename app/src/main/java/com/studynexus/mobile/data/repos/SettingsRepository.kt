package com.studynexus.mobile.data.repos

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.studynexus.core.streak.StreakEngine
import com.studynexus.core.streak.StreakPolicyMode
import com.studynexus.core.streak.StreakPolicyRule
import com.studynexus.mobile.data.StudyNexusDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

data class StreakPolicyEntry(
    val id: String,
    val effectiveFrom: String,
    val streakMode: StreakPolicyMode,
    val minDailyMinutes: Int,
    val restWeekdays: Set<Int>,
    val createdAt: String,
) {
    fun toRule(): StreakPolicyRule? = runCatching { LocalDate.parse(effectiveFrom) }.getOrNull()
        ?.let { StreakPolicyRule(it, streakMode, minDailyMinutes, restWeekdays) }
}

data class AppSettings(
    val id: String = "",
    val name: String? = null,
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
    val customQuoteText: String? = null,
    val customQuoteAuthor: String? = null,
    val dashboardMetric: String = "topics",
    val dailyGoalMinutes: Int = 60,
    val yearlyGoalHours: Int = 500,
    val completedTaskRetention: String = "next_day",
    val streakMode: StreakPolicyMode = StreakPolicyMode.STANDARD,
    val minDailyMinutes: Int = 15,
    val restWeekdays: Set<Int> = emptySet(),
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
            put("name", next.name?.takeIf { it.isNotBlank() })
            put("nickname", next.nickname?.takeIf { it.isNotBlank() })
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
            put("custom_quote_text", next.customQuoteText?.takeIf { it.isNotBlank() })
            put("custom_quote_author", next.customQuoteAuthor?.takeIf { it.isNotBlank() })
            put("dashboard_metric", if (next.dashboardMetric == "milestones") "milestones" else "topics")
            put("daily_goal_minutes", next.dailyGoalMinutes.coerceAtLeast(0))
            put("yearly_goal_hours", next.yearlyGoalHours.coerceAtLeast(0))
            put("completed_task_retention", next.completedTaskRetention)
            put("updated_at", Instant.now().toString())
        }
        db.update("settings", values, "singleton_guard = 1", null)
        _settingsFlow.value = next
    }

    private fun today(): LocalDate =
        LocalDate.now(runCatching { ZoneId.of(_settingsFlow.value.timezone) }.getOrDefault(ZoneId.of("UTC")))

    fun listStreakPolicyRules(): List<StreakPolicyRule> = listStreakPolicyHistory().mapNotNull { it.toRule() }

    /**
     * Saves new streak rules. Stricter ones apply from today and replace any looser ones waiting
     * for tomorrow. Looser ones apply from tomorrow, so they can't save a day already missed.
     */
    fun updateStreakPolicy(mode: StreakPolicyMode, minDailyMinutes: Int, restWeekdays: Set<Int>) {
        val today = today()
        val current = StreakEngine.ruleForDate(today, listStreakPolicyRules())
        val clampedMins = minDailyMinutes.coerceAtLeast(StreakEngine.MIN_DAILY_MINUTES_FLOOR)
        val restDays = restWeekdays.filter { it in 0..6 }.sorted().take(mode.maxRestDays)
        val restWeekdaysJson = restDays.joinToString(",", "[", "]")

        val loosening = mode.strictness < current.mode.strictness ||
            clampedMins < current.requiredMinutes ||
            restDays.any { it !in current.restWeekdays }
        val effectiveFrom = if (loosening) today.plusDays(1) else today

        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            if (!loosening) {
                db.delete("streak_policy_history", "effective_from > ?", arrayOf(today.toString()))
            }
            val values = ContentValues().apply {
                put("streak_mode", mode.name.lowercase())
                put("min_daily_minutes", clampedMins)
                put("rest_weekdays_json", restWeekdaysJson)
            }
            // Not "ON CONFLICT ... DO UPDATE", which Android 10 and older can't run.
            val updated = db.update("streak_policy_history", values, "effective_from = ?", arrayOf(effectiveFrom.toString()))
            if (updated == 0) {
                values.put("id", UUID.randomUUID().toString())
                values.put("effective_from", effectiveFrom.toString())
                values.put("created_at", Instant.now().toString())
                db.insertOrThrow("streak_policy_history", null, values)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        // Settings show the rules in force now, which looser ones are not yet.
        val active = StreakEngine.ruleForDate(today, listStreakPolicyRules())
        _settingsFlow.value = _settingsFlow.value.copy(
            streakMode = active.mode,
            minDailyMinutes = active.minDailyMinutes,
            restWeekdays = active.restWeekdays,
        )
    }

    fun listStreakPolicyHistory(): List<StreakPolicyEntry> {
        val list = mutableListOf<StreakPolicyEntry>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, effective_from, streak_mode, min_daily_minutes, rest_weekdays_json, created_at FROM streak_policy_history ORDER BY effective_from DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val parsedMode = when (c.getString(2)) {
                    "strict" -> StreakPolicyMode.STRICT
                    "flexible" -> StreakPolicyMode.FLEXIBLE
                    else -> StreakPolicyMode.STANDARD
                }
                val rest = c.getString(4).removePrefix("[").removeSuffix("]")
                    .split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
                list.add(
                    StreakPolicyEntry(
                        id = c.getString(0),
                        effectiveFrom = c.getString(1),
                        streakMode = parsedMode,
                        minDailyMinutes = c.getInt(3),
                        restWeekdays = rest,
                        createdAt = c.getString(5),
                    ),
                )
            }
        }
        return list
    }

    private fun loadFromDb(): AppSettings {
        val db: SQLiteDatabase = dbHelper.readableDatabase
        val base = db.rawQuery(
            """
            SELECT id, name, nickname, timezone, time_format, default_timer_style,
                   focus_duration_mins, break_duration_mins, strict_focus,
                   timer_increment_mins, auto_consume_freeze, auto_start_pomodoro,
                   show_quote, custom_quote_text, custom_quote_author, dashboard_metric,
                   daily_goal_minutes, yearly_goal_hours, completed_task_retention
            FROM settings WHERE singleton_guard = 1 LIMIT 1
            """.trimIndent(),
            null,
        ).use { c ->
            if (c.moveToFirst()) {
                AppSettings(
                    id = c.getString(0),
                    name = c.getString(1),
                    nickname = c.getString(2),
                    timezone = c.getString(3),
                    timeFormat = c.getString(4),
                    defaultTimerStyle = c.getString(5),
                    focusDurationMins = c.getInt(6),
                    breakDurationMins = c.getInt(7),
                    strictFocus = c.getInt(8) == 1,
                    timerIncrementMins = c.getInt(9),
                    autoConsumeFreeze = c.getInt(10) == 1,
                    autoStartPomodoro = c.getInt(11) == 1,
                    showQuote = c.getInt(12) == 1,
                    customQuoteText = c.getString(13),
                    customQuoteAuthor = c.getString(14),
                    dashboardMetric = c.getString(15) ?: "topics",
                    dailyGoalMinutes = c.getInt(16),
                    yearlyGoalHours = c.getInt(17),
                    completedTaskRetention = c.getString(18),
                )
            } else {
                AppSettings()
            }
        }

        val zone = runCatching { ZoneId.of(base.timezone) }.getOrDefault(ZoneId.of("UTC"))
        val todayStr = LocalDate.now(zone).toString()
        val (mode, minMins, restSet) = db.rawQuery(
            "SELECT streak_mode, min_daily_minutes, rest_weekdays_json FROM streak_policy_history WHERE effective_from <= ? ORDER BY effective_from DESC LIMIT 1",
            arrayOf(todayStr),
        ).use { c ->
            if (c.moveToFirst()) {
                val parsedMode = when (c.getString(0)) {
                    "strict" -> StreakPolicyMode.STRICT
                    "flexible" -> StreakPolicyMode.FLEXIBLE
                    else -> StreakPolicyMode.STANDARD
                }
                val rest = c.getString(2).removePrefix("[").removeSuffix("]")
                    .split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
                Triple(parsedMode, c.getInt(1), rest)
            } else {
                Triple(StreakPolicyMode.STANDARD, 15, emptySet())
            }
        }

        return base.copy(streakMode = mode, minDailyMinutes = minMins, restWeekdays = restSet)
    }
}
