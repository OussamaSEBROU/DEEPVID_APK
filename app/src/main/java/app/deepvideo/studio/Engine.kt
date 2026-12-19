package app.deepvideo.studio

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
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
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val m = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (f.containsKey(MediaFormat.KEY_DURATION)) dur = maxOf(dur, f.getLong(MediaFormat.KEY_DURATION))
                if (m.startsWith("video/") && vm == null) {
                    vm = m
                    w = f.getInteger(MediaFormat.KEY_WIDTH)
                    h = f.getInteger(MediaFormat.KEY_HEIGHT)
                    if (f.containsKey(MediaFormat.KEY_ROTATION)) rot = f.getInteger(MediaFormat.KEY_ROTATION)
                } else if (m.startsWith("audio/") && am == null) {
                    am = m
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
            return Clip(uri, name, size, dur, w, h, rot, "$vm|$w|$h|$rot|$am")
        } catch (e: Exception) {
            return null
        } finally {
            ex.release()
        }
    }

    fun merge(ctx: Context, clips: List<Clip>, onProgress: (Float) -> Unit): Uri {
        cancelled = false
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
            val pfd = resolver.openFileDescriptor(out, "rw") ?: error("Cannot open the output file")
            pfd.use {
                val mx = MediaMuxer(it.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                try {
                    writeAll(ctx, clips, mx, onProgress)
                } finally {
                    try {
                        mx.release()
                    } catch (_: Exception) {
                    }
                }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(out, values, null, null)
            return out
        } catch (e: Throwable) {
            resolver.delete(out, null, null)
            throw e
        }
    }

    private fun writeAll(ctx: Context, clips: List<Clip>, mx: MediaMuxer, onProgress: (Float) -> Unit) {
        val total = clips.sumOf { it.durationUs }.coerceAtLeast(1L)
        val buf = ByteBuffer.allocateDirect(8 shl 20)
        val info = MediaCodec.BufferInfo()
        var offset = 0L
        var vDst = -1
        var aDst = -1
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
                if (aSrc >= 0 && aDst >= 0) ex.selectTrack(aSrc)
                while (true) {
                    if (cancelled) throw InterruptedException("Cancelled")
                    buf.clear()
                    val n = ex.readSampleData(buf, 0)
                    if (n < 0) break
                    val track = ex.sampleTrackIndex
                    val dst = if (track == vSrc) vDst else aDst
                    val time = ex.sampleTime
                    val key = (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                    info.set(0, n, time + offset, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    mx.writeSampleData(dst, buf, info)
                    val p = ((offset + time).toFloat() / total).coerceIn(0f, 1f)
                    if (p - lastReported >= 0.002f) {
                        lastReported = p
                        onProgress(p)
                    }
                    ex.advance()
                }
            } finally {
                ex.release()
            }
            offset += clip.durationUs
        }
    }
}
