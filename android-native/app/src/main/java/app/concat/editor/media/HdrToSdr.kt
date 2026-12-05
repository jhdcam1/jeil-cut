package app.concat.editor.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Effects
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/**
 * JEIL Cut: phone HDR video (Galaxy/iPhone 10-bit HLG or PQ) made into an
 * ordinary 8-bit SDR copy on import.
 *
 * The engine's software path for 10-bit HDR showed such clips purple and
 * speckled on phones, and 4K60 10-bit HEVC is too heavy to decode in
 * software anyway. The phone's own decoder, an OpenGL tone map and its
 * encoder turn it into a copy the engine reads on the chip, as CapCut does.
 */
@UnstableApi
object HdrToSdr {
    private const val TAG = "JeilHdr"

    /** Whether [file]'s video is HDR (HLG or PQ) or ten-bit. */
    fun needs(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            (0 until extractor.trackCount).any { index ->
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
                if (!mime.startsWith("video/")) return@any false
                val transfer = if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                    format.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
                } else 0
                val hdrTransfer = transfer == MediaFormat.COLOR_TRANSFER_HLG ||
                    transfer == MediaFormat.COLOR_TRANSFER_ST2084
                val profile = if (format.containsKey(MediaFormat.KEY_PROFILE)) format.getInteger(MediaFormat.KEY_PROFILE) else -1
                val tenBit = mime == MediaFormat.MIMETYPE_VIDEO_HEVC && profile in TEN_BIT_HEVC
                hdrTransfer || tenBit
            }
        } catch (error: Exception) {
            Log.w(TAG, "could not read ${file.name}", error)
            false
        } finally {
            extractor.release()
        }
    }

    private const val MAX_SHORT_SIDE = 1080

    /** The video's size as shown (rotation applied), or 0x0 when it cannot be read. */
    private fun shownSize(file: File): Pair<Int, Int> {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            val format = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                .firstOrNull { (it.getString(MediaFormat.KEY_MIME) ?: "").startsWith("video/") }
                ?: return 0 to 0
            val w = format.getInteger(MediaFormat.KEY_WIDTH)
            val h = format.getInteger(MediaFormat.KEY_HEIGHT)
            val turn = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
            if (turn == 90 || turn == 270) h to w else w to h
        } catch (error: Exception) {
            0 to 0
        } finally {
            extractor.release()
        }
    }

    // HEVCProfileMain10, Main10HDR10, Main10HDR10Plus
    private val TEN_BIT_HEVC = setOf(0x2, 0x1000, 0x2000)

    /**
     * An SDR copy of [source] next to it, or null when the phone could not
     * make one (the caller keeps the original). [progress] gets 0..100.
     */
    suspend fun convert(context: Context, source: File, progress: (Int) -> Unit): File? {
        val target = File(source.parentFile, source.nameWithoutExtension + "-sdr.mp4")
        target.delete()
        val result = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<Boolean> { done ->
                val handler = Handler(Looper.getMainLooper())
                lateinit var transformer: Transformer
                var finished = false
                val ticker = object : Runnable {
                    val holder = ProgressHolder()
                    override fun run() {
                        if (finished) return
                        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                            progress(holder.progress)
                        }
                        handler.postDelayed(this, 500)
                    }
                }
                transformer = Transformer.Builder(context)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            finished = true
                            if (done.isActive) done.resume(true)
                        }

                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            finished = true
                            Log.w(TAG, "tone map failed for ${source.name}", exportException)
                            if (done.isActive) done.resume(false)
                        }
                    })
                    .build()
                // 4K60 copies stutter in the live preview: made no bigger
                // than 1080p (short side), which every phone plays smoothly.
                val builder = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(source)))
                val (shownW, shownH) = shownSize(source)
                val short = minOf(shownW, shownH)
                if (short > MAX_SHORT_SIDE) {
                    val scale = MAX_SHORT_SIDE.toDouble() / short
                    val w = (shownW * scale / 2).toInt() * 2
                    val h = (shownH * scale / 2).toInt() * 2
                    builder.setEffects(
                        Effects(emptyList(), listOf(Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT))),
                    )
                }
                val item = builder.build()
                val composition = Composition.Builder(EditedMediaItemSequence(item))
                    .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
                    .build()
                done.invokeOnCancellation {
                    finished = true
                    handler.post { transformer.cancel() }
                }
                try {
                    transformer.start(composition, target.absolutePath)
                    handler.post(ticker)
                } catch (error: Exception) {
                    finished = true
                    Log.w(TAG, "tone map did not start", error)
                    if (done.isActive) done.resume(false)
                }
            }
        }
        return if (result && target.length() > 0) target else {
            target.delete()
            null
        }
    }
}
