// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 JEIL Video Vision

package app.concat.editor.export

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import org.json.JSONObject

/**
 * JEIL Cut: everything the export sheet lets the user pick. [rateMode] is
 * "quality" (the CRF carries it) or "average" ([bitrateMbps] the average the
 * encoder aims for; what a phone's hardware encoder can hold to). [fps] 0
 * keeps the edit's own rate.
 */
data class ExportSettings(
    val shortSide: Int = 1080,
    val fps: Int = 0,
    val codec: String = "h264",
    val rateMode: String = "quality",
    val crf: Int = 20,
    val bitrateMbps: Double = 12.0,
    val tenBit: Boolean = false,
    val fullRange: Boolean = false,
) {
    val bitrateKbps: Int get() = (bitrateMbps * 1000).toInt()

    fun toJson(): JSONObject = JSONObject().put("shortSide", shortSide).put("fps", fps).put("codec", codec)
        .put("rateMode", rateMode).put("crf", crf).put("bitrateMbps", bitrateMbps).put("tenBit", tenBit).put("fullRange", fullRange)

    companion object {
        val SIZES = listOf(480, 720, 1080, 1440, 2160)
        val RATES = listOf(0, 24, 25, 30, 50, 60)
        val CODECS = listOf("h264", "hevc", "av1")
        val BITRATES = listOf(2.0, 5.0, 8.0, 12.0, 16.0, 25.0, 35.0, 50.0, 80.0)
        /** The CRF steps the sheet offers, best last. */
        val QUALITIES = listOf(26, 23, 20, 17)

        fun mime(codec: String) = when (codec) {
            "hevc" -> "video/hevc"
            "av1" -> "video/av01"
            else -> "video/avc"
        }

        fun sizeLabel(short: Int) = when (short) {
            2160 -> "4K"
            1440 -> "2K"
            else -> "${short}p"
        }

        private const val PREFS = "jeil_export"

        fun load(context: Context): ExportSettings = try {
            val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("settings", null)
                ?: return ExportSettings()
            val j = JSONObject(raw)
            ExportSettings(
                shortSide = j.optInt("shortSide", 1080),
                fps = j.optInt("fps", 0),
                codec = j.optString("codec", "h264"),
                rateMode = j.optString("rateMode", "quality"),
                crf = j.optInt("crf", 20),
                bitrateMbps = j.optDouble("bitrateMbps", 12.0),
                tenBit = j.optBoolean("tenBit", false),
                fullRange = j.optBoolean("fullRange", false),
            )
        } catch (_: Exception) {
            ExportSettings()
        }

        fun save(context: Context, settings: ExportSettings) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("settings", settings.toJson().toString()).apply()
        }
    }
}

/** The old presets as settings, for callers that still name one. */
fun ExportPreset.toSettings() = ExportSettings(shortSide = shortSide, crf = crf)

/** What this phone's encoders can make, asked of Android once. */
object PhoneEncoders {
    private val encoders: List<MediaCodecInfo> by lazy {
        try {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun forMime(mime: String) = encoders.filter { info -> info.supportedTypes.any { it.equals(mime, ignoreCase = true) } }

    fun supports(codec: String): Boolean = codec == "h264" || forMime(ExportSettings.mime(codec)).isNotEmpty()

    fun supportsTenBit(codec: String): Boolean {
        val mime = ExportSettings.mime(codec)
        val wanted = when (codec) {
            "hevc" -> MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10
            "av1" -> 0x2 // AV1ProfileMain10
            else -> return false
        }
        return forMime(mime).any { info ->
            try {
                info.getCapabilitiesForType(mime).profileLevels.any { it.profile == wanted }
            } catch (_: Exception) {
                false
            }
        }
    }

    /** Whether some encoder of [codec] takes a [width]x[height] picture; true when Android will not say. */
    fun supportsSize(codec: String, width: Int, height: Int): Boolean {
        val mime = ExportSettings.mime(codec)
        val infos = forMime(mime)
        if (infos.isEmpty()) return codec == "h264"
        return infos.any { info ->
            try {
                val video = info.getCapabilitiesForType(mime).videoCapabilities ?: return@any true
                video.isSizeSupported(width, height) || video.isSizeSupported(height, width)
            } catch (_: Exception) {
                true
            }
        }
    }
}
