package com.studynexus.mobile.ui.components

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import com.studynexus.mobile.ui.theme.Inter
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.tabularNums

/** Names a part of a page. */
@Composable
fun SectionHeading(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = LocalStudyNexusTokens.current.textPrimary,
        modifier = modifier.semantics { heading() },
    )
}

/** A part of a page, set apart from what is above it by a thin line instead of a box. */
@Composable
fun Section(
    modifier: Modifier = Modifier,
    spacing: Dp = 10.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = HairlineBorder, color = LocalStudyNexusTokens.current.borderSubtle)
        Spacer(modifier = Modifier.height(16.dp))
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing), content = content)
    }
}

/** One number with its name. */
@Composable
fun Stat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = LocalStudyNexusTokens.current.textPrimary,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, fontSize = 12.sp, color = LocalStudyNexusTokens.current.textMuted)
        Text(value, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = valueColor, style = MaterialTheme.typography.titleMedium.tabularNums())
    }
}

/**
 * Matte 1.dp hairline input with 6.dp radius replacing chunky Material OutlinedTextField.
 */
@Composable
fun StudyNexusInput(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    label: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    isNumber: Boolean = false,
) {
    val tokens = LocalStudyNexusTokens.current
    Column(modifier = modifier) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                fontSize = 13.sp,
                color = tokens.textSecondary,
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            minLines = minLines,
            keyboardOptions = if (isNumber) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
            textStyle = TextStyle(
                color = tokens.textPrimary,
                fontFamily = Inter,
                fontSize = 14.sp,
                textDirection = TextDirection.Content,
            ),
            cursorBrush = SolidColor(tokens.accent),
            decorationBox = { inner ->
                Box(
                    contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (singleLine) Modifier.height(44.dp) else Modifier.defaultMinSize(minHeight = 44.dp))
                        .background(tokens.canvasBg, RoundedCornerShape(6.dp))
                        .border(HairlineBorder, tokens.borderStrong, RoundedCornerShape(6.dp))
                        .padding(horizontal = 12.dp, vertical = if (singleLine) 0.dp else 10.dp),
                ) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(
                            text = placeholder,
                            fontSize = 14.sp,
                            color = tokens.textMuted,
                        )
                    }
                    inner()
                }
            },
        )
    }
}

/**
 * Shared smart time input used across Today & Timetable.
 * Auto-flips AM/PM on 24h inputs (e.g. `2340` -> PM) and auto-formats on focus loss.
 */
@Composable
fun SmartTimeField(
    rawText: String,
    onRawTextChange: (String) -> Unit,
    isPm: Boolean,
    onIsPmChange: (Boolean) -> Unit,
    timeFormat: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = if (timeFormat == "12h") "Time (930, 2p, 2340)" else "Time (0930, 1430)",
) {
    val tokens = LocalStudyNexusTokens.current
    val resolved = remember(rawText, timeFormat, isPm) {
        TimeFormatter.parseSmartTime(
            rawText,
            timeFormat,
            forcePm = if (timeFormat == "12h") isPm else null,
        )
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            StudyNexusInput(
                value = rawText,
                onValueChange = { next ->
                    onRawTextChange(next)
                    if (timeFormat == "12h") {
                        TimeFormatter.inferMeridiemPm(next)?.let { onIsPmChange(it) }
                    }
                },
                label = label,
                placeholder = placeholder,
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { state ->
                        if (!state.isFocused && resolved != null) {
                            if (timeFormat == "12h") {
                                val parts = resolved.split(":")
                                val h24 = parts.getOrNull(0)?.toIntOrNull()
                                val m = parts.getOrNull(1)?.toIntOrNull()
                                if (h24 != null && m != null) {
                                    onIsPmChange(h24 >= 12)
                                    val h12 = when {
                                        h24 == 0 -> 12
                                        h24 > 12 -> h24 - 12
                                        else -> h24
                                    }
                                    onRawTextChange("%d:%02d".format(h12, m))
                                }
                            } else {
                                onRawTextChange(resolved)
                            }
                        }
                    },
            )
            if (timeFormat == "12h") {
                Surface(
                    color = if (isPm) tokens.surfaceActive else tokens.canvasBg,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(HairlineBorder, if (isPm) tokens.accent else tokens.borderStrong),
                    modifier = Modifier
                        .height(44.dp)
                        .width(52.dp)
                        .clickable { onIsPmChange(!isPm) },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = if (isPm) "PM" else "AM",
                            color = if (isPm) tokens.textPrimary else tokens.textSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        if (rawText.isNotBlank()) {
            Text(
                text = if (resolved != null) "→ ${TimeFormatter.formatTime(resolved, timeFormat)}" else "Enter e.g. 930, 2p, 2340",
                fontSize = 12.sp,
                color = if (resolved != null) tokens.accent else tokens.textMuted,
                style = MaterialTheme.typography.bodySmall.tabularNums(),
            )
        }
    }
}

/**
 * Compact 2-line ledger row with 1.dp bottom hairline and optional `⋯` action trigger.
 */
@Composable
fun CompactLedgerRow(
    title: String,
    subtitle: String? = null,
    trailingMetric: String? = null,
    isCompletedOrPast: Boolean = false,
    onClick: (() -> Unit)? = null,
    onMoreClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    /** Takes the place of [subtitle]. */
    details: (@Composable () -> Unit)? = null,
) {
    val tokens = LocalStudyNexusTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // Details may hold buttons, which must not look disabled.
            .then(if (isCompletedOrPast && details == null) Modifier.alpha(0.65f) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                leading()
                Spacer(modifier = Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isCompletedOrPast) tokens.textMuted else tokens.textPrimary,
                    textDecoration = if (isCompletedOrPast) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                )
                if (details != null) {
                    details()
                } else if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 12.sp,
                        color = tokens.textMuted,
                        style = MaterialTheme.typography.bodySmall.tabularNums(),
                    )
                }
            }
            if (trailingContent != null) {
                trailingContent()
            } else if (!trailingMetric.isNullOrBlank()) {
                Text(
                    text = trailingMetric,
                    fontSize = 13.sp,
                    color = tokens.textSecondary,
                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                )
            }
            if (onMoreClick != null) {
                IconButton(onClick = onMoreClick, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.MoreHoriz,
                        contentDescription = "More actions",
                        tint = tokens.textMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        HorizontalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
    }
}

