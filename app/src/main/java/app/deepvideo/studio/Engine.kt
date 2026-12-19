package app.deepvideo.studio

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Clip(
    val uri: Uri,
    val name: String,
    val size: Long,
    val durationUs: Long,
    val width: Int,
    val height: Int,
    val rotation: Int,
    val signature: String,
    val csd: Int,
    val id: Long = System.nanoTime()
)

object Engine {
    @Volatile
    var cancelled = false

    fun probe(ctx: Context, uri: Uri): Clip? {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(ctx, uri, null)
            var vm: String? = null
            var am: String? = null
            var w = 0
            var h = 0
            var rot = 0
            var dur = 0L
            var sr = 0
            var ch = 0
            var csd = 0
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val m = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (f.containsKey(MediaFormat.KEY_DURATION)) dur = maxOf(dur, f.getLong(MediaFormat.KEY_DURATION))
                if (m.startsWith("video/") && vm == null) {
                    vm = m
                    w = f.getInteger(MediaFormat.KEY_WIDTH)
                    h = f.getInteger(MediaFormat.KEY_HEIGHT)
                    if (f.containsKey(MediaFormat.KEY_ROTATION)) rot = f.getInteger(MediaFormat.KEY_ROTATION)
                    for (k in listOf("csd-0", "csd-1")) {
                        val bb = f.getByteBuffer(k) ?: continue
                        val a = ByteArray(bb.remaining())
                        bb.duplicate().get(a)
                        csd = 31 * csd + a.contentHashCode()
                    }
                } else if (m.startsWith("audio/") && am == null) {
                    am = m
                    if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sr = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
            }
            if (vm == null || dur <= 0) return null
            var name = "video"
            var size = 0L
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val s = c.getColumnIndex(OpenableColumns.SIZE)
                    if (n >= 0) name = c.getString(n) ?: name
                    if (s >= 0) size = c.getLong(s)
                }
            }
            return Clip(uri, name, size, dur, w, h, rot, "$vm|$w|$h|$rot|$am|$sr|$ch", csd)
        } catch (e: Exception) {
            return null
        } finally {
            ex.release()
        }
    }

    fun merge(ctx: Context, clips: List<Clip>, viaCache: Boolean, onProgress: (Float) -> Unit): Uri {
        checkSpace(ctx, clips, viaCache)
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
        var tmp: File? = null
        try {
            if (!viaCache) {
                val pfd = resolver.openFileDescriptor(out, "rw") ?: error("Cannot open the output file")
                pfd.use {
                    mux(ctx, clips, MediaMuxer(it.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4), onProgress, 1f)
                }
            } else {
                val f = File(ctx.filesDir, "merge-${System.nanoTime()}.mp4")
                tmp = f
                mux(ctx, clips, MediaMuxer(f.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4), onProgress, 0.9f)
                val total = f.length().coerceAtLeast(1L)
                var done = 0L
                val sink = resolver.openOutputStream(out) ?: error("Cannot open the output file")
                f.inputStream().use { input ->
                    sink.use { o ->
                        val b = ByteArray(8 shl 20)
                        while (true) {
                            if (cancelled) throw InterruptedException("Cancelled")
                            val r = input.read(b)
                            if (r < 0) break
                            o.write(b, 0, r)
                            done += r
                            onProgress(0.9f + 0.1f * done / total)
                        }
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
        } finally {
            tmp?.delete()
        }
    }

    /**
     * Fails early, with a readable note, when the phone cannot hold the job.
     * Lossless direct = 1x, via temp file = 2x, re-encode = temp file + final copy plus headroom for a bigger result.
     */
    fun checkSpace(ctx: Context, clips: List<Clip>, viaCache: Boolean, reencode: Boolean = false) {
        val factor = if (reencode) 2.3 else if (viaCache) 2.0 else 1.0
        val need = (clips.sumOf { it.size } * factor * 1.05).toLong() + (32L shl 20)
        val shared = runCatching { StatFs(Environment.getExternalStorageDirectory().path).availableBytes }.getOrDefault(Long.MAX_VALUE)
        val own = runCatching { ctx.filesDir.usableSpace }.getOrDefault(Long.MAX_VALUE)
        val free = minOf(shared, own)
        if (free < need) error(
            "Not enough free storage on this phone. About ${bytes(need)} is needed but only ${bytes(free)} is available. " +
                "Free up some space (delete unused videos or apps) and try again."
        )
    }

    private fun mux(ctx: Context, clips: List<Clip>, mx: MediaMuxer, onProgress: (Float) -> Unit, scale: Float) {
        try {
            writeAll(ctx, clips, mx) { onProgress(it * scale) }
            mx.stop()
        } finally {
            try {
                mx.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun writeAll(ctx: Context, clips: List<Clip>, mx: MediaMuxer, onProgress: (Float) -> Unit) {
        val total = clips.sumOf { it.durationUs }.coerceAtLeast(1L)
        var buf = ByteBuffer.allocateDirect(4 shl 20)
        val info = MediaCodec.BufferInfo()
        var offset = 0L
        var vDst = -1
        var aDst = -1
        var lastAudio = -1L
        var lastReported = -1f
        for ((index, clip) in clips.withIndex()) {
            val ex = MediaExtractor()
            try {
                ex.setDataSource(ctx, clip.uri, null)
                var vSrc = -1
                var aSrc = -1
                for (i in 0 until ex.trackCount) {
                    val m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                    if (m.startsWith("video/") && vSrc < 0) vSrc = i
                    else if (m.startsWith("audio/") && aSrc < 0) aSrc = i
                }
                if (vSrc < 0) error("No video track in ${clip.name}")
                if (index == 0) {
                    mx.setOrientationHint(clip.rotation)
                    vDst = mx.addTrack(ex.getTrackFormat(vSrc))
                    if (aSrc >= 0) aDst = mx.addTrack(ex.getTrackFormat(aSrc))
                    mx.start()
                }
                ex.selectTrack(vSrc)
                val withAudio = aSrc >= 0 && aDst >= 0
                if (withAudio) ex.selectTrack(aSrc)
                val base = maxOf(0L, ex.sampleTime)
                var maxPts = offset
                var vMin = Long.MAX_VALUE
                var vMax = Long.MIN_VALUE
                var vCount = 0
                while (true) {
                    if (cancelled) throw InterruptedException("Cancelled")
                    val size = ex.sampleSize
                    if (size < 0) break
                    if (size > buf.capacity()) buf = ByteBuffer.allocateDirect(size.toInt() + (1 shl 20))
                    buf.clear()
                    val n = ex.readSampleData(buf, 0)
                    if (n < 0) break
                    val isVideo = ex.sampleTrackIndex == vSrc
                    val time = ex.sampleTime
                    if (n == 0) {
                        ex.advance()
                        continue
                    }
                    var pts = maxOf(0L, time - base) + offset
                    if (!isVideo) {
                        if (pts <= lastAudio) pts = lastAudio + 1
                        lastAudio = pts
                    }
                    val key = (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                    info.set(0, n, pts, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    try {
                        mx.writeSampleData(if (isVideo) vDst else aDst, buf, info)
                    } catch (e: Exception) {
                        throw IllegalStateException(
                            "Write failed in clip ${index + 1} at ${dur(time)} (${if (isVideo) "video" else "audio"}, $n bytes)", e
                        )
                    }
                    if (pts > maxPts) maxPts = pts
                    if (isVideo) {
                        if (pts < vMin) vMin = pts
                        if (pts > vMax) vMax = pts
                        vCount++
                    }
                    val p = (pts.toFloat() / total).coerceIn(0f, 1f)
                    if (p - lastReported >= 0.002f) {
                        lastReported = p
                        onProgress(p)
                    }
                    ex.advance()
                }
                val gap = if (vCount > 1) ((vMax - vMin) / (vCount - 1)).coerceIn(1L, 1_000_000L) else 33_333L
                offset = maxPts + gap
            } finally {
                ex.release()
            }
        }
    }
}
