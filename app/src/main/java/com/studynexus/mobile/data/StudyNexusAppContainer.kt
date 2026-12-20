package com.studynexus.mobile.data

import android.content.Context
import com.studynexus.mobile.data.repos.BackupRepository
import com.studynexus.mobile.data.repos.RoadmapRepository
import com.studynexus.mobile.data.repos.SessionRepository
import com.studynexus.mobile.data.repos.SettingsRepository
import com.studynexus.mobile.data.repos.TimetableRepository
import com.studynexus.mobile.data.repos.TodayRepository
import com.studynexus.mobile.sync.GDriveSync
import com.studynexus.mobile.timer.TimerController
import com.studynexus.mobile.ui.theme.ThemePackRepository

/**
 * Process-wide singleton container so Activity recreations (rotation, permission settings return)
 * always bind to the same live `TimerController`, `SessionRepository`, and `SettingsRepository`.
 */
class StudyNexusAppContainer private constructor(appContext: Context) {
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
    val timerController = TimerController(appContext, dbHelper, settingsRepo, sessionRepo)

    companion object {
        @Volatile
        private var instance: StudyNexusAppContainer? = null

        fun get(context: Context): StudyNexusAppContainer =
            instance ?: synchronized(this) {
                instance ?: StudyNexusAppContainer(context.applicationContext).also { instance = it }
            }
    }
}
