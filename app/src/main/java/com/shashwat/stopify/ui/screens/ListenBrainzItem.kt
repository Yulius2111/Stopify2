package com.shashwat.stopify.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.shashwat.stopify.data.ListenBrainz
import com.shashwat.stopify.data.SpotifyWebClient
import kotlinx.coroutines.launch

@Composable
fun ListenBrainzItem(client: SpotifyWebClient) {
    val context = LocalContext.current.applicationContext
    val links = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf(ListenBrainz.user(context)) }
    var connected by remember {
        mutableStateOf(context.getSharedPreferences("stopify_prefs", 0).contains("lb_token"))
    }
    var token by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "Liked dan Most played disimpan di dua playlist privat ListenBrainz. Riwayat lagu yang didengar tidak dikirim.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (connected) {
            Text("Login sebagai $user", style = MaterialTheme.typography.titleMedium)
            if (ListenBrainz.status.isNotEmpty()) Text(ListenBrainz.status, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { scope.launch { ListenBrainz.sync(context, client, force = true) } }) { Text("Sinkronkan") }
                OutlinedButton(onClick = { ListenBrainz.disconnect(context); connected = false }) { Text("Keluar") }
            }
            TextButton(onClick = {
                if (sure) ListenBrainz.clearHistory(context)
                sure = !sure
            }) { Text(if (sure) "Ketuk lagi untuk menghapus" else "Hapus riwayat di ListenBrainz") }
        } else {
            OutlinedTextField(
                value = token, onValueChange = { token = it }, modifier = Modifier.fillMaxWidth(),
                label = { Text("User Token") }, singleLine = true, visualTransformation = PasswordVisualTransformation()
            )
            if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(enabled = !busy && token.isNotBlank(), onClick = {
                    busy = true
                    message = ""
                    scope.launch {
                        ListenBrainz.connect(context, token).onSuccess {
                            user = it
                            connected = true
                            token = ""
                            busy = false
                            ListenBrainz.sync(context, client, force = true)
                        }.onFailure {
                            message = "Gagal login: ${it.message}"
                            busy = false
                        }
                    }
                }) { Text(if (busy) "Memeriksa..." else "Login") }
                TextButton(onClick = { links.openUri("https://listenbrainz.org/settings/") }) { Text("Ambil token") }
            }
        }
    }
}
