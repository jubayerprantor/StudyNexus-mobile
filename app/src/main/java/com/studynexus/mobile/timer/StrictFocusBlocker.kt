package com.studynexus.mobile.timer

import com.studynexus.mobile.data.StudyNexusAppContainer
import com.studynexus.mobile.R
import androidx.core.content.res.ResourcesCompat
import androidx.compose.ui.graphics.toArgb
import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.studynexus.mobile.MainActivity

/**
 * Deep Focus OS-level enforcement (Tier 2):
 * 1. Silences other app notifications via Do Not Disturb (`ACCESS_NOTIFICATION_POLICY`) and restores on stop.
 * 2. Short-circuits when the screen is off (`!PowerManager.isInteractive`) or locked (`KeyguardManager.isKeyguardLocked`).
 * 3. Uses a 30s rolling `UsageEvents` resumed-class tracker + active package cache so switching or
 *    unlocking straight into a blocked app is reliably caught.
 */
object StrictFocusBlocker {
    private var previousInterruptionFilter: Int? = null
    private var overlayView: View? = null
    private var overlayTitleView: TextView? = null
    private var overlayTimerView: TextView? = null
    private var lastKnownForegroundPkg: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val allowedPackages = setOf(
        com.studynexus.mobile.BuildConfig.APPLICATION_ID,
        "com.android.systemui",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.android.incallui",
        "com.samsung.android.incallui",
        "com.android.phone",
    )

