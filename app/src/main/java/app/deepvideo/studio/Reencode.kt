package app.deepvideo.studio

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.VideoEncoderSettings
import androidx.media3.transformer.Transformer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Visual looks applied on the GPU while re-encoding. Key "none" means no effect. */
val LOOKS = listOf(
    "none" to "Original",
    "bw" to "B&W",
    "cinematic" to "Cinematic",
    "vivid" to "Vivid",
    "bright" to "Bright"
)

/**
 * Merge path for clips with different codecs/resolutions (and for clips with a look applied).
 * Everything is decoded, scaled to the first clip's frame size, optionally colour-graded on the GPU, and re-encoded.
 * Call from a background thread: it blocks until the export ends.
 */
@OptIn(UnstableApi::class)
object Reencode {

    private fun look(key: String): List<Effect> = when (key) {
        "bw" -> listOf(RgbFilter.createGrayscaleFilter())
        "cinematic" -> listOf(
            Contrast(0.25f),
            RgbAdjustment.Builder().setRedScale(1.06f).setBlueScale(0.94f).build()
        )
        "vivid" -> listOf(
            HslAdjustment.Builder().adjustSaturation(35f).build(),
            Contrast(0.10f)
        )
        "bright" -> listOf(Brightness(0.12f))
        else -> emptyList()
    }

    fun run(ctx: Context, clips: List<Clip>, lookKey: String, onProgress: (Float) -> Unit): Uri {
        Engine.checkSpace(ctx, clips, viaCache = true, reencode = true)
        // Target frame = the clip with the most pixels, so the best clip never loses resolution.
        val ref = clips.maxByOrNull { it.width.toLong() * it.height } ?: clips.first()
        val turned = ref.rotation == 90 || ref.rotation == 270
        val tw = (if (turned) ref.height else ref.width) and 1.inv()
        val th = (if (turned) ref.width else ref.height) and 1.inv()

        val videoEffects = ArrayList<Effect>().apply {
            addAll(look(lookKey))
            add(Presentation.createForWidthAndHeight(tw, th, Presentation.LAYOUT_SCALE_TO_FIT))
        }
        val items = clips.map { c ->
            EditedMediaItem.Builder(MediaItem.fromUri(c.uri))
                .setEffects(Effects(emptyList<AudioProcessor>(), videoEffects))
                .build()
        }
        val sequence = EditedMediaItemSequence(items)
        val composition = Composition.Builder(sequence).build()

        // filesDir, not cacheDir: Android may purge cacheDir at any moment when storage runs low, which deleted
        // the finished file before it was copied out (ENOENT). Leftovers from killed runs are removed first.
        ctx.filesDir.listFiles { f -> f.name.startsWith("reencode-") || f.name.startsWith("merge-") }?.forEach { it.delete() }
        val tmp = File(ctx.filesDir, "reencode-${System.nanoTime()}.mp4")
        val main = Handler(Looper.getMainLooper())
        val latch = CountDownLatch(1)
        val finished = AtomicBoolean(false)
        val failure = AtomicReference<Throwable?>(null)
        val active = AtomicReference<Transformer?>(null)

        // Transformer must be created, started, queried and cancelled on one looper thread (main).
        main.post {
            try {
                // Offline transcode: let the hardware encoder run as fast as it can instead of real-time pacing.
                val fastEncoder = DefaultEncoderFactory.Builder(ctx)
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.DEFAULT.buildUpon()
                            .setEncoderPerformanceParameters(Short.MAX_VALUE.toInt(), 1)
                            .build()
                    )
                    .setEnableFallback(true)
                    .build()
                val t = Transformer.Builder(ctx)
                    .setEncoderFactory(fastEncoder)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            latch.countDown()
                        }

                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            failure.set(exportException)
                            latch.countDown()
                        }
                    })
                    .build()
                active.set(t)
                t.start(composition, tmp.absolutePath)
            } catch (e: Throwable) {
                failure.set(e)
                latch.countDown()
            }
        }

        val progress = ProgressHolder()
        try {
            while (!latch.await(300, TimeUnit.MILLISECONDS)) {
                if (Engine.cancelled) {
                    main.post { runCatching { active.get()?.cancel() } }
                    throw InterruptedException("Cancelled")
                }
                main.post {
                    if (finished.get()) return@post
                    val t = active.get() ?: return@post
                    try {
                        if (t.getProgress(progress) == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress((progress.progress / 100f).coerceIn(0f, 1f) * 0.9f)
                        }
                    } catch (_: Throwable) {
                    }
                }
            }
            failure.get()?.let { throw it }

            val resolver = ctx.contentResolver
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "DeepVideo_$stamp.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/DeepVideo")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val out = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Cannot create the output file")
            try {
                val total = tmp.length().coerceAtLeast(1L)
                var done = 0L
                val sink = resolver.openOutputStream(out) ?: error("Cannot open the output file")
                tmp.inputStream().use { input ->
                    sink.use { o ->
                        val b = ByteArray(8 shl 20)
                        while (true) {
                            if (Engine.cancelled) throw InterruptedException("Cancelled")
                            val r = input.read(b)
                            if (r < 0) break
                            o.write(b, 0, r)
                            done += r
                            onProgress(0.9f + 0.1f * done / total)
                        }
                    }
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(out, values, null, null)
                return out
            } catch (e: Throwable) {
                runCatching { resolver.delete(out, null, null) }
                throw e
            }
        } finally {
            finished.set(true)
            tmp.delete()
        }
    }
}
