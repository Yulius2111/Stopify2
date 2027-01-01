package com.shashwat.stopify.ui.screens

import com.shashwat.stopify.data.PlaylistStore
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.shashwat.stopify.ui.components.PrismSheet
import com.shashwat.stopify.ui.components.PrismChip
import com.shashwat.stopify.ui.components.RoundAction
import com.shashwat.stopify.ui.theme.PaneShape
import com.shashwat.stopify.ui.theme.PrismTokens
import com.shashwat.stopify.ui.theme.glassEdge
import com.shashwat.stopify.ui.theme.glassFill
import com.shashwat.stopify.ui.theme.pane
import com.shashwat.stopify.ui.theme.spectrumBrush
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shashwat.stopify.ui.components.PrismButton
import coil.compose.AsyncImage
import com.shashwat.stopify.data.SpotifyPlaylistSummary
import com.shashwat.stopify.data.LibraryKind
import com.shashwat.stopify.data.DownloadState
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.data.SpotifyUserProfile
import com.shashwat.stopify.data.SpotifyWebClient
import com.shashwat.stopify.data.StopifyDownloadManager
import com.shashwat.stopify.player.PlaybackState
import com.shashwat.stopify.ui.components.CreatePlaylistDialog
import com.shashwat.stopify.ui.components.SimpTrackItem
import com.shashwat.stopify.ui.components.TrackOptionsMenu
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.onFocusChanged

/** Tinggi baris tab yang melayang (tanpa status bar). */
internal val LibraryTabsHeight = 60.dp
private val ShuffleGold = Color(0xFFFFC107)

