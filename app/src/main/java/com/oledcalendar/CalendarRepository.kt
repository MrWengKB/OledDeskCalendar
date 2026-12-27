package com.oledcalendar

import android.content.ContentResolver
import android.content.ContentUris
import android.provider.CalendarContract
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Represents a local or OS-synced calendar source from Android's Calendar Provider.
 */
data class CalendarAccount(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val color: Int
)

/**
 * Represents a single expanded event instance for today's agenda.
 */
data class CalendarEvent(
    val id: Long,
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val isAllDay: Boolean,
    val color: Int,
    val calendarId: Long
)

/**
 * Combined calendar data for the current view:
 * - [eventsByDayInMonth]: map from day-of-month (1..31) to sorted events occurring on that date
 */
data class MonthCalendarData(
    val eventsByDayInMonth: Map<Int, List<CalendarEvent>> = emptyMap()
) {
    val eventDaysInMonth: Set<Int> get() = eventsByDayInMonth.keys

    fun eventsForDay(dayOfMonth: Int): List<CalendarEvent> =
        eventsByDayInMonth[dayOfMonth].orEmpty()
}

/**
 * Offline-only data layer reading directly from Android's local [CalendarContract].
 * Uses [CalendarContract.Instances] so recurring events are properly expanded by the OS.
 */
class CalendarRepository(private val contentResolver: ContentResolver) {

    companion object {
        private const val DEFAULT_FALLBACK_COLOR = 0xFF546E7A.toInt()
        private const val ONE_DAY_MILLIS = 86_400_000L
    }

    /**
     * Returns all calendars registered in the system Calendar Provider, ordered by display name.
     */
    fun getAvailableCalendars(): List<CalendarAccount> {
        val calendars = mutableListOf<CalendarAccount>()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.CALENDAR_COLOR
        )

