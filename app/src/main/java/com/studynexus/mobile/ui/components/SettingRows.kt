package com.studynexus.mobile.ui.components

import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens

@Composable
private fun RowLayout(modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    Column {
        Row(
            modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
        HorizontalDivider(thickness = HairlineBorder, color = LocalStudyNexusTokens.current.borderSubtle)
    }
}

/** A setting with its current value. A tap changes it. */
@Composable
fun SettingRow(
    label: String,
    value: String = "",
    valueColor: Color = LocalStudyNexusTokens.current.textSecondary,
    labelColor: Color = LocalStudyNexusTokens.current.textPrimary,
    onClick: (() -> Unit)? = null,
) {
    RowLayout(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier) {
        Text(label, fontSize = 14.sp, color = labelColor, modifier = Modifier.weight(1f))
        if (value.isNotEmpty()) {
            Text(
                value,
                fontSize = 13.sp,
                color = valueColor,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 180.dp),
            )
        }
    }
}

@Composable
fun SwitchSetting(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val tokens = LocalStudyNexusTokens.current
    RowLayout(Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange)) {
        Text(label, fontSize = 14.sp, color = tokens.textPrimary, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = tokens.accent,
                checkedTrackColor = tokens.accentSoft,
                checkedBorderColor = tokens.accent,
                uncheckedThumbColor = tokens.textMuted,
                uncheckedTrackColor = tokens.canvasBg,
                uncheckedBorderColor = tokens.borderStrong,
            ),
        )
    }
}

/** One of a few options, saved as soon as it is picked. */
@Composable
fun <T> ChoiceSetting(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    val tokens = LocalStudyNexusTokens.current
    var isOpen by rememberSaveable { mutableStateOf(false) }
    SettingRow(label, options.firstOrNull { it.first == selected }?.second.orEmpty()) { isOpen = true }
    if (!isOpen) return
    SettingDialog(title = label, onDismiss = { isOpen = false }) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            options.forEach { (option, name) ->
                val isSelected = option == selected
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = isSelected, role = Role.RadioButton) {
                            isOpen = false
                            onSelect(option)
                        }
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        name,
                        fontSize = 14.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = tokens.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    if (isSelected) Text("Selected", fontSize = 12.sp, color = tokens.accent)
                }
            }
        }
    }
}

/** @param value the saved text, or null when there is none */
@Composable
fun TextSetting(label: String, value: String?, placeholder: String = "", singleLine: Boolean = true, onSave: (String?) -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    SettingRow(label, value?.takeIf { it.isNotBlank() } ?: "Add") { isOpen = true }
    if (!isOpen) return
    var draft by rememberSaveable { mutableStateOf(value.orEmpty()) }
    SettingDialog(
        title = label,
        onDismiss = { isOpen = false },
        onSave = {
            isOpen = false
            onSave(draft.trim().ifEmpty { null })
        },
    ) {
        StudyNexusInput(value = draft, onValueChange = { draft = it }, placeholder = placeholder, singleLine = singleLine)
    }
}

@Composable
fun NumberSetting(label: String, value: Int, unit: String, range: IntRange, onSave: (Int) -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    SettingRow(label, "$value $unit") { isOpen = true }
    if (!isOpen) return
    var draft by rememberSaveable { mutableStateOf(value.toString()) }
    val number = draft.toIntOrNull()?.takeIf { it in range }
    SettingDialog(
        title = label,
        onDismiss = { isOpen = false },
        canSave = number != null,
        onSave = {
            isOpen = false
            number?.let(onSave)
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            StudyNexusInput(value = draft, onValueChange = { typed -> draft = typed.filter { it.isDigit() }.take(5) }, isNumber = true)
            Text(
                "${range.first} to ${range.last} $unit",
                fontSize = 12.sp,
                color = LocalStudyNexusTokens.current.let { if (number == null && draft.isNotEmpty()) it.danger else it.textMuted },
            )
        }
    }
}

/** @param onSave null when a choice is saved as soon as it is made */
@Composable
fun SettingDialog(
    title: String,
    onDismiss: () -> Unit,
    canSave: Boolean = true,
    onSave: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.surface,
        title = { Text(title, color = tokens.textPrimary) },
        text = content,
        confirmButton = {
            if (onSave != null) {
                TextButton(enabled = canSave, onClick = onSave) {
                    Text("Save", color = if (canSave) tokens.accent else tokens.textMuted)
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (onSave == null) "Close" else "Cancel", color = tokens.textMuted) } },
    )
}
