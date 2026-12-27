package com.oledcalendar

import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private val SettingsBg = Color(0xFF000000)
private val CardBg = Color(0xFF111111)
private val CardBorder = Color(0xFF242424)
private val PrimaryText = Color(0xFFE0E0E0)
private val SecondaryText = Color(0xFF888888)
private val AccentColor = Color(0xFFC62828)
private val PillSelectedBg = Color(0xFF2A2A2A)

/**
 * Hidden OLED-friendly configuration screen designed for landscape phones.
 * Opened via double-tap or 2-second long-press on the digital clock.
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    availableCalendars: List<CalendarAccount>,
    hasCalendarPermission: Boolean,
    onUpdateSettings: (AppSettings) -> Unit,
    onManualRefresh: () -> Unit,
    onRequestCalendarPermission: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var refreshedNotice by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SettingsBg)
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "桌面日历设置",
                color = PrimaryText,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (refreshedNotice) {
                    Text(
                        text = "已刷新",
                        color = SecondaryText,
                        fontSize = 12.sp
                    )
                }

                ActionPill(
                    label = "立即刷新",
                    onClick = {
                        onManualRefresh()
                        refreshedNotice = true
                    }
                )

                ActionPill(
                    label = "完成",
                    highlighted = true,
                    onClick = onClose
                )
            }
        }

        // Two-column landscape layout for comfortable scrolling without crowding
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Left column: Always-On Schedule + Display Options
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SettingsSectionCard(title = "屏幕常亮") {
                    SwitchSettingRow(
                        title = "按时段限制常亮",
                        subtitle = if (settings.useKeepAwakeSchedule) {
                            "仅在下方时段保持常亮，其余时间息屏"
                        } else {
                            "关闭时全天保持常亮，不自动变暗息屏"
                        },
                        checked = settings.useKeepAwakeSchedule,
                        onCheckedChange = { useSchedule ->
                            onUpdateSettings(settings.copy(useKeepAwakeSchedule = useSchedule))
                        }
                    )

                    if (settings.useKeepAwakeSchedule) {
                        HorizontalDivider(color = CardBorder)

                        TimePickerRow(
                            label = "开始时间",
                            timeText = AppSettings.formatMinutesOfDay(
                                settings.keepAwakeStartMinutes,
                                settings.use24HourFormat
                            ),
                            onClick = {
                                val hour = settings.keepAwakeStartMinutes / 60
                                val minute = settings.keepAwakeStartMinutes % 60
                                TimePickerDialog(
                                    context,
                                    { _, selectedHour, selectedMinute ->
                                        onUpdateSettings(
                                            settings.copy(
                                                keepAwakeStartMinutes = selectedHour * 60 + selectedMinute
                                            )
                                        )
                                    },
                                    hour,
                                    minute,
                                    settings.use24HourFormat
                                ).show()
                            }
                        )

                        HorizontalDivider(color = CardBorder)

                        TimePickerRow(
                            label = "结束时间",
                            timeText = AppSettings.formatMinutesOfDay(
                                settings.keepAwakeEndMinutes,
                                settings.use24HourFormat
                            ),
                            onClick = {
                                val hour = settings.keepAwakeEndMinutes / 60
                                val minute = settings.keepAwakeEndMinutes % 60
                                TimePickerDialog(
                                    context,
                                    { _, selectedHour, selectedMinute ->
                                        onUpdateSettings(
                                            settings.copy(
                                                keepAwakeEndMinutes = selectedHour * 60 + selectedMinute
                                            )
                                        )
                                    },
                                    hour,
                                    minute,
                                    settings.use24HourFormat
                                ).show()
                            }
                        )

                        HorizontalDivider(color = CardBorder)

                        SwitchSettingRow(
                            title = "周末启用常亮",
                            subtitle = "关闭时仅在周一至周五保持常亮",
                            checked = settings.enableOnWeekends,
                            onCheckedChange = { enabled ->
                                onUpdateSettings(settings.copy(enableOnWeekends = enabled))
                            }
                        )
                    }
                }

                SettingsSectionCard(title = "显示设置") {
                    SwitchSettingRow(
                        title = "24 小时制",
                        subtitle = if (settings.use24HourFormat) "当前格式：HH:MM" else "当前格式：12 小时制",
                        checked = settings.use24HourFormat,
                        onCheckedChange = { use24h ->
                            onUpdateSettings(settings.copy(use24HourFormat = use24h))
                        }
                    )

                    HorizontalDivider(color = CardBorder)

                    SwitchSettingRow(
                        title = "暗光自动红字",
                        subtitle = "环境黑暗时将非黑色内容切换为纯红护眼模式",
                        checked = settings.nightRedModeEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateSettings(settings.copy(nightRedModeEnabled = enabled))
                        }
                    )

                    HorizontalDivider(color = CardBorder)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "每周起始日",
                            color = PrimaryText,
                            fontSize = 14.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ToggleChip(
                                label = "周一",
                                selected = settings.weekStartsOnMonday,
                                onClick = {
                                    onUpdateSettings(settings.copy(weekStartsOnMonday = true))
                                }
                            )
                            ToggleChip(
                                label = "周日",
                                selected = !settings.weekStartsOnMonday,
                                onClick = {
                                    onUpdateSettings(settings.copy(weekStartsOnMonday = false))
                                }
                            )
                        }
                    }

                    HorizontalDivider(color = CardBorder)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "应用窗口亮度",
                                color = PrimaryText,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "${(settings.brightnessOverride * 100f).roundToInt()}%",
                                color = SecondaryText,
                                fontSize = 13.sp
                            )
                        }
                        Slider(
                            value = settings.brightnessOverride,
                            onValueChange = { value ->
                                onUpdateSettings(
                                    settings.copy(
                                        brightnessOverride = value.coerceIn(
                                            AppSettings.MIN_BRIGHTNESS,
                                            AppSettings.MAX_BRIGHTNESS
                                        )
                                    )
                                )
                            },
                            valueRange = AppSettings.MIN_BRIGHTNESS..AppSettings.MAX_BRIGHTNESS,
                            colors = SliderDefaults.colors(
                                thumbColor = AccentColor,
                                activeTrackColor = AccentColor,
                                inactiveTrackColor = Color(0xFF333333)
                            )
                        )
                    }
                }
            }

            // Right column: System Calendars Checklist
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
            ) {
                SettingsSectionCard(title = "显示的日历") {
                    when {
                        !hasCalendarPermission -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "尚未授予日历读取权限",
                                    color = SecondaryText,
                                    fontSize = 13.sp
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                ActionPill(
                                    label = "授予权限",
                                    highlighted = true,
                                    onClick = onRequestCalendarPermission
                                )
                            }
                        }

                        availableCalendars.isEmpty() -> {
                            Text(
                                text = "未检测到本地或同步日历账户",
                                color = SecondaryText,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }

                        else -> {
                            val effectiveSelected = settings.selectedCalendarIds
                                ?: availableCalendars.map { it.id }.toSet()

                            availableCalendars.forEachIndexed { index, calendar ->
                                val isChecked = effectiveSelected.contains(calendar.id)

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val updated = effectiveSelected.toMutableSet()
                                            if (isChecked) {
                                                updated.remove(calendar.id)
                                            } else {
                                                updated.add(calendar.id)
                                            }
                                            onUpdateSettings(
                                                settings.copy(selectedCalendarIds = updated)
                                            )
                                        }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .background(Color(calendar.color))
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = calendar.displayName,
                                            color = PrimaryText,
                                            fontSize = 14.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (calendar.accountName.isNotBlank()) {
                                            Text(
                                                text = calendar.accountName,
                                                color = SecondaryText,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            val updated = effectiveSelected.toMutableSet()
                                            if (checked) {
                                                updated.add(calendar.id)
                                            } else {
                                                updated.remove(calendar.id)
                                            }
                                            onUpdateSettings(
                                                settings.copy(selectedCalendarIds = updated)
                                            )
                                        },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = AccentColor,
                                            uncheckedColor = SecondaryText,
                                            checkmarkColor = Color.White
                                        )
                                    )
                                }

                                if (index < availableCalendars.lastIndex) {
                                    HorizontalDivider(color = CardBorder)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(CardBg)
            .border(1.dp, CardBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(
            text = title,
            color = SecondaryText,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        content()
    }
}

@Composable
private fun TimePickerRow(
    label: String,
    timeText: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            color = PrimaryText,
            fontSize = 14.sp
        )
        Text(
            text = timeText,
            color = PrimaryText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(PillSelectedBg)
                .padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                color = PrimaryText,
                fontSize = 14.sp
            )
            Text(
                text = subtitle,
                color = SecondaryText,
                fontSize = 11.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = AccentColor,
                uncheckedThumbColor = SecondaryText,
                uncheckedTrackColor = Color(0xFF262626)
            )
        )
    }
}

@Composable
private fun ToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) AccentColor else PillSelectedBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else SecondaryText,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
        )
    }
}

@Composable
private fun ActionPill(
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (highlighted) AccentColor else PillSelectedBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (highlighted) Color.White else PrimaryText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
