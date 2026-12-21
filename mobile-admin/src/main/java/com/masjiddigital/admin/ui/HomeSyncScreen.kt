package com.masjiddigital.admin.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.masjiddigital.admin.data.ConnectedTvSession
import com.masjiddigital.admin.data.PendingChangeSummary
import com.masjiddigital.admin.network.PairedBtDevice
import com.masjiddigital.admin.sync.SyncProgress
import com.masjiddigital.shared.ConflictItem
import com.masjiddigital.shared.ConnectionMethod
import com.masjiddigital.shared.SyncLogDto
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun HomeSyncScreen(
    session: ConnectedTvSession?,
    detectedMethod: String,
    summary: PendingChangeSummary,
    syncProgress: SyncProgress?,
    lastMessage: String?,
    conflicts: List<ConflictItem>,
    pendingVerificationCode: String?,
    tvFreeStorageMb: Long?,
    syncHistory: List<SyncLogDto>,
    onScanQr: () -> Unit,
    onManualPair: (String) -> Unit,
    onShortCodePair: (hostIp: String, pairingCode: String) -> Unit,
    onLoadPairedBluetooth: () -> List<PairedBtDevice>,
    onConnectBluetooth: (PairedBtDevice) -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onSyncNow: () -> Unit,
    onSyncPhoneLatestToTv: () -> Unit,
    onSyncTimeWithPhone: () -> Unit,
    onReloadFromTv: () -> Unit
) {
    var showHistoryDialog by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var showBtPickerDialog by remember { mutableStateOf(false) }
    var btDevices by remember { mutableStateOf<List<PairedBtDevice>>(emptyList()) }
    var manualIpInput by remember { mutableStateOf(session?.hostIp ?: "192.168.43.1") }
    var manualCodeInput by remember { mutableStateOf("") }
    var manualJsonInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. TV Connection Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                imageVector = Icons.Default.Tv,
                                contentDescription = null,
                                tint = if (session?.isTokenValid() == true) EmeraldPrimary else Color.Gray
                            )
                            Text(
                                text = session?.tvName ?: "Belum Terhubung ke TV",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        AssistChip(
                            onClick = {},
                            label = { Text(ConnectionMethod.label(session?.connectionMethod ?: detectedMethod), fontSize = 11.sp) }
                        )
                    }

                    if (session != null) {
                        val statusText = if (session.isTokenValid()) {
                            "Terhubung • ${session.hostIp}:${session.port}"
                        } else {
                            "Sesi berakhir • Scan QR ulang untuk menyinkronkan"
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (session.isTokenValid()) EmeraldPrimary else CrimsonAlert
                        )
                        tvFreeStorageMb?.let { freeMb ->
                            val low = freeMb < 200
                            Text(
                                text = "Ruang kosong TV Box: $freeMb MB" + if (low) " (Peringatan: hampir penuh!)" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (low) CrimsonAlert else Color.DarkGray
                            )
                        }
                    } else {
                        Text(
                            text = "Tekan OK/Menu di remote TV Box untuk menampilkan QR Pairing, lalu pindai dari HP ini.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.DarkGray
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = onScanQr, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Scan QR", fontSize = 13.sp)
                        }
                        OutlinedButton(onClick = { showManualDialog = true }) {
                            Text("Kode", fontSize = 13.sp)
                        }
                        OutlinedButton(onClick = {
                            btDevices = onLoadPairedBluetooth()
                            showBtPickerDialog = true
                        }) {
                            Icon(Icons.Default.Bluetooth, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("BT TV", fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        // 2. Waiting for TV Approval Banner
        if (pendingVerificationCode != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Menunggu Persetujuan di Layar TV", fontWeight = FontWeight.Bold, color = NavyHeader)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = pendingVerificationCode,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 6.sp,
                            color = EmeraldDark
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Cocokkan kode di atas lalu tekan Setujui pada TV Box.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        // 3. Conflict Alert Card (PRD 8.5)
        if (conflicts.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Konflik Versi Terdeteksi", fontWeight = FontWeight.Bold, color = CrimsonAlert)
                        conflicts.forEach { c ->
                            Text("• ${c.reason} (HP v${c.expectedBaseVersion} vs TV v${c.serverVersion})", fontSize = 13.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = onReloadFromTv,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0B74E5)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Pakai Versi TV", fontSize = 12.sp)
                            }
                            Button(
                                onClick = onSyncPhoneLatestToTv,
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Pakai Versi HP", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // 4. Incremental Change Summary & Big "Sinkronkan" Button
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Ringkasan Perubahan (Incremental)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        SummaryBadge("Baru", summary.createdCount, EmeraldPrimary)
                        SummaryBadge("Diubah", summary.updatedCount, Color(0xFF0B74E5))
                        SummaryBadge("Dihapus", summary.deletedCount, CrimsonAlert)
                        SummaryBadge("Media", summary.mediaUploadCount, Color(0xFF9333EA))
                    }

                    if (syncProgress != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(
                                progress = { syncProgress.fraction },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(syncProgress.stageLabel, style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    Button(
                        onClick = onSyncNow,
                        enabled = syncProgress == null && session?.isTokenValid() == true && summary.totalChanges > 0,
                        modifier = Modifier.fillMaxWidth().height(54.dp)
                    ) {
                        Icon(Icons.Default.Sync, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (summary.totalChanges > 0) "Sinkronkan (${summary.totalChanges} perubahan)" else "Semua Data Sudah Sinkron",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (lastMessage != null) {
                        Text(lastMessage, style = MaterialTheme.typography.bodySmall, color = NavyHeader)
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        "Pilihan Sinkronisasi Versi Terakhir:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = NavyHeader
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onReloadFromTv,
                            enabled = syncProgress == null && session?.isTokenValid() == true,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Versi TV → HP", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onSyncPhoneLatestToTv,
                            enabled = syncProgress == null && session?.isTokenValid() == true,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Versi HP → TV", fontSize = 12.sp)
                        }
                    }

                    OutlinedButton(
                        onClick = onSyncTimeWithPhone,
                        enabled = syncProgress == null && session?.isTokenValid() == true,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.AccessTime, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sinkron Waktu Aplikasi (Ikuti Jam HP Admin)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showHistoryDialog = true }) {
                            Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Riwayat (${syncHistory.size})")
                        }
                    }
                }
            }
        }
    }

    if (showManualDialog) {
        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            title = { Text("Hubungkan dengan Kode Pairing TV") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Masukkan IP TV dan Kode Pairing 6 digit dari menu Panel Admin TV → Tab Koneksi & QR:",
                        fontSize = 12.sp,
                        color = Color.DarkGray
                    )
                    OutlinedTextField(
                        value = manualIpInput,
                        onValueChange = { manualIpInput = it },
                        label = { Text("Alamat IP TV (mis. 192.168.43.1)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = manualCodeInput,
                        onValueChange = { manualCodeInput = it },
                        label = { Text("Kode Pairing 6 Digit (mis. 482910)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    OutlinedTextField(
                        value = manualJsonInput,
                        onValueChange = { manualJsonInput = it },
                        label = { Text("Atau tempel JSON QR (opsional)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    showManualDialog = false
                    if (manualJsonInput.isNotBlank()) {
                        onManualPair(manualJsonInput.trim())
                    } else if (manualIpInput.isNotBlank() && manualCodeInput.isNotBlank()) {
                        onShortCodePair(manualIpInput.trim(), manualCodeInput.replace("-", "").trim())
                    }
                }) { Text("Hubungkan") }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) { Text("Batal") }
            }
        )
    }

    if (showBtPickerDialog) {
        AlertDialog(
            onDismissRequest = { showBtPickerDialog = false },
            title = { Text("Pilih Nama Bluetooth Jam Sholat TV") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Pilih perangkat Bluetooth TV Box yang sudah dipasangkan (paired) dengan HP ini:",
                        fontSize = 12.sp,
                        color = Color.DarkGray
                    )
                    if (btDevices.isEmpty()) {
                        Text(
                            "Belum ada perangkat Bluetooth ter-pair atau izin Bluetooth belum aktif. Buka Pengaturan Bluetooth HP lalu pasangkan dengan TV terlebih dahulu.",
                            fontSize = 12.sp,
                            color = CrimsonAlert
                        )
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(btDevices) { dev ->
                                Card(
                                    onClick = {
                                        showBtPickerDialog = false
                                        onConnectBluetooth(dev)
                                    },
                                    colors = CardDefaults.cardColors(containerColor = SurfaceSoft),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Default.Bluetooth, contentDescription = null, tint = Color(0xFF0B74E5))
                                        Column {
                                            Text(dev.name, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                            Text(dev.address, fontSize = 11.sp, color = Color.Gray)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showBtPickerDialog = false
                    onOpenBluetoothSettings()
                }) { Text("Pengaturan Bluetooth") }
            },
            dismissButton = {
                TextButton(onClick = { showBtPickerDialog = false }) { Text("Tutup") }
            }
        )
    }

    if (showHistoryDialog) {
        val sdf = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
        AlertDialog(
            onDismissRequest = { showHistoryDialog = false },
            title = { Text("Riwayat Sinkronisasi") },
            text = {
                if (syncHistory.isEmpty()) {
                    Text("Belum ada riwayat sinkronisasi.")
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(syncHistory) { log ->
                            Card(colors = CardDefaults.cardColors(containerColor = SurfaceSoft)) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        "${sdf.format(Date(log.timestamp))} • ${log.status}",
                                        fontWeight = FontWeight.Bold,
                                        color = if (log.status == "SUCCESS") EmeraldPrimary else CrimsonAlert
                                    )
                                    Text(
                                        "${ConnectionMethod.label(log.connectionMethod)} • +${log.createdCount} ~${log.updatedCount} -${log.deletedCount} (${log.durationMs} ms)",
                                        fontSize = 12.sp
                                    )
                                    if (!log.errorMessage.isNullOrBlank()) {
                                        Text(log.errorMessage!!, fontSize = 12.sp, color = CrimsonAlert)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHistoryDialog = false }) { Text("Tutup") }
            }
        )
    }
}

@Composable
private fun SummaryBadge(label: String, count: Int, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = count.toString(), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = color)
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = Color.DarkGray)
    }
}
