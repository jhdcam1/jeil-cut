// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 JEIL Video Vision

package app.concat.editor.ui.editor

import app.concat.editor.tr

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import app.concat.editor.api.Beats
import app.concat.editor.api.Clip
import app.concat.editor.api.ClipKind
import app.concat.editor.api.ProjectView
import app.concat.editor.ui.components.AccentButton
import app.concat.editor.ui.components.ChoiceChip
import app.concat.editor.ui.components.GhostButton
import app.concat.editor.ui.components.PanelLabel
import app.concat.editor.ui.components.ToolPanel
import app.concat.editor.ui.components.ValueSlider
import app.concat.editor.ui.icons.ConcatIcons
import app.concat.editor.ui.theme.ConcatColors
import app.concat.editor.ui.theme.ConcatType
import app.concat.editor.ui.theme.Spacing

/**
 * JEIL Cut's music mode: the song on the timeline, its beats found by the
 * engine's beat model, the picture cut on them, and the usual music
 * chores (the video's own sound under it, the song fitted and faded).
 */
@Composable
fun MusicPanel(view: ProjectView, model: EditorViewModel, onAddMusic: () -> Unit, onClose: () -> Unit) {
    val songs = view.clips.filter { it.kind == ClipKind.Audio }.sortedBy { it.start }
    var songId by remember { mutableStateOf(songs.firstOrNull()?.id) }
    val song = songs.firstOrNull { it.id == songId } ?: songs.firstOrNull()
    var beats by remember { mutableStateOf<Beats?>(null) }
    var beatsFor by remember { mutableStateOf<String?>(null) }
    var finding by remember { mutableStateOf(false) }
    var every by remember { mutableIntStateOf(2) }
    var volume by remember(song?.id) { mutableFloatStateOf(song?.volume?.toFloat() ?: 1f) }

    ToolPanel(tr("Music edit"), onClose = onClose, onConfirm = onClose) {
        if (song == null) {
            PanelLabel(tr("Put a song on the timeline first: the beats are found in it."))
            AccentButton(tr("Add music from phone"), onClick = onAddMusic, icon = ConcatIcons.Music)
            return@ToolPanel
        }
        if (songs.size > 1) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                for (s in songs) ChoiceChip(s.name.take(18), selected = s.id == song.id, onClick = { songId = s.id })
            }
        }
        Text("♪ " + song.name, style = ConcatType.label.copy(fontSize = 14.sp), color = ConcatColors.fg, maxLines = 1)

        // 1. Beats
        val known = beats.takeIf { beatsFor == song.id }
        if (known == null) {
            AccentButton(
                if (finding) tr("Listening for the beat…") else tr("Find the beat"),
                enabled = !finding,
                icon = ConcatIcons.Waveform,
                onClick = {
                    finding = true
                    model.findBeats(song) { found ->
                        finding = false
                        beats = found
                        beatsFor = song.id
                    }
                },
            )
            PanelLabel(tr("The beat model listens to the song on the phone: a few seconds for a three-minute song."))
        } else {
            val onTimeline = beatTimes(known, song, view)
            val tempo = known.tempo?.let { "%.0f BPM".format(it) } ?: "BPM ?"
            Text("$tempo · ${onTimeline.size} " + tr("beats"), style = ConcatType.label, color = ConcatColors.accent)

            // 2. Cut on the beat
            Text(tr("Cut the video on the beat"), style = ConcatType.label, color = ConcatColors.fgMuted)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                ChoiceChip(tr("Every beat"), selected = every == 1, onClick = { every = 1 })
                ChoiceChip(tr("Every 2 beats"), selected = every == 2, onClick = { every = 2 })
                ChoiceChip(tr("Every bar"), selected = every == 4, onClick = { every = 4 })
                ChoiceChip(tr("Every 2 bars"), selected = every == 8, onClick = { every = 8 })
            }
            val cuts = cutTimes(known, song, view, every)
            AccentButton(tr("Cut") + " (${cuts.size})", enabled = cuts.isNotEmpty(), icon = ConcatIcons.Split, onClick = { model.cutAt(cuts) })
            PanelLabel(tr("Splits the main video at those beats. Then delete or swap pieces, or add effects to each. Undo puts it back."))
        }

        // 3. The music chores
        ValueSlider(
            tr("Music volume"), volume, 0f..2f, { "${(it * 100).toInt()}%" },
            onChange = { volume = it },
            onDone = { model.setClipVolume(song.id, volume.toDouble()) },
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            GhostButton(tr("Lower video sound"), onClick = { model.duckVideo(0.3) }, icon = ConcatIcons.Volume)
            GhostButton(tr("Mute video sound"), onClick = { model.duckVideo(0.0) }, icon = ConcatIcons.VolumeOff)
            GhostButton(tr("Fit music to video"), onClick = { model.fitSong(song.id) }, icon = ConcatIcons.Razor)
            GhostButton(tr("Fade in/out"), onClick = { model.fadeSong(song.id, 1.0, 2.5) }, icon = ConcatIcons.Curves)
        }
        GhostButton(tr("Add another song"), onClick = onAddMusic, icon = ConcatIcons.Music)
    }
}

/** The song's beats where they fall on the timeline. */
fun beatTimes(beats: Beats, song: Clip, view: ProjectView): List<Pair<Double, Boolean>> {
    val speed = if (song.speed > 0) song.speed else 1.0
    val from = song.sourceStart
    val to = song.sourceStart + song.duration * speed
    return beats.times.indices.mapNotNull { i ->
        val t = beats.times[i]
        if (t < from || t > to) null else (song.start + (t - from) / speed) to beats.downbeats.getOrElse(i) { false }
    }
}

/**
 * Where to cut for every [every] beats: every beat, every second one, or
 * from bar to bar (on the downbeats when the model found them), inside
 * the main video and not at its very ends.
 */
fun cutTimes(beats: Beats, song: Clip, view: ProjectView, every: Int): List<Double> {
    val onTimeline = beatTimes(beats, song, view)
    if (onTimeline.isEmpty()) return emptyList()
    val picked = if (every >= 4 && onTimeline.any { it.second }) {
        val bars = onTimeline.filter { it.second }.map { it.first }
        bars.filterIndexed { i, _ -> i % (every / 4) == 0 }
    } else {
        onTimeline.map { it.first }.filterIndexed { i, _ -> i % every == 0 }
    }
    val main = view.tracks.getOrNull(mainTrackIndex(view))?.id
    val pictures = view.clips.filter { it.trackId == main && (it.kind == ClipKind.Video || it.kind == ClipKind.Image) }
    val edge = 0.08
    return picked.filter { t -> pictures.any { t > it.start + edge && t < it.end - edge } }
}
