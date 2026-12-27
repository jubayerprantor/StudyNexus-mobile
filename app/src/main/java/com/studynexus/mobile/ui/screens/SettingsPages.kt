package com.studynexus.mobile.ui.screens

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.PaddingValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.studynexus.core.streak.StreakEngine
import com.studynexus.core.streak.StreakPolicyMode
import com.studynexus.mobile.BuildConfig
import com.studynexus.mobile.data.LocalPrefs
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.SettingsRepository
import com.studynexus.mobile.data.userMessage
import com.studynexus.mobile.sync.UpdateCheckResult
import com.studynexus.mobile.sync.UpdateChecker
import com.studynexus.mobile.sync.UpdateNotifier
import com.studynexus.mobile.timer.DailyReminderReceiver
import com.studynexus.mobile.timer.StrictFocusBlocker
import com.studynexus.mobile.timer.StudyReminderScheduler
import com.studynexus.mobile.ui.components.ChoiceSetting
import com.studynexus.mobile.ui.components.LocalMessages
import com.studynexus.mobile.ui.components.Message
import com.studynexus.mobile.ui.components.NumberSetting
import com.studynexus.mobile.ui.components.SectionHeading
import com.studynexus.mobile.ui.components.SettingDialog
import com.studynexus.mobile.ui.components.SettingRow
import com.studynexus.mobile.ui.components.SmartTimeField
import com.studynexus.mobile.ui.components.StudyNexusInput
import com.studynexus.mobile.ui.components.StudyNexusOptionChip
import com.studynexus.mobile.ui.components.SwitchSetting
import com.studynexus.mobile.ui.components.TextSetting
import com.studynexus.mobile.ui.components.TimeFormatter
import com.studynexus.core.schedule.formatDay
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.ThemePackRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

private const val PHONE_CODE = "https://github.com/jubayerprantor/StudyNexus-mobile"
private const val DESKTOP_CODE = "https://github.com/jubayerprantor/StudyNexus"

internal fun openLink(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

/** A heading with its settings below it. */
@Composable
internal fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SectionHeading(title, modifier = Modifier.padding(bottom = 4.dp))
        content()
    }
}

@Composable
internal fun SettingsNote(text: String, color: Color = LocalStudyNexusTokens.current.textSecondary) {
    Text(text, fontSize = 13.sp, color = color, modifier = Modifier.padding(vertical = 8.dp))
}

