package com.studynexus.mobile.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.studynexus.mobile.data.StudyNexusAppContainer

/**
 * Fires when an active countdown phase reaches its exact target time while in Doze mode.
 * Advances `TimerController` monotonically on the main thread so phase-end chimes,
 * Pomodoro transitions, and notifications trigger immediately without waiting for screen unlock.
 */
class TimerPhaseAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val controller = StudyNexusAppContainer.get(context.applicationContext).timerController
        controller.onStepTick()
    }
}