/** Tab berbentuk pil tembus pandang; yang aktif diberi cincin warna-warni. */
@Composable
private fun GlassTab(
    selected: Boolean,
    onClick: () -> Unit,
    startPadding: androidx.compose.ui.unit.Dp = 18.dp,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        Modifier
            .height(40.dp)
            .widthIn(min = 54.dp)
            .clip(CircleShape)
            .background(Color(0xFF4A505C).copy(alpha = if (selected) 0.72f else 0.55f))
            .then(
                if (selected) Modifier.border(2.dp, PrismTokens.ring(), CircleShape)
                else Modifier.border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            )
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(start = startPadding, end = 18.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

enum class LibraryFilter(val label: String) {
    YTMUSIC("YT Music"),
    PLAYLISTS("Discovery"),
    ALL("All"),
    DEVICE("Local"),
    ARTISTS("Artists")
}

enum class LibrarySort(val label: String) {
    RECENTS("Recently Played"),
    ADDED("Recently Added"),
    NAME("Alphabetical"),
    CREATOR("Creator")
}

enum class LibraryViewMode {
    LIST,
    GRID
}

data class LibraryArtistItem(
    val uri: String,
    val name: String,
    val coverUrl: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimpLibraryScreen(
    client: SpotifyWebClient,
    playbackHistory: List<SpotifyTrack>,
    playbackState: PlaybackState,
    onOpenSettings: () -> Unit,
    onPlayTrack: (SpotifyTrack) -> Unit,
    onPlayCollection: (uri: String, name: String) -> Unit,
    onPlayNext: (SpotifyTrack) -> Unit,
    onAddToQueue: (SpotifyTrack) -> Unit,
    onAddToPlaylist: (SpotifyTrack) -> Unit,
    onViewAlbum: (String) -> Unit,
    onViewArtist: (artistUri: String, artistName: String) -> Unit = { _, _ -> },
    onToggleFavorite: (SpotifyTrack) -> Unit = {},
    isFavorite: (SpotifyTrack) -> Boolean = { false },
    userProfile: SpotifyUserProfile? = null,
    /** false selama ada halaman lain atau pemutar penuh di atas Library. */
    backEnabled: Boolean = true,
    modifier: Modifier = Modifier,
    homeData: com.shashwat.stopify.data.SpotifyHomeData? = null,
    onRefresh: () -> Unit = {},
    onOpenRecents: () -> Unit = {},
    onOpenMostPlayed: () -> Unit = {},
    onPlayLocal: (List<SpotifyTrack>, Int) -> Unit = { _, _ -> },
    onOnlineSearch: (String) -> Unit = {},
    onlineResults: @Composable (header: @Composable () -> Unit, query: String, setQuery: (String) -> Unit) -> Unit = { _, _, _ -> }
) {
    val rescan = 0
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE) }
    val coroutineScope = rememberCoroutineScope()

    var playlists by remember { mutableStateOf(PlaylistStore.merge(prefs, emptyList())) }
    var order by remember { mutableStateOf(PlaylistStore.order(prefs)) }
    // Playlist yang baru disimpan dari layar playlist langsung muncul di tab.
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "saved_playlists_json") playlists = PlaylistStore.merge(prefs, playlists)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var isLoadingPlaylists by remember { mutableStateOf(false) }
    var selectedOptionTrack by remember { mutableStateOf<SpotifyTrack?>(null) }
    var selectedOptionPlaylist by remember { mutableStateOf<SpotifyPlaylistSummary?>(null) }
    var playlistToDelete by remember { mutableStateOf<SpotifyPlaylistSummary?>(null) }
    var spotifyRecents by remember { mutableStateOf<List<SpotifyTrack>>(emptyList()) }
    var likedTracksCount by remember { mutableIntStateOf(com.shashwat.stopify.data.Liked.keys(context).size) }

    // UI state
    val pager = rememberPagerState(initialPage = LibraryFilter.ALL.ordinal) { LibraryFilter.values().size }
    val selectedFilter = LibraryFilter.values()[pager.currentPage]
    var selectedSort by remember { mutableStateOf(LibrarySort.RECENTS) }
    var viewMode by remember { mutableStateOf(LibraryViewMode.LIST) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showShuffle by remember { mutableStateOf(false) }
    var isSearchExpanded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchOnline by remember { mutableStateOf(true) }
    var focusSearch by remember { mutableStateOf(false) }
    val searchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    fun closeSearch() {
        isSearchExpanded = false
        searchQuery = ""
        focusManager.clearFocus()
        onOnlineSearch("")
    }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }

    val accentGreen = MaterialTheme.colorScheme.primary

    fun openTab(tab: LibraryFilter) {
        val from = pager.currentPage
        val map = LibraryFilter.ARTISTS.ordinal
        coroutineScope.launch {
            // Ke, dari, atau melewati Artists: langsung pindah tanpa animasi.
            if (map in minOf(from, tab.ordinal)..maxOf(from, tab.ordinal)) pager.scrollToPage(tab.ordinal)
            else pager.animateScrollToPage(tab.ordinal)
        }
    }

    fun refreshData() {
        isLoadingPlaylists = true
        coroutineScope.launch {
            val res = client.fetchFullLibrary(prefs)
            if (res.isSuccess) {
                playlists = PlaylistStore.merge(prefs, res.getOrThrow())
            }
            else playlists = PlaylistStore.merge(prefs, playlists)
            isLoadingPlaylists = false
        }
        coroutineScope.launch {
            val likedRes = client.fetchLikedSongs(prefs)
            if (likedRes.isSuccess) {
                likedTracksCount = likedRes.getOrThrow().size
            } else {
                likedTracksCount = com.shashwat.stopify.data.Liked.keys(context).size
            }
        }
        coroutineScope.launch {
            val recentsRes = client.fetchSpotifyRecentlyPlayed(prefs)
            if (recentsRes.isSuccess) {
                spotifyRecents = recentsRes.getOrThrow()
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshData()
    }

    // Hasil sinkron: jumlah Liked Songs dihitung ulang.
    LaunchedEffect(com.shashwat.stopify.data.ListenBrainz.revision) {
        if (com.shashwat.stopify.data.ListenBrainz.revision > 0) {
            client.fetchLikedSongs(prefs).onSuccess { likedTracksCount = it.size }
        }
    }

    LaunchedEffect(playbackState.currentTrack) {
        if (playbackState.currentTrack != null) {
            val recentsRes = client.fetchSpotifyRecentlyPlayed(prefs)
            if (recentsRes.isSuccess) {
                spotifyRecents = recentsRes.getOrThrow()
            }
        }
    }

    val dbRevision = com.shashwat.stopify.data.SongDb.revision
    val recentTracks = remember(spotifyRecents, playbackHistory, searchQuery, dbRevision) {
        val merged = (playbackHistory + spotifyRecents).distinctBy { it.uri }
            .map { com.shashwat.stopify.data.SongDb.dress(context, it) }
        if (searchQuery.isBlank()) merged else merged.filter {
            it.name.contains(searchQuery, true) || it.artist.contains(searchQuery, true)
        }
    }
    val downloadManager = remember { StopifyDownloadManager.getInstance(context) }
    val downloadJobs by downloadManager.jobs.collectAsState()
    val downloadedTracks by downloadManager.downloadedTracks.collectAsState()
    val filteredDownloads = remember(downloadedTracks, searchQuery) {
        if (searchQuery.isBlank()) {
            downloadedTracks
        } else {
            downloadedTracks.filter {
                it.name.contains(searchQuery, ignoreCase = true) ||
                        it.artist.contains(searchQuery, ignoreCase = true) ||
                        it.album.contains(searchQuery, ignoreCase = true)
            }
        }
    }

    // Playlist Discovery dibuka lewat link-nya di web; back pulang ke Home.
    fun openPlaylist(playlist: SpotifyPlaylistSummary) {
        if (playlist.ownerName == com.shashwat.stopify.ui.screens.YtMusicLink.OWNER) {
            YtMusicLink.open(playlist.id)
            coroutineScope.launch { pager.scrollToPage(LibraryFilter.YTMUSIC.ordinal) }
        } else if (playlist.ownerName == PlaylistStore.DISCOVERY && !com.shashwat.stopify.data.Offline.active) {
            DiscoveryHost.openFromHome(playlist.id)
            coroutineScope.launch { pager.scrollToPage(LibraryFilter.PLAYLISTS.ordinal) }
        } else onPlayCollection(playlist.uri, playlist.name)
    }
    LaunchedEffect(DiscoveryHost.goHome) {
        if (DiscoveryHost.goHome) {
            pager.scrollToPage(LibraryFilter.ALL.ordinal)
            DiscoveryHost.goHome = false
        }
    }
    // Pindah tab sendiri: back kembali seperti biasa.
    // Kaca buram dimatikan di tab web: kalau tidak, web digambar dua kali per frame.
    androidx.compose.runtime.DisposableEffect(pager.currentPage) {
        MapOnScreen.web = pager.currentPage == LibraryFilter.PLAYLISTS.ordinal ||
            pager.currentPage == LibraryFilter.YTMUSIC.ordinal
        onDispose { MapOnScreen.web = false }
    }
    LaunchedEffect(pager.settledPage) {
        if (pager.settledPage != LibraryFilter.PLAYLISTS.ordinal) DiscoveryHost.fromHome = false
    }

    // Back di tab Artists kembali ke Local, bukan keluar aplikasi.
    androidx.activity.compose.BackHandler(enabled = backEnabled && !isSearchExpanded && selectedFilter == LibraryFilter.ARTISTS) {
        openTab(LibraryFilter.DEVICE)
    }

    // Dari tab lain, back kembali ke Discovery dulu; keluar aplikasi hanya dari sana.
    androidx.activity.compose.BackHandler(
        enabled = backEnabled && !isSearchExpanded && pager.currentPage != LibraryFilter.PLAYLISTS.ordinal
    ) {
        coroutineScope.launch { pager.scrollToPage(LibraryFilter.PLAYLISTS.ordinal) }
    }
    androidx.activity.compose.BackHandler(enabled = isSearchExpanded) {
        closeSearch()
    }

    // Kotak "Browse all" membuka halaman webnya di Discovery; back pulang ke Home.
    SideEffect {
        WebBrowse.open = { path ->
            closeSearch()
            DiscoveryHost.openPathFromHome(path)
            coroutineScope.launch { pager.scrollToPage(LibraryFilter.PLAYLISTS.ordinal) }
        }
    }

    val top: @Composable (LibraryFilter) -> Unit = { selectedFilter ->
        // Diberi jarak atas karena tab melayang di atas halaman.
        Column(Modifier.statusBarsPadding().padding(top = LibraryTabsHeight), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (selectedFilter == LibraryFilter.ALL || isSearchExpanded) {
                    // Halaman tetangga tidak boleh merebut fokus: pager akan ikut bergeser ke sana.
                    val mine = selectedFilter.ordinal == pager.currentPage
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .background(glassFill(1.3f))
                            .border(1.dp, glassEdge(), CircleShape)
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = if (searchOnline) "Cari online..." else "Cari file di perangkat...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                        imeAction = androidx.compose.ui.text.input.ImeAction.Search
                                    ),
                                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = {
                                        if (searchOnline) onOnlineSearch(searchQuery)
                                        focusManager.clearFocus()
                                    }),
                                    textStyle = TextStyle(
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = 16.sp,
                                        fontFamily = com.shashwat.stopify.ui.theme.PrismFont
                                    ),
                                    cursorBrush = SolidColor(accentGreen),
                                    modifier = Modifier.fillMaxWidth().then(if (mine) Modifier.focusRequester(searchFocus) else Modifier)
                                        .onFocusChanged {
                                            if (mine && it.isFocused && !isSearchExpanded) {
                                                isSearchExpanded = true
                                                focusSearch = true
                                            }
                                        }
                                )
                                LaunchedEffect(focusSearch) {
                                    if (focusSearch && mine) {
                                        searchFocus.requestFocus()
                                        focusSearch = false
                                    }
                                }
                            }
                            if (searchQuery.isNotEmpty()) {
                                Icon(
                                    imageVector = Icons.Rounded.Clear,
                                    contentDescription = "Clear",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable { searchQuery = "" }
                                )
                            }
                        }
                    }
                    PrismChip(
                        selected = searchOnline,
                        label = if (searchOnline) "Online" else "Local",
                        onClick = {
                            searchOnline = !searchOnline
                            if (searchOnline && searchQuery.isNotBlank()) onOnlineSearch(searchQuery)
                        }
                    )
                    }
                }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Tiap tab satu halaman: ikut jari, mengecil sedikit saat digeser.
        HorizontalPager(
            state = pager,
            userScrollEnabled = !isSearchExpanded && pager.settledPage > LibraryFilter.PLAYLISTS.ordinal,
            // Dari Home, Discovery disiapkan lebih dulu supaya tidak berkedip saat dibuka.
            beyondViewportPageCount = if (pager.settledPage == LibraryFilter.ALL.ordinal && !isSearchExpanded) 1 else 0,
            modifier = Modifier.fillMaxSize()) { page ->
            val selectedFilter = LibraryFilter.values()[page]
            // Filter and sort playlists & folders
            val filteredPlaylists = remember(playlists, searchQuery, selectedSort, selectedFilter) {
                val byFilter = when (selectedFilter) {
                    LibraryFilter.PLAYLISTS -> playlists.filter { it.kind == LibraryKind.PLAYLIST }
                    LibraryFilter.ARTISTS -> playlists.filter { it.kind == LibraryKind.ARTIST }
                    LibraryFilter.ALL -> if (searchQuery.isBlank()) playlists.filter { it.kind == LibraryKind.PLAYLIST } else playlists
                    else -> emptyList()
                }
                val filtered = if (searchQuery.isBlank()) {
                    byFilter
                } else {
                    byFilter.filter {
                        it.name.contains(searchQuery, ignoreCase = true) ||
                                it.ownerName.contains(searchQuery, ignoreCase = true)
                    }
                }
                when (selectedSort) {
                    LibrarySort.NAME -> filtered.sortedBy { it.name.lowercase() }
                    LibrarySort.CREATOR -> filtered.sortedBy { it.ownerName.lowercase() }
                    LibrarySort.ADDED -> filtered.sortedByDescending { it.addedAtMs }
                    LibrarySort.RECENTS -> filtered.sortedByDescending { it.pinned }
                }
            }
            val shownPlaylists = if (selectedSort == LibrarySort.RECENTS && searchQuery.isBlank()) PlaylistStore.sort(filteredPlaylists, order) else filteredPlaylists
            val shownIds by rememberUpdatedState(shownPlaylists.map { it.id })
            val listState = rememberLazyListState()
            var dragId by remember { mutableStateOf<String?>(null) }
            var dragY by remember { mutableFloatStateOf(0f) }
            val canDrag = selectedFilter == LibraryFilter.ALL && selectedSort == LibrarySort.RECENTS && searchQuery.isBlank()

            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    // Antara Artists dan tetangganya: halaman diam di tempat, lalu berganti seketika.
                    val position = pager.currentPage + pager.currentPageOffsetFraction
                    if (kotlin.math.abs(pager.currentPageOffsetFraction) > 0.001f &&
                        kotlin.math.abs(position - LibraryFilter.ARTISTS.ordinal) < 1f
                    ) {
                        translationX = (position - page) * size.width
                        alpha = if (page == pager.currentPage) 1f else 0f
                        scaleX = 1f
                        scaleY = 1f
                        clip = false
                        return@graphicsLayer
                    }
                    // Discovery (web) hanya bergeser: tanpa mengecil atau memudar, supaya tidak berkedip.
                    if (position < LibraryFilter.ALL.ordinal) {
                        translationX = 0f
                        alpha = 1f
                        scaleX = 1f
                        scaleY = 1f
                        clip = false
                        return@graphicsLayer
                    }
                    val away = kotlin.math.abs(pager.currentPage - page + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                    val moving = (away * 5f).coerceAtMost(1f)
                    scaleX = 1f - 0.1f * moving
                    scaleY = scaleX
                    translationX = 0f
                    alpha = 1f - 0.3f * away
                    shape = RoundedCornerShape((28 * moving).dp)
                    clip = moving > 0f
                }
            ) {
                if (isSearchExpanded && searchOnline) {
                    onlineResults({ top(selectedFilter) }, searchQuery) { searchQuery = it }
                } else if (selectedFilter == LibraryFilter.DEVICE || isSearchExpanded) {
                    DeviceMusicList({ top(selectedFilter) }, searchQuery, rescan, onPlayLocal)
                } else if (selectedFilter == LibraryFilter.YTMUSIC) {
                    val edge = with(androidx.compose.ui.platform.LocalDensity.current) { 400.dp.toPx() }
                    YtMusicTab(
                        backEnabled && !isSearchExpanded && pager.settledPage == LibraryFilter.YTMUSIC.ordinal,
                        onSwipe = { pager.dispatchRawDelta(it) },
                        onSwipeEnd = { velocity ->
                            val moved = pager.currentPage + pager.currentPageOffsetFraction
                            val next = if (velocity < -edge || (moved > 0.35f && velocity <= edge)) 1 else 0
                            coroutineScope.launch { pager.animateScrollToPage(next) }
                        }
                    )
                } else if (selectedFilter == LibraryFilter.PLAYLISTS) {
                    SpotifyDiscovery(client, pager, backEnabled && !isSearchExpanded)
                } else if (selectedFilter == LibraryFilter.ARTISTS) {
                    SideEffect { setMapCovered(!backEnabled) }
                    ArtistMap(Modifier.fillMaxSize(), onPlayLocal)
                } else LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = PrismTokens.Space.gutter, end = PrismTokens.Space.gutter, top = 0.dp, bottom = 200.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item { top(selectedFilter) }

                    // ── SORTING ROW ───────────────────────────────────────────
                    if (selectedFilter == LibraryFilter.PLAYLISTS || selectedFilter == LibraryFilter.ARTISTS) item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { showSortMenu = true }
                                        .padding(vertical = 4.dp, horizontal = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SwapVert,
                                        contentDescription = "Sort",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = selectedSort.label,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false },
                                    modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                ) {
                                    LibrarySort.values().forEach { sortOption ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = sortOption.label,
                                                    fontWeight = if (selectedSort == sortOption) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (selectedSort == sortOption) accentGreen else MaterialTheme.colorScheme.onSurface
                                                )
                                            },
                                            onClick = {
                                                selectedSort = sortOption
                                                showSortMenu = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (selectedFilter == LibraryFilter.ALL && searchQuery.isBlank()) {
                        if (searchQuery.isBlank()) item {
                            Row(
                                Modifier.fillMaxWidth().pane(PaneShape)
                                    .clickable(onClick = onOpenMostPlayed)
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier.size(62.dp).clip(RoundedCornerShape(8.dp))
                                        .background(Brush.linearGradient(listOf(Color(0xFF7A1F00), Color(0xFFD9480F)))),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("🔥", fontSize = 30.sp)
                                }
                                Spacer(Modifier.width(14.dp))
                                Column {
                                    Text("Most played", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                                    Text("Playlist", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }

                    // ── PINNED LIKED SONGS (Shown when ALL or LIKED) ──────────
                    if (selectedFilter == LibraryFilter.ALL && searchQuery.isBlank()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pane(PaneShape)
                                    .clickable { onPlayCollection("spotify:user:library:tracks", "Liked Songs") }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Liked songs: Prism's split-light tile
                                    Box(
                                        modifier = Modifier
                                            .size(62.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Brush.linearGradient(listOf(Color(0xFF450AF5), Color(0xFF8E8EE5), Color(0xFFC4EFD9)))),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Favorite,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }

                                    Spacer(modifier = Modifier.width(14.dp))

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Liked Songs",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Rounded.PushPin,
                                                contentDescription = "Pinned",
                                                tint = accentGreen,
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .rotate(45f)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "Playlist • $likedTracksCount songs",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    // Quick Play button
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.onSurface),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = "Play Liked Songs",
                                            tint = MaterialTheme.colorScheme.surface,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // ── DOWNLOAD QUEUE with live progress ────────────────────
                    if (selectedFilter == LibraryFilter.ALL && downloadJobs.isNotEmpty()) {
                        item {
                            Text(
                                text = "Downloading · ${downloadJobs.size}",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        items(downloadJobs, key = { "dl_" + it.track.id }) { job ->
                            DownloadJobRow(
                                job = job,
                                onCancel = { downloadManager.dismissJob(job.track.id) },
                                onRetry = { downloadManager.enqueue(job.track) }
                            )
                        }
                    }

                    // ── DISCOVER WEEKLY, lalu RECENTLY PLAYED ────────────────
                    if (selectedFilter == LibraryFilter.ALL) {
                        if (searchQuery.isBlank()) item {
                            val fromLibrary = playlists.firstOrNull { it.name.equals("Discover Weekly", true) }
                            val fromHome = homeData?.sections?.flatMap { it.items }
                                ?.firstOrNull { it.name.equals("Discover Weekly", true) }
                            val uri = fromLibrary?.uri ?: fromHome?.uri
                            val cover = fromLibrary?.coverUrl ?: fromHome?.coverUrl
                            Row(
                                Modifier.fillMaxWidth().pane(PaneShape)
                                    .clickable(enabled = uri != null) { onPlayCollection(uri!!, "Discover Weekly") }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier.size(62.dp).clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.MusicNote, null, tint = accentGreen)
                                    if (!cover.isNullOrEmpty()) {
                                        AsyncImage(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    }
                                }
                                Spacer(Modifier.width(14.dp))
                                Column {
                                    Text("Discover Weekly", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                                    Text(
                                        if (uri != null) "Playlist" else "Belum tersedia di akun ini",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        if (searchQuery.isBlank()) {
                            // Playlist buatan / simpanan, tepat di bawah Discover Weekly.
                            items(shownPlaylists.filterNot { it.name.equals("Discover Weekly", true) }, key = { it.id }) { playlist ->
                                    val drag = if (!canDrag) Modifier else Modifier.pointerInput(playlist.id) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { order = shownIds; dragId = playlist.id; dragY = 0f },
                                            onDragEnd = { dragId = null; PlaylistStore.saveOrder(prefs, order) },
                                            onDragCancel = { dragId = null },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                dragY += amount.y
                                                val visible = listState.layoutInfo.visibleItemsInfo
                                                val me = visible.firstOrNull { it.key == playlist.id }
                                                if (me != null) {
                                                    val center = me.offset + dragY + me.size / 2
                                                    val other = visible.firstOrNull { it.key != playlist.id && it.key.toString() in order && center >= it.offset && center <= it.offset + it.size }
                                                    if (other != null) {
                                                        val to = order.indexOf(other.key.toString())
                                                        order = order.toMutableList().apply { remove(playlist.id); add(to, playlist.id) }
                                                        dragY += me.offset - other.offset
                                                    }
                                                }
                                            }
                                        )
                                    }
                                    Box(drag.zIndex(if (dragId == playlist.id) 1f else 0f).graphicsLayer {
                                        translationY = if (dragId == playlist.id) dragY else 0f
                                    }) {
                                        PlaylistListItem(
                                            playlist = playlist,
                                            accentColor = accentGreen,
                                            onClick = { if (dragId == null) openPlaylist(playlist) },
                                            onMoreClick = { if (playlist.kind == LibraryKind.PLAYLIST) selectedOptionPlaylist = playlist else onPlayCollection(playlist.uri, playlist.name) }
                                        )
                                    }
                                }
                            item {
                                androidx.compose.material3.TextButton(onClick = { showCreatePlaylistDialog = true }) { Text("+ Create Playlist") }
                            }
                        }
                        if (recentTracks.isNotEmpty()) {
                            item {
                                com.shashwat.stopify.ui.components.SectionHeader(
                                    title = "Recently played", strapline = "${recentTracks.size} songs", onMore = onOpenRecents
                                )
                            }
                            items(recentTracks.take(10), key = { "rc_" + it.uri }) { t ->
                                val isCurrent = playbackState.currentTrack?.uri == t.uri
                                SimpTrackItem(
                                    track = t,
                                    isPlaying = isCurrent && playbackState.isPlaying,
                                    isCurrentTrack = isCurrent,
                                    onClick = { onPlayLocal(recentTracks, recentTracks.indexOf(t)) },
                                    onMoreClick = { selectedOptionTrack = t },
                                    showCover = true
                                )
                            }
                        }
                    }

                    // ── PLAYLISTS & FOLDERS SECTION ──────────────────────────
                    if (selectedFilter == LibraryFilter.PLAYLISTS || selectedFilter == LibraryFilter.ARTISTS ||
                        (selectedFilter == LibraryFilter.ALL && searchQuery.isNotBlank())
                    ) {
                        if (isLoadingPlaylists) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(120.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(28.dp),
                                        color = accentGreen,
                                        strokeWidth = 2.5.dp
                                    )
                                }
                            }
                        } else if (filteredPlaylists.isEmpty() && selectedFilter != LibraryFilter.ALL) {
                            item {
                                EmptyLibraryState(
                                    title = if (searchQuery.isNotEmpty()) "No results found" else "Nothing here yet",
                                    subtitle = if (searchQuery.isNotEmpty()) "Try searching with a different keyword" else "Save ${selectedFilter.label.lowercase()} on Spotify and they will appear here",
                                    actionLabel = if (searchQuery.isNotEmpty() || selectedFilter != LibraryFilter.PLAYLISTS) null else "Create Playlist",
                                    onAction = { showCreatePlaylistDialog = true }
                                )
                            }
                        } else {
                            if (viewMode == LibraryViewMode.LIST) {
                                // ── LIST VIEW MODE ───────────────────────────
                                items(shownPlaylists, key = { it.id }) { playlist ->
                                    val drag = if (!canDrag) Modifier else Modifier.pointerInput(playlist.id) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { order = shownIds; dragId = playlist.id; dragY = 0f },
                                            onDragEnd = { dragId = null; PlaylistStore.saveOrder(prefs, order) },
                                            onDragCancel = { dragId = null },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                dragY += amount.y
                                                val visible = listState.layoutInfo.visibleItemsInfo
                                                val me = visible.firstOrNull { it.key == playlist.id }
                                                if (me != null) {
                                                    val center = me.offset + dragY + me.size / 2
                                                    val other = visible.firstOrNull { it.key != playlist.id && it.key.toString() in order && center >= it.offset && center <= it.offset + it.size }
                                                    if (other != null) {
                                                        val to = order.indexOf(other.key.toString())
                                                        order = order.toMutableList().apply { remove(playlist.id); add(to, playlist.id) }
                                                        dragY += me.offset - other.offset
                                                    }
                                                }
                                            }
                                        )
                                    }
                                    Box(drag.zIndex(if (dragId == playlist.id) 1f else 0f).graphicsLayer {
                                        translationY = if (dragId == playlist.id) dragY else 0f
                                    }) {
                                        PlaylistListItem(
                                            playlist = playlist,
                                            accentColor = accentGreen,
                                            onClick = { if (dragId == null) openPlaylist(playlist) },
                                            onMoreClick = { if (playlist.kind == LibraryKind.PLAYLIST) selectedOptionPlaylist = playlist else onPlayCollection(playlist.uri, playlist.name) }
                                        )
                                    }
                                }
                            } else {
                                // ── GRID VIEW MODE (2-column layout) ─────────
                                val chunked = shownPlaylists.chunked(2)
                                items(chunked) { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        pair.forEach { playlist ->
                                            Box(modifier = Modifier.weight(1f)) {
                                                PlaylistGridCard(
                                                    playlist = playlist,
                                                    accentColor = accentGreen,
                                                    onClick = { openPlaylist(playlist) },
                                                    onMoreClick = { if (playlist.kind == LibraryKind.PLAYLIST) selectedOptionPlaylist = playlist else onPlayCollection(playlist.uri, playlist.name) }
                                                )
                                            }
                                        }
                                        if (pair.size == 1) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bayangan tipis supaya jam dan tab tetap terbaca saat daftar lewat di belakangnya.
        if (selectedFilter != LibraryFilter.ARTISTS || isSearchExpanded) {
            val page = MaterialTheme.colorScheme.background
            Box(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(page.copy(alpha = 0.85f), page.copy(alpha = 0f))))
                    .statusBarsPadding()
                    .height(LibraryTabsHeight)
            )
        }

        val tabScroll = rememberScrollState()
        // Baris tab tidak pernah bergeser sendiri ke arah profil. Kalau tadi digeser ke profil,
        // pindah tab (ketuk atau usap) atau pulang dari halaman profil mengembalikannya pelan-pelan.
        var openedProfile by remember { mutableStateOf(false) }
        suspend fun returnTabs() {
            if (tabScroll.value > 0) tabScroll.animateScrollTo(0, androidx.compose.animation.core.tween(600, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        }
        LaunchedEffect(pager.currentPage) { returnTabs() }
        LaunchedEffect(backEnabled) {
            if (backEnabled && openedProfile) {
                openedProfile = false
                returnTabs()
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .horizontalScroll(tabScroll)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LibraryFilter.values().forEach { filter ->
                val selected = selectedFilter == filter
                // Di Artists yang sedang dibuka: ikon = shuffle, tulisan = ke lagu yang diputar.
                val shuffle = selected && filter == LibraryFilter.ARTISTS && !isSearchExpanded
                Box {
                GlassTab(selected = selected, startPadding = if (shuffle) 4.dp else 18.dp, onClick = {
                    coroutineScope.launch { returnTabs() }
                    if (shuffle) focusMap(context)
                    else {
                        if (isSearchExpanded) closeSearch()
                        openTab(filter)
                    }
                }) {
                    if (filter == LibraryFilter.ALL) {
                        Icon(Icons.Rounded.Home, contentDescription = "Home", tint = Color.White)
                    } else {
                        if (shuffle) {
                            Box(
                                Modifier.fillMaxHeight().width(44.dp).clip(CircleShape).clickable { showShuffle = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle", tint = ShuffleGold, modifier = Modifier.size(20.dp))
                            }
                        }
                        Text(filter.label, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    }
                }
                if (filter == LibraryFilter.ARTISTS) DropdownMenu(
                    expanded = showShuffle,
                    onDismissRequest = { showShuffle = false }
                ) {
                    val active = shuffleMode(context)
                    listOf("Shuffle dekat", "Shuffle jauh", "Shuffle semua lagu").forEachIndexed { i, label ->
                        val on = active == i + 1
                        val tint = if (on) ShuffleGold else MaterialTheme.colorScheme.onSurface
                        DropdownMenuItem(
                            modifier = Modifier.background(if (on) ShuffleGold.copy(alpha = 0.18f) else Color.Transparent),
                            text = { Text(label, color = tint, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal) },
                            leadingIcon = { Icon(Icons.Rounded.Shuffle, contentDescription = null, tint = tint) },
                            onClick = {
                                showShuffle = false
                                shuffleMap(context, i + 1)
                            }
                        )
                    }
                }
                }
            }
            GlassTab(selected = false, onClick = {
                openedProfile = true
                onOpenSettings()
            }) {
                if (!userProfile?.avatarUrl.isNullOrEmpty()) {
                    AsyncImage(
                        model = userProfile!!.avatarUrl,
                        contentDescription = "Profile",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(28.dp).clip(CircleShape)
                    )
                } else {
                    Icon(Icons.Rounded.Person, contentDescription = "Profile", tint = Color.White)
                }
            }
        }
        // Refresh di bawah ikon home, hanya di tab Artists: pindai lagu dan susun ulang peta.
        if (selectedFilter == LibraryFilter.ARTISTS && !isSearchExpanded) {
            Box(
                Modifier.align(Alignment.TopStart).statusBarsPadding()
                    .padding(top = LibraryTabsHeight + 4.dp, start = 28.dp)
                    .size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                    .clickable(enabled = !LibraryScan.running) { LibraryScan.start(context) },
                contentAlignment = Alignment.Center
            ) {
                if (LibraryScan.running) androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                else Icon(Icons.Rounded.Refresh, contentDescription = "Refresh peta", tint = Color.White)
            }
        }
        LibraryAiDialog()

        // ── TRACK OPTIONS SHEET ──────────────────────────────────────
        if (selectedOptionTrack != null) {
            TrackOptionsMenu(
                expanded = true,
                onDismissRequest = { selectedOptionTrack = null },
                track = selectedOptionTrack!!,
                onPlayNext = { onPlayNext(selectedOptionTrack!!) },
                onAddToQueue = { onAddToQueue(selectedOptionTrack!!) },
                onAddToPlaylist = { onAddToPlaylist(selectedOptionTrack!!) },
                onToggleFavorite = { onToggleFavorite(selectedOptionTrack!!) },
                isFavorite = isFavorite(selectedOptionTrack!!)
            )
        }

        // ── PLAYLIST OPTIONS BOTTOM SHEET ────────────────────────────
        if (selectedOptionPlaylist != null) {
            val pl = selectedOptionPlaylist!!
            PrismSheet(onDismiss = { selectedOptionPlaylist = null }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    // Playlist Header Preview
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!pl.coverUrl.isNullOrEmpty()) {
                                AsyncImage(
                                    model = pl.coverUrl,
                                    contentDescription = pl.name,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = accentGreen,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = pl.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Playlist • ${pl.ownerName} • ${pl.trackCount} songs",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Spacer(modifier = Modifier.height(10.dp))

                    // Play Collection
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                onPlayCollection("spotify:playlist:${pl.id}", pl.name)
                                selectedOptionPlaylist = null
                            }
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = accentGreen,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = "Play Playlist",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    // Delete Playlist Option
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                playlistToDelete = pl
                                selectedOptionPlaylist = null
                            }
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = "Delete Playlist",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }

        // ── DELETE PLAYLIST CONFIRMATION DIALOG ──────────────────────
        if (playlistToDelete != null) {
            AlertDialog(
                onDismissRequest = { playlistToDelete = null },
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                title = {
                    Text(
                        text = "Delete Playlist?",
                        color = MaterialTheme.colorScheme.onSurface
                    )
                },
                text = {
                    Text(
                        text = "Are you sure you want to delete '${playlistToDelete!!.name}'? This cannot be undone.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val target = playlistToDelete!!
                            playlistToDelete = null
                            coroutineScope.launch {
                                client.deletePlaylist(target.id, prefs)
                                refreshData()
                            }
                        }
                    ) {
                        Text(
                            text = "Delete",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { playlistToDelete = null }) {
                        Text(
                            text = "Cancel",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }

        // ── CREATE PLAYLIST DIALOG ───────────────────────────────────
        if (showCreatePlaylistDialog) {
            CreatePlaylistDialog(
                client = client,
                prefs = prefs,
                onDismiss = { showCreatePlaylistDialog = false },
                onPlaylistCreated = { newPl ->
                    refreshData()
                    showCreatePlaylistDialog = false
                    onPlayCollection("spotify:playlist:${newPl.id}", newPl.name)
                }
            )
        }
    }
}

// ── COMPOSABLE: PLAYLIST LIST ITEM ───────────────────────────────────
@Composable
fun PlaylistListItem(
    playlist: SpotifyPlaylistSummary,
    accentColor: Color,
    onClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val artShape = if (playlist.kind == LibraryKind.ARTIST) CircleShape else RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Square art with 8dp corners; podcasts keep their wide 16:9 rectangle; artists are round
        val wideArt = playlist.kind == LibraryKind.PODCAST
        Box(
            modifier = Modifier
                .then(if (wideArt) Modifier.width(100.dp).height(56.dp) else Modifier.size(62.dp))
                .clip(artShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) {
            if (!playlist.coverUrl.isNullOrEmpty()) {
                AsyncImage(
                    model = playlist.coverUrl,
                    contentDescription = playlist.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else if (playlist.isFolder) {
                Icon(
                    imageVector = Icons.Rounded.Folder,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(32.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            val sub = if (playlist.isFolder) {
                "Folder • ${if (playlist.trackCount > 0) "${playlist.trackCount} items" else "Spotify"}"
            } else {
                libraryKindSubtitle(playlist)
            }
            Text(
                text = sub,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(onClick = onMoreClick) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = "Options",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

// ── COMPOSABLE: PLAYLIST GRID CARD (2-COLUMN) ────────────────────────
@Composable
fun PlaylistGridCard(
    playlist: SpotifyPlaylistSummary,
    accentColor: Color,
    onClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(10.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) {
            if (!playlist.coverUrl.isNullOrEmpty()) {
                AsyncImage(
                    model = playlist.coverUrl,
                    contentDescription = playlist.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else if (playlist.isFolder) {
                Icon(
                    imageVector = Icons.Rounded.Folder,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(42.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(36.dp)
                )
            }

            // Quick Play Corner Badge
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(accentColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Play",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = playlist.name,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(2.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = libraryKindSubtitle(playlist),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = "Options",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(18.dp)
                    .clickable { onMoreClick() }
            )
        }
    }
}

// ── COMPOSABLE: ARTIST LIST ITEM ─────────────────────────────────────
@Composable
fun ArtistListItem(
    artist: LibraryArtistItem,
    accentColor: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Circular artist portrait
        Box(
            modifier = Modifier
                .size(58.dp)
                .shadow(4.dp, CircleShape, spotColor = Color.Black.copy(alpha = 0.2f))
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) {
            if (!artist.coverUrl.isNullOrEmpty()) {
                AsyncImage(
                    model = artist.coverUrl,
                    contentDescription = artist.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(26.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artist.name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Artist",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ── COMPOSABLE: EMPTY STATE ──────────────────────────────────────────
@Composable
fun EmptyLibraryState(
    title: String,
    subtitle: String,
    actionLabel: String?,
    onAction: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(26.dp)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )

            if (!actionLabel.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(16.dp))
                PrismButton(
                    onClick = onAction,
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}


private fun libraryKindSubtitle(p: SpotifyPlaylistSummary): String = when (p.kind) {
    LibraryKind.FOLDER -> "Folder"
    LibraryKind.ARTIST -> "Artist"
    LibraryKind.ALBUM -> "Album" + if (p.ownerName.isNotBlank()) " • ${p.ownerName}" else ""
    LibraryKind.PODCAST -> "Podcast" + if (p.ownerName.isNotBlank()) " • ${p.ownerName}" else ""
    LibraryKind.AUDIOBOOK -> "Audiobook" + if (p.ownerName.isNotBlank()) " • ${p.ownerName}" else ""
    LibraryKind.PLAYLIST -> "Playlist • ${p.ownerName}" + if (p.trackCount > 0) " • ${p.trackCount} tracks" else ""
}

// ── COMPOSABLE: ONE QUEUED / RUNNING / FAILED DOWNLOAD ───────────────
@Composable
fun DownloadJobRow(job: com.shashwat.stopify.data.DownloadJob, onCancel: () -> Unit, onRetry: () -> Unit) {
    val failed = job.state == DownloadState.FAILED
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pane(PaneShape)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) {
            if (!job.track.coverUrl.isNullOrEmpty()) {
                AsyncImage(
                    model = job.track.coverUrl,
                    contentDescription = job.track.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(Icons.Rounded.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                job.track.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = when (job.state) {
                    DownloadState.QUEUED -> "Waiting to download"
                    DownloadState.DOWNLOADING -> "Downloading ${(job.progress * 100).toInt()}%"
                    DownloadState.FAILED -> "Failed: ${job.error ?: "unknown error"}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!failed) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { job.progress },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                )
            }
        }
        if (failed) {
            IconButton(onClick = onRetry, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Retry download", tint = MaterialTheme.colorScheme.onSurface)
            }
        }
        IconButton(onClick = onCancel, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.Close, contentDescription = "Cancel download", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Tab Discovery: web player Spotify satu halaman penuh, di antara tab atas dan mini player. */
@Composable
private fun SpotifyDiscovery(client: SpotifyWebClient, pager: androidx.compose.foundation.pager.PagerState, backEnabled: Boolean) {
    // Di halaman dalam web, tombol back kembali (seperti panah kecil); di halaman utamanya keluar aplikasi.
    androidx.activity.compose.BackHandler(
        enabled = backEnabled && pager.settledPage == LibraryFilter.PLAYLISTS.ordinal && (DiscoveryHost.deep || DiscoveryHost.fromHome)
    ) { DiscoveryHost.back() }
    val scope = rememberCoroutineScope()
    val fling = with(androidx.compose.ui.platform.LocalDensity.current) { 400.dp.toPx() }
    // Web sampai ke dasar layar, lewat di belakang mini player; ruang bawahnya diberi di dalam halaman.
    Box(Modifier.fillMaxSize().background(Color(0xFF121212))) {
        SpotifyLoginWebView(
            initialCookies = client.cookieHeaderString,
            onCookiesFound = {},
            onTokenFound = {},
            keepAlive = true,
            onSwipe = { pager.dispatchRawDelta(it) },
            onSwipeEnd = { velocity ->
                val here = LibraryFilter.PLAYLISTS.ordinal
                val moved = pager.currentPage + pager.currentPageOffsetFraction - here
                val next = velocity < -fling || (moved > 0.35f && velocity <= fling)
                val previous = velocity > fling || (moved < -0.35f && velocity >= -fling)
                scope.launch { pager.animateScrollToPage(if (next) here + 1 else if (previous) here - 1 else here) }
            }
        )
    }
}
