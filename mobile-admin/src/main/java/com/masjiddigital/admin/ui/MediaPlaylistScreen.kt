package com.masjiddigital.admin.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import com.masjiddigital.admin.data.TrackedItem
import com.masjiddigital.shared.MediaAssetDto
import com.masjiddigital.shared.PlaylistItemDto
import com.masjiddigital.shared.SyncState

@Composable
fun MediaPlaylistScreen(
    mediaList: List<TrackedItem<MediaAssetDto>>,
    playlists: List<TrackedItem<PlaylistItemDto>>,
    onPickMediaFile: () -> Unit,
    onUpdatePlaylist: (PlaylistItemDto) -> Unit,
    onDeleteMedia: (String) -> Unit
) {
    val mediaMap = remember(mediaList) { mediaList.associateBy { it.data.id } }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Button(onClick = onPickMediaFile, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.AddPhotoAlternate, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Tambah Foto / Video (JPG, PNG, WebP, MP4)")
        }

        Spacer(Modifier.height(6.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFEFF6FF)), modifier = Modifier.fillMaxWidth()) {
            Text(
                "Info Ukuran Ideal Slide:\n" +
                    "• Full Penuh (Tanpa Header/Footer): 1920 × 1080 px (16:9 penuh)\n" +
                    "• Full Tengah (Header & Footer tampil): 1920 × 650 px (~3:1)\n" +
                    "• Screen Tengah (Utuh + Blur): 1080 × 1080 (1:1), 1080 × 1350 (4:5), atau 1280 × 720 (16:9)",
                style = MaterialTheme.typography.bodySmall,
                color = NavyHeader,
                modifier = Modifier.padding(10.dp)
            )
        }
        Spacer(Modifier.height(10.dp))

        if (playlists.isEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Belum ada media di playlist. TV Box akan menampilkan wallpaper masjid bawaan.",
                    modifier = Modifier.padding(16.dp),
                    color = Color.Gray
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(playlists, key = { _, it -> it.data.id }) { index, item ->
                    val pl = item.data
                    val media = mediaMap[pl.mediaId]?.data
                    Card(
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
                                        Icon(
                                            imageVector = if (media?.mediaType == "VIDEO") Icons.Default.Videocam else Icons.Default.Image,
                                            contentDescription = null,
                                            tint = EmeraldPrimary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(media?.originalName ?: pl.mediaId, fontWeight = FontWeight.Bold)
                                        if (item.syncState != SyncState.UNCHANGED) {
                                            Badge(containerColor = GoldAccent) { Text(item.syncState, color = Color.Black) }
                                        }
                                    }
                                    val sizeKb = (media?.sizeBytes ?: 0L) / 1024
                                    val fitLabel = when (pl.displayFitMode) {
                                        "FULL_SCREEN_PURE" -> "Full Penuh (Tanpa H/F)"
                                        "FULL_SCREEN" -> "Full Tengah"
                                        else -> "Screen Tengah"
                                    }
                                    Text(
                                        "Urutan #${index + 1} • ${pl.durationSec} dtk • $fitLabel • ${sizeKb} KB",
                                        fontSize = 12.sp,
                                        color = Color.DarkGray
                                    )
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val fitBtnLabel = when (pl.displayFitMode) {
                                        "FULL_SCREEN_PURE" -> "Penuh"
                                        "FULL_SCREEN" -> "Full+HF"
                                        else -> "Tengah"
                                    }
                                    TextButton(
                                        contentPadding = PaddingValues(horizontal = 6.dp),
                                        onClick = {
                                            val nextMode = when (pl.displayFitMode) {
                                                "CENTER_SCREEN" -> "FULL_SCREEN"
                                                "FULL_SCREEN" -> "FULL_SCREEN_PURE"
                                                else -> "CENTER_SCREEN"
                                            }
                                            onUpdatePlaylist(pl.copy(displayFitMode = nextMode))
                                        }
                                    ) { Text(fitBtnLabel, fontSize = 12.sp) }

                                    TextButton(
                                        contentPadding = PaddingValues(horizontal = 6.dp),
                                        onClick = { onUpdatePlaylist(pl.copy(durationSec = (pl.durationSec - 5).coerceAtLeast(3))) }
                                    ) { Text("-5d", fontSize = 12.sp) }

                                    TextButton(
                                        contentPadding = PaddingValues(horizontal = 6.dp),
                                        onClick = { onUpdatePlaylist(pl.copy(durationSec = (pl.durationSec + 5).coerceAtMost(300))) }
                                    ) { Text("+5d", fontSize = 12.sp) }

                                    IconButton(
                                        enabled = index > 0,
                                        onClick = {
                                            val prev = playlists[index - 1].data
                                            onUpdatePlaylist(pl.copy(sortOrder = prev.sortOrder))
                                            onUpdatePlaylist(prev.copy(sortOrder = pl.sortOrder))
                                        }
                                    ) { Icon(Icons.Default.ArrowUpward, contentDescription = "Naik") }

                                    IconButton(
                                        enabled = index < playlists.lastIndex,
                                        onClick = {
                                            val next = playlists[index + 1].data
                                            onUpdatePlaylist(pl.copy(sortOrder = next.sortOrder))
                                            onUpdatePlaylist(next.copy(sortOrder = pl.sortOrder))
                                        }
                                    ) { Icon(Icons.Default.ArrowDownward, contentDescription = "Turun") }

                                    IconButton(onClick = { onDeleteMedia(pl.mediaId) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Hapus", tint = CrimsonAlert)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
