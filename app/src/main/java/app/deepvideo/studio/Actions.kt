package app.deepvideo.studio

import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

const val SUPPORT_EMAIL = "oussamsabrou031@gmail.com"

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("dv", Context.MODE_PRIVATE)
    fun zen(c: Context): Boolean = sp(c).getBoolean("zen", false)
    fun setZen(c: Context, v: Boolean) = sp(c).edit().putBoolean("zen", v).apply()
}

fun dur(us: Long): String {
    val ms = us / 1000
    return String.format(Locale.US, "%02d:%02d:%02d.%03d", ms / 3600000, ms / 60000 % 60, ms / 1000 % 60, ms % 1000)
}

fun bytes(b: Long): String =
    if (b >= 1_000_000_000L) String.format(Locale.US, "%.2f GB", b / 1e9) else String.format(Locale.US, "%.1f MB", b / 1e6)

fun appVersion(ctx: Context): String =
    runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" }.getOrDefault("")

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun openVideo(ctx: Context, uri: Uri) {
    runCatching {
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

fun shareVideo(ctx: Context, uri: Uri) {
    runCatching {
        val send = Intent(Intent.ACTION_SEND).setType("video/mp4")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, "Share video").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

fun contactSupport(ctx: Context): Boolean {
    val stamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
    val body = """
        Hello DeepVideo Support Team,

        I am writing to request assistance with the following matter.

        ----------------------------------------
        Full name:
        Email address:
        Request type (Technical issue / Question / Feedback / Partnership):

        Description:
        [Please describe your request in as much detail as possible]

        Steps to reproduce (if reporting an issue):
        1.
        2.
        3.
        ----------------------------------------

        Technical details:
        App: DeepVideo ${appVersion(ctx)}
        Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})
        Device: ${Build.MANUFACTURER} ${Build.MODEL}
        Date: $stamp

        Thank you for your time. I look forward to your reply.

        Kind regards,
        [Your name]
    """.trimIndent()
    val intent = Intent(Intent.ACTION_SENDTO).apply {
        data = Uri.parse("mailto:")
        putExtra(Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
        putExtra(Intent.EXTRA_SUBJECT, "[DeepVideo Support] Request for assistance")
        putExtra(Intent.EXTRA_TEXT, body)
    }
    return runCatching { ctx.startActivity(intent) }.isSuccess
}

data class Export(val uri: Uri, val name: String, val size: Long, val durationMs: Long, val added: Long)

fun loadExports(ctx: Context): List<Export> {
    val out = mutableListOf<Export>()
    val base = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    val cols = arrayOf(
        MediaStore.Video.Media._ID,
        MediaStore.Video.Media.DISPLAY_NAME,
        MediaStore.Video.Media.SIZE,
        MediaStore.Video.Media.DURATION,
        MediaStore.Video.Media.DATE_ADDED
    )
    runCatching {
        ctx.contentResolver.query(
            base, cols, "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?", arrayOf("Movies/DeepVideo/%"),
            "${MediaStore.Video.Media.DATE_ADDED} DESC"
        )?.use { c ->
            while (c.moveToNext()) {
                out.add(Export(ContentUris.withAppendedId(base, c.getLong(0)), c.getString(1) ?: "video", c.getLong(2), c.getLong(3), c.getLong(4)))
            }
        }
    }
    return out
}
