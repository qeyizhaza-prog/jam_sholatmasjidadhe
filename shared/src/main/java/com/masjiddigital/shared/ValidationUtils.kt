package com.masjiddigital.shared

import java.io.InputStream
import java.net.InetAddress
import java.security.MessageDigest
import java.util.Locale

object ValidationUtils {
    private val DATE_REGEX = Regex("""^\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\d|3[01])$""")
    private val TIME_REGEX = Regex("""^([01]\d|2[0-3]):[0-5]\d$""")
    private val SAFE_FILENAME_REGEX = Regex("""^[a-zA-Z0-9._-]{1,128}$""")

    fun isValidDate(date: String): Boolean = DATE_REGEX.matches(date.trim())

    fun isValidTime(time: String): Boolean = TIME_REGEX.matches(time.trim())

    fun isSafeFileName(name: String): Boolean {
        if (name.contains("..") || name.contains("/") || name.contains("\\")) return false
        return SAFE_FILENAME_REGEX.matches(name)
    }

    fun getExtension(fileName: String): String =
        fileName.substringAfterLast('.', "").lowercase(Locale.US)

    fun isAllowedMedia(fileName: String, mimeType: String, sizeBytes: Long): Pair<Boolean, String?> {
        if (!isSafeFileName(fileName)) return false to "Nama file tidak valid atau mengandung karakter terlarang."
        val ext = getExtension(fileName)
        if (ext !in ProtocolConstants.ALLOWED_EXTENSIONS) {
            return false to "Ekstensi file .$ext tidak didukung (gunakan JPG, PNG, WebP, atau MP4)."
        }
        val normalizedMime = mimeType.lowercase(Locale.US).substringBefore(';').trim()
        if (normalizedMime !in ProtocolConstants.ALLOWED_MIMES) {
            return false to "MIME type $normalizedMime tidak didukung."
        }
        val isVideo = normalizedMime in ProtocolConstants.ALLOWED_VIDEO_MIMES
        val maxSize = if (isVideo) ProtocolConstants.MAX_VIDEO_SIZE_BYTES else ProtocolConstants.MAX_IMAGE_SIZE_BYTES
        if (sizeBytes <= 0 || sizeBytes > maxSize) {
            val maxMb = maxSize / (1024 * 1024)
            return false to "Ukuran file melebihi batas maksimum (${maxMb} MB)."
        }
        return true to null
    }

    fun sha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        var bytesRead: Int
        while (input.read(buffer).also { bytesRead = it } != -1) {
            digest.update(buffer, 0, bytesRead)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun isLocalLanAddress(address: InetAddress?): Boolean {
        if (address == null) return false
        if (address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress) {
            return true
        }
        val bytes = address.address
        if (bytes.size == 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            // 10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16, 169.254.0.0/16
            if (b0 == 10) return true
            if (b0 == 172 && b1 in 16..31) return true
            if (b0 == 192 && b1 == 168) return true
            if (b0 == 169 && b1 == 254) return true
        }
        return false
    }

    fun validatePrayerSchedule(s: PrayerScheduleDto): List<String> {
        val errors = mutableListOf<String>()
        if (!isValidDate(s.date)) errors.add("Tanggal tidak valid (${s.date}), gunakan YYYY-MM-DD.")
        val times = listOf(
            "Imsak" to s.imsak,
            "Subuh" to s.subuh,
            "Syuruq/Terbit" to s.syuruq,
            "Dzuhur" to s.dzuhur,
            "Ashar" to s.ashar,
            "Maghrib" to s.maghrib,
            "Isya" to s.isya
        )
        for ((label, value) in times) {
            if (!isValidTime(value)) {
                errors.add("Format waktu $label tidak valid ($value), gunakan HH:mm.")
            }
        }
        if (errors.isEmpty()) {
            val ordered = times.map { it.second }
            for (i in 0 until ordered.size - 1) {
                if (ordered[i] >= ordered[i + 1]) {
                    errors.add("Urutan waktu tidak kronologis antara ${times[i].first} (${ordered[i]}) dan ${times[i + 1].first} (${ordered[i + 1]}).")
                }
            }
        }
        return errors
    }

    data class CsvImportResult(
        val schedules: List<PrayerScheduleDto>,
        val errors: List<String>
    )

    /**
     * Parses CSV with columns:
     * tanggal,subuh,syuruq,dzuhur,ashar,maghrib,isya (or with imsak: tanggal,imsak,subuh,syuruq,dzuhur,ashar,maghrib,isya)
     */
    fun parsePrayerScheduleCsv(csvText: String, nowMs: Long = System.currentTimeMillis()): CsvImportResult {
        val lines = csvText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return CsvImportResult(emptyList(), listOf("File CSV kosong."))

        val schedules = mutableListOf<PrayerScheduleDto>()
        val errors = mutableListOf<String>()
        val seenDates = mutableSetOf<String>()

        var startIndex = 0
        val firstCols = lines.first().split(',', ';').map { it.trim().lowercase(Locale.US) }
        val hasHeader = firstCols.firstOrNull()?.contains("tanggal") == true || firstCols.firstOrNull()?.contains("date") == true
        val hasImsakCol = hasHeader && firstCols.any { it.contains("imsak") }
        if (hasHeader) startIndex = 1

        for (i in startIndex until lines.size) {
            val lineNum = i + 1
            val cols = lines[i].split(',', ';').map { it.trim() }
            val dto = when {
                cols.size >= 8 && (hasImsakCol || !hasHeader) -> {
                    PrayerScheduleDto(
                        id = cols[0],
                        date = cols[0],
                        imsak = cols[1],
                        subuh = cols[2],
                        syuruq = cols[3],
                        dzuhur = cols[4],
                        ashar = cols[5],
                        maghrib = cols[6],
                        isya = cols[7],
                        createdAt = nowMs,
                        updatedAt = nowMs
                    )
                }
                cols.size >= 7 -> {
                    val subuh = cols[1]
                    val computedImsak = subtractMinutes(subuh, 10)
                    PrayerScheduleDto(
                        id = cols[0],
                        date = cols[0],
                        imsak = computedImsak,
                        subuh = subuh,
                        syuruq = cols[2],
                        dzuhur = cols[3],
                        ashar = cols[4],
                        maghrib = cols[5],
                        isya = cols[6],
                        createdAt = nowMs,
                        updatedAt = nowMs
                    )
                }
                else -> {
                    errors.add("Baris $lineNum: jumlah kolom kurang (minimal 7 kolom: tanggal,subuh,syuruq,dzuhur,ashar,maghrib,isya).")
                    continue
                }
            }

            if (!seenDates.add(dto.date)) {
                errors.add("Baris $lineNum: tanggal duplikat (${dto.date}).")
                continue
            }

            val rowErrors = validatePrayerSchedule(dto)
            if (rowErrors.isNotEmpty()) {
                errors.add("Baris $lineNum: ${rowErrors.joinToString(" ")}")
            } else {
                schedules.add(dto)
            }
        }

        return CsvImportResult(schedules, errors)
    }

    private fun subtractMinutes(hhmm: String, minutes: Int): String {
        if (!isValidTime(hhmm)) return hhmm
        val parts = hhmm.split(':')
        val total = (parts[0].toInt() * 60 + parts[1].toInt() - minutes + 1440) % 1440
        return "%02d:%02d".format(Locale.US, total / 60, total % 60)
    }
}
