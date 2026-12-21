package com.masjiddigital.admin.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.masjiddigital.shared.AppSupportInfo
import com.masjiddigital.shared.MosqueSettingsDto

@Composable
fun SettingsScreen(
    settings: MosqueSettingsDto,
    onSave: (MosqueSettingsDto) -> Unit
) {
    val context = LocalContext.current
    var name by remember(settings) { mutableStateOf(settings.mosqueName) }
    var address by remember(settings) { mutableStateOf(settings.mosqueAddress) }
    var timezone by remember(settings) { mutableStateOf(settings.timezone) }
    var gregorianOffset by remember(settings) { mutableStateOf(settings.gregorianOffsetDays.toString()) }
    var hijriOffset by remember(settings) { mutableStateOf(settings.hijriOffsetDays.toString()) }
    var clockCorr by remember(settings) { mutableStateOf(settings.clockCorrectionMinutes.toString()) }
    var slideDuration by remember(settings) { mutableStateOf(settings.defaultSlideDurationSec.toString()) }
    var posterInterval by remember(settings) { mutableStateOf(settings.posterIntervalMinutes.toString()) }
    var slideTransition by remember(settings) { mutableStateOf(settings.slideTransitionStyle) }
    var iqomahEnabled by remember(settings) { mutableStateOf(settings.iqomahEnabled) }
    var iqomahMinutes by remember(settings) { mutableStateOf(settings.iqomahMinutes.toString()) }
    var prayerBreakEnabled by remember(settings) { mutableStateOf(settings.prayerBreakEnabled) }
    var prayerBreakMinutes by remember(settings) { mutableStateOf(settings.prayerBreakMinutes.toString()) }
    var powerSaveEnabled by remember(settings) { mutableStateOf(settings.powerSaveEnabled) }
    var powerSaveStartTime by remember(settings) { mutableStateOf(settings.powerSaveStartTime) }
    var powerSaveDurationHours by remember(settings) { mutableStateOf(settings.powerSaveDurationHours.toString()) }
    var jumatModeEnabled by remember(settings) { mutableStateOf(settings.jumatModeEnabled) }
    var jumatKhutbahMinutes by remember(settings) { mutableStateOf(settings.jumatKhutbahMinutes.toString()) }
    var jumatKhatibName by remember(settings) { mutableStateOf(settings.jumatKhatibName) }
    var fadhilahEnabled by remember(settings) { mutableStateOf(settings.fadhilahEnabled) }
    var fadhilahLeadMinutes by remember(settings) { mutableStateOf(settings.fadhilahLeadMinutes.toString()) }
    var tarhimEnabled by remember(settings) { mutableStateOf(settings.tarhimEnabled) }
    var tarhimLeadMinutes by remember(settings) { mutableStateOf(settings.tarhimLeadMinutes.toString()) }
    var cameraDisplayEnabled by remember(settings) { mutableStateOf(settings.cameraDisplayEnabled) }
    var cameraDisplayMode by remember(settings) { mutableStateOf(settings.cameraDisplayMode) }
    var cameraZoomPercent by remember(settings) { mutableStateOf(settings.cameraZoomPercent.toString()) }
    var cameraOffsetX by remember(settings) { mutableStateOf(settings.cameraOffsetX.toString()) }
    var cameraOffsetY by remember(settings) { mutableStateOf(settings.cameraOffsetY.toString()) }
    var cameraRotation by remember(settings) { mutableStateOf(settings.cameraRotation) }
    var cameraMirror by remember(settings) { mutableStateOf(settings.cameraMirror) }
    var cameraBrightness by remember(settings) { mutableStateOf(settings.cameraBrightness.toString()) }
    var cameraContrast by remember(settings) { mutableStateOf(settings.cameraContrast.toString()) }
    var displayTheme by remember(settings) { mutableStateOf(settings.displayTheme) }
    var colorPalette by remember(settings) { mutableStateOf(settings.colorPalette) }
    var showSeconds by remember(settings) { mutableStateOf(settings.showSeconds) }
    var muadzinMode by remember(settings) { mutableStateOf(settings.muadzinMode) }
    var audioMuted by remember(settings) { mutableStateOf(settings.audioMuted) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Identitas & Tampilan Masjid", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

        Text("Tema Layar TV", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = NavyHeader)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            FilterChip(
                selected = displayTheme == "AL_JABBAR",
                onClick = { displayTheme = "AL_JABBAR" },
                label = { Text("Modern Frosted") },
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = displayTheme == "ROYAL_ANALOG",
                onClick = { displayTheme = "ROYAL_ANALOG" },
                label = { Text("Royal Blue Analog") },
                modifier = Modifier.weight(1f)
            )
        }

        Text("Palet Warna", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = NavyHeader)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
        ) {
            listOf(
                "DEFAULT" to "Klasik",
                "EMERALD_GOLD" to "Zamrud",
                "ROYAL_BLUE" to "Biru Royal",
                "MAROON_GOLD" to "Marun",
                "TEAL_DARK" to "Toska"
            ).forEach { (code, label) ->
                FilterChip(
                    selected = colorPalette == code,
                    onClick = { colorPalette = code },
                    label = { Text(label) }
                )
            }
        }

        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nama Masjid") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Alamat / Subjudul") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = timezone, onValueChange = { timezone = it }, label = { Text("Zona Waktu (mis. Asia/Jakarta)") }, modifier = Modifier.fillMaxWidth())

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = gregorianOffset, onValueChange = { gregorianOffset = it }, label = { Text("Adjust Masehi (+/-)") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = hijriOffset, onValueChange = { hijriOffset = it }, label = { Text("Adjust Hijriah (+/-)") }, modifier = Modifier.weight(1f))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = clockCorr, onValueChange = { clockCorr = it }, label = { Text("Koreksi Jam (menit)") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = slideDuration, onValueChange = { slideDuration = it }, label = { Text("Durasi Slide (dtk)") }, modifier = Modifier.weight(1f))
        }

        OutlinedTextField(
            value = posterInterval,
            onValueChange = { posterInterval = it },
            label = { Text("Interval Poster Berjalan (menit, 0 = terus-menerus)") },
            modifier = Modifier.fillMaxWidth()
        )

        Text("Style Transisi Slide (JPG/PNG/WebP/MP4)", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = NavyHeader)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
        ) {
            listOf(
                "FADE" to "Fade Halus",
                "SLIDE_LEFT" to "Geser Kiri",
                "SLIDE_UP" to "Geser Atas",
                "ZOOM" to "Zoom",
                "FLIP" to "Flip 3D"
            ).forEach { (code, label) ->
                FilterChip(
                    selected = slideTransition == code,
                    onClick = { slideTransition = code },
                    label = { Text(label) }
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = iqomahMinutes, onValueChange = { iqomahMinutes = it }, label = { Text("Countdown Iqomah (mnt)") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = prayerBreakMinutes, onValueChange = { prayerBreakMinutes = it }, label = { Text("Break Sholat (mnt)") }, modifier = Modifier.weight(1f))
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Mode Senyap Hemat Energi Malam")
            Switch(checked = powerSaveEnabled, onCheckedChange = { powerSaveEnabled = it })
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = powerSaveStartTime, onValueChange = { powerSaveStartTime = it }, label = { Text("Mulai (HH:mm)") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = powerSaveDurationHours, onValueChange = { powerSaveDurationHours = it }, label = { Text("Durasi (jam)") }, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = {
                val cur = (powerSaveDurationHours.toIntOrNull() ?: 5).coerceIn(1, 18)
                powerSaveDurationHours = (cur - 1).coerceAtLeast(1).toString()
            }) { Text("-") }
            OutlinedButton(onClick = {
                val cur = (powerSaveDurationHours.toIntOrNull() ?: 5).coerceIn(1, 18)
                powerSaveDurationHours = (cur + 1).coerceAtMost(18).toString()
            }) { Text("+") }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Aktifkan Mode Iqomah Countdown")
            Switch(checked = iqomahEnabled, onCheckedChange = { iqomahEnabled = it })
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Aktifkan Mode Break Sholat")
            Switch(checked = prayerBreakEnabled, onCheckedChange = { prayerBreakEnabled = it })
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Mode Khutbah & Sholat Jumat")
            Switch(checked = jumatModeEnabled, onCheckedChange = { jumatModeEnabled = it })
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = jumatKhutbahMinutes, onValueChange = { jumatKhutbahMinutes = it }, label = { Text("Khutbah Jumat (mnt)") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = jumatKhatibName, onValueChange = { jumatKhatibName = it }, label = { Text("Nama Khatib (opsional)") }, modifier = Modifier.weight(1.4f))
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Aktifkan Fadhilah Sholat (+ Kitab)")
            Switch(checked = fadhilahEnabled, onCheckedChange = { fadhilahEnabled = it })
        }

        OutlinedTextField(
            value = fadhilahLeadMinutes,
            onValueChange = { fadhilahLeadMinutes = it },
            label = { Text("Tampil Fadhilah Menjelang Adzan (menit)") },
            modifier = Modifier.fillMaxWidth()
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Aktifkan Tarhim Sebelum Adzan")
            Switch(checked = tarhimEnabled, onCheckedChange = { tarhimEnabled = it })
        }

        OutlinedTextField(
            value = tarhimLeadMinutes,
            onValueChange = { tarhimLeadMinutes = it },
            label = { Text("Mulai Tarhim Sebelum Adzan (menit, default 18)") },
            modifier = Modifier.fillMaxWidth()
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text("Display Camera Output Poster & Adjustment Display", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyHeader)

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Aktifkan Live Camera Output (USB/HDMI)")
            Switch(checked = cameraDisplayEnabled, onCheckedChange = { cameraDisplayEnabled = it })
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
        ) {
            listOf(
                "CENTER_SCREEN" to "Tengah",
                "FULL_SCREEN" to "Full+HF",
                "FULL_SCREEN_PURE" to "Full Penuh"
            ).forEach { (code, label) ->
                FilterChip(
                    selected = cameraDisplayMode == code,
                    onClick = { cameraDisplayMode = code },
                    label = { Text(label) }
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = cameraZoomPercent, onValueChange = { cameraZoomPercent = it }, label = { Text("Zoom (50-200%)") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = cameraOffsetX, onValueChange = { cameraOffsetX = it }, label = { Text("Geser X") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = cameraOffsetY, onValueChange = { cameraOffsetY = it }, label = { Text("Geser Y") }, modifier = Modifier.weight(1f))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = cameraBrightness, onValueChange = { cameraBrightness = it }, label = { Text("Cerah (-50..50)") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = cameraContrast, onValueChange = { cameraContrast = it }, label = { Text("Kontras (50-200%)") }, modifier = Modifier.weight(1f))
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { cameraRotation = (cameraRotation + 90) % 360 }) {
                Text("Rotasi: ${cameraRotation}°")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Mirror Flip")
                Spacer(Modifier.width(6.dp))
                Switch(checked = cameraMirror, onCheckedChange = { cameraMirror = it })
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Tampilkan Badge Mode Muadzin")
            Switch(checked = muadzinMode, onCheckedChange = { muadzinMode = it })
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Senyapkan Audio (Mute)")
            Switch(checked = audioMuted, onCheckedChange = { audioMuted = it })
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Tampilkan Detik pada Jam Utama")
            Switch(checked = showSeconds, onCheckedChange = { showSeconds = it })
        }

        Button(
            onClick = {
                onSave(
                    settings.copy(
                        mosqueName = name.trim().ifBlank { "MASJID AL-JABBAR" },
                        mosqueAddress = address.trim(),
                        timezone = timezone.trim().ifBlank { "Asia/Jakarta" },
                        gregorianOffsetDays = gregorianOffset.toIntOrNull() ?: 0,
                        hijriOffsetDays = hijriOffset.toIntOrNull() ?: 0,
                        clockCorrectionMinutes = clockCorr.toIntOrNull() ?: 0,
                        defaultSlideDurationSec = (slideDuration.toIntOrNull() ?: 10).coerceIn(3, 120),
                        posterIntervalMinutes = (posterInterval.toIntOrNull() ?: 0).coerceIn(0, 240),
                        slideTransitionStyle = slideTransition,
                        iqomahEnabled = iqomahEnabled,
                        iqomahMinutes = (iqomahMinutes.toIntOrNull() ?: 10).coerceIn(1, 60),
                        prayerBreakEnabled = prayerBreakEnabled,
                        prayerBreakMinutes = (prayerBreakMinutes.toIntOrNull() ?: 15).coerceIn(1, 60),
                        powerSaveEnabled = powerSaveEnabled,
                        powerSaveStartTime = powerSaveStartTime.trim().ifBlank { "22:00" },
                        powerSaveDurationHours = (powerSaveDurationHours.toIntOrNull() ?: 5).coerceIn(1, 18),
                        jumatModeEnabled = jumatModeEnabled,
                        jumatKhutbahMinutes = (jumatKhutbahMinutes.toIntOrNull() ?: 35).coerceIn(5, 90),
                        jumatKhatibName = jumatKhatibName.trim(),
                        fadhilahEnabled = fadhilahEnabled,
                        fadhilahLeadMinutes = (fadhilahLeadMinutes.toIntOrNull() ?: 15).coerceIn(1, 60),
                        tarhimEnabled = tarhimEnabled,
                        tarhimLeadMinutes = (tarhimLeadMinutes.toIntOrNull() ?: 18).coerceIn(1, 60),
                        cameraDisplayEnabled = cameraDisplayEnabled,
                        cameraDisplayMode = cameraDisplayMode,
                        cameraZoomPercent = (cameraZoomPercent.toIntOrNull() ?: 100).coerceIn(50, 200),
                        cameraOffsetX = (cameraOffsetX.toIntOrNull() ?: 0).coerceIn(-300, 300),
                        cameraOffsetY = (cameraOffsetY.toIntOrNull() ?: 0).coerceIn(-300, 300),
                        cameraRotation = cameraRotation,
                        cameraMirror = cameraMirror,
                        cameraBrightness = (cameraBrightness.toIntOrNull() ?: 0).coerceIn(-50, 50),
                        cameraContrast = (cameraContrast.toIntOrNull() ?: 100).coerceIn(50, 200),
                        displayTheme = displayTheme,
                        colorPalette = colorPalette,
                        showSeconds = showSeconds,
                        muadzinMode = muadzinMode,
                        audioMuted = audioMuted
                    )
                )
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Simpan Pengaturan Lokal")
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Panduan Koneksi Offline (LAN / Hotspot)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("1. Utama: Hubungkan HP dan TV Box ke router Wi-Fi lokal yang sama (tanpa internet). Pastikan AP/Client Isolation pada router NONAKTIF.", fontSize = 12.sp, color = Color.DarkGray)
                Text("2. Alternatif: Aktifkan Hotspot HP, lalu sambungkan TV Box ke Wi-Fi Hotspot HP tersebut.", fontSize = 12.sp, color = Color.DarkGray)
                Text("3. Fallback: Bluetooth hanya tersedia jika TV Box mendukung Bluetooth Classic RFCOMM.", fontSize = 12.sp, color = Color.DarkGray)
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFFFFFBEB)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Favorite, contentDescription = null, tint = CrimsonAlert, modifier = Modifier.size(18.dp))
                    Text("Support & Donasi Pengembangan Sistem", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = NavyHeader)
                }
                Text(
                    "Dukung pengembangan sistem Masjid Digital agar terus bermanfaat bagi masjid-masjid di Indonesia. Hubungi pengembang untuk donasi, saran, atau bantuan teknis:",
                    fontSize = 12.sp,
                    color = Color.DarkGray
                )
                Text("WhatsApp: ${AppSupportInfo.SUPPORT_WHATSAPP_DISPLAY}", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text("Email: ${AppSupportInfo.SUPPORT_EMAIL}", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(AppSupportInfo.SUPPORT_WHATSAPP_URL))
                            runCatching { context.startActivity(intent) }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Chat WhatsApp")
                    }
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${AppSupportInfo.SUPPORT_EMAIL}")).apply {
                                putExtra(Intent.EXTRA_SUBJECT, "Support & Donasi Masjid Digital")
                            }
                            runCatching { context.startActivity(intent) }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Kirim Email")
                    }
                }

                Text(
                    text = "${AppSupportInfo.COPYRIGHT_TEXT} • Masjid Digital Offline Prayer Display",
                    fontSize = 11.sp,
                    color = Color.Gray,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp)
                )
            }
        }
    }
}
