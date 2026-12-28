package com.shashwat.stopify.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** "− 0 +" kecil di samping nama artis. Per 0,5 detik (+ = lirik lebih cepat), langsung tersimpan. */
@Composable
internal fun LyricsTimingRow(offsetMs: Long, onOffset: (Long) -> Unit, color: Color, modifier: Modifier = Modifier) {
    @Composable
    fun Step(label: String, by: Long) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button) { onOffset(offsetMs + by) },
            contentAlignment = Alignment.Center
        ) { Text(label, color = color, fontSize = 22.sp) }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Step("\u2212", -500L)
        Text(
            if (offsetMs == 0L) "0" else "%+.1f".format(offsetMs / 1000f), color = color,
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 40.dp)
        )
        Step("+", 500L)
    }
}
