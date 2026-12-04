package com.shareef.videoplayersj.ui.player.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import java.util.Locale

private class SubtitleOption(val group: Tracks.Group, val index: Int, val label: String, val isSelected: Boolean)

/** Picks which of the video's subtitle tracks to show, or none. */
@Composable
fun SubtitleButton(player: Player?) {
    var tracks by remember(player) { mutableStateOf(player?.currentTracks ?: Tracks.EMPTY) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(newTracks: Tracks) {
                tracks = newTracks
            }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    var open by remember { mutableStateOf(false) }

    val options = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.flatMap { group ->
        (0 until group.length).filter { group.isTrackSupported(it) }.map { index ->
            SubtitleOption(group, index, trackLabel(group, index), group.isTrackSelected(index))
        }
    }
    // Two tracks in the same language would otherwise read identically.
    val numbered = options.groupBy { it.label }.filterValues { it.size > 1 }.keys
    val anySelected = options.any { it.isSelected }

    fun select(option: SubtitleOption?) {
        val p = player ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().apply {
            if (option == null) {
                setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            } else {
                setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                setOverrideForType(TrackSelectionOverride(option.group.mediaTrackGroup, option.index))
            }
        }.build()
        open = false
    }

    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                if (anySelected) Icons.Filled.Subtitles else Icons.Outlined.Subtitles,
                contentDescription = "Subtitles",
                tint = if (anySelected) Color(0xFF4FC3F7) else Color.White,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (options.isEmpty()) {
                DropdownMenuItem(text = { Text("No subtitles in this video") }, onClick = { open = false }, enabled = false)
            } else {
                DropdownMenuItem(text = { Text(if (anySelected) "Off" else "Off ✓") }, onClick = { select(null) })
                options.forEachIndexed { i, option ->
                    val label = if (option.label in numbered) "${option.label} (${i + 1})" else option.label
                    DropdownMenuItem(
                        text = { Text(if (option.isSelected) "$label ✓" else label) },
                        onClick = { select(option) },
                    )
                }
            }
        }
    }
}

private fun trackLabel(group: Tracks.Group, index: Int): String {
    val format = group.getTrackFormat(index)
    val name = format.label?.takeIf { it.isNotBlank() }
        ?: format.language?.takeIf { it.isNotBlank() && it != C.LANGUAGE_UNDETERMINED }
            ?.let { Locale.forLanguageTag(it).displayLanguage.ifBlank { it } }
        ?: "Subtitles"
    return if (format.selectionFlags and C.SELECTION_FLAG_FORCED != 0) "$name (forced)" else name
}
