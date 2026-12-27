package com.oledcalendar

import android.content.Context
import android.content.SharedPreferences
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.util.Locale

/**
 * Immutable snapshot of user-configurable desk calendar settings.
 */
data class AppSettings(
    /**
     * Calendar IDs enabled for display. `null` indicates no custom filter has been saved yet
     * (all available system calendars are shown by default).
     */
    val selectedCalendarIds: Set<Long>? = null,
    /** When false (default), screen stays always-on 24/7; when true, applies the schedule below. */
    val useKeepAwakeSchedule: Boolean = false,
    /** Minutes since midnight when screen keep-awake begins (default 08:00 = 480). */
    val keepAwakeStartMinutes: Int = 8 * 60,
    /** Minutes since midnight when screen keep-awake ends (default 18:00 = 1080). */
    val keepAwakeEndMinutes: Int = 18 * 60,
    /** When false, keep-awake only applies Monday–Friday. */
    val enableOnWeekends: Boolean = false,
    /** True for 24-hour clock (HH:mm), false for 12-hour clock (h:mm). */
    val use24HourFormat: Boolean = true,
    /** True for Monday-first calendar grid, false for Sunday-first. */
    val weekStartsOnMonday: Boolean = true,
    /** App window brightness override in [0.01f, 0.50f] for ultra-low OLED power. */
    val brightnessOverride: Float = 0.15f,
    /** Automatically switch all non-black UI to pure OLED red when ambient light is dark. */
    val nightRedModeEnabled: Boolean = true
) {
    /**
     * Evaluates whether the screen should currently be kept awake based on day of week
     * and the configured `[keepAwakeStartMinutes, keepAwakeEndMinutes)` window.
     */
    fun isWithinKeepAwakeSchedule(now: LocalDateTime = LocalDateTime.now()): Boolean {
        if (!useKeepAwakeSchedule) {
            return true
        }

        val isWeekend = now.dayOfWeek == DayOfWeek.SATURDAY || now.dayOfWeek == DayOfWeek.SUNDAY
        if (isWeekend && !enableOnWeekends) {
            return false
        }

        if (keepAwakeStartMinutes == keepAwakeEndMinutes) {
            return false
        }

        val currentMinutes = now.hour * 60 + now.minute
        return if (keepAwakeStartMinutes < keepAwakeEndMinutes) {
            currentMinutes in keepAwakeStartMinutes until keepAwakeEndMinutes
        } else {
            // Supports overnight ranges (e.g., 22:00 to 06:00).
            currentMinutes >= keepAwakeStartMinutes || currentMinutes < keepAwakeEndMinutes
        }
    }

    companion object {
        const val MIN_BRIGHTNESS = 0.01f
        const val MAX_BRIGHTNESS = 0.50f

        fun formatMinutesOfDay(totalMinutes: Int, use24Hour: Boolean = true): String {
            val clamped = totalMinutes.coerceIn(0, 23 * 60 + 59)
            val hour = clamped / 60
            val minute = clamped % 60
            return if (use24Hour) {
                String.format(Locale.US, "%02d:%02d", hour, minute)
            } else {
                val period = if (hour < 12) "AM" else "PM"
                val hour12 = when {
                    hour == 0 -> 12
                    hour > 12 -> hour - 12
                    else -> hour
                }
                String.format(Locale.US, "%d:%02d %s", hour12, minute, period)
            }
        }
    }
}

/**
 * Lightweight [SharedPreferences] wrapper for persisting [AppSettings] locally.
 */
class SettingsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSettings(): AppSettings {
        val hasCustomCalendars = prefs.getBoolean(KEY_HAS_CUSTOM_CALENDARS, false)
        val selectedIds: Set<Long>? = if (hasCustomCalendars) {
            prefs.getStringSet(KEY_SELECTED_CALENDAR_IDS, emptySet())
                ?.mapNotNull { it.toLongOrNull() }
                ?.toSet()
                ?: emptySet()
        } else {
            null
        }

