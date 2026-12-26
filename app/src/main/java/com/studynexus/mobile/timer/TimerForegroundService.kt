package com.studynexus.mobile.timer

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.studynexus.core.timer.SessionLengths
import com.studynexus.core.timer.TimerConfig
import com.studynexus.core.timer.TimerEngine
import com.studynexus.core.timer.TimerMode
import com.studynexus.core.timer.TimerPhase
import com.studynexus.core.timer.TimerState
import com.studynexus.mobile.MainActivity
import com.studynexus.mobile.R
import com.studynexus.mobile.data.AppLogger
import com.studynexus.mobile.data.LocalPrefs
import com.studynexus.mobile.data.StudyNexusAppContainer
import com.studynexus.mobile.data.StudyNexusDatabase
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.SessionRepository
import com.studynexus.mobile.data.repos.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Process-wide timer state holder paired with [TimerForegroundService] and [AlarmManager].
 * Uses `System.currentTimeMillis()` monotonic diffs so Doze or backgrounding never drops time.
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
    val linkedTopicId: StateFlow<String?> = _linkedTopicId.asStateFlow()
    private val _linkedLabel = MutableStateFlow<String?>(null)
    val linkedLabel: StateFlow<String?> = _linkedLabel.asStateFlow()

    data class PendingTopicCompletion(
        val topicId: String,
        val topicTitle: String,
        val loggedMinutes: Int,
    )

    private val _pendingTopicCompletion = MutableStateFlow<PendingTopicCompletion?>(null)
    val pendingTopicCompletion: StateFlow<PendingTopicCompletion?> = _pendingTopicCompletion.asStateFlow()

    fun dismissPendingTopicCompletion() {
        _pendingTopicCompletion.value = null
    }

    private var lastLogged: Pair<String?, Long>? = null

    /**
     * Whether study time may be added to a topic by hand. During a session, or right after one was
     * logged for the topic, that would count it twice.
     */
    fun canAddTime(topicId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val (loggedId, atMs) = lastLogged ?: (null to 0L)
        val justLogged = loggedId == topicId && nowMs - atMs < JUST_LOGGED_MS
        return _timerState.value.phase == TimerPhase.IDLE && !justLogged
    }

    /** Changes the lengths of the next session only. The usual ones are in Settings. */
    fun setSessionLengths(focusMins: Int, breakMins: Int) {
        _timerState.value = TimerEngine.setSessionLengths(_timerState.value, SessionLengths(focusMins * 60, breakMins * 60))
    }

    init {
        loadCheckpointIfAny()
        scope.launch {
            var usualMode = toConfig(settingsRepo.settingsFlow.value).mode
            settingsRepo.settingsFlow.collect { settings ->
                val usual = toConfig(settings)
                val current = _timerState.value
                val isIdle = current.phase == TimerPhase.IDLE
                val mode = if (isIdle && usual.mode != usualMode) usual.mode else current.config.mode
                usualMode = usual.mode
                _timerState.value = TimerEngine.setUsualLengths(
                    current.copy(config = current.config.copy(mode = mode, autoStartNextPomodoro = usual.autoStartNextPomodoro)),
                    SessionLengths(usual.focusDurationSecs, usual.breakDurationSecs),
                )
            }
        }
    }

    fun setSessionTitle(title: String) {
        _sessionTitle.value = title
        val current = _timerState.value
        if (current.phase != TimerPhase.IDLE) {
            TimerForegroundService.refreshNotification(context, title, current, settingsRepo.settingsFlow.value.strictFocus)
        }
    }

    fun selectMode(mode: TimerMode) {
        val current = _timerState.value
        if (current.isRunning || current.phase != TimerPhase.IDLE) return
        val idle = TimerEngine.reset(current)
        _timerState.value = idle.copy(config = idle.config.copy(mode = mode))
    }

    fun focusTopic(
        title: String,
        roadmapId: String?,
        topicId: String?,
        linkedDisplayLabel: String? = null,
        startImmediately: Boolean = false,
    ) {
        _sessionTitle.value = title
        _linkedRoadmapId.value = roadmapId
        _linkedTopicId.value = topicId
        _linkedLabel.value = linkedDisplayLabel
        if (startImmediately && !_timerState.value.isRunning) {
            start()
        } else if (_timerState.value.phase != TimerPhase.IDLE) {
            TimerForegroundService.refreshNotification(context, title, _timerState.value, settingsRepo.settingsFlow.value.strictFocus)
        }
    }

    fun start() {
        _recoveredCrash.value = false
        val next = TimerEngine.start(_timerState.value, System.currentTimeMillis())
        _timerState.value = next
        saveCheckpoint(next)
        StrictFocusBlocker.resetTracking()
        if (settingsRepo.settingsFlow.value.strictFocus) {
            StrictFocusBlocker.enableDndIfGranted(context)
        }
        schedulePhaseAlarm(next)
        TimerForegroundService.startServiceOnce(
            context = context,
            title = _sessionTitle.value,
            state = next,
            strictFocus = settingsRepo.settingsFlow.value.strictFocus,
        )
    }

    fun pause() {
        val res = TimerEngine.pause(_timerState.value, System.currentTimeMillis())
        _timerState.value = res.state
        saveCheckpoint(res.state)
        cancelPhaseAlarm()
        StrictFocusBlocker.dismissOverlay(context)
        StrictFocusBlocker.restoreDnd(context)
        StrictFocusBlocker.resetTracking()
        // Keep paused state visible in notification cleanly without running background ticker/locks.
        TimerForegroundService.refreshNotification(
            context = context,
            title = _sessionTitle.value,
            state = res.state,
            strictFocus = settingsRepo.settingsFlow.value.strictFocus,
        )
    }

    fun skipBreak() {
        val current = _timerState.value
        if (current.phase != TimerPhase.BREAK) return
        val next = current.copy(
            phase = TimerPhase.FOCUS,
            isRunning = current.config.autoStartNextPomodoro,
            phaseTargetSecs = current.config.focusDurationSecs,
            phaseElapsedMs = 0L,
            lastStartedAtMs = if (current.config.autoStartNextPomodoro) System.currentTimeMillis() else null,
        )
        _timerState.value = next
        saveCheckpoint(next)
        if (next.isRunning) {
            schedulePhaseAlarm(next)
            TimerForegroundService.startServiceOnce(
                context = context,
                title = _sessionTitle.value,
                state = next,
                strictFocus = settingsRepo.settingsFlow.value.strictFocus,
            )
        } else {
            cancelPhaseAlarm()
            TimerForegroundService.stopService(context)
        }
    }

    fun addMinutes(minutes: Int) {
        val next = TimerEngine.addMinutes(_timerState.value, minutes)
        _timerState.value = next
        saveCheckpoint(next)
        if (next.isRunning) {
            schedulePhaseAlarm(next)
            TimerForegroundService.refreshNotification(
                context = context,
                title = _sessionTitle.value,
                state = next,
                strictFocus = settingsRepo.settingsFlow.value.strictFocus,
            )
        }
    }

    private fun logCompletedSession(summary: com.studynexus.core.timer.SessionSummary) {
        sessionRepo.logSession(
            title = _sessionTitle.value,
            mode = summary.mode.name.lowercase(),
            durationMinutes = summary.loggedMinutes,
            interruptions = summary.interruptions,
            timezone = settingsRepo.settingsFlow.value.timezone,
            roadmapId = _linkedRoadmapId.value,
            topicId = _linkedTopicId.value,
        )
        val topicId = _linkedTopicId.value
        lastLogged = topicId to System.currentTimeMillis()
        if (summary.loggedMinutes >= 5 && topicId != null) {
            _pendingTopicCompletion.value = PendingTopicCompletion(
                topicId = topicId,
                topicTitle = _sessionTitle.value,
                loggedMinutes = summary.loggedMinutes,
            )
        }
    }

    fun stopAndLog() {
        _recoveredCrash.value = false
        val res = TimerEngine.stopAndLog(_timerState.value, System.currentTimeMillis())
        res.completedSession?.let { logCompletedSession(it) }
        _timerState.value = res.state
        clearCheckpoint()
        cancelPhaseAlarm()
        StrictFocusBlocker.dismissOverlay(context)
        StrictFocusBlocker.restoreDnd(context)
        StrictFocusBlocker.resetTracking()
        TimerForegroundService.stopService(context)
    }

    fun discardWithoutLogging() {
        _recoveredCrash.value = false
        _timerState.value = computeDiscardState(_timerState.value)
        clearCheckpoint()
        cancelPhaseAlarm()
        StrictFocusBlocker.dismissOverlay(context)
        StrictFocusBlocker.restoreDnd(context)
        StrictFocusBlocker.resetTracking()
        TimerForegroundService.stopService(context)
    }

    /**
     * Driven once per second by [TimerForegroundService] while active, or immediately by [TimerPhaseAlarmReceiver].
     */
    fun onStepTick() {
        val current = _timerState.value
        if (!current.isRunning) return

        val res = TimerEngine.advance(current, System.currentTimeMillis())
        val phaseChanged = res.phaseChime != null
        res.completedSession?.let { logCompletedSession(it) }
        _timerState.value = res.state

        if (phaseChanged) {
            val phaseLabel = if (res.phaseChime == TimerPhase.FOCUS) "Focus phase complete" else "Break complete"
            TimerForegroundService.postPhaseAlert(context, _sessionTitle.value, phaseLabel)
            saveCheckpoint(res.state)
            if (res.state.isRunning) {
                schedulePhaseAlarm(res.state)
            } else {
                cancelPhaseAlarm()
            }
            // Refresh ongoing notification cleanly without killing/restarting foreground service.
            if (res.state.isRunning) {
                TimerForegroundService.refreshNotification(
                    context = context,
                    title = _sessionTitle.value,
                    state = res.state,
                    strictFocus = settingsRepo.settingsFlow.value.strictFocus,
                )
            }
        }

        if (res.state.isRunning) {
            if (settingsRepo.settingsFlow.value.strictFocus) {
                StrictFocusBlocker.checkAndEnforceForeground(
                    context = context,
                    sessionTitle = _sessionTitle.value,
                    remainingSecs = res.state.remainingSecs,
                    onForfeit = {
                        if (elapsedFocusSeconds() >= 60L) stopAndLog() else discardWithoutLogging()
                    },
                )
            }
        } else {
            clearCheckpoint()
            cancelPhaseAlarm()
            StrictFocusBlocker.dismissOverlay(context)
            StrictFocusBlocker.restoreDnd(context)
            StrictFocusBlocker.resetTracking()
            TimerForegroundService.stopService(context)
        }
    }

    fun elapsedFocusSeconds(nowMs: Long = System.currentTimeMillis()): Long =
        computeElapsedFocusSeconds(_timerState.value, nowMs)

    private fun schedulePhaseAlarm(state: TimerState) {
        if (!state.isRunning || state.config.mode == TimerMode.CONTINUOUS) {
            cancelPhaseAlarm()
            return
        }
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val triggerAt = System.currentTimeMillis() + (state.remainingSecs.coerceAtLeast(1) * 1000L)
        val pi = phaseAlarmPendingIntent()
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.canScheduleExactAlarms() else true
        if (canExact) {
            runCatching { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi) }
                .onFailure { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi) }
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }

    private fun cancelPhaseAlarm() {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        am.cancel(phaseAlarmPendingIntent())
    }

    private fun phaseAlarmPendingIntent(): PendingIntent {
        val intent = Intent(context, TimerPhaseAlarmReceiver::class.java)
        return PendingIntent.getBroadcast(
            context,
            ALARM_REQ_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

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
                        isRunning = false,
                        phaseTargetSecs = c.getInt(5),
                        phaseElapsedMs = c.getLong(6),
                        sessionFocusMs = c.getLong(7),
                        interruptions = c.getInt(8),
                        lastStartedAtMs = null,
                        // The session may have had its own lengths, so remember the usual ones.
                        usualLengths = toConfig(settingsRepo.settingsFlow.value)
                            .let { SessionLengths(it.focusDurationSecs, it.breakDurationSecs) }
                            .takeIf { it != SessionLengths(cfg.focusDurationSecs, cfg.breakDurationSecs) },
                    )
                    _sessionTitle.value = c.getString(9)
                    _linkedRoadmapId.value = c.getString(10)
                    _linkedTopicId.value = c.getString(11)
                    _linkedLabel.value = c.getString(9).takeIf { !c.isNull(11) }
                    _recoveredCrash.value = true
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

    companion object {
        private const val ALARM_REQ_CODE = 2001
        private const val JUST_LOGGED_MS = 5 * 60_000L

        internal fun computeElapsedFocusSeconds(state: TimerState, nowMs: Long): Long {
            val effective = if (state.isRunning) {
                TimerEngine.advance(state, nowMs).state
            } else {
                state
            }
            return effective.sessionFocusMs / 1000L
        }

        internal fun computeDiscardState(state: TimerState): TimerState = TimerEngine.reset(state)
    }
}

class TimerForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tickerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = StudyNexusAppContainer.get(applicationContext)
        val controller = container.timerController
        when (intent?.action) {
            ACTION_START -> {
                val state = controller.timerState.value
                val title = controller.sessionTitle.value
                val strict = container.settingsRepo.settingsFlow.value.strictFocus
                startForeground(ONGOING_NOTIFICATION_ID, buildOngoingNotification(this, title, state, strict))
                ensureServiceTicker(controller)
            }
            ACTION_PAUSE -> {
                if (!container.settingsRepo.settingsFlow.value.strictFocus) {
                    controller.pause()
                    tickerJob?.cancel()
                }
            }
            ACTION_RESUME -> {
                controller.start()
                ensureServiceTicker(controller)
            }
            ACTION_STOP_AND_LOG -> {
                if (!container.settingsRepo.settingsFlow.value.strictFocus) {
                    tickerJob?.cancel()
                    controller.stopAndLog()
                }
            }
            ACTION_STOP -> {
                tickerJob?.cancel()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun ensureServiceTicker(controller: TimerController) {
        if (tickerJob?.isActive == true) return
        tickerJob = serviceScope.launch {
            while (controller.timerState.value.isRunning) {
                delay(1000L)
                controller.onStepTick()
            }
        }
    }

    override fun onDestroy() {
        tickerJob?.cancel()
        serviceScope.cancel()
        StrictFocusBlocker.dismissOverlay(this, immediate = true)
        StrictFocusBlocker.restoreDnd(this)
        StrictFocusBlocker.resetTracking()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ONGOING = "timer-ongoing"
        const val CHANNEL_ALERTS = "timer-alerts"
        private const val ONGOING_NOTIFICATION_ID = 1001
        private const val ALERT_NOTIFICATION_ID = 1002

        const val ACTION_START = "com.studynexus.mobile.timer.START"
        const val ACTION_PAUSE = "com.studynexus.mobile.timer.PAUSE"
        const val ACTION_RESUME = "com.studynexus.mobile.timer.RESUME"
        const val ACTION_STOP_AND_LOG = "com.studynexus.mobile.timer.STOP_AND_LOG"
        const val ACTION_STOP = "com.studynexus.mobile.timer.STOP"

        fun startServiceOnce(context: Context, title: String, state: TimerState, strictFocus: Boolean) {
            ensureChannels(context)
            val intent = Intent(context, TimerForegroundService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            // Immediately refresh notification state if service is already running
            refreshNotification(context, title, state, strictFocus)
        }

        fun refreshNotification(context: Context, title: String, state: TimerState, strictFocus: Boolean) {
            if (state.phase == TimerPhase.IDLE) return
            ensureChannels(context)
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.notify(ONGOING_NOTIFICATION_ID, buildOngoingNotification(context, title, state, strictFocus))
        }

        fun postPhaseAlert(context: Context, title: String, body: String) {
            ensureChannels(context)
            val localPrefs = LocalPrefs(context).flow.value
            if (localPrefs.chimeEnabled) {
                runCatching {
                    val player = MediaPlayer.create(context.applicationContext, R.raw.chime)
                    player?.setOnCompletionListener { it.release() }
                    player?.start()
                }
            }
            if (localPrefs.vibrateEnabled) {
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val vm = context.getSystemService(VibratorManager::class.java)
                        vm?.defaultVibrator?.vibrate(VibrationEffect.createOneShot(300L, VibrationEffect.DEFAULT_AMPLITUDE))
                    } else {
                        @Suppress("DEPRECATION")
                        val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            v?.vibrate(VibrationEffect.createOneShot(300L, VibrationEffect.DEFAULT_AMPLITUDE))
                        } else {
                            @Suppress("DEPRECATION")
                            v?.vibrate(300L)
                        }
                    }
                }
            }
            AppLogger.info(context, "Timer", "Phase alert fired")
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            val openIntent = PendingIntent.getActivity(
                context,
                100,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val alert = NotificationCompat.Builder(context, CHANNEL_ALERTS)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title)
                .setContentText(body)
                .setContentIntent(openIntent)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
            nm.notify(ALERT_NOTIFICATION_ID, alert)
        }

        fun stopService(context: Context) {
            val intent = Intent(context, TimerForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }

        private fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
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

        private fun buildOngoingNotification(
            context: Context,
            title: String,
            state: TimerState,
            strictFocus: Boolean,
        ): Notification {
            val openIntent = PendingIntent.getActivity(
                context,
                101,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val phaseLabel = when {
                !state.isRunning -> "PAUSED"
                state.phase == TimerPhase.BREAK -> "BREAK"
                state.config.mode == TimerMode.CONTINUOUS -> "CONTINUOUS"
                else -> "FOCUS"
            }

            val builder = NotificationCompat.Builder(context, CHANNEL_ONGOING)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("$title ($phaseLabel)")
                .setContentIntent(openIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)

            val now = System.currentTimeMillis()
            if (state.isRunning) {
                builder.setShowWhen(true)
                builder.setUsesChronometer(true)
                if (state.config.mode == TimerMode.CONTINUOUS) {
                    builder.setChronometerCountDown(false)
                    builder.setWhen(now - state.phaseElapsedMs)
                } else {
                    builder.setChronometerCountDown(true)
                    builder.setWhen(now + state.remainingSecs * 1000L)
                }
            } else {
                val formatted = com.studynexus.mobile.ui.components.TimeFormatter.formatClock(state.remainingSecs)
                builder.setUsesChronometer(false)
                builder.setShowWhen(false)
                builder.setContentText("$formatted paused")
            }

            if (!strictFocus) {
                val toggleAction = if (state.isRunning) ACTION_PAUSE else ACTION_RESUME
                val toggleLabel = if (state.isRunning) "Pause" else "Resume"
                val togglePi = PendingIntent.getService(
                    context,
                    102,
                    Intent(context, TimerForegroundService::class.java).apply { action = toggleAction },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val stopPi = PendingIntent.getService(
                    context,
                    103,
                    Intent(context, TimerForegroundService::class.java).apply { action = ACTION_STOP_AND_LOG },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                builder.addAction(0, toggleLabel, togglePi)
                builder.addAction(0, "Stop", stopPi)
            }

            return builder.build()
        }
    }
}
