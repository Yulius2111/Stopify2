package com.shashwat.stopify.ui.player

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Geser waktu lirik per 0,1 detik (+ = lirik muncul lebih cepat), atau atur sendiri per baris. */
@Composable
internal fun LyricsTimingRow(
    offsetMs: Long,
    onOffset: (Long) -> Unit,
    color: Color,
    modifier: Modifier = Modifier,
    onSelfSync: (() -> Unit)? = null
) {
    val colors = ButtonDefaults.textButtonColors(contentColor = color)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        TextButton(onClick = { onOffset(offsetMs - 100) }, colors = colors) { Text("\u2212 0,1") }
        Text(
            "%+.1f s".format(offsetMs / 1000f), color = color,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
        )
        TextButton(onClick = { onOffset(offsetMs + 100) }, colors = colors) { Text("+ 0,1") }
        if (onSelfSync != null) {
            Spacer(Modifier.width(12.dp))
            TextButton(onClick = onSelfSync, colors = colors) { Text("Atur sendiri") }
        }
    }
}
