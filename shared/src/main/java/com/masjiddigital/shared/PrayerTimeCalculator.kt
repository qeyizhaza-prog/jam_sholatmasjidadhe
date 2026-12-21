package com.masjiddigital.shared

import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

/**
 * Pure offline astronomical prayer time calculator using Kemenag RI standard:
 * - Fajr angle: 20.0 deg
 * - Isha angle: 18.0 deg
 * - Asr: Shafi'i (shadow factor = 1)
 * - Ihtiyati (safety margin): +2 minutes
 * - Imsak: Subuh - 10 minutes
 */
object PrayerTimeCalculator {

    fun timezoneOffsetFromName(timezone: String): Double {
        return when (timezone.trim().lowercase(Locale.US)) {
            "asia/jakarta", "asia/pontianak", "wib" -> 7.0
            "asia/makassar", "asia/ujung_pandang", "wita" -> 8.0
            "asia/jayapura", "wit" -> 9.0
            else -> TimeZone.getTimeZone(timezone).rawOffset / 3_600_000.0
        }
    }

    fun generateSchedules(
        latitude: Double,
        longitude: Double,
        timezoneOffsetHours: Double,
        daysCount: Int = 30,
        startCalendar: Calendar = Calendar.getInstance()
    ): List<PrayerScheduleDto> {
        val result = mutableListOf<PrayerScheduleDto>()
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = startCalendar.clone() as Calendar
        val nowMs = System.currentTimeMillis()

        for (i in 0 until daysCount) {
            val year = cal.get(Calendar.YEAR)
            val month = cal.get(Calendar.MONTH) + 1
            val day = cal.get(Calendar.DAY_OF_MONTH)
            val dateStr = sdf.format(cal.time)
            result.add(calculateForDate(dateStr, year, month, day, latitude, longitude, timezoneOffsetHours, nowMs))
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        return result
    }

    fun calculateForDate(
        dateStr: String,
        year: Int,
        month: Int,
        day: Int,
        latitude: Double,
        longitude: Double,
        tzOffset: Double,
        nowMs: Long = System.currentTimeMillis()
    ): PrayerScheduleDto {
        val jd = julianDate(year, month, day) - longitude / (15.0 * 24.0)
        val (decl, eqt) = sunPosition(jd + 0.5)

        val dhuhr = 12.0 + tzOffset - longitude / 15.0 - eqt
        val sunrise = dhuhr - hourAngle(0.833, latitude, decl) / 15.0
        val sunset = dhuhr + hourAngle(0.833, latitude, decl) / 15.0
        val fajr = dhuhr - hourAngle(20.0, latitude, decl) / 15.0
        val isha = dhuhr + hourAngle(18.0, latitude, decl) / 15.0
        val asr = dhuhr + asrHourAngle(1.0, latitude, decl) / 15.0

        // Kemenag RI ihtiyati (+2 min on obligatory prayers, -2 min on sunrise)
        val subuhMin = toMinutes(fajr) + 2
        val imsakMin = subuhMin - 10
        val syuruqMin = toMinutes(sunrise) - 2
        val dzuhurMin = toMinutes(dhuhr) + 2
        val asharMin = toMinutes(asr) + 2
        val maghribMin = toMinutes(sunset) + 2
        val isyaMin = toMinutes(isha) + 2

        return PrayerScheduleDto(
            id = dateStr,
            date = dateStr,
            imsak = formatMinutes(imsakMin),
            subuh = formatMinutes(subuhMin),
            syuruq = formatMinutes(syuruqMin),
            dzuhur = formatMinutes(dzuhurMin),
            ashar = formatMinutes(asharMin),
            maghrib = formatMinutes(maghribMin),
            isya = formatMinutes(isyaMin),
            createdAt = nowMs,
            updatedAt = nowMs
        )
    }

    private fun julianDate(year: Int, month: Int, day: Int): Double {
        var y = year
        var m = month
        if (m <= 2) {
            y -= 1
            m += 12
        }
        val a = floor(y / 100.0)
        val b = 2.0 - a + floor(a / 4.0)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + day + b - 1524.5
    }

    private fun sunPosition(jd: Double): Pair<Double, Double> {
        val d = jd - 2451545.0
        val g = fixAngle(357.529 + 0.98560028 * d)
        val q = fixAngle(280.459 + 0.98564736 * d)
        val l = fixAngle(q + 1.915 * sinDeg(g) + 0.020 * sinDeg(2.0 * g))
        val e = 23.439 - 0.00000036 * d
        val ra = atan2Deg(cosDeg(e) * sinDeg(l), cosDeg(l)) / 15.0
        val decl = asinDeg(sinDeg(e) * sinDeg(l))
        val eqt = q / 15.0 - fixHour(ra)
        return decl to eqt
    }

    private fun hourAngle(angleDeg: Double, lat: Double, decl: Double): Double {
        val numerator = -sinDeg(angleDeg) - sinDeg(lat) * sinDeg(decl)
        val denominator = cosDeg(lat) * cosDeg(decl)
        val ratio = (numerator / denominator).coerceIn(-1.0, 1.0)
        return acosDeg(ratio)
    }

    private fun asrHourAngle(factor: Double, lat: Double, decl: Double): Double {
        val angle = -acotDeg(factor + tanDeg(abs(lat - decl)))
        val numerator = sinDeg(angle) - sinDeg(lat) * sinDeg(decl)
        val denominator = cosDeg(lat) * cosDeg(decl)
        val ratio = (numerator / denominator).coerceIn(-1.0, 1.0)
        return acosDeg(ratio)
    }

    private fun toMinutes(hours: Double): Int = (fixHour(hours) * 60.0).roundToInt()

    private fun formatMinutes(totalMin: Int): String {
        val norm = ((totalMin % 1440) + 1440) % 1440
        return String.format(Locale.US, "%02d:%02d", norm / 60, norm % 60)
    }

    private fun fixAngle(a: Double): Double = a - 360.0 * floor(a / 360.0)
    private fun fixHour(h: Double): Double = h - 24.0 * floor(h / 24.0)
    private fun sinDeg(d: Double): Double = sin(Math.toRadians(d))
    private fun cosDeg(d: Double): Double = cos(Math.toRadians(d))
    private fun tanDeg(d: Double): Double = tan(Math.toRadians(d))
    private fun asinDeg(x: Double): Double = Math.toDegrees(asin(x))
    private fun acosDeg(x: Double): Double = Math.toDegrees(acos(x))
    private fun atan2Deg(y: Double, x: Double): Double = Math.toDegrees(atan2(y, x))
    private fun acotDeg(x: Double): Double = Math.toDegrees(atan(1.0 / x))
}