@Composable
internal fun PlainButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = LocalStudyNexusTokens.current.textPrimary,
    onClick: () -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        border = BorderStroke(HairlineBorder, if (color == tokens.danger) color else tokens.borderStrong),
        shape = RoundedCornerShape(6.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
        modifier = modifier.heightIn(min = 44.dp),
    ) {
        Text(text, color = if (enabled) color else tokens.textMuted, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun GeneralSettings(settings: AppSettings, save: ((AppSettings) -> AppSettings) -> Unit, localPrefs: LocalPrefs) {
    val context = LocalContext.current
    SettingsGroup("Profile") {
        TextSetting("Name", settings.name) { name -> save { it.copy(name = name) } }
        TextSetting("Nickname", settings.nickname, placeholder = "Used in the greeting") { nickname -> save { it.copy(nickname = nickname) } }
    }
    SettingsGroup("Time and goals") {
        TimezoneSetting(settings.timezone) { zone -> save { it.copy(timezone = StreakEngine.validateTimezone(zone)) } }
        ChoiceSetting("Clock format", listOf("12h" to "12-hour", "24h" to "24-hour"), settings.timeFormat) { format ->
            save { it.copy(timeFormat = format) }
        }
        NumberSetting("Daily goal", settings.dailyGoalMinutes, "min", 1..1440) { minutes -> save { it.copy(dailyGoalMinutes = minutes) } }
        NumberSetting("Yearly goal", settings.yearlyGoalHours, "h", 1..8760) { hours -> save { it.copy(yearlyGoalHours = hours) } }
        ChoiceSetting(
            "Clear finished tasks",
            listOf("next_day" to "Next day", "after_7_days" to "After 7 days", "never" to "Never"),
            settings.completedTaskRetention,
        ) { choice -> save { it.copy(completedTaskRetention = choice) } }
    }
    SettingsGroup("Daily quote") {
        SwitchSetting("Show a quote on Today", settings.showQuote) { on -> save { it.copy(showQuote = on) } }
        if (settings.showQuote) {
            TextSetting("Your own quote", settings.customQuoteText, "Leave empty for the app's quotes", singleLine = false) { text ->
                save { it.copy(customQuoteText = text) }
            }
            if (!settings.customQuoteText.isNullOrBlank()) {
                TextSetting("Author", settings.customQuoteAuthor) { author -> save { it.copy(customQuoteAuthor = author) } }
            }
        }
    }
    AboutSettings(localPrefs)
    SettingsGroup("Your data") {
        SettingsNote("Your study data stays on this phone. No account and no tracking.")
        SettingRow("Privacy", "Read") { openLink(context, "$PHONE_CODE/blob/main/docs/SYNC_AND_PRIVACY.md") }
        SettingRow("License", "GPL-3.0") { openLink(context, "$PHONE_CODE/blob/main/LICENSE") }
    }
    SettingsGroup("Links") {
        SettingRow("Website", "studynexus.app") { openLink(context, "https://www.studynexus.app/") }
        SettingRow("Discord", "Join") { openLink(context, "https://discord.gg/7aNbtjsSSM") }
        SettingRow("Report a problem", "GitHub") { openLink(context, "$PHONE_CODE/issues") }
        SettingRow("Phone source code", "GitHub") { openLink(context, PHONE_CODE) }
        SettingRow("Desktop source code", "GitHub") { openLink(context, DESKTOP_CODE) }
    }
}

@Composable
private fun AboutSettings(localPrefs: LocalPrefs) {
    val context = LocalContext.current
    val tokens = LocalStudyNexusTokens.current
    val scope = rememberCoroutineScope()
    val prefs by localPrefs.flow.collectAsState()
    var isChecking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Result<UpdateCheckResult>?>(null) }
    val update = result?.getOrNull()?.takeIf { it.hasUpdate }
    SettingsGroup("About") {
        SettingRow("StudyNexus for Android", BuildConfig.VERSION_NAME)
        SettingRow(
            "Updates",
            when {
                isChecking -> "Checking…"
                update != null -> "${update.latestTag.removePrefix("v")} is out"
                result?.isSuccess == true -> "You're up to date"
                result != null -> "Couldn't check"
                else -> "Not checked yet"
            },
            valueColor = if (update != null) tokens.accent else tokens.textSecondary,
        )
        result?.exceptionOrNull()?.let { SettingsNote(it.userMessage(), tokens.textMuted) }
        SwitchSetting("Tell me about new versions", prefs.updateNotificationsEnabled) { on ->
            localPrefs.update { it.copy(updateNotificationsEnabled = on) }
            UpdateNotifier.schedule(context, on)
        }
        Spacer(modifier = Modifier.height(12.dp))
        PlainButton(
            if (update != null) "Open the download page" else "Check for updates",
            enabled = !isChecking,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (update != null) {
                openLink(context, update.releaseUrl)
            } else {
                isChecking = true
                scope.launch {
                    result = runCatching { UpdateChecker.checkLatest() }
                    isChecking = false
                }
            }
        }
    }
}

@Composable
private fun TimezoneSetting(timezone: String, onSelect: (String) -> Unit) {
    val tokens = LocalStudyNexusTokens.current
    var isOpen by rememberSaveable { mutableStateOf(false) }
    SettingRow("Timezone", timezone) { isOpen = true }
    if (!isOpen) return
    var search by rememberSaveable { mutableStateOf("") }
    val phoneZone = remember { ZoneId.systemDefault().id }
    val zones = remember(search) {
        val words = search.trim().replace(' ', '_')
        ZoneId.getAvailableZoneIds().filter { it.contains(words, ignoreCase = true) && it != phoneZone }.sorted()
    }
    fun pick(zone: String) {
        isOpen = false
        onSelect(zone)
    }
    SettingDialog(title = "Timezone", onDismiss = { isOpen = false }) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StudyNexusInput(value = search, onValueChange = { search = it }, placeholder = "Search a city")
            LazyColumn(modifier = Modifier.heightIn(max = 280.dp)) {
                if (search.isBlank()) item { SettingRow(phoneZone, "This phone's", valueColor = tokens.accent) { pick(phoneZone) } }
                items(zones, key = { it }) { zone -> SettingRow(zone) { pick(zone) } }
            }
        }
    }
}

/** Runs [onResume] when the user comes back, for example from Android's settings. */
@Composable
private fun OnResume(onResume: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) onResume() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

