package com.studynexus.mobile.timer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.studynexus.core.timer.TimerConfig
import com.studynexus.core.timer.TimerEngine
import com.studynexus.core.timer.TimerMode
import com.studynexus.core.timer.TimerPhase
import com.studynexus.core.timer.TimerState
import com.studynexus.mobile.R
import com.studynexus.mobile.data.StudyNexusDatabase
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.SessionRepository
import com.studynexus.mobile.data.repos.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Live timer state holder wired to `SettingsRepository.settingsFlow` and `TimerForegroundService`.
 * Uses `System.currentTimeMillis()` monotonic diffs so backgrounding never loses elapsed time.
 */
class TimerController(
    private val context: Context,
    private val dbHelper: StudyNexusDatabase,
    private val settingsRepo: SettingsRepository,
    private val sessionRepo: SessionRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _timerState = MutableStateFlow(TimerState(config = toConfig(settingsRepo.settingsFlow.value)))
    val timerState: StateFlow<TimerState> = _timerState.asStateFlow()

    private val _sessionTitle = MutableStateFlow("Focus Session")
    val sessionTitle: StateFlow<String> = _sessionTitle.asStateFlow()

    private val _recoveredCrash = MutableStateFlow(false)
    val recoveredCrash: StateFlow<Boolean> = _recoveredCrash.asStateFlow()

    private val _linkedRoadmapId = MutableStateFlow<String?>(null)
    private val _linkedTopicId = MutableStateFlow<String?>(null)

    private var tickerJob: Job? = null

    init {
        loadCheckpointIfAny()
        scope.launch {
            settingsRepo.settingsFlow.collect { settings ->
                val current = _timerState.value
                if (!current.isRunning && current.phase == TimerPhase.IDLE && !_recoveredCrash.value) {
                    _timerState.value = TimerEngine.reset(toConfig(settings))
                }
            }
        }
    }

    fun setSessionTitle(title: String) {
        _sessionTitle.value = title
    }

    fun selectMode(mode: TimerMode) {
        val current = _timerState.value
        if (current.isRunning || current.phase != TimerPhase.IDLE) return
        _timerState.value = TimerEngine.reset(current.config.copy(mode = mode))
    }

    fun focusTopic(title: String, roadmapId: String?, topicId: String?) {
        _sessionTitle.value = title
        _linkedRoadmapId.value = roadmapId
        _linkedTopicId.value = topicId
    }

    fun start() {
        _recoveredCrash.value = false
        val next = TimerEngine.start(_timerState.value, System.currentTimeMillis())
        _timerState.value = next
        saveCheckpoint(next)
        TimerForegroundService.startOrUpdate(context, _sessionTitle.value, next.remainingSecs, next.phase)
        ensureTickerRunning()
    }

    fun pause() {
        tickerJob?.cancel()
        val res = TimerEngine.pause(_timerState.value, System.currentTimeMillis())
        _timerState.value = res.state
        saveCheckpoint(res.state)
        TimerForegroundService.stopService(context)
    }

    fun addMinutes(minutes: Int) {
        val next = TimerEngine.addMinutes(_timerState.value, minutes)
        _timerState.value = next
        saveCheckpoint(next)
        if (next.isRunning) {
            TimerForegroundService.startOrUpdate(context, _sessionTitle.value, next.remainingSecs, next.phase)
        }
    }

    fun stopAndLog() {
        tickerJob?.cancel()
        _recoveredCrash.value = false
        val res = TimerEngine.stopAndLog(_timerState.value, System.currentTimeMillis())
        _timerState.value = res.state
        clearCheckpoint()
        TimerForegroundService.stopService(context)
        res.completedSession?.let { summary ->
            sessionRepo.logSession(
                title = _sessionTitle.value,
                mode = summary.mode.name.lowercase(),
                durationMinutes = summary.loggedMinutes,
                interruptions = summary.interruptions,
                timezone = settingsRepo.settingsFlow.value.timezone,
                roadmapId = _linkedRoadmapId.value,
                topicId = _linkedTopicId.value,
            )
        }
    }

    fun discardAndReset() {
        tickerJob?.cancel()
        _recoveredCrash.value = false
        _timerState.value = TimerEngine.reset(_timerState.value.config)
        clearCheckpoint()
        TimerForegroundService.stopService(context)
    }

    fun elapsedFocusSeconds(): Long = _timerState.value.sessionFocusMs / 1000L

    private fun saveCheckpoint(state: TimerState) {
        if (state.phase == TimerPhase.IDLE) {
            clearCheckpoint()
            return
        }
        val now = java.time.Instant.now().toString()
        val values = ContentValues().apply {
            put("id", "active-checkpoint")
            put("singleton_guard", 1)
            put("mode", state.config.mode.name.lowercase())
            put("phase", if (state.phase == TimerPhase.BREAK) "break" else "focus")
            put("is_running", if (state.isRunning) 1 else 0)
            put("focus_duration_secs", state.config.focusDurationSecs)
            put("break_duration_secs", state.config.breakDurationSecs)
            put("auto_start_pomodoro", if (state.config.autoStartNextPomodoro) 1 else 0)
            put("phase_target_secs", state.phaseTargetSecs)
            put("phase_elapsed_ms", state.phaseElapsedMs)
            put("session_focus_ms", state.sessionFocusMs)
            put("interruptions", state.interruptions)
            put("title", _sessionTitle.value)
            put("roadmap_id", _linkedRoadmapId.value)
            put("topic_id", _linkedTopicId.value)
            put("checkpointed_at", now)
            put("created_at", now)
            put("updated_at", now)
        }
        runCatching {
            dbHelper.writableDatabase.insertWithOnConflict(
                "timer_checkpoint",
                null,
                values,
                android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }

    private fun clearCheckpoint() {
        runCatching { dbHelper.writableDatabase.delete("timer_checkpoint", null, null) }
    }

    private fun loadCheckpointIfAny() {
        runCatching {
            dbHelper.readableDatabase.rawQuery(
                """
                SELECT mode, phase, focus_duration_secs, break_duration_secs, auto_start_pomodoro,
                       phase_target_secs, phase_elapsed_ms, session_focus_ms, interruptions,
                       title, roadmap_id, topic_id
                FROM timer_checkpoint WHERE singleton_guard = 1 LIMIT 1
                """.trimIndent(),
                null,
            ).use { c ->
                if (c.moveToFirst()) {
                    val mode = when (c.getString(0)) {
                        "pomodoro" -> TimerMode.POMODORO
                        "continuous" -> TimerMode.CONTINUOUS
                        else -> TimerMode.FOCUS
                    }
                    val phase = if (c.getString(1) == "break") TimerPhase.BREAK else TimerPhase.FOCUS
                    val cfg = TimerConfig(
                        mode = mode,
                        focusDurationSecs = c.getInt(2),
                        breakDurationSecs = c.getInt(3),
                        autoStartNextPomodoro = c.getInt(4) == 1,
                    )
                    _timerState.value = TimerState(
                        config = cfg,
                        phase = phase,
                        isRunning = false, // Option A: always recover paused
                        phaseTargetSecs = c.getInt(5),
                        phaseElapsedMs = c.getLong(6),
                        sessionFocusMs = c.getLong(7),
                        interruptions = c.getInt(8),
                        lastStartedAtMs = null,
                    )
                    _sessionTitle.value = c.getString(9)
                    _linkedRoadmapId.value = c.getString(10)
                    _linkedTopicId.value = c.getString(11)
                    _recoveredCrash.value = true
                }
            }
        }
    }

    private fun ensureTickerRunning() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (_timerState.value.isRunning) {
                delay(1000L)
                val res = TimerEngine.advance(_timerState.value, System.currentTimeMillis())
                _timerState.value = res.state

                if (res.phaseChime != null) {
                    val phaseLabel = if (res.phaseChime == TimerPhase.FOCUS) "Focus phase complete" else "Break complete"
                    TimerForegroundService.notifyPhaseComplete(context, _sessionTitle.value, phaseLabel)
                }

                res.completedSession?.let { summary ->
                    sessionRepo.logSession(
                        title = _sessionTitle.value,
                        mode = summary.mode.name.lowercase(),
                        durationMinutes = summary.loggedMinutes,
                        interruptions = summary.interruptions,
                        timezone = settingsRepo.settingsFlow.value.timezone,
                        roadmapId = _linkedRoadmapId.value,
                        topicId = _linkedTopicId.value,
                    )
                }

                if (res.state.isRunning) {
                    TimerForegroundService.startOrUpdate(
                        context,
                        _sessionTitle.value,
                        res.state.remainingSecs,
                        res.state.phase,
                    )
                } else {
                    TimerForegroundService.stopService(context)
                    break
                }
            }
        }
    }

    private fun toConfig(s: AppSettings): TimerConfig {
        val mode = when (s.defaultTimerStyle) {
            "pomodoro" -> TimerMode.POMODORO
            "continuous" -> TimerMode.CONTINUOUS
            else -> TimerMode.FOCUS
        }
        return TimerConfig(
            mode = mode,
            focusDurationSecs = s.focusDurationMins * 60,
            breakDurationSecs = s.breakDurationMins * 60,
            autoStartNextPomodoro = s.autoStartPomodoro,
        )
    }
}

class TimerForegroundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Focus Session"
                val remaining = intent.getIntExtra(EXTRA_REMAINING_SECS, 1500)
                val phase = intent.getStringExtra(EXTRA_PHASE) ?: "FOCUS"
                startForeground(ONGOING_NOTIFICATION_ID, buildOngoingNotification(title, remaining, phase))
            }
            ACTION_PHASE_COMPLETE -> {
                playCompletionChime()
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Session complete"
                val body = intent.getStringExtra(EXTRA_BODY) ?: "Focus phase finished"
                val manager = getSystemService(NotificationManager::class.java)
                val alert = NotificationCompat.Builder(this, CHANNEL_ALERTS)
                    .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true)
                    .build()
                manager.notify(ALERT_NOTIFICATION_ID, alert)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        val ongoing = NotificationChannel(
            CHANNEL_ONGOING,
            "Active Timer",
            NotificationManager.IMPORTANCE_LOW,
        )
        val alerts = NotificationChannel(
            CHANNEL_ALERTS,
            "Timer Alerts",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            enableVibration(true)
        }
        manager.createNotificationChannel(ongoing)
        manager.createNotificationChannel(alerts)
    }

    private fun buildOngoingNotification(title: String, remainingSecs: Int, phase: String): Notification {
        val mins = remainingSecs / 60
        val secs = remainingSecs % 60
        val formatted = "%02d:%02d".format(mins, secs)
        return NotificationCompat.Builder(this, CHANNEL_ONGOING)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("$title ($phase)")
            .setContentText("$formatted remaining")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun playCompletionChime() {
        runCatching {
            val player = MediaPlayer.create(this, R.raw.chime) ?: return
            player.setOnCompletionListener { it.release() }
            player.start()
        }
    }

    companion object {
        const val CHANNEL_ONGOING = "timer-ongoing"
        const val CHANNEL_ALERTS = "timer-alerts"
        private const val ONGOING_NOTIFICATION_ID = 1001
        private const val ALERT_NOTIFICATION_ID = 1002

        const val ACTION_START = "com.studynexus.mobile.timer.START"
        const val ACTION_STOP = "com.studynexus.mobile.timer.STOP"
        const val ACTION_PHASE_COMPLETE = "com.studynexus.mobile.timer.PHASE_COMPLETE"
        const val EXTRA_TITLE = "title"
        const val EXTRA_BODY = "body"
        const val EXTRA_REMAINING_SECS = "remaining_secs"
        const val EXTRA_PHASE = "phase"

        fun startOrUpdate(context: Context, title: String, remainingSecs: Int, phase: TimerPhase) {
            val intent = Intent(context, TimerForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_REMAINING_SECS, remainingSecs)
                putExtra(EXTRA_PHASE, phase.name)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun notifyPhaseComplete(context: Context, title: String, body: String) {
            val intent = Intent(context, TimerForegroundService::class.java).apply {
                action = ACTION_PHASE_COMPLETE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_BODY, body)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopService(context: Context) {
            val intent = Intent(context, TimerForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
