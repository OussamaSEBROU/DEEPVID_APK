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
    val fps: Int,
    val signature: String,
    val csd: Int,
    val id: Long = System.nanoTime()
)

class TrimSpec(
    val uri: Uri,
    val name: String,
    val size: Long,
    val durationUs: Long,
    val rotation: Int,
    val ranges: List<LongArray>,
    val joined: Boolean,
    val snap: Int
)

object Engine {
    @Volatile
    var cancelled = false

    private const val FMT = MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4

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
            var fps = 0
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val m = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (f.containsKey(MediaFormat.KEY_DURATION)) dur = maxOf(dur, f.getLong(MediaFormat.KEY_DURATION))
                if (m.startsWith("video/") && vm == null) {
                    vm = m
                    w = f.getInteger(MediaFormat.KEY_WIDTH)
                    h = f.getInteger(MediaFormat.KEY_HEIGHT)
                    if (f.containsKey(MediaFormat.KEY_ROTATION)) rot = f.getInteger(MediaFormat.KEY_ROTATION)
                    if (f.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        fps = runCatching { f.getInteger(MediaFormat.KEY_FRAME_RATE) }
                            .getOrElse { runCatching { f.getFloat(MediaFormat.KEY_FRAME_RATE).toInt() }.getOrDefault(0) }
                    }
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
            return Clip(uri, name, size, dur, w, h, rot, if (fps > 0) fps else 30, "$vm|$w|$h|$rot|$am|$sr|$ch", csd)
        } catch (e: Exception) {
            return null
        } finally {
            ex.release()
        }
    }

    private val kfLock = Any()
    private var kfUri: Uri? = null
    private var kfData = LongArray(0)

    /** True when the keyframe index of this video was already built in this session (no second scan needed). */
    fun hasKeyframes(uri: Uri): Boolean = synchronized(kfLock) { kfUri == uri && kfData.isNotEmpty() }

    /**
     * Keyframe index of the first video track. Scanning a long video is slow, and the editor already scans it
     * when the file is opened, so the result is kept for the export instead of scanning the same file twice.
     */
    fun keyframes(ctx: Context, uri: Uri): LongArray {
        synchronized(kfLock) { if (kfUri == uri && kfData.isNotEmpty()) return kfData }
        val scanned = scanKeyframes(ctx, uri)
        if (scanned.isNotEmpty()) synchronized(kfLock) { kfUri = uri; kfData = scanned }
        return scanned
    }

    private fun scanKeyframes(ctx: Context, uri: Uri): LongArray {
        val ex = MediaExtractor()
        val list = ArrayList<Long>()
        try {
            ex.setDataSource(ctx, uri, null)
            var v = -1
            for (i in 0 until ex.trackCount) {
                val m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (m.startsWith("video/")) {
                    v = i
                    break
                }
            }
            if (v < 0) return LongArray(0)
            ex.selectTrack(v)
            while (true) {
                val t = ex.sampleTime
                if (t < 0) break
                if ((ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) list.add(t)
                if (!ex.advance()) break
            }
        } catch (e: Exception) {
            return LongArray(0)
        } finally {
            ex.release()
        }
        return list.sorted().toLongArray()
    }

    fun snap(kf: LongArray, t: Long, mode: Int): Long {
        if (kf.isEmpty()) return t
        var lo = 0
        var hi = kf.size - 1
        var prevI = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (kf[mid] <= t) {
                prevI = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        val prev = kf[maxOf(prevI, 0)]
        val nextI = if (prevI >= 0 && kf[prevI] == t) prevI else prevI + 1
        val next = kf[nextI.coerceIn(0, kf.size - 1)]
        return when (mode) {
            1 -> prev
            2 -> next
            else -> if (t - prev <= next - t) prev else next
        }
    }

    fun merge(ctx: Context, clips: List<Clip>, viaCache: Boolean, onProgress: (Float) -> Unit): Uri {
        checkSpace(clips.sumOf { it.size }, viaCache)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return produce(ctx, "DeepVideo_$stamp.mp4", viaCache, 0f, 1f, onProgress) { mx, p -> writeAll(ctx, clips, mx, p) }
    }

    fun trim(ctx: Context, s: TrimSpec, viaCache: Boolean, onProgress: (Float) -> Unit): List<Uri> {
        if (!hasKeyframes(s.uri)) Jobs.state.value = JobState.Running(0f, "Analyzing video")
        val kf = keyframes(ctx, s.uri)
        if (kf.isEmpty()) error("This video has no keyframe index, so it cannot be cut without re-encoding")
        val cuts = s.ranges.map { snap(kf, it[0], s.snap) to minOf(it[1], s.durationUs) }
            .filter { it.second - it.first >= 100_000L }
        if (cuts.isEmpty()) error("No selected part contains a keyframe. Use the Earlier snap or select a longer part.")
        val total = cuts.sumOf { it.second - it.first }.coerceAtLeast(1L)
        val fraction = (total.toDouble() / s.durationUs.coerceAtLeast(1L)).coerceAtMost(1.0)
        checkSpace((s.size * fraction).toLong(), viaCache)
        val base = s.name.substringBeforeLast('.').take(60).ifBlank { "video" }
        val outs = ArrayList<Uri>()
        try {
            if (s.joined || cuts.size == 1) {
                val label = if (cuts.size == 1) "${base}_trimmed.mp4" else "${base}_edit.mp4"
                outs.add(produce(ctx, label, viaCache, 0f, 1f, onProgress) { mx, p -> writeCuts(ctx, s, cuts, mx, total, p) })
            } else {
                var done = 0L
                cuts.forEachIndexed { i, c ->
                    val len = c.second - c.first
                    val a = done.toFloat() / total
                    val b = (done + len).toFloat() / total
                    outs.add(produce(ctx, "${base}_part${i + 1}.mp4", viaCache, a, b, onProgress) { mx, p ->
                        writeCuts(ctx, s, listOf(c), mx, len, p)
                    })
                    done += len
                }
            }
        } catch (e: Throwable) {
            outs.forEach { runCatching { ctx.contentResolver.delete(it, null, null) } }
            throw e
        }
        return outs
    }

    private fun produce(
        ctx: Context,
        display: String,
        viaCache: Boolean,
        from: Float,
        to: Float,
        report: (Float) -> Unit,
        write: (MediaMuxer, (Float) -> Unit) -> Unit
    ): Uri {
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, display)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/DeepVideo")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val out = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Cannot create the output file")
        val span = to - from
        val writeShare = if (viaCache) 0.9f else 1f
        val inner: (Float) -> Unit = { p -> report(from + span * p * writeShare) }
        var tmp: File? = null
        try {
            if (!viaCache) {
                val pfd = resolver.openFileDescriptor(out, "rw") ?: error("Cannot open the output file")
                pfd.use { mux(MediaMuxer(it.fileDescriptor, FMT), inner, write) }
            } else {
                val f = File(ctx.cacheDir, "work-${System.nanoTime()}.mp4")
                tmp = f
                mux(MediaMuxer(f.absolutePath, FMT), inner, write)
                val total = f.length().coerceAtLeast(1L)
                var done = 0L
                val sink = resolver.openOutputStream(out) ?: error("Cannot open the output file")
                f.inputStream().use { input ->
                    sink.use { o ->
                        val b = ByteArray(1 shl 20)
                        while (true) {
                            if (cancelled) throw InterruptedException("Cancelled")
                            val r = input.read(b)
                            if (r < 0) break
                            o.write(b, 0, r)
                            done += r
                            report(from + span * (0.9f + 0.1f * done / total))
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

    private fun mux(mx: MediaMuxer, inner: (Float) -> Unit, write: (MediaMuxer, (Float) -> Unit) -> Unit) {
        try {
            write(mx, inner)
            mx.stop()
        } finally {
            try {
                mx.release()
            } catch (_: Exception) {
            }
        }
    }

    /** Free-space guard for Reencode: a temporary file plus the final copy, and re-encoding can enlarge the data. */
    fun checkSpace(ctx: Context, clips: List<Clip>, viaCache: Boolean, reencode: Boolean) {
        val base = clips.sumOf { it.size }
        checkSpace(if (reencode) base + base / 2 else base, viaCache)
    }

    private fun checkSpace(bytesNeeded: Long, viaCache: Boolean) {
        val factor = if (viaCache) 2.0 else 1.0
        val need = (bytesNeeded * factor * 1.05).toLong() + (16L shl 20)
        val free = runCatching { StatFs(Environment.getExternalStorageDirectory().path).availableBytes }
            .getOrDefault(Long.MAX_VALUE)
        if (free < need) error("Not enough free storage. About ${bytes(need)} is needed, ${bytes(free)} is available.")
    }

    private fun tracks(ex: MediaExtractor): Pair<Int, Int> {
        var v = -1
        var a = -1
        for (i in 0 until ex.trackCount) {
            val m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (m.startsWith("video/") && v < 0) v = i
            else if (m.startsWith("audio/") && a < 0) a = i
        }
        return v to a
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
                val (vSrc, aSrc) = tracks(ex)
                if (vSrc < 0) error("No video track in ${clip.name}")
                if (index == 0) {
                    mx.setOrientationHint(clip.rotation)
                    vDst = mx.addTrack(ex.getTrackFormat(vSrc))
                    if (aSrc >= 0) aDst = mx.addTrack(ex.getTrackFormat(aSrc))
                    mx.start()
                }
                ex.selectTrack(vSrc)
                if (aSrc >= 0 && aDst >= 0) ex.selectTrack(aSrc)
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
                        if (!ex.advance()) break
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
                            "Write failed in clip ${index + 1} at ${dur(time)} (${if (isVideo) "video" else "audio"})", e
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
                    if (!ex.advance()) break
                }
                val gap = if (vCount > 1) ((vMax - vMin) / (vCount - 1)).coerceIn(1L, 1_000_000L) else 33_333L
                offset = maxPts + gap
            } finally {
                ex.release()
            }
        }
    }

    private fun writeCuts(
        ctx: Context,
        s: TrimSpec,
        cuts: List<Pair<Long, Long>>,
        mx: MediaMuxer,
        totalUs: Long,
        onProgress: (Float) -> Unit
    ) {
        val ex = MediaExtractor()
        var buf = ByteBuffer.allocateDirect(4 shl 20)
        val info = MediaCodec.BufferInfo()
        try {
            ex.setDataSource(ctx, s.uri, null)
            val (vSrc, aSrc) = tracks(ex)
            if (vSrc < 0) error("No video track found")
            mx.setOrientationHint(s.rotation)
            val vDst = mx.addTrack(ex.getTrackFormat(vSrc))
            val aDst = if (aSrc >= 0) mx.addTrack(ex.getTrackFormat(aSrc)) else -1
            mx.start()
            ex.selectTrack(vSrc)
            if (aSrc >= 0) ex.selectTrack(aSrc)
            var offset = 0L
            var lastAudio = -1L
            var lastReported = -1f
            for ((start, end) in cuts) {
                ex.seekTo(start, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                var vDone = false
                var aDone = aSrc < 0
                var maxPts = offset
                var vMin = Long.MAX_VALUE
                var vMax = Long.MIN_VALUE
                var vCount = 0
                while (!(vDone && aDone)) {
                    if (cancelled) throw InterruptedException("Cancelled")
                    val time = ex.sampleTime
                    if (time < 0) break
                    val isVideo = ex.sampleTrackIndex == vSrc
                    if (time > end) {
                        if (isVideo) vDone = true else aDone = true
                        if (!ex.advance()) break
                        continue
                    }
                    if ((isVideo && vDone) || time < start) {
                        if (!ex.advance()) break
                        continue
                    }
                    val size = ex.sampleSize
                    if (size < 0) break
                    if (size > buf.capacity()) buf = ByteBuffer.allocateDirect(size.toInt() + (1 shl 20))
                    buf.clear()
                    val n = ex.readSampleData(buf, 0)
                    if (n < 0) break
                    if (n > 0) {
                        var pts = time - start + offset
                        if (!isVideo) {
                            if (pts <= lastAudio) pts = lastAudio + 1
                            lastAudio = pts
                        }
                        val key = (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                        info.set(0, n, pts, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        try {
                            mx.writeSampleData(if (isVideo) vDst else aDst, buf, info)
                        } catch (e: Exception) {
                            throw IllegalStateException("Write failed at ${dur(time)}", e)
                        }
                        if (pts > maxPts) maxPts = pts
                        if (isVideo) {
                            if (pts < vMin) vMin = pts
                            if (pts > vMax) vMax = pts
                            vCount++
                        }
                        val p = (pts.toFloat() / totalUs).coerceIn(0f, 1f)
                        if (p - lastReported >= 0.002f) {
                            lastReported = p
                            onProgress(p)
                        }
                    }
                    if (!ex.advance()) break
                }
                val gap = if (vCount > 1) ((vMax - vMin) / (vCount - 1)).coerceIn(1L, 1_000_000L) else 33_333L
                offset = maxPts + gap
            }
        } finally {
            ex.release()
        }
    }
}
