package com.masjiddigital.admin.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.masjiddigital.admin.data.TrackedItem
import com.masjiddigital.shared.AnnouncementDto
import com.masjiddigital.shared.SyncState
import java.util.UUID

@Composable
fun AnnouncementScreen(
    announcements: List<TrackedItem<AnnouncementDto>>,
    onSave: (AnnouncementDto) -> Unit,
    onDelete: (String) -> Unit
) {
    var editing by remember { mutableStateOf<AnnouncementDto?>(null) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Button(
            onClick = {
                editing = AnnouncementDto(
                    id = "ann_${UUID.randomUUID().toString().take(8)}",
                    title = "",
                    body = "",
                    isActive = true,
                    displayMode = "TICKER"
                )
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Tambah Pengumuman")
        }

        Spacer(Modifier.height(12.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(announcements, key = { it.data.id }) { item ->
                val a = item.data
                Card(
                    onClick = { editing = a },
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
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(a.title.ifBlank { "Tanpa Judul" }, fontWeight = FontWeight.Bold)
                                    AssistChip(onClick = {}, label = { Text(if (a.displayMode == "CARD") "Kartu" else "Running Text", fontSize = 10.sp) })
                                    if (item.syncState != SyncState.UNCHANGED) {
                                        Badge(containerColor = GoldAccent) { Text(item.syncState, color = Color.Black) }
                                    }
                                }
                                Text(a.body, style = MaterialTheme.typography.bodySmall, maxLines = 2, color = Color.DarkGray)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = a.isActive,
                                    onCheckedChange = { onSave(a.copy(isActive = it)) }
                                )
                                IconButton(onClick = { onDelete(a.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Hapus", tint = CrimsonAlert)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { initial ->
        var title by remember { mutableStateOf(initial.title) }
        var body by remember { mutableStateOf(initial.body) }
        var displayMode by remember { mutableStateOf(initial.displayMode) }
        var isActive by remember { mutableStateOf(initial.isActive) }

        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Pengumuman Masjid") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Isi Pengumuman") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = displayMode == "TICKER", onClick = { displayMode = "TICKER" }, label = { Text("Running Text") })
                        FilterChip(selected = displayMode == "CARD", onClick = { displayMode = "CARD" }, label = { Text("Kartu Overlay") })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = isActive, onCheckedChange = { isActive = it })
                        Text("Aktif ditayangkan")
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = body.isNotBlank(),
                    onClick = {
                        onSave(initial.copy(title = title.trim(), body = body.trim(), displayMode = displayMode, isActive = isActive))
                        editing = null
                    }
                ) { Text("Simpan") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Batal") } }
        )
    }
}
