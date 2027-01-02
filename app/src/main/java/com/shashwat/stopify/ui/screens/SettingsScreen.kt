package com.shashwat.stopify.ui.screens

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.shashwat.stopify.data.SpotifyTokenManager
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.data.SpotifyUserProfile
import com.shashwat.stopify.data.SpotifyWebClient
import com.shashwat.stopify.ui.theme.AppThemeMode
import com.shashwat.stopify.ui.theme.PaneShape
import com.shashwat.stopify.ui.theme.PrismTokens
import com.shashwat.stopify.ui.theme.pane
import com.shashwat.stopify.ui.theme.glassFill
import com.shashwat.stopify.ui.theme.glassEdge
import com.shashwat.stopify.ui.components.Eyebrow
import com.shashwat.stopify.ui.components.Hairline
import com.shashwat.stopify.ui.components.PrismOutlinedButton
import com.shashwat.stopify.ui.components.PrismSwitch
import com.shashwat.stopify.ui.components.PrismTonalButton
import com.shashwat.stopify.ui.components.Segmented
import com.shashwat.stopify.ui.components.GlassStyle
import com.shashwat.stopify.ui.components.SubPageHeader
import com.shashwat.stopify.ui.theme.ThemeColorMode
import kotlinx.coroutines.launch

@Composable
private fun SettingsSectionHeader(title: String) {
    Eyebrow(title, Modifier.padding(start = 12.dp, top = PrismTokens.Space.section, bottom = 10.dp))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimpSettingsScreen(
    client: SpotifyWebClient,
    currentThemeMode: AppThemeMode = AppThemeMode.DYNAMIC,
    onThemeChange: (AppThemeMode) -> Unit = {},
    currentColorMode: ThemeColorMode = ThemeColorMode.SYSTEM,
    onColorModeChange: (ThemeColorMode) -> Unit = {},
    currentGlassStyle: GlassStyle = GlassStyle.BLUR,
    onGlassStyleChange: (GlassStyle) -> Unit = {},
    dynamicColorEnabled: Boolean = true,
    onDynamicColorToggle: (Boolean) -> Unit = {},
    onOpenCookieManager: () -> Unit,
    onPlayTrack: (SpotifyTrack) -> Unit,
    onPlayNext: (SpotifyTrack) -> Unit = {},
    onAddToQueue: (SpotifyTrack) -> Unit = {},
    onAddToPlaylist: (SpotifyTrack) -> Unit = {},
    onBack: () -> Unit = {},
    onViewAlbum: (String) -> Unit = {},
    onViewArtist: (artistUri: String, artistName: String) -> Unit = { _, _ -> },
    onToggleFavorite: (SpotifyTrack) -> Unit = {},
    isFavorite: (SpotifyTrack) -> Boolean = { false },
    bottomPadding: Dp = 100.dp,
    userProfile: SpotifyUserProfile? = null,
    canvasEnabled: Boolean = true,
    onCanvasToggle: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var isRefreshingToken by remember { mutableStateOf(false) }
    var tokenStatusMsg by remember { mutableStateOf("") }
    val prefs = remember { context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE) }
    var canvasToggleLocal by remember { mutableStateOf(canvasEnabled) }

    LaunchedEffect(canvasEnabled) { canvasToggleLocal = canvasEnabled }

    val pageColor = MaterialTheme.colorScheme.background
    Box(modifier.fillMaxSize().background(pageColor)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = bottomPadding + 16.dp)
        ) {
            // Tombol kembali dan judul ikut bergulir; isi lewat sampai ke atas layar.
            SubPageHeader(title = "Settings", onBack = onBack)
            // ── AKUN, SESI, SINKRON, BACKUP ─────────────────────────
            SettingsSectionHeader("Akun & Sinkron")
            Column(modifier = Modifier.fillMaxWidth().pane(PaneShape).padding(vertical = 4.dp)) {
                Column {
                ListItem(
                    headlineContent = {
                        Text(
                            text = userProfile?.displayName ?: "Spotify User",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    supportingContent = {
                        val subText = when {
                            !userProfile?.email.isNullOrBlank() -> userProfile!!.email
                            !userProfile?.product.isNullOrBlank() -> "Spotify ${userProfile!!.product}"
                            else -> "Connected via Web Session"
                        }
                        Text(
                            text = subText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    leadingContent = {
                        if (!userProfile?.avatarUrl.isNullOrEmpty()) {
                            AsyncImage(
                                model = userProfile!!.avatarUrl,
                                contentDescription = "Avatar",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                            )
                        } else {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Person,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                        }
                    },
                    trailingContent = {
                        if (userProfile != null || !client.customAccessToken.isNullOrEmpty()) {
                            TextButton(onClick = {
                                prefs.edit().remove("spotify_cookies").remove("spotify_access_token").apply()
                                client.updateCookies("")
                            }) { Text("Log out", color = MaterialTheme.colorScheme.error) }
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )

                Hairline(Modifier.padding(horizontal = 16.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PrismTonalButton(
                        onClick = onOpenCookieManager,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(if (userProfile != null || !client.customAccessToken.isNullOrEmpty()) "Manage Login" else "Sign In")
                    }

                    PrismTonalButton(
                        onClick = {
                            isRefreshingToken = true
                            tokenStatusMsg = "Refreshing in background..."
                            SpotifyTokenManager.refreshAccessTokenInBackground(context, client) { newToken ->
                                isRefreshingToken = false
                                if (newToken != null) {
                                    tokenStatusMsg = "Token refreshed successfully!"
                                } else {
                                    tokenStatusMsg = "Background refresh failed."
                                }
                            }
                        },
                        enabled = !isRefreshingToken,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(if (isRefreshingToken) "Refreshing…" else "Refresh")
                    }
                }
                if (tokenStatusMsg.isNotEmpty()) {
                    Text(
                        text = tokenStatusMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                    )
                }
                }
                Hairline(Modifier.padding(horizontal = 16.dp))
                Column {
                ListenBrainzItem(client)
                }
                Hairline(Modifier.padding(horizontal = 16.dp))
                Column {
                YuliusBackupItem()
                }
            }

            SettingsSectionHeader("Sleep timer")
            Column(modifier = Modifier.fillMaxWidth().pane(PaneShape).padding(16.dp)) {
                val timer = com.shashwat.stopify.player.SleepTimer
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Sleep timer", style = MaterialTheme.typography.titleMedium)
                        Text(
                            when {
                                timer.choice == timer.OFF -> "Mati"
                                timer.choice == timer.END_OF_SONG -> "Berhenti setelah lagu ini"
                                else -> "Berhenti dalam ${timer.minutesLeft} menit"
                            },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = timer.choice != timer.OFF, onCheckedChange = {
                        timer.set(context, if (it) 30 else timer.OFF)
                    })
                }
                if (timer.choice != timer.OFF) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf(15, 30, 60, timer.END_OF_SONG).forEach { value ->
                            TextButton(onClick = { timer.set(context, value) }) {
                                Text(
                                    if (value == timer.END_OF_SONG) "Habis lagu" else "$value mnt",
                                    color = if (timer.choice == value) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            SettingsSectionHeader("Local")
            Column(modifier = Modifier.fillMaxWidth().pane(PaneShape).padding(vertical = 4.dp)) {
                ExcludedFoldersItem()
                Hairline(Modifier.padding(horizontal = 16.dp))
                LocalMinLengthItem()
                Hairline(Modifier.padding(horizontal = 16.dp))
                var shuffleMax by remember { mutableIntStateOf(prefs.getInt(SHUFFLE_MAX, 20)) }
                fun setMax(value: Int) {
                    shuffleMax = value.coerceIn(5, 100)
                    prefs.edit().putInt(SHUFFLE_MAX, shuffleMax).apply()
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Maksimal lagu acak peta", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { setMax(shuffleMax - 5) }, enabled = shuffleMax > 5) { Text("−") }
                    Text("$shuffleMax", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { setMax(shuffleMax + 5) }, enabled = shuffleMax < 100) { Text("+") }
                }
            }

            SettingsSectionHeader("Cadangan YouTube")
            Column(modifier = Modifier.fillMaxWidth().pane(PaneShape).padding(16.dp)) {
                var maglev by remember { mutableStateOf(prefs.getBoolean(com.shashwat.stopify.data.YtDownload.MAGLEV_KEY, false)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Download YT lewat Maglev", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Mati: audio diunduh di aplikasi ini",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = maglev, onCheckedChange = {
                        maglev = it
                        prefs.edit().putBoolean(com.shashwat.stopify.data.YtDownload.MAGLEV_KEY, it).apply()
                    })
                }
                val folderContext = androidx.compose.ui.platform.LocalContext.current
                var folder by remember { mutableStateOf(com.shashwat.stopify.data.YtFiles.folderName(folderContext)) }
                val pickFolder = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
                ) { tree ->
                    if (tree != null) {
                        com.shashwat.stopify.data.YtFiles.setFolder(folderContext, tree)
                        folder = com.shashwat.stopify.data.YtFiles.folderName(folderContext)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Folder unduhan", style = MaterialTheme.typography.titleMedium)
                        Text(folder, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { pickFolder.launch(null) }) { Text("Ubah") }
                    if (folder != "Download/Stopify") TextButton(onClick = {
                        com.shashwat.stopify.data.YtFiles.setFolder(folderContext, null)
                        folder = com.shashwat.stopify.data.YtFiles.folderName(folderContext)
                    }) { Text("Bawaan") }
                }
                Hairline(Modifier.padding(vertical = 8.dp))
                var wifiOnly by remember { mutableStateOf(com.shashwat.stopify.data.WifiGate.isEnabled(context)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Only connect on Wi-Fi", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Jangan gunakan paket data. Lagu lokal dan unduhan tetap bisa diputar.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = wifiOnly, onCheckedChange = {
                        wifiOnly = it
                        com.shashwat.stopify.data.WifiGate.setEnabled(it)
                    })
                }
            }

            SettingsSectionHeader("Lock screen")
            Column(modifier = Modifier.fillMaxWidth().pane(PaneShape).padding(16.dp)) {
                var lockMedia by remember { mutableStateOf(com.shashwat.stopify.player.LockScreenMedia.isEnabled(context)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Show media on lock screen", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Tampilkan pemutar di layar kunci",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = lockMedia, onCheckedChange = {
                        lockMedia = it
                        prefs.edit().putBoolean(com.shashwat.stopify.player.LockScreenMedia.KEY, it).apply()
                    })
                }
            }

            SettingsSectionHeader("Karaoke")
            Column(modifier = Modifier.fillMaxWidth().pane(PaneShape).padding(vertical = 4.dp)) {
                val karaokeContext = androidx.compose.ui.platform.LocalContext.current
                var count by remember { mutableIntStateOf(com.shashwat.stopify.ui.player.KaraokeCount.get(karaokeContext)) }
                fun setCount(value: Int) {
                    com.shashwat.stopify.ui.player.KaraokeCount.set(karaokeContext, value)
                    count = com.shashwat.stopify.ui.player.KaraokeCount.get(karaokeContext)
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Jumlah pilihan karaoke", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { setCount(count - 1) }, enabled = count > 1) { Text("−") }
                    Text("$count", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { setCount(count + 1) }, enabled = count < com.shashwat.stopify.ui.player.KaraokeCount.MAX) { Text("+") }
                }
            }

            SettingsSectionHeader("Dev")
            Column(modifier = Modifier.fillMaxWidth().pane(PaneShape).padding(vertical = 4.dp)) {
                val devContext = androidx.compose.ui.platform.LocalContext.current
                var aiWindow by remember { mutableStateOf(com.shashwat.stopify.ui.player.AiWindow.enabled(devContext)) }
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Tampilkan jendela AI Mode", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Jendela kecil di atas saat mencari video, untuk diperiksa",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = aiWindow, onCheckedChange = {
                        aiWindow = it
                        com.shashwat.stopify.ui.player.AiWindow.setEnabled(devContext, it)
                    })
                }
            }

        }
        // Bayangan tipis supaya jam tetap terbaca, sama seperti tab Home.
        Box(
            Modifier.fillMaxWidth()
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(pageColor.copy(alpha = 0.85f), pageColor.copy(alpha = 0f))))
                .statusBarsPadding()
                .height(24.dp)
        )
    }
}
