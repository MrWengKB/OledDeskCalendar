package com.oledcalendar

import android.icu.util.Calendar
import android.icu.util.ChineseCalendar
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.floor
import kotlin.math.sin

/**
 * Display label for a Gregorian date in the traditional Chinese calendar.
 */
data class ChineseDateLabel(
    /** Two-character Chinese text to display vertically (e.g., "冬至", "腊月", "十九"). */
    val text: String,
    /** True when this date is a solar term (节气) or the first day of a lunar month. */
    val isSpecial: Boolean
)

/**
 * Full Chinese calendar representation for the enlarged single-date card view.
 */
data class FullChineseDate(
    /** Full lunar date string (e.g., "农历冬月十九" or "农历闰四月初三"). */
    val lunarDateText: String,
    /** Solar term name (e.g., "冬至") if the date falls on a 节气, or null otherwise. */
    val solarTerm: String?
)

/**
 * Offline Chinese lunar calendar & 24 solar terms (二十四节气) helper.
 *
 * - Lunar month & day use Android's built-in ICU [ChineseCalendar] (API 24+).
 * - 24 solar terms use Meeus's apparent solar ecliptic longitude formula evaluated in UTC+8.
 */
object ChineseCalendarHelper {

    private val LUNAR_MONTH_NAMES = arrayOf(
        "正月", "二月", "三月", "四月", "五月", "六月",
        "七月", "八月", "九月", "十月", "冬月", "腊月"
    )

    private val LEAP_MONTH_SHORT_NAMES = arrayOf(
        "闰正", "闰二", "闰三", "闰四", "闰五", "闰六",
        "闰七", "闰八", "闰九", "闰十", "闰冬", "闰腊"
    )

    private val LUNAR_DAY_NAMES = arrayOf(
        "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
        "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
        "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十"
    )

    /**
     * Indexed by `floor(solarLongitudeDeg / 15.0) % 24`, starting at 0° = 春分.
     */
    private val SOLAR_TERMS = arrayOf(
        "春分", "清明", "谷雨", "立夏", "小满", "芒种",
        "夏至", "小暑", "大暑", "立秋", "处暑", "白露",
        "秋分", "寒露", "霜降", "立冬", "小雪", "大雪",
        "冬至", "小寒", "大寒", "立春", "雨水", "惊蛰"
    )

    private val CST_OFFSET: ZoneOffset = ZoneOffset.ofHours(8)

    /**
     * Returns the Chinese calendar display label for [date]:
     * 1. Solar term name (节气) if [date] falls on a solar term.
     * 2. Lunar month name (e.g. "腊月", "正月", "闰四") if [date] is the 1st of a lunar month.
     * 3. Lunar day name (e.g. "初二", "十五", "廿七") otherwise.
     */
    fun getLabel(date: LocalDate): ChineseDateLabel {
        val solarTerm = getSolarTerm(date)
        if (solarTerm != null) {
            return ChineseDateLabel(text = solarTerm, isSpecial = true)
        }

        // Evaluate at 12:00 UTC+8 to avoid any midnight or DST boundary ambiguity.
        val noonMillis = date.atTime(12, 0).toInstant(CST_OFFSET).toEpochMilli()
        val chineseCal = ChineseCalendar().apply {
            timeInMillis = noonMillis
        }

        val monthIndex = chineseCal.get(Calendar.MONTH).coerceIn(0, 11)
        val dayOfMonth = chineseCal.get(Calendar.DAY_OF_MONTH).coerceIn(1, 30)
        val isLeapMonth = chineseCal.get(ChineseCalendar.IS_LEAP_MONTH) != 0

        return if (dayOfMonth == 1) {
            val monthName = if (isLeapMonth) {
                LEAP_MONTH_SHORT_NAMES[monthIndex]
            } else {
                LUNAR_MONTH_NAMES[monthIndex]
            }
            ChineseDateLabel(text = monthName, isSpecial = true)
        } else {
            ChineseDateLabel(text = LUNAR_DAY_NAMES[dayOfMonth - 1], isSpecial = false)
        }
    }

    /**
     * Returns the full Chinese lunar date (e.g., "农历冬月十九") and optional 节气 name for [date].
     */
    fun getFullDate(date: LocalDate): FullChineseDate {
        val noonMillis = date.atTime(12, 0).toInstant(CST_OFFSET).toEpochMilli()
        val chineseCal = ChineseCalendar().apply {
            timeInMillis = noonMillis
        }

        val monthIndex = chineseCal.get(Calendar.MONTH).coerceIn(0, 11)
        val dayOfMonth = chineseCal.get(Calendar.DAY_OF_MONTH).coerceIn(1, 30)
        val isLeapMonth = chineseCal.get(ChineseCalendar.IS_LEAP_MONTH) != 0

        val monthName = if (isLeapMonth) {
            "闰${LUNAR_MONTH_NAMES[monthIndex]}"
        } else {
            LUNAR_MONTH_NAMES[monthIndex]
        }
        val dayName = LUNAR_DAY_NAMES[dayOfMonth - 1]

        return FullChineseDate(
            lunarDateText = "农历$monthName$dayName",
            solarTerm = getSolarTerm(date)
        )
    }

    /**
     * Returns the 节气 name if the Sun crosses a 15° ecliptic longitude boundary during [date] (UTC+8).
     */
    fun getSolarTerm(date: LocalDate): String? {
        val startEpochSec = date.atStartOfDay(CST_OFFSET).toEpochSecond()
        val endEpochSec = date.plusDays(1).atStartOfDay(CST_OFFSET).toEpochSecond()

        val sectorStart = solarSector(apparentSolarLongitudeDeg(startEpochSec))
        val sectorEnd = solarSector(apparentSolarLongitudeDeg(endEpochSec))

        return if (sectorStart != sectorEnd) {
            SOLAR_TERMS[sectorEnd]
        } else {
            null
        }
    }

    private fun solarSector(longitudeDeg: Double): Int {
        val normalized = ((longitudeDeg % 360.0) + 360.0) % 360.0
        return floor(normalized / 15.0).toInt() % 24
    }

    /**
     * Computes the Sun's apparent ecliptic longitude in degrees [0, 360) for a UTC epoch second
     * using Meeus's astronomical formula (accurate to ~0.01° across 1900–2100).
     */
    private fun apparentSolarLongitudeDeg(epochSeconds: Long): Double {
        val jd = epochSeconds / 86400.0 + 2440587.5
        val t = (jd - 2451545.0) / 36525.0

        val l0 = 280.46646 + t * (36000.76983 + 0.0003032 * t)
        val mDeg = 357.52911 + t * (35999.05029 - 0.0001537 * t)
        val mRad = Math.toRadians(mDeg)

        val c = (1.914602 - t * (0.004817 + 0.000014 * t)) * sin(mRad) +
            (0.019993 - 0.000101 * t) * sin(2.0 * mRad) +
            0.000289 * sin(3.0 * mRad)

        val trueLong = l0 + c
        val omegaRad = Math.toRadians(125.04 - 1934.136 * t)
        val apparentLong = trueLong - 0.00569 - 0.00478 * sin(omegaRad)

        return ((apparentLong % 360.0) + 360.0) % 360.0
    }
}