@Composable
internal fun FocusSettings(settings: AppSettings, save: ((AppSettings) -> AppSettings) -> Unit, localPrefs: LocalPrefs) {
    val context = LocalContext.current
    val tokens = LocalStudyNexusTokens.current
    val scope = rememberCoroutineScope()
    val prefs by localPrefs.flow.collectAsState()
    fun planReminders() {
        scope.launch(Dispatchers.IO) { StudyReminderScheduler.rescheduleAll(context) }
    }

    SettingsGroup("Timer") {
        NumberSetting("Focus", settings.focusDurationMins, "min", 1..360) { minutes -> save { it.copy(focusDurationMins = minutes) } }
        NumberSetting("Break", settings.breakDurationMins, "min", 1..120) { minutes -> save { it.copy(breakDurationMins = minutes) } }
        NumberSetting("The + button adds", settings.timerIncrementMins, "min", 1..120) { minutes -> save { it.copy(timerIncrementMins = minutes) } }
        ChoiceSetting(
            "Timer style",
            listOf("focus" to "Focus", "pomodoro" to "Pomodoro", "continuous" to "Continuous"),
            settings.defaultTimerStyle,
        ) { style -> save { it.copy(defaultTimerStyle = style) } }
        SwitchSetting("Start the next focus round when a break ends", settings.autoStartPomodoro) { on -> save { it.copy(autoStartPomodoro = on) } }
        SwitchSetting("Play a sound when a round ends", prefs.chimeEnabled) { on -> localPrefs.update { it.copy(chimeEnabled = on) } }
        SwitchSetting("Vibrate when a round ends", prefs.vibrateEnabled) { on -> localPrefs.update { it.copy(vibrateEnabled = on) } }
    }

    SettingsGroup("Strict focus") {
        SwitchSetting("Block other apps and mute alerts", settings.strictFocus) { on -> save { it.copy(strictFocus = on) } }
        if (settings.strictFocus) {
            var checks by remember { mutableStateOf(0) }
            OnResume { checks++ }
            val access = remember(checks) {
                listOf(
                    Triple("Do Not Disturb, to mute alerts", StrictFocusBlocker.hasDndPermission(context)) { StrictFocusBlocker.openDndSettings(context) },
                    Triple("Usage access, to notice other apps", StrictFocusBlocker.hasUsageStatsPermission(context)) {
                        StrictFocusBlocker.openUsageAccessSettings(context)
                    },
                    Triple("Display over other apps, to cover them", StrictFocusBlocker.hasOverlayPermission(context)) {
                        StrictFocusBlocker.openOverlaySettings(context)
                    },
                )
            }
            access.forEach { (label, isAllowed, open) ->
                SettingRow(label, if (isAllowed) "Allowed" else "Allow", if (isAllowed) tokens.textSecondary else tokens.amber, onClick = open)
            }
        }
    }

    SettingsGroup("Reminders") {
        var isAllowed by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
        OnResume {
            val isNowAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
            if (isNowAllowed && !isAllowed) planReminders()
            isAllowed = isNowAllowed
        }
        SettingRow("Notifications", if (isAllowed) "Allowed" else "Off. Tap to allow", if (isAllowed) tokens.textSecondary else tokens.amber) {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            runCatching { context.startActivity(intent) }
        }
        ChoiceSetting(
            "Before classes and events",
            listOf(0 to "Off", 5 to "5 min", 10 to "10 min", 15 to "15 min"),
            prefs.classReminderMins,
        ) { minutes ->
            localPrefs.update { it.copy(classReminderMins = minutes) }
            planReminders()
        }
        SwitchSetting("Tasks and study blocks", prefs.taskRemindersEnabled) { on ->
            localPrefs.update { it.copy(taskRemindersEnabled = on) }
            planReminders()
        }
        SwitchSetting("When today's minimum isn't met", prefs.dailyReminderEnabled) { on ->
            localPrefs.update { it.copy(dailyReminderEnabled = on) }
            DailyReminderReceiver.schedule(context, prefs.dailyReminderTime, on)
        }
        if (prefs.dailyReminderEnabled) {
            TimeSetting("Remind me at", prefs.dailyReminderTime, settings.timeFormat) { time ->
                localPrefs.update { it.copy(dailyReminderTime = time) }
                DailyReminderReceiver.schedule(context, time, true)
            }
        }
    }
}

