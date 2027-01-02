package com.shashwat.stopify.ui.components

import androidx.compose.material.icons.rounded.Home
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import com.shashwat.stopify.ui.theme.NavPillShape
import com.shashwat.stopify.ui.theme.LocalIsDark
import com.shashwat.stopify.ui.theme.PrismTokens
import com.shashwat.stopify.ui.theme.glassEdge
import com.shashwat.stopify.ui.theme.glassFill
import com.shashwat.stopify.ui.theme.hairline
import com.shashwat.stopify.ui.theme.ink3
import com.shashwat.stopify.ui.theme.spectrumBrush
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

enum class NavigationTab(val title: String, val icon: ImageVector) {
    LIBRARY("Library", Icons.Rounded.LibraryMusic),
    SEARCH("Search", Icons.Rounded.Search)
}

class NoRippleInteractionSource : MutableInteractionSource {
    override val interactions: Flow<Interaction> = emptyFlow()
    override suspend fun emit(interaction: Interaction) {}
    override fun tryEmit(interaction: Interaction) = true
}

/**
 * Two separate floating objects: the mini player (its own rounded card) and, beneath it, a compact navigation pill
 * that only is as wide as its tabs. The current tab expands to icon + label; the others stay icon-only.
 */
@Composable
fun SimpDock(
    currentTab: NavigationTab,
    onTabSelect: (NavigationTab) -> Unit,
    modifier: Modifier = Modifier,
    hasPlayer: Boolean = false,
    coverUrl: String? = null,
    player: @Composable () -> Unit = {}
) {
    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (hasPlayer) {
            val cardShape = RoundedCornerShape(22.dp)
            val palette = com.shashwat.stopify.ui.look.rememberArtworkColors(coverUrl)
            val tint by animateColorAsState(
                com.shashwat.stopify.ui.player.playerLookOf(palette).background, tween(500), label = "miniBg"
            )
            Box(
                Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 8.dp)
                    .fillMaxWidth()
                    // Sama di semua tab: warna main player (dari cover), agak tembus pandang.
                    .clip(cardShape)
                    .background(tint.copy(alpha = 0.85f))
                    .border(0.8.dp, glassEdge(), cardShape)
            ) {
                // Latarnya selalu gelap, jadi tulisan dan tombol selalu terang.
                MaterialTheme(
                    colorScheme = MaterialTheme.colorScheme.copy(
                        onSurface = Color.White, onSurfaceVariant = Color.White.copy(alpha = 0.7f), surface = tint
                    )
                ) { player() }
            }
        }
        if (com.shashwat.stopify.ui.screens.DiscoveryHost.nav) DiscoveryNav()
        else if (com.shashwat.stopify.ui.screens.YtmNav.visible) YtmBar()
        else Spacer(Modifier.navigationBarsPadding().height(2.dp))
    }
}

private val EXPLORE = ImageVector.Builder("Explore", 24.dp, 24.dp, 24f, 24f).addPath(
    addPathNodes("M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM14.19,14.19L6,18l3.81,-8.19L18,6l-3.81,8.19zM12,10.9c-0.61,0 -1.1,0.49 -1.1,1.1s0.49,1.1 1.1,1.1 1.1,-0.49 1.1,-1.1 -0.49,-1.1 -1.1,-1.1z"),
    fill = SolidColor(Color.White)
).build()

/**
 * Bar bawah yang sama untuk Discovery dan YT Music: dibagi rata, tipis, yang dipilih diberi pil berwarna.
 * [blood]: pilnya memakai gambar darah asli BloodyTube.
 */
@Composable
private fun PillBar(items: List<Pair<String, ImageVector>>, selected: Int, color: Color, blood: Boolean, onPick: (Int) -> Unit) {
    val tall = com.shashwat.stopify.ui.screens.DiscoveryHost.NAV
    Box(Modifier.fillMaxWidth().background(Color(0xF2121212)).navigationBarsPadding().height(tall.dp)) {
        if (blood) {
            val place by animateFloatAsState(selected.toFloat(), tween(260), label = "blood")
            app.bloodytube.ui.shell.BarBlood({ (place + 0.5f) / items.size }, 1f / items.size, selected, Modifier.matchParentSize())
        }
        Row(Modifier.fillMaxSize()) {
            items.forEachIndexed { i, (name, icon) ->
                val on = selected == i
                val tint = if (on) Color.White else Color(0xFFB3B3B3)
                Box(
                    Modifier.weight(1f).fillMaxHeight().selectable(selected = on, role = Role.Tab) { onPick(i) },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        Modifier.width(84.dp).height((tall - 8).dp).clip(RoundedCornerShape(12.dp))
                            .background(if (on && !blood) color else Color.Transparent),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                        Text(name, style = MaterialTheme.typography.labelSmall, color = tint)
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoveryNav() {
    val host = com.shashwat.stopify.ui.screens.DiscoveryHost
    PillBar(
        listOf("Home" to Icons.Rounded.Home, "Search" to Icons.Rounded.Search),
        if (host.searching) 1 else 0, Color(0xFF1DB954), blood = false
    ) { host.tab(it == 1) }
}

@Composable
private fun YtmBar() {
    val nav = com.shashwat.stopify.ui.screens.YtmNav
    PillBar(
        listOf("Home" to Icons.Rounded.Home, "Explore" to EXPLORE),
        if (nav.tab == "Home") 0 else 1, Color(0xFFE0122F), blood = true
    ) {
        nav.tab = if (it == 0) "Home" else "Explore"
        app.bloodytube.ui.Nav.reset()
    }
}

@Composable
private fun DockTab(
    item: NavigationTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val fg by animateColorAsState(
        if (selected) scheme.onSurface else scheme.ink3, tween(PrismTokens.Motion.STANDARD), label = "tab_fg"
    )
    val bg by animateColorAsState(
        if (selected) glassFill(2.6f) else Color.Transparent, tween(PrismTokens.Motion.STANDARD), label = "tab_bg"
    )
    Row(
        modifier = modifier
            .height(44.dp)
            .clip(NavPillShape)
            .background(bg)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = if (selected) 16.dp else 14.dp)
            .animateContentSize(tween(PrismTokens.Motion.STANDARD)),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            item.icon,
            contentDescription = if (selected) null else item.title,
            tint = fg,
            modifier = Modifier.size(22.dp)
        )
        if (selected) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                maxLines = 1
            )
        }
    }
}
