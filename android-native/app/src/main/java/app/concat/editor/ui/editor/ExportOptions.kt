// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 JEIL Video Vision

package app.concat.editor.ui.editor

import app.concat.editor.tr

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.concat.editor.export.ExportSettings
import app.concat.editor.export.PhoneEncoders
import app.concat.editor.ui.components.ChoiceChip
import app.concat.editor.ui.components.PanelLabel
import app.concat.editor.ui.theme.ConcatColors
import app.concat.editor.ui.theme.ConcatType
import app.concat.editor.ui.theme.Spacing

/** JEIL Cut: the export sheet's choices - size, rate, codec, quality or bitrate, and the advanced ones. */
@Composable
fun ExportOptions(settings: ExportSettings, frameWidth: Int, frameHeight: Int, onChange: (ExportSettings) -> Unit) {
    var advanced by remember { mutableStateOf(settings.tenBit || settings.fullRange) }
    val (w, h) = sizedFor(frameWidth, frameHeight, settings.shortSide)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(summary(settings, w, h), style = ConcatType.label, color = ConcatColors.accent)

        Section(tr("Resolution"))
        ChipRow {
            for (size in ExportSettings.SIZES) {
                ChoiceChip(ExportSettings.sizeLabel(size), selected = settings.shortSide == size, onClick = { onChange(settings.copy(shortSide = size)) })
            }
        }

        Section(tr("Frame rate"))
        ChipRow {
            for (fps in ExportSettings.RATES) {
                ChoiceChip(if (fps == 0) tr("Original") else "${fps}fps", selected = settings.fps == fps, onClick = { onChange(settings.copy(fps = fps)) })
            }
        }

        Section(tr("Codec"))
        ChipRow {
            for (codec in ExportSettings.CODECS) {
                val ok = PhoneEncoders.supports(codec)
                val name = when (codec) {
                    "hevc" -> "H.265 (HEVC)"
                    "av1" -> "AV1"
                    else -> "H.264"
                }
                ChoiceChip(if (ok) name else "$name · ${tr("not on this phone")}", selected = settings.codec == codec, enabled = ok, onClick = {
                    onChange(settings.copy(codec = codec, tenBit = settings.tenBit && PhoneEncoders.supportsTenBit(codec)))
                })
            }
        }
        PanelLabel(
            when (settings.codec) {
                "hevc" -> tr("About half the size of H.264 at the same quality. Plays on most phones and new PCs.")
                "av1" -> tr("Smallest files, newest format. Some older devices cannot play it.")
                else -> tr("Plays everywhere: phones, PCs, TVs, every app.")
            },
        )
        if (!PhoneEncoders.supportsSize(settings.codec, w, h)) {
            PanelLabel(tr("This phone's encoder may not make this size with this codec. Try a smaller size or H.264."))
        }

        Section(tr("Quality"))
        ChipRow {
            ChoiceChip(tr("Auto (by quality)"), selected = settings.rateMode == "quality", onClick = { onChange(settings.copy(rateMode = "quality")) })
            ChoiceChip(tr("Set bitrate"), selected = settings.rateMode == "average", onClick = { onChange(settings.copy(rateMode = "average")) })
        }
        if (settings.rateMode == "quality") {
            ChipRow {
                for (crf in ExportSettings.QUALITIES) {
                    val name = when (crf) {
                        26 -> tr("Small file")
                        23 -> tr("Standard")
                        20 -> tr("High")
                        else -> tr("Best")
                    }
                    ChoiceChip(name, selected = settings.crf == crf, onClick = { onChange(settings.copy(crf = crf)) })
                }
            }
        } else {
            ChipRow {
                for (mbps in ExportSettings.BITRATES) {
                    ChoiceChip("${mbps.toInt()} Mbps", selected = settings.bitrateMbps == mbps, onClick = { onChange(settings.copy(bitrateMbps = mbps)) })
                }
            }
            val perMinute = settings.bitrateMbps * 60 / 8 + 1.4
            PanelLabel(tr("Roughly") + " ${"%.0f".format(perMinute)} MB " + tr("per minute") + " · " + tr("Recommended") + ": " + recommended(settings.shortSide))
        }

        ChoiceChip(if (advanced) tr("Advanced ▲") else tr("Advanced ▼"), selected = advanced, onClick = { advanced = !advanced })
        if (advanced) {
            val tenOk = PhoneEncoders.supportsTenBit(settings.codec)
            Section(tr("Colour depth"))
            ChipRow {
                ChoiceChip(tr("8-bit (standard)"), selected = !settings.tenBit, onClick = { onChange(settings.copy(tenBit = false)) })
                ChoiceChip(if (tenOk) tr("10-bit (no banding)") else tr("10-bit · H.265/AV1 phones only"), selected = settings.tenBit, enabled = tenOk, onClick = { onChange(settings.copy(tenBit = true)) })
            }
            Section(tr("Colour range"))
            ChipRow {
                ChoiceChip(tr("Video (16-235)"), selected = !settings.fullRange, onClick = { onChange(settings.copy(fullRange = false)) })
                ChoiceChip(tr("Full (0-255)"), selected = settings.fullRange, onClick = { onChange(settings.copy(fullRange = true)) })
            }
            PanelLabel(tr("Sound: AAC 192 kbps, stereo"))
        }
    }
}

@Composable
private fun Section(text: String) = Text(text, style = ConcatType.label.copy(fontSize = 13.sp), color = ConcatColors.fgMuted)

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) { content() }
}

private fun recommended(short: Int) = when (short) {
    480 -> "2-5 Mbps"
    720 -> "5-8 Mbps"
    1080 -> "8-16 Mbps"
    1440 -> "16-25 Mbps"
    else -> "35-50 Mbps"
}

/** The output size for [short] on the edit's frame: its shape kept, even numbers. */
fun sizedFor(width: Int, height: Int, short: Int): Pair<Int, Int> {
    if (width <= 0 || height <= 0) return short * 16 / 9 to short
    val scale = short.toDouble() / minOf(width, height)
    fun even(v: Double) = ((v / 2).toInt() * 2).coerceAtLeast(2)
    return even(width * scale) to even(height * scale)
}

private fun summary(s: ExportSettings, w: Int, h: Int): String {
    val codec = when (s.codec) {
        "hevc" -> "H.265"
        "av1" -> "AV1"
        else -> "H.264"
    }
    val rate = if (s.fps == 0) tr("original fps") else "${s.fps}fps"
    val q = if (s.rateMode == "average") "${s.bitrateMbps.toInt()} Mbps" else "CRF ${s.crf}"
    return "$codec · ${w}x$h · $rate · $q" + (if (s.tenBit) " · 10-bit" else "")
}