@Composable
private fun TimeSetting(label: String, time: String, timeFormat: String, onSave: (String) -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    SettingRow(label, TimeFormatter.formatTime(time, timeFormat)) { isOpen = true }
    if (!isOpen) return
    var draft by rememberSaveable { mutableStateOf(time) }
    var isPm by rememberSaveable { mutableStateOf(TimeFormatter.inferMeridiemPm(time) ?: true) }
    val parsed = TimeFormatter.parseSmartTime(draft, timeFormat, forcePm = if (timeFormat == "12h") isPm else null)
    SettingDialog(
        title = label,
        onDismiss = { isOpen = false },
        canSave = parsed != null,
        onSave = {
            isOpen = false
            parsed?.let(onSave)
        },
    ) {
        SmartTimeField(rawText = draft, onRawTextChange = { draft = it }, isPm = isPm, onIsPmChange = { isPm = it }, timeFormat = timeFormat)
    }
}

@Composable
internal fun LookSettings(themePackRepo: ThemePackRepository) {
    val context = LocalContext.current
    val tokens = LocalStudyNexusTokens.current
    val messages = LocalMessages.current
    val scope = rememberCoroutineScope()
    val packs by themePackRepo.installedPacks.collectAsState()
    val activeId by themePackRepo.activeIdFlow.collectAsState()

    val addTheme = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("The file couldn't be read.")
                    themePackRepo.installPack(raw, uri.lastPathSegment)
                }
            }.onSuccess { messages.show(Message("Now using “${it.name}”")) }
                .onFailure { messages.show(Message("The theme wasn't added. ${it.userMessage()}")) }
        }
    }
    val saveTemplate = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { writeText(context, uri, THEME_TEMPLATE) } }
                .onSuccess { messages.show(Message("Template saved")) }
                .onFailure { messages.show(Message("The template wasn't saved. ${it.userMessage()}")) }
        }
    }

    listOf("Dark theme" to false, "Light theme" to true).forEach { (title, isLight) ->
        val builtIn = if (isLight) "light" to "Warm Alabaster" else "dark" to "Warm Carbon"
        SettingsGroup(title) {
            (listOf(builtIn) + packs.filter { (it.base == "light") == isLight }.map { it.id to it.name }).forEach { (id, name) ->
                SettingRow(name, if (id == activeId) "In use" else "", valueColor = tokens.accent) { themePackRepo.setActiveTheme(id) }
            }
        }
    }
    SettingsGroup("Your own themes") {
        packs.forEach { pack -> SettingRow(pack.name, "Remove", valueColor = tokens.danger) { themePackRepo.deletePack(pack.id) } }
        SettingsNote("Add an .sntheme file, or save the template and change its colors.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            PlainButton("Add a theme", Modifier.weight(1f)) { addTheme.launch(arrayOf("application/json", "*/*")) }
            PlainButton("Save template", Modifier.weight(1f)) { saveTemplate.launch("template.sntheme") }
        }
    }
}

/** Replaces the whole file the user picked. */
internal fun writeText(context: Context, uri: Uri, text: String) {
    (context.contentResolver.openOutputStream(uri, "wt") ?: error("The file couldn't be opened.")).use { it.write(text.toByteArray(Charsets.UTF_8)) }
}

private val THEME_TEMPLATE = """
    {
      "id": "custom-carbon",
      "name": "Custom Carbon",
      "base": "dark",
      "colors": {
        "--canvas-bg": "#161615",
        "--surface": "#232321",
        "--surface-hover": "#2B2B28",
        "--surface-active": "#30302C",
        "--border-subtle": "#33332F",
        "--border-strong": "#474741",
        "--text-primary": "#ECEAE4",
        "--text-secondary": "#BBB8AE",
        "--text-muted": "#9E9B91",
        "--accent": "#DF7443",
        "--accent-ink": "#161615",
        "--topbar-bg": "#060607"
      }
    }
""".trimIndent()

@Composable
internal fun StreakSettings(settings: AppSettings, settingsRepo: SettingsRepository, localPrefs: LocalPrefs) {
    val tokens = LocalStudyNexusTokens.current
    val messages = LocalMessages.current
    val scope = rememberCoroutineScope()
    val prefs by localPrefs.flow.collectAsState()
    var changes by remember { mutableStateOf(0) }
    val history = remember(settings, changes) { settingsRepo.listStreakPolicyHistory() }
    val today = remember(settings.timezone) { LocalDate.now(runCatching { ZoneId.of(settings.timezone) }.getOrDefault(ZoneId.of("UTC"))) }
    val rules = history.mapNotNull { it.toRule() }
    val pending = rules.filter { it.effectiveFrom.isAfter(today) }.maxByOrNull { it.effectiveFrom }
    val saved = pending ?: StreakEngine.ruleForDate(today, rules)
    var mode by remember(saved) { mutableStateOf(saved.mode) }
    var minutesText by remember(saved) { mutableStateOf(saved.requiredMinutes.toString()) }
    var restDays by remember(saved) { mutableStateOf(saved.restWeekdays) }
    val minutes = minutesText.toIntOrNull()?.takeIf { it in StreakEngine.MIN_DAILY_MINUTES_FLOOR..1440 }
    val isChanged = mode != saved.mode || minutes != saved.requiredMinutes || restDays != saved.restWeekdays

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeading("Streak rules")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StreakPolicyMode.entries.forEach { option ->
                StudyNexusOptionChip(
                    label = option.name.lowercase().replaceFirstChar { it.uppercase() },
                    selected = mode == option,
                    onClick = {
                        mode = option
                        restDays = restDays.sorted().take(option.maxRestDays).toSet()
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            when (mode) {
                StreakPolicyMode.STANDARD -> "Freezes and one rest day a week."
                StreakPolicyMode.STRICT -> "No freezes and no rest days."
                StreakPolicyMode.FLEXIBLE -> "One freeze and up to two rest days a week."
            },
            fontSize = 13.sp,
            color = tokens.textSecondary,
        )
        StudyNexusInput(
            value = minutesText,
            onValueChange = { typed -> minutesText = typed.filter { it.isDigit() }.take(4) },
            label = "Minutes a day (10 or more)",
            isNumber = true,
        )
        if (mode.maxRestDays > 0) {
            Text("Rest days (up to ${mode.maxRestDays} a week)", fontSize = 13.sp, color = tokens.textSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("S", "M", "T", "W", "T", "F", "S").forEachIndexed { day, label ->
                    val isRest = day in restDays
                    StudyNexusOptionChip(
                        label = label,
                        selected = isRest,
                        onClick = {
                            restDays = when {
                                isRest -> restDays - day
                                // With one rest day allowed, picking another day moves it.
                                mode.maxRestDays == 1 -> setOf(day)
                                restDays.size < mode.maxRestDays -> restDays + day
                                else -> restDays
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        if (pending != null) {
            Surface(
                color = tokens.amberSoft,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(HairlineBorder, tokens.amber),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "From ${formatDay(pending.effectiveFrom, today)}: ${pending.mode.name.lowercase()}, ${pending.requiredMinutes} minutes a day. " +
                        "Applying stricter rules today cancels this.",
                    color = tokens.textPrimary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
        PlainButton("Apply", Modifier.fillMaxWidth(), enabled = isChanged && minutes != null) {
            val newMinutes = minutes ?: return@PlainButton
            val (newMode, newRestDays) = mode to restDays
            scope.launch {
                withContext(Dispatchers.IO) { settingsRepo.updateStreakPolicy(newMode, newMinutes, newRestDays) }
                changes++
                messages.show(Message("Streak rules updated"))
            }
        }
    }
    SettingsGroup("On Today") {
        SwitchSetting("Show the streak and freezes", prefs.showStreakAndFreezes) { on -> localPrefs.update { it.copy(showStreakAndFreezes = on) } }
    }
    if (history.isNotEmpty()) {
        SettingsGroup("Rule history") {
            history.take(5).forEach { entry ->
                SettingRow(
                    if (entry.effectiveFrom <= "1970-01-01") {
                        "From the start"
                    } else {
                        runCatching { formatDay(LocalDate.parse(entry.effectiveFrom), today) }.getOrDefault(entry.effectiveFrom)
                    },
                    "${entry.streakMode.name.lowercase()} · ${entry.minDailyMinutes}m",
                )
            }
        }
    }
    Guide(
        "How streaks work",
        "• A day counts once you reach your minutes for the day.\n" +
            "• A freeze covers a missed day. With Standard you earn one for every 7 days in a row and can hold 3. " +
            "They cover up to 2 missed days in a row.\n" +
            "• Rest days don't break your streak.\n" +
            "• Stricter rules start now. Looser ones start tomorrow, so they can't save a day you already missed.",
    )
}

/** An explanation that stays closed until it is wanted. */
@Composable
internal fun Guide(title: String, text: String) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    Column {
        SettingRow(title, if (isOpen) "Hide" else "Read") { isOpen = !isOpen }
        if (isOpen) SettingsNote(text)
    }
}
