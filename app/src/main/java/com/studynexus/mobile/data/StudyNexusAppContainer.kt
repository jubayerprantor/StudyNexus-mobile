package com.studynexus.mobile.data

import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import com.studynexus.mobile.data.repos.BackupRepository
import com.studynexus.mobile.data.repos.RoadmapRepository
import com.studynexus.mobile.data.repos.SessionRepository
import com.studynexus.mobile.data.repos.SettingsRepository
import com.studynexus.mobile.data.repos.TimetableRepository
import com.studynexus.mobile.data.repos.TodayRepository
import com.studynexus.mobile.sync.AutoBackupManager
import com.studynexus.mobile.sync.GDriveSync
import com.studynexus.mobile.sync.IcsAutoRefreshManager
import com.studynexus.mobile.sync.UpdateNotifier
import com.studynexus.mobile.timer.DailyReminderReceiver
import com.studynexus.mobile.timer.StudyReminderScheduler
import com.studynexus.mobile.timer.TimerController
import com.studynexus.mobile.ui.components.Messages
import com.studynexus.mobile.ui.theme.ThemePackRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/**
 * Process-wide singleton container so Activity recreations (rotation, permission settings return)
 * always bind to the same live `TimerController`, `SessionRepository`, and `SettingsRepository`.
 */
class StudyNexusAppContainer private constructor(appContext: Context) {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val dbHelper = StudyNexusDatabase(appContext)
    val localPrefs = LocalPrefs(appContext)
    val settingsRepo = SettingsRepository(dbHelper)
    val sessionRepo = SessionRepository(dbHelper)
    val todayRepo = TodayRepository(dbHelper)
    val roadmapRepo = RoadmapRepository(dbHelper)
    val timetableRepo = TimetableRepository(dbHelper)
    val backupRepo = BackupRepository(dbHelper, settingsRepo, sessionRepo, todayRepo, roadmapRepo, timetableRepo)
    val themePackRepo = ThemePackRepository(appContext)
    val gDriveSync = GDriveSync(appContext)
    val messages = Messages(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
    val timerController = TimerController(appContext, dbHelper, settingsRepo, sessionRepo)

    init {
        IcsAutoRefreshManager.ensurePeriodicScheduled(appContext)
        UpdateNotifier.schedule(appContext, localPrefs.flow.value.updateNotificationsEnabled)
        appScope.launch(Dispatchers.IO) {
            // Android drops alarms when it force-stops an app, so set them again on every start.
            val prefs = localPrefs.flow.value
            DailyReminderReceiver.schedule(appContext, prefs.dailyReminderTime, prefs.dailyReminderEnabled)
            settingsRepo.settingsFlow.map { it.timezone to it.timeFormat }.distinctUntilChanged().collect {
                StudyReminderScheduler.rescheduleAll(appContext)
            }
        }
        appScope.launch {
            merge(
                sessionRepo.sessionVersion.drop(1),
                todayRepo.todayVersion.drop(1),
                roadmapRepo.roadmapVersion.drop(1),
                timetableRepo.timetableVersion.drop(1),
            ).collect {
                localPrefs.bumpLocalDataRevision()
            }
        }
        appScope.launch(Dispatchers.IO) {
            merge(
                todayRepo.todayVersion.drop(1),
                timetableRepo.timetableVersion.drop(1),
            ).collect {
                StudyReminderScheduler.rescheduleAll(appContext)
            }
        }
        appScope.launch(Dispatchers.Main.immediate) {
            ProcessLifecycleOwner.get().lifecycle.addObserver(
                LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_START -> {
                            appScope.launch(Dispatchers.IO) {
                                IcsAutoRefreshManager.refreshIfDue(appContext, force = false)
                            }
                        }
                        Lifecycle.Event.ON_STOP -> {
                            // Android may close the app from now on.
                            messages.flush()
                            if (localPrefs.getLocalDataRevision() > localPrefs.getLastUploadedRevision()) {
                                AutoBackupManager.scheduleUpload(appContext, isAfterSession = false)
                            }
                        }
                        else -> Unit
                    }
                },
            )
        }
    }

    companion object {
        @Volatile
        private var instance: StudyNexusAppContainer? = null

        fun get(context: Context): StudyNexusAppContainer =
            instance ?: synchronized(this) {
                instance ?: StudyNexusAppContainer(context.applicationContext).also { instance = it }
            }
    }
}
