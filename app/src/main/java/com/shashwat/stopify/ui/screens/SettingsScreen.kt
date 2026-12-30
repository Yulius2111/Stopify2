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
    var tokenDisplay by remember { mutableStateOf(client.customAccessToken) }
    val prefs = remember { context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE) }
    var normalizeVolume by remember { mutableStateOf(prefs.getBoolean("pref_normalize_volume", true)) }
    var gaplessPlayback by remember { mutableStateOf(prefs.getBoolean("pref_gapless_playback", true)) }
    var canvasToggleLocal by remember { mutableStateOf(canvasEnabled) }

    LaunchedEffect(canvasEnabled) { canvasToggleLocal = canvasEnabled }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            SubPageHeader(title = "Settings", onBack = onBack)
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = bottomPadding + 16.dp)
        ) {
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
                        if (!userProfile?.product.isNullOrBlank()) {
                            Text(
                                text = userProfile!!.product,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(glassFill(1.6f))
                                    .border(1.dp, glassEdge(), CircleShape)
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            )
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

                    if (userProfile != null || !client.customAccessToken.isNullOrEmpty()) {
                        PrismOutlinedButton(
                            onClick = {
                                prefs.edit().remove("spotify_cookies").remove("spotify_access_token").apply()
                                client.updateCookies("")
                                tokenDisplay = null
                            },
                            contentColor = MaterialTheme.colorScheme.error
                        ) {
                            Text("Log out")
                        }
                    }
                }
                }
                Hairline(Modifier.padding(horizontal = 16.dp))
                Column {
                ListItem(
                    headlineContent = {
                        Text(
                            text = "Bearer Access Token",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = if (!tokenDisplay.isNullOrEmpty()) "Live authenticated session" else "Not generated",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Rounded.VpnKey,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    trailingContent = {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (!tokenDisplay.isNullOrEmpty()) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Text(
                                text = if (!tokenDisplay.isNullOrEmpty()) "ACTIVE" else "IDLE",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (!tokenDisplay.isNullOrEmpty()) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )

                if (tokenStatusMsg.isNotEmpty()) {
                    Text(
                        text = tokenStatusMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }

                Hairline(Modifier.padding(horizontal = 16.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PrismTonalButton(
                        onClick = {
                            isRefreshingToken = true
                            tokenStatusMsg = "Refreshing in background..."
                            SpotifyTokenManager.refreshAccessTokenInBackground(context, client) { newToken ->
                                isRefreshingToken = false
                                if (newToken != null) {
                                    tokenDisplay = newToken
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

                    PrismOutlinedButton(
                        onClick = onOpenCookieManager,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Web / Cookies")
                    }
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

            SettingsSectionHeader("Local")
            Column(modifier = Modifier.fillMaxWidth().pane(PaneShape).padding(vertical = 4.dp)) {
                ExcludedFoldersItem()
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
                var wait by remember { mutableIntStateOf(prefs.getInt(com.shashwat.stopify.data.YtAudio.WAIT_KEY, 10)) }
                var ask by remember { mutableStateOf(prefs.getBoolean(com.shashwat.stopify.data.YtAudio.ASK_KEY, false)) }
                fun setWait(value: Int) {
                    wait = value.coerceIn(5, 120)
                    prefs.edit().putInt(com.shashwat.stopify.data.YtAudio.WAIT_KEY, wait).apply()
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Batas loading (detik)", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { setWait(wait - 5) }, enabled = wait > 5) { Text("−") }
                    Text("$wait", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { setWait(wait + 5) }, enabled = wait < 120) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Tawarkan YouTube dulu", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Mati: langsung putar audio YouTube",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = ask, onCheckedChange = {
                        ask = it
                        prefs.edit().putBoolean(com.shashwat.stopify.data.YtAudio.ASK_KEY, it).apply()
                    })
                }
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
            }

            // ── 3. PLAYBACK & AUDIO ─────────────────────────────────
            SettingsSectionHeader("Playback & Audio")
            Column(modifier = Modifier.fillMaxWidth().pane(PaneShape).padding(vertical = 4.dp)) {
                ListItem(
                    headlineContent = {
                        Text(
                            text = "Normalize Volume",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = "Equalize loud and quiet tracks automatically",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    trailingContent = {
                        PrismSwitch(
                            checked = normalizeVolume,
                            onCheckedChange = {
                                normalizeVolume = it
                                prefs.edit().putBoolean("pref_normalize_volume", it).apply()
                            }
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )

                Hairline(Modifier.padding(horizontal = 16.dp))

                ListItem(
                    headlineContent = {
                        Text(
                            text = "Gapless Playback",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = "Seamless audio transitions between consecutive songs",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    trailingContent = {
                        PrismSwitch(
                            checked = gaplessPlayback,
                            onCheckedChange = {
                                gaplessPlayback = it
                                prefs.edit().putBoolean("pref_gapless_playback", it).apply()
                            }
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )
                Hairline(Modifier.padding(horizontal = 16.dp))
                var wifiOnly by remember { mutableStateOf(com.shashwat.stopify.data.WifiGate.isEnabled(context)) }
                ListItem(
                    headlineContent = { Text("Only connect on Wi-Fi", style = MaterialTheme.typography.bodyLarge) },
                    supportingContent = {
                        Text(
                            "Jangan gunakan paket data. Lagu lokal dan unduhan tetap bisa diputar.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    leadingContent = {
                        Icon(Icons.Rounded.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    trailingContent = {
                        PrismSwitch(
                            checked = wifiOnly,
                            onCheckedChange = {
                                wifiOnly = it
                                com.shashwat.stopify.data.WifiGate.setEnabled(it)
                            }
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )
            }

        }
    }
}

