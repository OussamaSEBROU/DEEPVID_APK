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
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

sealed interface JobState {
    data object Idle : JobState
    data class Running(val progress: Float) : JobState
    data class Done(val uri: Uri, val name: String, val durationUs: Long, val size: Long) : JobState
    data class Failed(val message: String) : JobState
}

object Jobs {
    val state = MutableStateFlow<JobState>(JobState.Idle)
}

class MergeService : Service() {

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("work", "Processing", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel("done", "Completed", NotificationManager.IMPORTANCE_DEFAULT))
        val builder = NotificationCompat.Builder(this, "work")
            .setSmallIcon(R.drawable.ic_fg)
            .setContentTitle("DeepVideo")
            .setContentText("Merging videos")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, 0, false)

        // Android contract: every startForegroundService() must be answered by startForeground()
        // before anything else, on every code path. Skipping it kills the whole app.
        val promoted = runCatching {
            ServiceCompat.startForeground(this, 1, builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        }.recoverCatching {
            startForeground(1, builder.build())
        }.onFailure { CrashLog.record(this, "startForeground failed", it) }.isSuccess

        if (!promoted) {
            Jobs.state.value = JobState.Failed("Android did not allow background processing. Open the app and try again.")
            stopSelf()
            return START_NOT_STICKY
        }

        // A job is already running (for example a double tap): keep it alive, ignore the duplicate request.
        if (Jobs.state.value is JobState.Running) return START_NOT_STICKY

        val uris = intent?.getStringArrayListExtra("uris")?.map { Uri.parse(it) }
        val reencode = intent?.getStringExtra("mode") == "reencode"
        val look = intent?.getStringExtra("look") ?: "none"
        if (uris.isNullOrEmpty()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        Engine.cancelled = false
        Jobs.state.value = JobState.Running(0f)
        val wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "deepvideo:merge")
        wake.acquire(2 * 60 * 60 * 1000L)

        thread(name = "deepvideo-merge") {
            val closed = AtomicBoolean(false)
            try {
                val clips = uris.mapIndexed { i, u ->
                    Engine.probe(this, u) ?: error("Video ${i + 1} could not be read. Add it again and retry.")
                }
                if (!reencode && clips.map { it.signature }.distinct().size > 1) error("Clips must share the same codec and resolution")
                var last = 0L
                val report: (Float) -> Unit = report@{ p ->
                    if (closed.get()) return@report
                    Jobs.state.value = JobState.Running(p)
                    val now = System.currentTimeMillis()
                    if (now - last > 500) {
                        last = now
                        builder.setProgress(100, (p * 100).toInt().coerceIn(0, 100), false)
                        nm.notify(1, builder.build())
                    }
                }
                var out: Uri? = null
                var failure: Throwable? = null
                for (attempt in 0..1) {
                    try {
                        out = if (reencode) Reencode.run(this, clips, look, report)
                        else Engine.merge(this, clips, attempt == 1, report)
                        break
                    } catch (e: InterruptedException) {
                        throw e
                    } catch (e: Throwable) {
                        failure = e
                        if (reencode) break
                    }
                }
                val result = out ?: throw (failure ?: IllegalStateException("Processing failed"))
                val info = Engine.probe(this, result)
                val name = info?.name ?: "DeepVideo.mp4"
                closed.set(true)
                Jobs.state.value = JobState.Done(result, name, info?.durationUs ?: 0L, info?.size ?: 0L)
                val view = Intent(Intent.ACTION_VIEW).setDataAndType(result, "video/mp4")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val open = PendingIntent.getActivity(this, 0, view, PendingIntent.FLAG_IMMUTABLE)
                nm.notify(
                    2,
                    NotificationCompat.Builder(this, "done")
                        .setSmallIcon(R.drawable.ic_fg)
                        .setContentTitle("Your video is ready")
                        .setContentText("Saved to Movies/DeepVideo/$name")
                        .setStyle(NotificationCompat.BigTextStyle().bigText("Saved to Movies/DeepVideo/$name"))
                        .setContentIntent(open)
                        .setAutoCancel(true)
                        .build()
                )
            } catch (e: Throwable) {
                closed.set(true)
                if (e !is InterruptedException) CrashLog.record(this, "Merge failed (${if (reencode) "re-encode" else "lossless"})", e)
                val detail = e.message ?: "Processing failed"
                Jobs.state.value = JobState.Failed(if (e is InterruptedException) "Cancelled" else detail)
            } finally {
                if (wake.isHeld) wake.release()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }
}
