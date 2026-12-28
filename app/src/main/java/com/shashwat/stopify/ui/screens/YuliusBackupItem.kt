package com.shashwat.stopify.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shashwat.stopify.data.YuliusBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Mulai ulang aplikasi supaya semua data hasil restore dibaca dari awal. */
private fun restart(context: Context) {
    val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    Runtime.getRuntime().exit(0)
}

@Composable
fun YuliusBackupItem() {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Pengaturan, playlist, favorit, sync manual, database lagu, cover, dan unduhan") }

    fun run(uri: Uri, restoring: Boolean) {
        busy = true
        status = if (restoring) "Memulihkan..." else "Membackup..."
        scope.launch {
            val result = withContext(Dispatchers.IO + NonCancellable) {
                runCatching {
                    if (restoring) YuliusBackup.restore(context, uri) else YuliusBackup.backup(context, uri)
                }
            }
            busy = false
            result.onSuccess {
                if (restoring) restart(context) else status = "Backup selesai"
            }.onFailure { status = "Gagal: ${it.message}" }
        }
    }

    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) run(uri, restoring = false)
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run(uri, restoring = true)
    }

    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            "File backup menyimpan sesi login Spotify. Jangan dibagikan.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { create.launch(YuliusBackup.fileName()) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                Text("Backup")
            }
            OutlinedButton(onClick = { open.launch(arrayOf("*/*")) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                Text("Restore")
            }
        }
    }
}
