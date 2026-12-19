package app.deepvideo.studio

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Minimal in-app diagnostics. Fatal crashes and unexpected merge failures are written to a small file
 * and shown on the next launch, so the exact stack trace can be copied or shared without a computer.
 */
object CrashLog {
    private const val FILE = "diagnostics.txt"
    private const val MAX_CHARS = 24_000
    private val lock = Any()

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val current = Thread.getDefaultUncaughtExceptionHandler()
        if (current is Hook) return
        Thread.setDefaultUncaughtExceptionHandler(Hook(app, current))
    }

    private class Hook(
        private val app: Context,
        private val previous: Thread.UncaughtExceptionHandler?
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            record(app, "CRASH on thread '${t.name}'", e)
            previous?.uncaughtException(t, e)
        }
    }

    fun record(ctx: Context, label: String, e: Throwable) {
        runCatching {
            synchronized(lock) {
                val file = File(ctx.applicationContext.filesDir, FILE)
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                val entry = buildString {
                    append("=== ").append(stamp).append("  ").append(label).append('\n')
                    append("App ").append(appVersion(ctx))
                    append(" | Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")")
                    append(" | ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
                    append(Log.getStackTraceString(e)).append('\n')
                }
                val all = (if (file.exists()) file.readText() else "") + entry
                file.writeText(if (all.length > MAX_CHARS) all.takeLast(MAX_CHARS) else all)
            }
        }
    }

    fun read(ctx: Context): String? = runCatching {
        synchronized(lock) {
            val file = File(ctx.applicationContext.filesDir, FILE)
            if (file.exists()) file.readText().takeIf { it.isNotBlank() } else null
        }
    }.getOrNull()

    fun clear(ctx: Context) {
        runCatching { synchronized(lock) { File(ctx.applicationContext.filesDir, FILE).delete() } }
    }
}
