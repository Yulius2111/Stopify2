package com.shashwat.stopify.ui.components

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shashwat.stopify.data.LocalMusic

private val Red = Color(0xFFE53935)

/** Ketuk pertama: berubah jadi "Yakin?". Ketuk kedua: file dihapus dari HP. */
@Composable
fun DeleteFileRow(uri: String, onDeleted: () -> Unit) {
    val context = LocalContext.current
    // Terikat ke uri: kalau lagunya berganti, konfirmasi mulai dari awal
    var confirming by remember(uri) { mutableStateOf(false) }
    var target by remember { mutableStateOf(uri) }

    fun done() {
        onDeleted()
        LocalMusic.forget(target)
        Toast.makeText(context, "File terhapus", Toast.LENGTH_SHORT).show()
    }

    fun failed() {
        confirming = false
        Toast.makeText(context, "File gagal dihapus", Toast.LENGTH_SHORT).show()
    }

    fun deleteDirectly() {
        val rows = runCatching { context.contentResolver.delete(Uri.parse(target), null, null) }.getOrDefault(0)
        if (rows > 0) done() else failed()
    }

    // Android 11+: penghapusan lewat permintaan sistem
    val systemDelete = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK) done() else confirming = false
    }
    // Android 10 ke bawah: izin tulis dulu
    val askWrite = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) deleteDirectly() else failed()
    }

    fun delete() {
        target = uri
        if (Build.VERSION.SDK_INT >= 30) {
            runCatching {
                val request = MediaStore.createDeleteRequest(context.contentResolver, listOf(Uri.parse(uri)))
                systemDelete.launch(IntentSenderRequest.Builder(request.intentSender).build())
            }.onFailure { failed() }
        } else if (context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) {
            deleteDirectly()
        } else {
            askWrite.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    val fill by animateColorAsState(if (confirming) Red else Color.Transparent, label = "fill")
    val content by animateColorAsState(if (confirming) Color.White else Red, label = "content")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(fill)
            .clickable { if (confirming) delete() else confirming = true }
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Delete, contentDescription = null, tint = content, modifier = Modifier.size(24.dp))
        Spacer(modifier = Modifier.width(18.dp))
        Text(
            text = if (confirming) "Yakin?" else "Hapus file ini",
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = content
        )
    }
}
