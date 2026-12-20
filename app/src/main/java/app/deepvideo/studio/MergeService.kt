package app.deepvideo.studio

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.flow.MutableStateFlow

sealed interface JobState {
    data object Idle : JobState
    data class Running(val progress: Float, val label: String = "Processing") : JobState
    data class Done(val uri: Uri, val name: String, val durationUs: Long, val size: Long, val count: Int = 1) : JobState
    data class Failed(val message: String) : JobState
}

object Jobs {
    val state = MutableStateFlow<JobState>(JobState.Idle)
}

class MergeService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    private fun <T> retrying(block: (Boolean) -> T): T {
        var failure: Throwable? = null
        for (attempt in 0..1) {
            try {
                return block(attempt == 1)
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Throwable) {
                failure = e
            }
        }
        throw failure ?: IllegalStateException("Processing failed")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val extras = intent
        if (extras == null || Jobs.state.value is JobState.Running) {
            stopSelf()
            return START_NOT_STICKY
        }
        val op = extras.getStringExtra("op") ?: "merge"
        val label = if (op == "trim") "Trimming video" else "Merging videos"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("work", "Processing", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel("done", "Completed", NotificationManager.IMPORTANCE_DEFAULT))
        val builder = NotificationCompat.Builder(this, "work")
            .setSmallIcon(R.drawable.ic_fg)
            .setContentTitle("DeepVideo")
            .setContentText(label)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, 0, false)
        try {
            ServiceCompat.startForeground(this, 1, builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (e: Throwable) {
            Jobs.state.value = JobState.Failed("Android did not allow background processing. Open the app and try again.")
            stopSelf()
            return START_NOT_STICKY
        }
        Engine.cancelled = false
        Jobs.state.value = JobState.Running(0f, label)
        val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "deepvideo:work")
        wake.acquire(2 * 60 * 60 * 1000L)

        Thread {
            try {
                var last = 0L
                val report: (Float) -> Unit = { p ->
                    Jobs.state.value = JobState.Running(p, label)
                    val now = System.currentTimeMillis()
                    if (now - last > 500) {
                        last = now
                        builder.setProgress(100, (p * 100).toInt(), false)
                        nm.notify(1, builder.build())
                    }
                }
                val outs: List<Uri> = if (op == "trim") {
                    val src = Uri.parse(extras.getStringExtra("uri") ?: error("No video selected"))
                    val flat = extras.getLongArrayExtra("ranges") ?: LongArray(0)
                    val ranges = (0 until flat.size / 2).map { longArrayOf(flat[it * 2], flat[it * 2 + 1]) }
                    if (ranges.isEmpty()) error("Nothing to export")
                    val spec = TrimSpec(
                        src,
                        extras.getStringExtra("name") ?: "video",
                        extras.getLongExtra("size", 0L),
                        extras.getLongExtra("dur", 0L),
                        extras.getIntExtra("rot", 0),
                        ranges,
                        extras.getBooleanExtra("joined", true),
                        extras.getIntExtra("snap", 0)
                    )
                    retrying { viaCache -> Engine.trim(this, spec, viaCache, report) }
                } else {
                    val uris = extras.getStringArrayListExtra("uris")?.map { Uri.parse(it) } ?: emptyList()
                    if (uris.size < 2) error("Select at least two videos")
                    val clips = uris.mapIndexed { i, u ->
                        Engine.probe(this, u) ?: error("Video ${i + 1} could not be read. Add it again and retry.")
                    }
                    if (clips.map { it.signature }.distinct().size > 1) error("Clips must share the same codec and resolution")
                    listOf(retrying { viaCache -> Engine.merge(this, clips, viaCache, report) })
                }
                val infos = outs.mapNotNull { Engine.probe(this, it) }
                val name = if (outs.size == 1) infos.firstOrNull()?.name ?: "DeepVideo.mp4" else "${outs.size} files"
                Jobs.state.value = JobState.Done(outs[0], name, infos.sumOf { it.durationUs }, infos.sumOf { it.size }, outs.size)
                val target = if (outs.size == 1) {
                    Intent(Intent.ACTION_VIEW).setDataAndType(outs[0], "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } else {
                    packageManager.getLaunchIntentForPackage(packageName) ?: Intent(this, MainActivity::class.java)
                }
                val text = if (outs.size == 1) "Saved to Movies/DeepVideo/$name" else "${outs.size} videos saved to Movies/DeepVideo"
                nm.notify(
                    2,
                    NotificationCompat.Builder(this, "done")
                        .setSmallIcon(R.drawable.ic_fg)
                        .setContentTitle(if (outs.size == 1) "Your video is ready" else "Your videos are ready")
                        .setContentText(text)
                        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                        .setContentIntent(PendingIntent.getActivity(this, 0, target, PendingIntent.FLAG_IMMUTABLE))
                        .setAutoCancel(true)
                        .build()
                )
            } catch (e: Throwable) {
                Jobs.state.value = JobState.Failed(if (e is InterruptedException) "Cancelled" else e.message ?: "Processing failed")
            } finally {
                if (wake.isHeld) wake.release()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }.start()
        return START_NOT_STICKY
    }
}
