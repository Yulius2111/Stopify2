package com.shashwat.stopify.ui.screens

import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shashwat.stopify.data.LocalMusic

/** Baris di Settings: pilih folder yang disembunyikan dari Local. */
@Composable
internal fun ExcludedFoldersItem() {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val hidden = remember(LocalMusic.revision) { LocalMusic.excluded(context) }

    ListItem(
        headlineContent = { Text("Folder dikecualikan", style = MaterialTheme.typography.bodyLarge) },
        supportingContent = { Text(if (hidden.isEmpty()) "Tidak ada" else "${hidden.size} folder disembunyikan") },
        leadingContent = { Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable { open = true }
    )
    if (!open) return

    var allowed by remember {
        mutableStateOf(context.checkSelfPermission(LocalMusic.permission) == PackageManager.PERMISSION_GRANTED)
    }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    var found by remember { mutableStateOf<Map<String, Int>?>(null) }
    LaunchedEffect(allowed) {
        if (allowed) {
            LocalMusic.load(context)
            found = LocalMusic.allFolders
        } else askPermission.launch(LocalMusic.permission)
    }
    // Folder tersembunyi tetap didaftar walau kosong, supaya bisa dikembalikan.
    val paths = (found.orEmpty().keys + hidden).distinct().sortedBy { it.substringAfterLast('/').lowercase() }

    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Sembunyikan folder") },
        text = {
            when {
                !allowed -> Text("Izinkan akses musik dulu.")
                found == null -> CircularProgressIndicator()
                paths.isEmpty() -> Text("Belum ada folder musik.")
                else -> LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(paths, key = { it }) { path ->
                        val off = path in hidden
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { LocalMusic.setExcluded(context, path, !off) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(path.substringAfterLast('/'), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${found?.get(path) ?: 0} lagu • ${path.removePrefix("/storage/emulated/0/")}",
                                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                            Checkbox(checked = off, onCheckedChange = { LocalMusic.setExcluded(context, path, it) })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Selesai") } }
    )
}

/** Batas durasi file yang ikut discan ke Local. */
@Composable
internal fun LocalMinLengthItem() {
    val context = LocalContext.current
    var seconds by remember { mutableIntStateOf(LocalMusic.minSeconds(context)) }
    fun set(value: Int) {
        seconds = value.coerceIn(0, 1200)
        LocalMusic.setMinSeconds(context, seconds)
    }
    val label = when {
        seconds == 0 -> "Semua"
        seconds % 60 == 0 -> "${seconds / 60} mnt"
        seconds < 60 -> "$seconds dtk"
        else -> "${seconds / 60}:${"%02d".format(seconds % 60)}"
    }
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Batas durasi scan", style = MaterialTheme.typography.bodyLarge)
            Text(
                if (seconds == 0) "Semua file audio masuk" else "Hanya audio di atas batas ini",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TextButton(onClick = { set(seconds - 30) }, enabled = seconds > 0) { Text("−") }
        Text(label)
        TextButton(onClick = { set(seconds + 30) }, enabled = seconds < 1200) { Text("+") }
    }
}
