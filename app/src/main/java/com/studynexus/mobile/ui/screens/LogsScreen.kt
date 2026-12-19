package com.studynexus.mobile.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.SessionRepository
import com.studynexus.mobile.data.repos.SessionRow
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.tabularNums

private enum class LogsFilterTab(val label: String) {
    ALL("All"),
    PERSONAL("Personal"),
    ROADMAPS("Roadmaps"),
}

@Composable
fun LogsScreen(
    settings: AppSettings,
    sessionVersion: Long,
    sessionRepo: SessionRepository,
) {
    val context = LocalContext.current
    val tokens = LocalStudyNexusTokens.current
    var filterTab by remember { mutableStateOf(LogsFilterTab.ALL) }
    var search by remember { mutableStateOf("") }
    var sessions by remember { mutableStateOf<List<SessionRow>>(emptyList()) }
    var showLogModal by remember { mutableStateOf(false) }

    LaunchedEffect(sessionVersion) {
        sessions = sessionRepo.listRecentSessions(limit = 200)
    }

    val filtered = remember(sessions, filterTab, search) {
        sessions.filter { row ->
            val tabMatch = when (filterTab) {
                LogsFilterTab.ALL -> true
                LogsFilterTab.PERSONAL -> row.roadmapId == null
                LogsFilterTab.ROADMAPS -> row.roadmapId != null
            }
            val qMatch = search.isBlank() || row.title.contains(search, ignoreCase = true)
            tabMatch && qMatch
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LogsFilterTab.entries.forEach { t ->
                val selected = filterTab == t
                Column(
                    modifier = Modifier.clickable { filterTab = t },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = t.label,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) tokens.textPrimary else tokens.textMuted,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .width(48.dp)
                            .height(2.dp)
                            .background(if (selected) tokens.accent else Color.Transparent),
                    )
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { showLogModal = true },
                colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                shape = RoundedCornerShape(6.dp),
            ) {
                Text("+ Log session")
            }
            OutlinedButton(
                onClick = {
                    val csv = buildString {
                        appendLine("date,title,mode,minutes,interruptions")
                        filtered.forEach { appendLine("${it.localDate},\"${it.title.replace("\"", "\"\"")}\",${it.mode},${it.durationMinutes},${it.interruptions}") }
                    }
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/csv"
                        putExtra(Intent.EXTRA_TEXT, csv)
                    }
                    context.startActivity(Intent.createChooser(share, "Export Sessions CSV"))
                },
                border = BorderStroke(HairlineBorder, tokens.borderStrong),
                shape = RoundedCornerShape(6.dp),
            ) {
                Text("Export CSV", color = tokens.textPrimary)
            }
        }

        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("Filter sessions...") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Surface(
            color = tokens.surface,
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                if (filtered.isEmpty()) {
                    Text("No sessions logged yet.", color = tokens.textMuted, style = MaterialTheme.typography.bodySmall)
                } else {
                    filtered.forEach { row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(row.title, color = tokens.textPrimary, fontWeight = FontWeight.Medium)
                                Text(
                                    text = "${row.localDate} • ${row.mode}",
                                    fontSize = 11.sp,
                                    color = tokens.textMuted,
                                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "${row.durationMinutes}m",
                                    color = tokens.textSecondary,
                                    style = MaterialTheme.typography.bodyMedium.tabularNums(),
                                )
                                TextButton(onClick = { sessionRepo.deleteSession(row.id) }) {
                                    Text("Delete", color = tokens.danger, fontSize = 12.sp)
                                }
                            }
                        }
                        HorizontalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
                    }
                }
            }
        }
    }

    if (showLogModal) {
        var title by remember { mutableStateOf("") }
        var minsText by remember { mutableStateOf("25") }
        AlertDialog(
            onDismissRequest = { showLogModal = false },
            containerColor = tokens.surface,
            title = { Text("Log Study Session", color = tokens.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") })
                    OutlinedTextField(value = minsText, onValueChange = { minsText = it }, label = { Text("Minutes") })
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val mins = minsText.toIntOrNull()?.coerceAtLeast(1) ?: 25
                        sessionRepo.logSession(
                            title = title.ifBlank { "Manual Session" },
                            mode = "focus",
                            durationMinutes = mins,
                            interruptions = 0,
                            timezone = settings.timezone,
                        )
                        showLogModal = false
                    },
                ) {
                    Text("Save", color = tokens.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogModal = false }) {
                    Text("Cancel", color = tokens.textMuted)
                }
            },
        )
    }
}