    fun hasDndPermission(context: Context): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        return nm.isNotificationPolicyAccessGranted
    }

    fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun hasOverlayPermission(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun hasDeepFocusPermissions(context: Context): Boolean =
        hasUsageStatsPermission(context) && hasOverlayPermission(context)

    fun openDndSettings(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    fun openUsageAccessSettings(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    fun openOverlaySettings(context: Context) {
        context.startActivity(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    fun enableDndIfGranted(context: Context) {
        if (!hasDndPermission(context)) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (previousInterruptionFilter == null) {
            previousInterruptionFilter = nm.currentInterruptionFilter
        }
        runCatching { nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE) }
    }

    fun restoreDnd(context: Context) {
        val prev = previousInterruptionFilter ?: return
        previousInterruptionFilter = null
        if (!hasDndPermission(context)) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching { nm.setInterruptionFilter(prev) }
    }

    fun resetTracking() {
        lastKnownForegroundPkg = null
    }

    fun checkAndEnforceForeground(
        context: Context,
        sessionTitle: String,
        remainingSecs: Int,
        onForfeit: () -> Unit,
    ) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val kg = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (pm != null && !pm.isInteractive) {
            dismissOverlay(context)
            return
        }
        if (kg != null && kg.isKeyguardLocked) {
            dismissOverlay(context)
            return
        }
        if (!hasUsageStatsPermission(context) || !hasOverlayPermission(context)) return

        val fg = queryForegroundPackage(context) ?: return
        if (fg in allowedPackages || fg.contains("launcher", ignoreCase = true)) {
            dismissOverlay(context)
        } else {
            showOrUpdateOverlay(context, sessionTitle, remainingSecs, onForfeit)
        }
    }

    private fun queryForegroundPackage(context: Context): String? {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return lastKnownForegroundPkg
        val end = System.currentTimeMillis()
        val start = end - 30_000L
        val events = usm.queryEvents(start, end)
        val event = UsageEvents.Event()
        val resumedByPkg = mutableMapOf<String, MutableSet<String>>()
        var latestResumed: String? = null

        if (events != null) {
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                val cls = event.className ?: ""
                @Suppress("DEPRECATION")
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED,
                    UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                        resumedByPkg.getOrPut(pkg) { mutableSetOf() }.add(cls)
                        latestResumed = pkg
                    }
                    UsageEvents.Event.ACTIVITY_PAUSED,
                    UsageEvents.Event.ACTIVITY_STOPPED,
                    UsageEvents.Event.MOVE_TO_BACKGROUND -> {
                        val set = resumedByPkg[pkg]
                        set?.remove(cls)
                        if (set.isNullOrEmpty()) {
                            resumedByPkg.remove(pkg)
                            if (latestResumed == pkg) latestResumed = null
                        }
                    }
                }
            }
        }

        val resolved = latestResumed
            ?: resumedByPkg.keys.lastOrNull()
            ?: lastKnownForegroundPkg
            ?: queryBestStatsFallback(usm, end)

        if (resolved != null) {
            lastKnownForegroundPkg = resolved
        }
        return resolved
    }

    private fun queryBestStatsFallback(usm: UsageStatsManager, endMs: Long): String? {
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, endMs - 120_000L, endMs) ?: return null
        return stats.maxByOrNull { it.lastTimeUsed }?.packageName
    }

    private fun showOrUpdateOverlay(
        context: Context,
        sessionTitle: String,
        remainingSecs: Int,
        onForfeit: () -> Unit,
    ) {
        mainHandler.post {
            val timeText = "${com.studynexus.mobile.ui.components.TimeFormatter.formatClock(remainingSecs)} left"
            if (overlayView != null) {
                overlayTitleView?.text = sessionTitle
                overlayTimerView?.text = timeText
                return@post
            }

            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post
            val container = StudyNexusAppContainer.get(context)
            val tokens = container.themePackRepo.resolveTokens(container.themePackRepo.activeIdFlow.value)
            val textFont = ResourcesCompat.getFont(context, R.font.inter_400)
            val density = context.resources.displayMetrics.density
            fun dp(v: Int) = (v * density).toInt()

            val root = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundColor(tokens.canvasBg.copy(alpha = 0.96f).toArgb())
                setPadding(dp(28), dp(28), dp(28), dp(28))
            }

            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(24), dp(28), dp(24), dp(24))
                background = GradientDrawable().apply {
                    setColor(tokens.surface.toArgb())
                    cornerRadius = dp(8).toFloat()
                    setStroke(dp(1), tokens.border.toArgb())
                }
            }

            val eyebrow = TextView(context).apply {
                text = "Strict focus is on"
                textSize = 13f
                typeface = textFont
                setTextColor(tokens.textSecondary.toArgb())
            }
            val title = TextView(context).apply {
                text = sessionTitle
                textSize = 18f
                typeface = ResourcesCompat.getFont(context, R.font.inter_600)
                setTextColor(tokens.textPrimary.toArgb())
                setPadding(0, dp(10), 0, dp(4))
            }
            val timer = TextView(context).apply {
                text = timeText
                textSize = 34f
                typeface = ResourcesCompat.getFont(context, R.font.jetbrains_mono_600)
                setTextColor(tokens.textPrimary.toArgb())
                setPadding(0, 0, 0, dp(20))
            }
            overlayTitleView = title
            overlayTimerView = timer

            val returnBtn = Button(context).apply {
                text = "Return to StudyNexus"
                isAllCaps = false
                typeface = textFont
                setTextColor(tokens.accentInk.toArgb())
                background = GradientDrawable().apply {
                    setColor(tokens.accent.toArgb())
                    cornerRadius = dp(6).toFloat()
                }
                setPadding(dp(18), dp(12), dp(18), dp(12))
                setOnClickListener {
                    dismissOverlay(context)
                    val launch = Intent(context, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    context.startActivity(launch)
                }
            }

            val forfeitBtn = Button(context).apply {
                text = "Hold 3s to end the session"
                isAllCaps = false
                typeface = textFont
                setTextColor(tokens.danger.toArgb())
                setBackgroundColor(0x00000000)
                setPadding(dp(16), dp(14), dp(16), dp(8))
                var holdRunnable: Runnable? = null
                setOnTouchListener { v, ev ->
                    when (ev.action) {
                        MotionEvent.ACTION_DOWN -> {
                            text = "Keep holding…"
                            holdRunnable = Runnable {
                                dismissOverlay(context)
                                onForfeit()
                            }
                            mainHandler.postDelayed(holdRunnable!!, 3000L)
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            holdRunnable?.let { mainHandler.removeCallbacks(it) }
                            text = "Hold 3s to end the session"
                            v.performClick()
                            true
                        }
                        else -> false
                    }
                }
            }

            card.addView(eyebrow)
            card.addView(title)
            card.addView(timer)
            card.addView(returnBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            card.addView(forfeitBtn)
            root.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            )
            runCatching {
                wm.addView(root, params)
                overlayView = root
            }
        }
    }

    fun dismissOverlay(context: Context, immediate: Boolean = false) {
        val cleanup = {
            val view = overlayView
            if (view != null) {
                overlayView = null
                overlayTitleView = null
                overlayTimerView = null
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                if (wm != null) {
                    runCatching {
                        if (immediate) wm.removeViewImmediate(view) else wm.removeView(view)
                    }
                }
            }
        }
        if (immediate && Looper.myLooper() == Looper.getMainLooper()) {
            cleanup()
        } else {
            mainHandler.post(cleanup)
        }
    }
}
