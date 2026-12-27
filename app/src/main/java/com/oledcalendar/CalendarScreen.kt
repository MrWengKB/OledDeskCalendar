package com.oledcalendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow

private val OledBlack = Color(0xFF000000)
private val ClockTextColor = Color(0xFFBDBDBD)
private val MutedHeaderColor = Color(0xFFAAAAAA)
private val WeekdayHeaderColor = Color(0xFF666666)
private val CurrentMonthDayColor = Color(0xFF9A9A9A)
private val OutOfMonthDayColor = Color(0xFF2E2E2E)
private val TodayCircleRed = Color(0xFFC62828)
private val TodayTextColor = Color(0xFFF5F5F5)
private val LunarNormalColor = Color(0xFF5E5E5E)
private val LunarSpecialColor = Color(0xFFBF6B63)
private val LunarOutOfMonthColor = Color(0xFF242424)
private val EventDotColor = Color(0xFF757575)
private val EmptyAgendaColor = Color(0xFF555555)
private val BatteryDimColor = Color(0xFF4A4A4A)
private val BatteryLowColor = Color(0xFFA16A2E)

private val WEEKDAYS_MONDAY_FIRST = listOf("一", "二", "三", "四", "五", "六", "日")
private val WEEKDAYS_SUNDAY_FIRST = listOf("日", "一", "二", "三", "四", "五", "六")
private val BebasNeueFontFamily = FontFamily(Font(R.font.bebas_neue))

/**
 * Pure OLED night-vision deep red filter: projects luminance into the red channel only
 * (G = 0, B = 0) at a low dark-room level (~45%) so pure black stays off and red is gentle at night.
 */
private val NightRedColorFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            0.299f * 0.45f, 0.587f * 0.45f, 0.114f * 0.45f, 0f, 0f,
            0f, 0f, 0f, 0f, 0f,
            0f, 0f, 0f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    )
)

/**
 * Main landscape 50/50 split OLED desk calendar screen:
 * - Left half: minimalist digital clock (no seconds, no blinking colon) + subtle battery indicator.
 * - Right half top: compact monthly calendar grid with red-circle highlight on today.
 * - Right half bottom: today's agenda cards filled with each calendar's system color.
 * - Burn-in protection: entire root layout shifts by [pixelShiftXDp]/[pixelShiftYDp] every 5 minutes.
 */