        val useSchedule = prefs.getBoolean(KEY_USE_KEEP_AWAKE_SCHEDULE, false)
        val startMinutes = prefs.getInt(KEY_KEEP_AWAKE_START, 8 * 60).coerceIn(0, 1439)
        val endMinutes = prefs.getInt(KEY_KEEP_AWAKE_END, 18 * 60).coerceIn(0, 1439)
        val enableOnWeekends = prefs.getBoolean(KEY_ENABLE_ON_WEEKENDS, false)
        val use24Hour = prefs.getBoolean(KEY_USE_24_HOUR, true)
        val weekStartsOnMonday = prefs.getBoolean(KEY_WEEK_STARTS_MONDAY, true)
        val brightness = prefs.getFloat(KEY_BRIGHTNESS_OVERRIDE, 0.15f)
            .coerceIn(AppSettings.MIN_BRIGHTNESS, AppSettings.MAX_BRIGHTNESS)
        val nightRedMode = prefs.getBoolean(KEY_NIGHT_RED_MODE, true)

        return AppSettings(
            selectedCalendarIds = selectedIds,
            useKeepAwakeSchedule = useSchedule,
            keepAwakeStartMinutes = startMinutes,
            keepAwakeEndMinutes = endMinutes,
            enableOnWeekends = enableOnWeekends,
            use24HourFormat = use24Hour,
            weekStartsOnMonday = weekStartsOnMonday,
            brightnessOverride = brightness,
            nightRedModeEnabled = nightRedMode
        )
    }

    fun saveSettings(settings: AppSettings) {
        prefs.edit().apply {
            if (settings.selectedCalendarIds == null) {
                putBoolean(KEY_HAS_CUSTOM_CALENDARS, false)
                remove(KEY_SELECTED_CALENDAR_IDS)
            } else {
                putBoolean(KEY_HAS_CUSTOM_CALENDARS, true)
                putStringSet(
                    KEY_SELECTED_CALENDAR_IDS,
                    settings.selectedCalendarIds.map { it.toString() }.toSet()
                )
            }
            putBoolean(KEY_USE_KEEP_AWAKE_SCHEDULE, settings.useKeepAwakeSchedule)
            putInt(KEY_KEEP_AWAKE_START, settings.keepAwakeStartMinutes.coerceIn(0, 1439))
            putInt(KEY_KEEP_AWAKE_END, settings.keepAwakeEndMinutes.coerceIn(0, 1439))
            putBoolean(KEY_ENABLE_ON_WEEKENDS, settings.enableOnWeekends)
            putBoolean(KEY_USE_24_HOUR, settings.use24HourFormat)
            putBoolean(KEY_WEEK_STARTS_MONDAY, settings.weekStartsOnMonday)
            putFloat(
                KEY_BRIGHTNESS_OVERRIDE,
                settings.brightnessOverride.coerceIn(
                    AppSettings.MIN_BRIGHTNESS,
                    AppSettings.MAX_BRIGHTNESS
                )
            )
            putBoolean(KEY_NIGHT_RED_MODE, settings.nightRedModeEnabled)
            apply()
        }
    }

    companion object {
        private const val PREFS_NAME = "oled_desk_calendar_prefs"
        private const val KEY_HAS_CUSTOM_CALENDARS = "has_custom_calendar_selection"
        private const val KEY_SELECTED_CALENDAR_IDS = "selected_calendar_ids"
        private const val KEY_USE_KEEP_AWAKE_SCHEDULE = "use_keep_awake_schedule"
        private const val KEY_KEEP_AWAKE_START = "keep_awake_start_minutes"
        private const val KEY_KEEP_AWAKE_END = "keep_awake_end_minutes"
        private const val KEY_ENABLE_ON_WEEKENDS = "enable_on_weekends"
        private const val KEY_USE_24_HOUR = "use_24_hour_format"
        private const val KEY_WEEK_STARTS_MONDAY = "week_starts_on_monday"
        private const val KEY_BRIGHTNESS_OVERRIDE = "brightness_override"
        private const val KEY_NIGHT_RED_MODE = "night_red_mode_enabled"
    }
}