        try {
            contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                null,
                null,
                "${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME)
                val accountIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_NAME)
                val colorIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_COLOR)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIdx)
                    val displayName = cursor.getString(nameIdx)?.takeIf { it.isNotBlank() } ?: "Calendar #$id"
                    val accountName = cursor.getString(accountIdx).orEmpty()
                    val rawColor = cursor.getInt(colorIdx)
                    calendars.add(
                        CalendarAccount(
                            id = id,
                            displayName = displayName,
                            accountName = accountName,
                            color = normalizeOpaqueColor(rawColor)
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        }

        return calendars
    }

    /**
     * Queries [CalendarContract.Instances] for the entire month containing [referenceDate],
     * extracting both today's agenda and the set of days in the month that have events.
     *
     * @param selectedCalendarIds Set of calendar IDs to include, or `null` to include all calendars.
     * @param referenceDate The local date considered "today" (defaults to [LocalDate.now]).
     */
    fun getCalendarData(
        selectedCalendarIds: Set<Long>?,
        referenceDate: LocalDate = LocalDate.now()
    ): MonthCalendarData {
        // Empty non-null selection means user explicitly disabled all calendars.
        if (selectedCalendarIds != null && selectedCalendarIds.isEmpty()) {
            return MonthCalendarData()
        }

        val zone = ZoneId.systemDefault()
        val firstDayOfMonth = referenceDate.withDayOfMonth(1)
        val firstDayNextMonth = firstDayOfMonth.plusMonths(1)

        // Pad query window by ±1 day so UTC-stored all-day events are never missed in non-UTC timezones.
        val queryStartMillis = firstDayOfMonth.atStartOfDay(zone).toInstant().toEpochMilli() - ONE_DAY_MILLIS
        val queryEndMillis = firstDayNextMonth.atStartOfDay(zone).toInstant().toEpochMilli() + ONE_DAY_MILLIS

        val instancesUri = CalendarContract.Instances.CONTENT_URI.buildUpon().apply {
            ContentUris.appendId(this, queryStartMillis)
            ContentUris.appendId(this, queryEndMillis)
        }.build()

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.DISPLAY_COLOR,
            CalendarContract.Instances.CALENDAR_COLOR,
            CalendarContract.Instances.CALENDAR_ID
        )

        val selection = if (selectedCalendarIds != null) {
            val placeholders = selectedCalendarIds.joinToString(",") { "?" }
            "${CalendarContract.Instances.CALENDAR_ID} IN ($placeholders)"
        } else {
            null
        }
        val selectionArgs = selectedCalendarIds?.map { it.toString() }?.toTypedArray()

        val eventsByDayMutable = mutableMapOf<Int, MutableList<CalendarEvent>>()

        try {
            contentResolver.query(
                instancesUri,
                projection,
                selection,
                selectionArgs,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                val eventIdIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_ID)
                val titleIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                val beginIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
                val endIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.END)
                val allDayIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
                val displayColorIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.DISPLAY_COLOR)
                val calendarColorIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_COLOR)
                val calendarIdIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_ID)

                while (cursor.moveToNext()) {
                    val eventId = cursor.getLong(eventIdIdx)
                    val title = cursor.getString(titleIdx)?.takeIf { it.isNotBlank() } ?: "(无标题)"
                    val begin = cursor.getLong(beginIdx)
                    val end = cursor.getLong(endIdx)
                    val isAllDay = cursor.getInt(allDayIdx) != 0
                    val displayColor = cursor.getInt(displayColorIdx)
                    val calendarColor = cursor.getInt(calendarColorIdx)
                    val calendarId = cursor.getLong(calendarIdIdx)

                    // Prefer DISPLAY_COLOR (includes per-event override), falling back to CALENDAR_COLOR.
                    val resolvedColor = normalizeOpaqueColor(
                        if (displayColor != 0) displayColor else calendarColor
                    )

                    if (isAllDay) {
                        // Android stores all-day event timestamps at UTC midnight with exclusive end date.
                        val startDateUtc = Instant.ofEpochMilli(begin).atZone(ZoneOffset.UTC).toLocalDate()
                        val rawEndDateUtc = Instant.ofEpochMilli(end).atZone(ZoneOffset.UTC).toLocalDate()
                        val endDateExclusive = if (rawEndDateUtc.isAfter(startDateUtc)) {
                            rawEndDateUtc
                        } else {
                            startDateUtc.plusDays(1)
                        }

                        val event = CalendarEvent(
                            id = eventId,
                            title = title,
                            startMillis = begin,
                            endMillis = end,
                            isAllDay = true,
                            color = resolvedColor,
                            calendarId = calendarId
                        )

                        // Record this all-day event on every day in the target month it spans.
                        var dayCursor = if (startDateUtc.isBefore(firstDayOfMonth)) firstDayOfMonth else startDateUtc
                        val clampedEnd = if (endDateExclusive.isAfter(firstDayNextMonth)) firstDayNextMonth else endDateExclusive
                        while (dayCursor.isBefore(clampedEnd)) {
                            eventsByDayMutable.getOrPut(dayCursor.dayOfMonth) { mutableListOf() }.add(event)
                            dayCursor = dayCursor.plusDays(1)
                        }
                    } else {
                        val effectiveEnd = if (end > begin) end else begin
                        val startLocalDate = Instant.ofEpochMilli(begin).atZone(zone).toLocalDate()
                        // Subtract 1ms from end when it lands exactly at midnight so it doesn't bleed into next day.
                        val endLocalDate = Instant.ofEpochMilli((effectiveEnd - 1L).coerceAtLeast(begin))
                            .atZone(zone)
                            .toLocalDate()

                        val event = CalendarEvent(
                            id = eventId,
                            title = title,
                            startMillis = begin,
                            endMillis = effectiveEnd,
                            isAllDay = false,
                            color = resolvedColor,
                            calendarId = calendarId
                        )

                        var dayCursor = if (startLocalDate.isBefore(firstDayOfMonth)) firstDayOfMonth else startLocalDate
                        val lastMonthDay = firstDayNextMonth.minusDays(1)
                        val clampedEnd = if (endLocalDate.isAfter(lastMonthDay)) lastMonthDay else endLocalDate
                        while (!dayCursor.isAfter(clampedEnd)) {
                            eventsByDayMutable.getOrPut(dayCursor.dayOfMonth) { mutableListOf() }.add(event)
                            dayCursor = dayCursor.plusDays(1)
                        }
                    }
                }
            }
        } catch (_: SecurityException) {
            return MonthCalendarData()
        }

        // Sort each day's events: all-day first (by title), then timed events chronologically.
        val eventComparator = compareByDescending<CalendarEvent> { it.isAllDay }
            .thenBy { if (it.isAllDay) 0L else it.startMillis }
            .thenBy { it.endMillis }
            .thenBy { it.title }

        val sortedMap = eventsByDayMutable.mapValues { (_, list) ->
            list.sortedWith(eventComparator)
        }

        return MonthCalendarData(eventsByDayInMonth = sortedMap)
    }

    private fun normalizeOpaqueColor(rawColor: Int): Int {
        return if (rawColor == 0) {
            DEFAULT_FALLBACK_COLOR
        } else {
            rawColor or 0xFF000000.toInt()
        }
    }
}