@Composable
fun CalendarScreen(
    currentTime: LocalDateTime,
    monthCache: Map<YearMonth, MonthCalendarData>,
    displayedYearMonth: YearMonth,
    settings: AppSettings,
    batteryPercent: Int?,
    hasCalendarPermission: Boolean,
    isNightRedMode: Boolean,
    pixelShiftXDp: Float,
    pixelShiftYDp: Float,
    onChangeDisplayedMonth: (YearMonth) -> Unit,
    onOpenSettings: () -> Unit,
    onRequestCalendarPermission: () -> Unit
) {
    val density = LocalDensity.current
    val shiftXPx = with(density) { pixelShiftXDp.dp.toPx() }
    val shiftYPx = with(density) { pixelShiftYDp.dp.toPx() }
    val nightRedPaint = remember {
        Paint().apply { colorFilter = NightRedColorFilter }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(OledBlack)
            .then(
                if (isNightRedMode) {
                    Modifier.drawWithContent {
                        drawIntoCanvas { canvas ->
                            canvas.saveLayer(Rect(Offset.Zero, size), nightRedPaint)
                            drawContent()
                            canvas.restore()
                        }
                    }
                } else {
                    Modifier
                }
            )
    ) {
        // Scales typography & spacing proportionally on 8"-12"+ tablets while keeping phones at 1.0x.
        val uiScale = minOf(maxWidth.value / 780f, maxHeight.value / 380f)
            .coerceIn(1.0f, 1.85f)

        if (isNightRedMode) {
            // Night (Red) Mode: hide calendar & events; show enlarged clock centered full-screen.
            DigitalClockPane(
                currentTime = currentTime,
                use24HourFormat = settings.use24HourFormat,
                batteryPercent = batteryPercent,
                isFullScreen = true,
                uiScale = uiScale,
                onOpenSettings = onOpenSettings,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = shiftXPx
                        translationY = shiftYPx
                    }
                    .padding(horizontal = (24f * uiScale).dp, vertical = (14f * uiScale).dp)
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = shiftXPx
                        translationY = shiftYPx
                    }
                    .padding(horizontal = (20f * uiScale).dp, vertical = (14f * uiScale).dp)
            ) {
                // Left Half (50%): Minimalist Digital Clock
                DigitalClockPane(
                    currentTime = currentTime,
                    use24HourFormat = settings.use24HourFormat,
                    batteryPercent = batteryPercent,
                    isFullScreen = false,
                    uiScale = uiScale,
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )

                Spacer(modifier = Modifier.width((16f * uiScale).dp))

                // Right Half (50%): Swipe up/down to toggle between Month+Agenda and Big Date Card
                val today = currentTime.toLocalDate()
                var showBigDateView by remember { mutableStateOf(false) }
                var selectedDate by remember(today) { mutableStateOf<LocalDate?>(null) }
                var bigCardDate by remember(today) { mutableStateOf(today) }

                val activeDate = selectedDate ?: today
                val displayedEvents = remember(monthCache, activeDate) {
                    monthCache[YearMonth.from(activeDate)]
                        ?.eventsForDay(activeDate.dayOfMonth)
                        .orEmpty()
                }
                val displayedMonthData = monthCache[displayedYearMonth] ?: MonthCalendarData()

                if (showBigDateView) {
                    BigDateCard(
                        today = today,
                        displayDate = bigCardDate,
                        uiScale = uiScale,
                        onPreviousDay = { bigCardDate = bigCardDate.minusDays(1) },
                        onNextDay = { bigCardDate = bigCardDate.plusDays(1) },
                        onResetToToday = { bigCardDate = today },
                        onSwipeVertical = {
                            val targetMonth = YearMonth.from(bigCardDate)
                            onChangeDisplayedMonth(targetMonth)
                            selectedDate = if (bigCardDate == today) null else bigCardDate
                            showBigDateView = false
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(end = (4f * uiScale).dp)
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(end = (4f * uiScale).dp)
                    ) {
                        MonthlyCalendarGrid(
                            today = today,
                            displayedYearMonth = displayedYearMonth,
                            selectedDate = selectedDate,
                            weekStartsOnMonday = settings.weekStartsOnMonday,
                            eventDaysInMonth = displayedMonthData.eventDaysInMonth,
                            uiScale = uiScale,
                            onSelectDate = { tappedDate ->
                                selectedDate = when {
                                    tappedDate == today -> null
                                    tappedDate == selectedDate -> null
                                    else -> tappedDate
                                }
                            },
                            onSwipePreviousMonth = {
                                onChangeDisplayedMonth(displayedYearMonth.minusMonths(1))
                            },
                            onSwipeNextMonth = {
                                onChangeDisplayedMonth(displayedYearMonth.plusMonths(1))
                            },
                            onResetToCurrentMonth = {
                                onChangeDisplayedMonth(YearMonth.from(today))
                            },
                            onSwipeVertical = {
                                bigCardDate = selectedDate ?: today
                                showBigDateView = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height((6f * uiScale).dp))

                        val selectedDateLabel = selectedDate?.takeIf { it != today }?.let { d ->
                            if (d.year != today.year) {
                                "${d.year}年${d.monthValue}月${d.dayOfMonth}日"
                            } else {
                                "${d.monthValue}月${d.dayOfMonth}日"
                            }
                        }

                        TodayAgendaList(
                            events = displayedEvents,
                            selectedDateLabel = selectedDateLabel,
                            onResetToToday = { selectedDate = null },
                            use24HourFormat = settings.use24HourFormat,
                            hasCalendarPermission = hasCalendarPermission,
                            uiScale = uiScale,
                            onRequestCalendarPermission = onRequestCalendarPermission,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DigitalClockPane(
    currentTime: LocalDateTime,
    use24HourFormat: Boolean,
    batteryPercent: Int?,
    isFullScreen: Boolean,
    uiScale: Float,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()

    val timeText = remember(currentTime.hour, currentTime.minute, use24HourFormat) {
        if (use24HourFormat) {
            String.format(Locale.US, "%02d:%02d", currentTime.hour, currentTime.minute)
        } else {
            val hour12 = when {
                currentTime.hour == 0 -> 12
                currentTime.hour > 12 -> currentTime.hour - 12
                else -> currentTime.hour
            }
            String.format(Locale.US, "%d:%02d", hour12, currentTime.minute)
        }
    }
    val amPmText = remember(currentTime.hour, use24HourFormat) {
        if (use24HourFormat) null else if (currentTime.hour < 12) "AM" else "PM"
    }

    BoxWithConstraints(
        modifier = modifier
            .pointerInput(Unit) {
                // Hidden Settings trigger: double-tap OR 2-second press-and-hold on the clock.
                detectTapGestures(
                    onDoubleTap = { onOpenSettings() },
                    onPress = {
                        val holdJob = scope.launch {
                            delay(2000L)
                            onOpenSettings()
                        }
                        try {
                            tryAwaitRelease()
                        } finally {
                            holdJob.cancel()
                        }
                    }
                )
            }
    ) {
        // Bebas Neue is naturally tall and condensed, allowing a larger, crisper clock size.
        val clockFontSize = if (isFullScreen) {
            minOf(maxWidth.value * 0.44f, maxHeight.value * 1.05f)
                .coerceIn(120f, 380f * uiScale)
                .sp
        } else {
            minOf(maxWidth.value * 0.48f, maxHeight.value * 0.85f)
                .coerceIn(84f, 240f * uiScale)
                .sp
        }

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .wrapContentHeight(unbounded = true),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = timeText,
                color = ClockTextColor,
                style = TextStyle(
                    fontFamily = BebasNeueFontFamily,
                    fontSize = clockFontSize,
                    lineHeight = clockFontSize,
                    fontWeight = FontWeight.Normal,
                    fontFeatureSettings = "tnum",
                    letterSpacing = if (isFullScreen) (2f * uiScale).sp else (1f * uiScale).sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both
                    )
                ),
                maxLines = 1,
                softWrap = false
            )
            if (amPmText != null) {
                Text(
                    text = amPmText,
                    color = WeekdayHeaderColor,
                    fontFamily = BebasNeueFontFamily,
                    fontSize = (if (isFullScreen) 24f else 18f).times(uiScale).sp,
                    letterSpacing = 2.sp
                )
            }
        }

        // Subtle dim battery indicator at bottom-left corner.
        if (batteryPercent != null) {
            val isLow = batteryPercent < 20
            Text(
                text = "$batteryPercent%",
                color = if (isLow) BatteryLowColor else BatteryDimColor,
                fontSize = (11f * uiScale).sp,
                fontWeight = FontWeight.Light,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = (4f * uiScale).dp, bottom = (2f * uiScale).dp)
            )
        }
    }
}

private data class CalendarDayCell(
    val date: LocalDate,
    val dayOfMonth: Int,
    val isCurrentMonth: Boolean,
    val isToday: Boolean,
    val hasEvents: Boolean,
    val chineseLabel: ChineseDateLabel
)

@Composable
private fun BigDateCard(
    today: LocalDate,
    displayDate: LocalDate,
    uiScale: Float,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onResetToToday: () -> Unit,
    onSwipeVertical: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fullChinese = remember(displayDate) { ChineseCalendarHelper.getFullDate(displayDate) }
    val weekdayText = remember(displayDate) {
        when (displayDate.dayOfWeek) {
            DayOfWeek.MONDAY -> "星期一"
            DayOfWeek.TUESDAY -> "星期二"
            DayOfWeek.WEDNESDAY -> "星期三"
            DayOfWeek.THURSDAY -> "星期四"
            DayOfWeek.FRIDAY -> "星期五"
            DayOfWeek.SATURDAY -> "星期六"
            DayOfWeek.SUNDAY -> "星期日"
        }
    }
    val relativeGapLabel = remember(today, displayDate) {
        val diff = ChronoUnit.DAYS.between(today, displayDate)
        when {
            diff == 0L -> null
            diff == -1L -> "昨天"
            diff == -2L -> "前天"
            diff == -3L -> "大前天"
            diff < -3L -> "${-diff}天前"
            diff == 1L -> "明天"
            diff == 2L -> "后天"
            diff == 3L -> "大后天"
            else -> "${diff}天后"
        }
    }
    val swipeThresholdPx = with(LocalDensity.current) { 40.dp.toPx() }

    BoxWithConstraints(
        modifier = modifier.pointerInput(displayDate) {
            var totalDragX = 0f
            var totalDragY = 0f
            detectDragGestures(
                onDragStart = {
                    totalDragX = 0f
                    totalDragY = 0f
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    totalDragX += dragAmount.x
                    totalDragY += dragAmount.y
                },
                onDragEnd = {
                    val absX = abs(totalDragX)
                    val absY = abs(totalDragY)
                    when {
                        absY >= swipeThresholdPx && absY > absX * 1.2f -> onSwipeVertical()
                        absX >= swipeThresholdPx && absX > absY * 1.2f -> {
                            if (totalDragX < 0f) onNextDay() else onPreviousDay()
                        }
                    }
                }
            )
        },
        contentAlignment = Alignment.Center
    ) {
        val bigDayFontSize = minOf(maxWidth.value * 0.46f, maxHeight.value * 0.52f)
            .coerceIn(88f, 184f * uiScale)
            .sp

        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Top: Year and Month
            Text(
                text = "${displayDate.year}年${displayDate.monthValue}月",
                color = MutedHeaderColor,
                style = TextStyle(
                    fontSize = (18f * uiScale).sp,
                    lineHeight = (20f * uiScale).sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = 1.sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                )
            )

            Spacer(modifier = Modifier.height((6f * uiScale).dp))

            // Center: [Relative Gap Label]  [Big Date Number]  [Today Shortcut]
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = (4f * uiScale).dp),
                contentAlignment = Alignment.Center
            ) {
                if (relativeGapLabel != null) {
                    Text(
                        text = relativeGapLabel,
                        color = MutedHeaderColor,
                        style = TextStyle(
                            fontSize = (13f * uiScale).sp,
                            lineHeight = (15f * uiScale).sp,
                            fontWeight = FontWeight.Normal,
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        ),
                        modifier = Modifier.align(Alignment.CenterStart)
                    )
                }

                Text(
                    text = displayDate.dayOfMonth.toString(),
                    color = ClockTextColor,
                    style = TextStyle(
                        fontFamily = BebasNeueFontFamily,
                        fontSize = bigDayFontSize,
                        lineHeight = bigDayFontSize,
                        fontWeight = FontWeight.Normal,
                        fontFeatureSettings = "tnum",
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.Both
                        )
                    ),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.align(Alignment.Center)
                )

                if (displayDate != today) {
                    Text(
                        text = "今日",
                        color = LunarSpecialColor,
                        style = TextStyle(
                            fontSize = (12f * uiScale).sp,
                            lineHeight = (14f * uiScale).sp,
                            fontWeight = FontWeight.Medium,
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        ),
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .clip(RoundedCornerShape((6f * uiScale).dp))
                            .border(1.dp, Color(0xFF333333), RoundedCornerShape((6f * uiScale).dp))
                            .clickable { onResetToToday() }
                            .padding(horizontal = (8f * uiScale).dp, vertical = (5f * uiScale).dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height((4f * uiScale).dp))

            // Below the number: Chinese calendar date + jieqi (if this date is a solar term)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = fullChinese.lunarDateText,
                    color = CurrentMonthDayColor,
                    style = TextStyle(
                        fontSize = (14f * uiScale).sp,
                        lineHeight = (16f * uiScale).sp,
                        fontWeight = FontWeight.Light,
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    )
                )
                if (fullChinese.solarTerm != null) {
                    Spacer(modifier = Modifier.width((8f * uiScale).dp))
                    Text(
                        text = fullChinese.solarTerm,
                        color = LunarSpecialColor,
                        style = TextStyle(
                            fontSize = (14f * uiScale).sp,
                            lineHeight = (16f * uiScale).sp,
                            fontWeight = FontWeight.Medium,
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height((10f * uiScale).dp))

            // Bottom: Day in the week (bigger text than the Chinese calendar row)
            Text(
                text = weekdayText,
                color = ClockTextColor,
                style = TextStyle(
                    fontSize = (23f * uiScale).sp,
                    lineHeight = (26f * uiScale).sp,
                    fontWeight = FontWeight.Normal,
                    letterSpacing = (2f * uiScale).sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                )
            )
        }
    }
}

@Composable
private fun MonthlyCalendarGrid(
    today: LocalDate,
    displayedYearMonth: YearMonth,
    selectedDate: LocalDate?,
    weekStartsOnMonday: Boolean,
    eventDaysInMonth: Set<Int>,
    uiScale: Float,
    onSelectDate: (LocalDate) -> Unit,
    onSwipePreviousMonth: () -> Unit,
    onSwipeNextMonth: () -> Unit,
    onResetToCurrentMonth: () -> Unit,
    onSwipeVertical: () -> Unit,
    modifier: Modifier = Modifier
) {
    val weekdayLabels = if (weekStartsOnMonday) WEEKDAYS_MONDAY_FIRST else WEEKDAYS_SUNDAY_FIRST
    val isCurrentMonth = displayedYearMonth == YearMonth.from(today)
    val swipeThresholdPx = with(LocalDensity.current) { 40.dp.toPx() }

    val weeks = remember(displayedYearMonth, today, weekStartsOnMonday, eventDaysInMonth) {
        buildMonthGrid(displayedYearMonth, today, weekStartsOnMonday, eventDaysInMonth)
    }

    Column(
        modifier = modifier.pointerInput(displayedYearMonth) {
            var totalDragX = 0f
            var totalDragY = 0f
            detectDragGestures(
                onDragStart = {
                    totalDragX = 0f
                    totalDragY = 0f
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    totalDragX += dragAmount.x
                    totalDragY += dragAmount.y
                },
                onDragEnd = {
                    val absX = abs(totalDragX)
                    val absY = abs(totalDragY)
                    when {
                        absY >= swipeThresholdPx && absY > absX * 1.2f -> onSwipeVertical()
                        absX >= swipeThresholdPx && absX > absY * 1.2f -> {
                            if (totalDragX < 0f) onSwipeNextMonth() else onSwipePreviousMonth()
                        }
                    }
                }
            )
        }
    ) {
        // Month / Year header (e.g., 2026年12月)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = (6f * uiScale).dp, end = (6f * uiScale).dp, bottom = (2f * uiScale).dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${displayedYearMonth.year}年${displayedYearMonth.monthValue}月",
                color = MutedHeaderColor,
                style = TextStyle(
                    fontSize = (13f * uiScale).sp,
                    lineHeight = (14f * uiScale).sp,
                    fontWeight = FontWeight.Light,
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                )
            )
            if (!isCurrentMonth) {
                Text(
                    text = "本月",
                    color = LunarSpecialColor,
                    style = TextStyle(
                        fontSize = (10f * uiScale).sp,
                        lineHeight = (11f * uiScale).sp,
                        fontWeight = FontWeight.Normal,
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { onResetToCurrentMonth() }
                        .padding(horizontal = (6f * uiScale).dp, vertical = (1f * uiScale).dp)
                )
            }
        }

        // Weekday header row
        val weekdayStyle = remember(uiScale) {
            TextStyle(
                fontSize = (10f * uiScale).sp,
                lineHeight = (11f * uiScale).sp,
                fontWeight = FontWeight.Normal,
                textAlign = TextAlign.Center,
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            )
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            weekdayLabels.forEach { label ->
                Text(
                    text = label,
                    color = WeekdayHeaderColor,
                    style = weekdayStyle,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Spacer(modifier = Modifier.height((2f * uiScale).dp))

        // Day rows
        val dayTextStyle = remember(uiScale) {
            TextStyle(
                fontSize = (11.5f * uiScale).sp,
                lineHeight = (11.5f * uiScale).sp,
                textAlign = TextAlign.Center,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both
                )
            )
        }
        val lunarCharStyle = remember(uiScale) {
            TextStyle(
                fontSize = (7.5f * uiScale).sp,
                lineHeight = (8.5f * uiScale).sp,
                fontWeight = FontWeight.Normal,
                textAlign = TextAlign.Center,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both
                )
            )
        }

        weeks.forEach { week ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                week.forEach { cell ->
                    val isSelected = cell.isCurrentMonth && selectedDate == cell.date
                    val canTap = cell.isCurrentMonth && (cell.hasEvents || cell.isToday)
                    val lunarColor = when {
                        !cell.isCurrentMonth -> LunarOutOfMonthColor
                        cell.chineseLabel.isSpecial -> LunarSpecialColor
                        else -> LunarNormalColor
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height((24f * uiScale).dp)
                            .then(
                                if (canTap) {
                                    Modifier.clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        onSelectDate(cell.date)
                                    }
                                } else {
                                    Modifier
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            if (cell.isToday) {
                                Box(
                                    modifier = Modifier
                                        .size((20f * uiScale).dp)
                                        .clip(CircleShape)
                                        .background(TodayCircleRed),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = cell.dayOfMonth.toString(),
                                        color = TodayTextColor,
                                        style = dayTextStyle.copy(fontWeight = FontWeight.Medium)
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size((20f * uiScale).dp)
                                        .then(
                                            if (isSelected) {
                                                Modifier
                                                    .clip(CircleShape)
                                                    .border(1.dp, MutedHeaderColor, CircleShape)
                                            } else {
                                                Modifier
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = cell.dayOfMonth.toString(),
                                        color = when {
                                            isSelected -> TodayTextColor
                                            cell.isCurrentMonth -> CurrentMonthDayColor
                                            else -> OutOfMonthDayColor
                                        },
                                        style = dayTextStyle.copy(
                                            fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Light
                                        )
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width((1f * uiScale).dp))

                            // Vertical Chinese lunar date / month name / solar term (节气)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                cell.chineseLabel.text.forEach { ch ->
                                    Text(
                                        text = ch.toString(),
                                        color = lunarColor,
                                        style = lunarCharStyle
                                    )
                                }
                            }
                        }

                        if (!cell.isToday && cell.isCurrentMonth && cell.hasEvents) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = (1f * uiScale).dp)
                                    .size((3f * uiScale).dp)
                                    .clip(CircleShape)
                                    .background(EventDotColor)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun buildMonthGrid(
    yearMonth: YearMonth,
    today: LocalDate,
    weekStartsOnMonday: Boolean,
    eventDaysInMonth: Set<Int>
): List<List<CalendarDayCell>> {
    val firstOfMonth = yearMonth.atDay(1)
    val leadingDays = if (weekStartsOnMonday) {
        firstOfMonth.dayOfWeek.value - DayOfWeek.MONDAY.value // Mon=0 .. Sun=6
    } else {
        firstOfMonth.dayOfWeek.value % 7 // Sun=0, Mon=1 .. Sat=6
    }

    val prevMonth = yearMonth.minusMonths(1)
    val nextMonth = yearMonth.plusMonths(1)
    val prevMonthLength = prevMonth.lengthOfMonth()
    val currentMonthLength = yearMonth.lengthOfMonth()

    val cells = mutableListOf<CalendarDayCell>()

    // Leading filler days from previous month
    for (i in leadingDays downTo 1) {
        val day = prevMonthLength - i + 1
        val date = prevMonth.atDay(day)
        cells.add(
            CalendarDayCell(
                date = date,
                dayOfMonth = day,
                isCurrentMonth = false,
                isToday = false,
                hasEvents = false,
                chineseLabel = ChineseCalendarHelper.getLabel(date)
            )
        )
    }

    // Current month days
    for (day in 1..currentMonthLength) {
        val date = yearMonth.atDay(day)
        cells.add(
            CalendarDayCell(
                date = date,
                dayOfMonth = day,
                isCurrentMonth = true,
                isToday = (date == today),
                hasEvents = eventDaysInMonth.contains(day),
                chineseLabel = ChineseCalendarHelper.getLabel(date)
            )
        )
    }

    // Trailing filler days from next month to complete the last week row
    var nextMonthDay = 1
    while (cells.size % 7 != 0) {
        val date = nextMonth.atDay(nextMonthDay)
        cells.add(
            CalendarDayCell(
                date = date,
                dayOfMonth = nextMonthDay++,
                isCurrentMonth = false,
                isToday = false,
                hasEvents = false,
                chineseLabel = ChineseCalendarHelper.getLabel(date)
            )
        )
    }

    return cells.chunked(7)
}

@Composable
private fun TodayAgendaList(
    events: List<CalendarEvent>,
    selectedDateLabel: String?,
    onResetToToday: () -> Unit,
    use24HourFormat: Boolean,
    hasCalendarPermission: Boolean,
    uiScale: Float,
    onRequestCalendarPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val timeFormatter = remember(use24HourFormat) {
        DateTimeFormatter.ofPattern(if (use24HourFormat) "HH:mm" else "h:mm a", Locale.US)
    }
    val zone = remember { ZoneId.systemDefault() }

    Column(modifier = modifier) {
        if (selectedDateLabel != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = (3f * uiScale).dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "$selectedDateLabel 日程",
                    color = MutedHeaderColor,
                    style = TextStyle(
                        fontSize = (10f * uiScale).sp,
                        lineHeight = (11f * uiScale).sp,
                        fontWeight = FontWeight.Normal,
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    )
                )
                Text(
                    text = "返回今日",
                    color = LunarSpecialColor,
                    style = TextStyle(
                        fontSize = (10f * uiScale).sp,
                        lineHeight = (11f * uiScale).sp,
                        fontWeight = FontWeight.Normal,
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { onResetToToday() }
                        .padding(horizontal = (6f * uiScale).dp, vertical = (1f * uiScale).dp)
                )
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                !hasCalendarPermission -> {
                    Text(
                        text = "需要日历读取权限（点击授权）",
                        color = MutedHeaderColor,
                        fontSize = (13f * uiScale).sp,
                        fontWeight = FontWeight.Light,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .clip(RoundedCornerShape((8f * uiScale).dp))
                            .clickable { onRequestCalendarPermission() }
                            .padding(horizontal = (12f * uiScale).dp, vertical = (8f * uiScale).dp)
                    )
                }

                events.isEmpty() -> {
                    Text(
                        text = if (selectedDateLabel != null) "${selectedDateLabel}无日程" else "今日无日程",
                        color = EmptyAgendaColor,
                        fontSize = (13f * uiScale).sp,
                        fontWeight = FontWeight.Light,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy((4f * uiScale).dp)
                    ) {
                        items(
                            items = events,
                            key = { "${it.id}_${it.startMillis}_${it.endMillis}" }
                        ) { event ->
                            AgendaEventCard(
                                event = event,
                                timeFormatter = timeFormatter,
                                zone = zone,
                                uiScale = uiScale
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgendaEventCard(
    event: CalendarEvent,
    timeFormatter: DateTimeFormatter,
    zone: ZoneId,
    uiScale: Float
) {
    // Gently tone down brightness (~18% toward black) for OLED comfort while preserving calendar hue.
    val cardColor = remember(event.color) { toneForOled(Color(event.color)) }
    val useDarkText = remember(cardColor) { shouldUseDarkText(cardColor) }
    val primaryTextColor = if (useDarkText) Color(0xFF111111) else Color(0xFFF0F0F0)
    val secondaryTextColor = if (useDarkText) Color(0xFF2B2B2B) else Color(0xFFD0D0D0)

    val timeLabel = remember(event.isAllDay, event.startMillis, event.endMillis, timeFormatter) {
        if (event.isAllDay) {
            "全天"
        } else {
            val start = Instant.ofEpochMilli(event.startMillis).atZone(zone).toLocalTime()
            val end = Instant.ofEpochMilli(event.endMillis).atZone(zone).toLocalTime()
            if (event.endMillis > event.startMillis) {
                "${start.format(timeFormatter)}–${end.format(timeFormatter)}"
            } else {
                start.format(timeFormatter)
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape((6f * uiScale).dp))
            .background(cardColor)
            .padding(horizontal = (8f * uiScale).dp, vertical = (4f * uiScale).dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = timeLabel,
            color = secondaryTextColor,
            style = TextStyle(
                fontSize = (9.5f * uiScale).sp,
                lineHeight = (11f * uiScale).sp,
                fontWeight = FontWeight.Normal,
                fontFeatureSettings = "tnum",
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            ),
            maxLines = 1,
            softWrap = false
        )
        Spacer(modifier = Modifier.width((6f * uiScale).dp))
        Text(
            text = event.title,
            color = primaryTextColor,
            style = TextStyle(
                fontSize = (10.5f * uiScale).sp,
                lineHeight = (12f * uiScale).sp,
                fontWeight = FontWeight.Medium,
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * Slightly darkens the system calendar color for comfortable OLED viewing
 * while retaining the exact recognizable hue.
 */
private fun toneForOled(color: Color, factor: Float = 0.82f): Color {
    return Color(
        red = (color.red * factor).coerceIn(0f, 1f),
        green = (color.green * factor).coerceIn(0f, 1f),
        blue = (color.blue * factor).coerceIn(0f, 1f),
        alpha = 1f
    )
}

/**
 * Computes WCAG 2.1 relative luminance to automatically choose crisp dark or light text
 * for any calendar source color.
 */
private fun shouldUseDarkText(background: Color): Boolean {
    fun linearize(channel: Float): Double {
        val c = channel.toDouble()
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    val argb = background.toArgb()
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f

    val luminance = 0.2126 * linearize(r) + 0.7152 * linearize(g) + 0.0722 * linearize(b)
    return luminance > 0.35
}