/** A checkbox that is easier to hit than its icon is large. */
@Composable
fun CheckBoxButton(checked: Boolean, title: String, onToggle: (Boolean) -> Unit) {
    val tokens = LocalStudyNexusTokens.current
    IconButton(onClick = { onToggle(!checked) }, modifier = Modifier.size(32.dp)) {
        Icon(
            imageVector = if (checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
            contentDescription = if (checked) "Mark $title not done" else "Mark $title done",
            tint = if (checked) tokens.accent else tokens.chkBorder,
            modifier = Modifier.size(18.dp),
        )
    }
}

data class SheetAction(
    val label: String,
    val isDestructive: Boolean = false,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionMenuSheet(
    title: String,
    actions: List<SheetAction>,
    onDismiss: () -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = tokens.surface,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // A small or sideways screen may not fit every action.
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SectionHeading(text = title)
            Spacer(modifier = Modifier.height(6.dp))
            actions.forEach { action ->
                Surface(
                    color = Color.Transparent,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onDismiss()
                            action.onClick()
                        },
                ) {
                    Text(
                        text = action.label,
                        color = if (action.isDestructive) tokens.danger else tokens.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

/**
 * Calm Swiss-matte segmented option chip shared across all screens.
 */
@Composable
fun StudyNexusOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 12.sp,
    horizontalPadding: Dp = 10.dp,
    verticalPadding: Dp = 8.dp,
) {
    val tokens = LocalStudyNexusTokens.current
    Surface(
        color = if (selected) tokens.surfaceActive else tokens.canvasBg,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(HairlineBorder, if (selected) tokens.accent else tokens.borderSubtle),
        modifier = modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = horizontalPadding, vertical = verticalPadding),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = if (selected) tokens.textPrimary else tokens.textSecondary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                fontSize = fontSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Unified underlined subtab strip used across Roadmaps, Timetable, Analytics, Logs, and Settings.
 */
@Composable
fun <T> StudyNexusSubtabBar(
    tabs: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalStudyNexusTokens.current
    // Scrolls when the labels don't fit, for example with large text. Not with bringIntoView, which would also
    // scroll the pages around the bar.
    val scrollState = rememberScrollState()
    LaunchedEffect(selected, scrollState.maxValue) {
        if (scrollState.maxValue in 1 until Int.MAX_VALUE && tabs.size > 1) {
            scrollState.animateScrollTo(scrollState.maxValue * tabs.indexOf(selected) / tabs.lastIndex)
        }
    }
    Row(
        modifier = modifier.horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEach { tab ->
            val isSelected = tab == selected
            Column(
                modifier = Modifier
                    .width(IntrinsicSize.Max)
                    .selectable(selected = isSelected, role = Role.Tab) { onSelect(tab) }
                    .padding(top = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = labelOf(tab),
                    fontSize = 14.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) tokens.textPrimary else tokens.textMuted,
                    maxLines = 1,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(if (isSelected) tokens.accent else Color.Transparent),
                )
            }
        }
    }
}
