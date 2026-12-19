package app.deepvideo.studio

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.flow.MutableStateFlow

sealed interface JobState {
    data object Idle : JobState
    data class Running(val progress: Float) : JobState
    data class Done(val uri: Uri, val durationUs: Long, val size: Long) : JobState
    data class Failed(val message: String) : JobState
}

object Jobs {
    val state = MutableStateFlow<JobState>(JobState.Idle)
}

class MergeService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val uris = intent?.getStringArrayListExtra("uris")?.map { Uri.parse(it) }
        if (uris.isNullOrEmpty() || Jobs.state.value is JobState.Running) {
            stopSelf()
            return START_NOT_STICKY
        }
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
        ServiceCompat.startForeground(this, 1, builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        Jobs.state.value = JobState.Running(0f)

        Thread {
            try {
                val clips = uris.map { Engine.probe(this, it) ?: error("A selected video could not be read") }
                if (clips.map { it.signature }.distinct().size > 1) error("Clips must share the same codec and resolution")
                var last = 0L
                val out = Engine.merge(this, clips) { p ->
                    Jobs.state.value = JobState.Running(p)
                    val now = System.currentTimeMillis()
                    if (now - last > 500) {
                        last = now
                        builder.setProgress(100, (p * 100).toInt(), false)
                        nm.notify(1, builder.build())
                    }
                }
                val res = Engine.probe(this, out)
                Jobs.state.value = JobState.Done(out, res?.durationUs ?: 0L, res?.size ?: 0L)
                val open = PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
                )
                nm.notify(
                    2,
                    NotificationCompat.Builder(this, "done")
                        .setSmallIcon(R.drawable.ic_fg)
                        .setContentTitle("DeepVideo")
                        .setContentText("Your video is ready in Movies/DeepVideo")
                        .setContentIntent(open)
                        .setAutoCancel(true)
                        .build()
                )
            } catch (e: Throwable) {
                Jobs.state.value = JobState.Failed(
                    if (e is InterruptedException) "Cancelled" else e.message ?: "Processing failed"
                )
            } finally {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }.start()
        return START_NOT_STICKY
    }
}
