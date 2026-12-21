package com.masjiddigital.shared

import java.util.Calendar
import java.util.Locale
import kotlin.math.floor

object HijriDateUtils {
    private val HIJRI_MONTHS = arrayOf(
        "Muharram", "Safar", "Rabiul Awal", "Rabiul Akhir",
        "Jumadil Awal", "Jumadil Akhir", "Rajab", "Syaban",
        "Ramadhan", "Syawal", "Dzulkaidah", "Dzulhijjah"
    )

    fun formatHijriDate(calendar: Calendar, offsetDays: Int = 0): String {
        val cal = calendar.clone() as Calendar
        if (offsetDays != 0) cal.add(Calendar.DAY_OF_MONTH, offsetDays)
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val month = cal.get(Calendar.MONTH) + 1
        val year = cal.get(Calendar.YEAR)
        val (hDay, hMonth, hYear) = gregorianToHijri(year, month, day)
        val monthName = HIJRI_MONTHS.getOrElse(hMonth - 1) { "Muharram" }
        return String.format(Locale.US, "%02d %s %d", hDay, monthName, hYear)
    }

    fun gregorianToHijri(gYear: Int, gMonth: Int, gDay: Int): Triple<Int, Int, Int> {
        var m = gMonth
        var y = gYear
        if (m < 3) {
            y -= 1
            m += 12
        }
        val a = floor(y / 100.0)
        val b = 2.0 - a + floor(a / 4.0)
        val jd = floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + gDay + b - 1524.5

        val l = floor(jd - 1948439.5) + 10632.0
        val n = floor((l - 1.0) / 10631.0)
        val l2 = l - 10631.0 * n + 354.0
        val j = (floor((10985.0 - l2) / 5316.0)) * (floor((50.0 * l2) / 17719.0)) +
            (floor(l2 / 5670.0)) * (floor((43.0 * l2) / 15238.0))
        val l3 = l2 - (floor((30.0 - j) / 15.0)) * (floor((17719.0 * j) / 50.0)) -
            (floor(j / 16.0)) * (floor((15238.0 * j) / 43.0)) + 29.0

        val hMonth = floor((24.0 * l3) / 709.0).toInt().coerceIn(1, 12)
        val hDay = (l3 - floor((709.0 * hMonth) / 24.0)).toInt().coerceIn(1, 30)
        val hYear = (30.0 * n + j - 30.0).toInt()
        return Triple(hDay, hMonth, hYear)
    }
}
