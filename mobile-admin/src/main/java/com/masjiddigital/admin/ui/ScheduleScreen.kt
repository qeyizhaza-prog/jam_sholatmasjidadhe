package com.masjiddigital.admin.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.masjiddigital.admin.data.TrackedItem
import com.masjiddigital.shared.PrayerScheduleDto
import com.masjiddigital.shared.PrayerTimeCalculator
import com.masjiddigital.shared.SyncState
import com.masjiddigital.shared.ValidationUtils
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun ScheduleScreen(
    schedules: List<TrackedItem<PrayerScheduleDto>>,
    defaultLat: Double,
    defaultLng: Double,
    defaultTimezone: String,
    onSaveSchedule: (PrayerScheduleDto) -> Unit,
    onGenerateFromCoordinates: (lat: Double, lng: Double, tzOffset: Double) -> Unit,
    onDeleteSchedule: (String) -> Unit,
    onPickCsvFile: () -> Unit
) {
    var editingSchedule by remember { mutableStateOf<PrayerScheduleDto?>(null) }
    var showCoordDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = {
                    val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                    editingSchedule = PrayerScheduleDto(
                        id = today, date = today,
                        imsak = "03:47", subuh = "03:57", syuruq = "05:17",
                        dzuhur = "11:42", ashar = "15:08", maghrib = "17:59", isya = "19:15"
                    )
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Manual", fontSize = 12.sp)
            }

            OutlinedButton(onClick = { showCoordDialog = true }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Koordinat", fontSize = 12.sp)
            }

            OutlinedButton(onClick = onPickCsvFile, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("CSV", fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(12.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(schedules, key = { it.data.id }) { item ->
                val s = item.data
                Card(
                    onClick = { editingSchedule = s },
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(1.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(s.date, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                if (item.syncState != SyncState.UNCHANGED) {
                                    Badge(containerColor = GoldAccent) { Text(item.syncState, color = Color.Black) }
                                }
                            }
                            IconButton(onClick = { onDeleteSchedule(s.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Hapus", tint = CrimsonAlert)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Imsak ${s.imsak} • Subuh ${s.subuh} • Terbit ${s.syuruq}\nDzuhur ${s.dzuhur} • Ashar ${s.ashar} • Maghrib ${s.maghrib} • Isya ${s.isya}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.DarkGray
                        )
                    }
                }
            }
        }
    }

    if (showCoordDialog) {
        var latText by remember { mutableStateOf(defaultLat.toString()) }
        var lngText by remember { mutableStateOf(defaultLng.toString()) }
        var tzText by remember { mutableStateOf(PrayerTimeCalculator.timezoneOffsetFromName(defaultTimezone).toInt().toString()) }
        var coordError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showCoordDialog = false },
            title = { Text("Sinkron Jadwal dari Koordinat") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Hitung otomatis jadwal sholat 30 hari offline (standar Kemenag RI):",
                        fontSize = 12.sp,
                        color = Color.DarkGray
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AssistChip(onClick = { latText = "-7.8014"; lngText = "110.3647"; tzText = "7" }, label = { Text("Jogja", fontSize = 11.sp) })
                        AssistChip(onClick = { latText = "-6.2088"; lngText = "106.8456"; tzText = "7" }, label = { Text("Jakarta", fontSize = 11.sp) })
                        AssistChip(onClick = { latText = "-7.2575"; lngText = "112.7521"; tzText = "7" }, label = { Text("Surabaya", fontSize = 11.sp) })
                    }
                    OutlinedTextField(value = latText, onValueChange = { latText = it }, label = { Text("Latitude (mis. -7.8014)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = lngText, onValueChange = { lngText = it }, label = { Text("Longitude (mis. 110.3647)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = tzText, onValueChange = { tzText = it }, label = { Text("Zona UTC (7=WIB, 8=WITA, 9=WIT)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    coordError?.let { Text(it, color = CrimsonAlert, fontSize = 12.sp) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val lat = latText.trim().toDoubleOrNull()
                    val lng = lngText.trim().toDoubleOrNull()
                    val tz = tzText.trim().toDoubleOrNull()
                    if (lat == null || lng == null || tz == null || lat !in -90.0..90.0 || lng !in -180.0..180.0) {
                        coordError = "Koordinat atau zona waktu tidak valid."
                    } else {
                        showCoordDialog = false
                        onGenerateFromCoordinates(lat, lng, tz)
                    }
                }) { Text("Generate 30 Hari") }
            },
            dismissButton = { TextButton(onClick = { showCoordDialog = false }) { Text("Batal") } }
        )
    }

    editingSchedule?.let { initial ->
        ScheduleEditDialog(
            initial = initial,
            onDismiss = { editingSchedule = null },
            onConfirm = { updated ->
                onSaveSchedule(updated)
                editingSchedule = null
            }
        )
    }
}

@Composable
private fun ScheduleEditDialog(
    initial: PrayerScheduleDto,
    onDismiss: () -> Unit,
    onConfirm: (PrayerScheduleDto) -> Unit
) {
    var date by remember { mutableStateOf(initial.date) }
    var imsak by remember { mutableStateOf(initial.imsak) }
    var subuh by remember { mutableStateOf(initial.subuh) }
    var syuruq by remember { mutableStateOf(initial.syuruq) }
    var dzuhur by remember { mutableStateOf(initial.dzuhur) }
    var ashar by remember { mutableStateOf(initial.ashar) }
    var maghrib by remember { mutableStateOf(initial.maghrib) }
    var isya by remember { mutableStateOf(initial.isya) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Jadwal Sholat") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = date, onValueChange = { date = it }, label = { Text("Tanggal (YYYY-MM-DD)") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = imsak, onValueChange = { imsak = it }, label = { Text("Imsak") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = subuh, onValueChange = { subuh = it }, label = { Text("Subuh") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = syuruq, onValueChange = { syuruq = it }, label = { Text("Terbit") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = dzuhur, onValueChange = { dzuhur = it }, label = { Text("Dzuhur") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = ashar, onValueChange = { ashar = it }, label = { Text("Ashar") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = maghrib, onValueChange = { maghrib = it }, label = { Text("Maghrib") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                OutlinedTextField(value = isya, onValueChange = { isya = it }, label = { Text("Isya") }, singleLine = true)
                errorText?.let { Text(it, color = CrimsonAlert, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            Button(onClick = {
                val dto = initial.copy(
                    id = date.trim(),
                    date = date.trim(),
                    imsak = imsak.trim(),
                    subuh = subuh.trim(),
                    syuruq = syuruq.trim(),
                    dzuhur = dzuhur.trim(),
                    ashar = ashar.trim(),
                    maghrib = maghrib.trim(),
                    isya = isya.trim()
                )
                val errs = ValidationUtils.validatePrayerSchedule(dto)
                if (errs.isNotEmpty()) {
                    errorText = errs.first()
                } else {
                    onConfirm(dto)
                }
            }) { Text("Simpan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
    )
}
