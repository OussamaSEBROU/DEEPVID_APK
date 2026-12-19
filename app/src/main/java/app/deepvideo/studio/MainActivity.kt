package app.deepvideo.studio

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private val Ink = Color(0xFF07080D)
private val Panel = Color(0xFF10121B)
private val Line = Color(0xFF232738)
private val Accent = Color(0xFF6C7BFF)
private val Muted = Color(0xFF8B90A8)
private val Text0 = Color(0xFFE8EAF3)
private val Warn = Color(0xFFF5B84B)
private val Bad = Color(0xFFFF5D73)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Accent,
                    background = Ink,
                    surface = Panel,
                    onSurface = Text0,
                    onBackground = Text0,
                    outline = Line
                )
            ) { Root() }
        }
    }
}

private fun dur(us: Long): String {
    val ms = us / 1000
    return String.format(Locale.US, "%02d:%02d:%02d.%03d", ms / 3600000, ms / 60000 % 60, ms / 1000 % 60, ms % 1000)
}

private fun bytes(b: Long): String =
    if (b >= 1_000_000_000L) String.format(Locale.US, "%.2f GB", b / 1e9) else String.format(Locale.US, "%.1f MB", b / 1e6)

@Composable
private fun Root() {
    var tool by rememberSaveable { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize().background(Ink).systemBarsPadding()) {
        if (tool == null) {
            Home { tool = it }
        } else {
            BackHandler { tool = null }
            MergeScreen { tool = null }
        }
    }
}

@Composable
private fun Home(onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize().padding(22.dp)) {
        Spacer(Modifier.height(28.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(Accent), contentAlignment = Alignment.Center) {
                Text("▶", color = Color.White, fontSize = 16.sp)
            }
            Spacer(Modifier.width(12.dp))
            Text("DeepVideo", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Text0)
        }
        Spacer(Modifier.height(10.dp))
        Text("Fast, lossless video tools that run entirely on your phone.", color = Muted, fontSize = 15.sp)
        Spacer(Modifier.height(28.dp))
        ToolCard("Merge", "Join clips in any order with no quality loss.", true) { onOpen("merge") }
        Spacer(Modifier.height(12.dp))
        ToolCard("Trim", "Cut clips with frame-level precision.", false) {}
    }
}

@Composable
private fun ToolCard(title: String, text: String, ready: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = ready,
        shape = RoundedCornerShape(16.dp),
        color = Panel,
        border = BorderStroke(1.dp, Line),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = if (ready) Text0 else Muted)
                Spacer(Modifier.height(4.dp))
                Text(text, fontSize = 14.sp, color = Muted)
            }
            if (!ready) Text("Soon", color = Muted, fontSize = 12.sp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MergeScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clips = remember { mutableStateListOf<Clip>() }
    val job by Jobs.state.collectAsState()
    var skipped by remember { mutableStateOf(0) }

    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch {
            if (job is JobState.Done || job is JobState.Failed) Jobs.state.value = JobState.Idle
            for (u in uris) {
                runCatching { ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                val c = withContext(Dispatchers.IO) { Engine.probe(ctx, u) }
                if (c != null) clips.add(c) else skipped++
            }
        }
    }

    val compatible = clips.map { it.signature }.distinct().size <= 1
    val running = job is JobState.Running

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, enabled = !running) { Text("Back", color = Muted) }
            Spacer(Modifier.weight(1f))
            Text("Merge", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Text0)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(64.dp))
        }

        OutlinedButton(
            onClick = { picker.launch(arrayOf("video/*")) },
            enabled = !running,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.5.dp, Line),
            modifier = Modifier.fillMaxWidth().height(64.dp).padding(top = 4.dp)
        ) { Text("Add videos", color = Text0, fontSize = 16.sp) }

        if (skipped > 0) Text("$skipped file(s) could not be read.", color = Warn, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))

        LazyColumn(Modifier.weight(1f).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(clips, key = { _, c -> c.id }) { i, c ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Panel,
                    border = BorderStroke(1.dp, Line),
                    modifier = Modifier.fillMaxWidth().animateItemPlacement()
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(Line), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Text0)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name, color = Text0, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${dur(c.durationUs)}  ·  ${c.width}×${c.height}  ·  ${bytes(c.size)}",
                                color = Muted, fontSize = 12.sp
                            )
                        }
                        if (!running) {
                            SmallBtn("↑", i > 0) { val x = clips.removeAt(i); clips.add(i - 1, x) }
                            SmallBtn("↓", i < clips.size - 1) { val x = clips.removeAt(i); clips.add(i + 1, x) }
                            SmallBtn("✕", true) { clips.removeAt(i) }
                        }
                    }
                }
            }
        }

        if (clips.isNotEmpty()) {
            Surface(shape = RoundedCornerShape(14.dp), color = Panel, border = BorderStroke(1.dp, Line), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${clips.size} clips", color = Muted, fontSize = 13.sp)
                        Text(bytes(clips.sumOf { it.size }), color = Muted, fontSize = 13.sp)
                    }
                    Text("Total length", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    Text(dur(clips.sumOf { it.durationUs }), color = Text0, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    if (!compatible) Text(
                        "These clips use different codecs or resolutions. Lossless merge needs identical formats.",
                        color = Warn, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        when (val j = job) {
            is JobState.Running -> {
                LinearProgressIndicator(
                    progress = { j.progress },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = Accent, trackColor = Line
                )
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Processing ${(j.progress * 100).toInt()}%  ·  you can leave the app", color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { Engine.cancelled = true }) { Text("Cancel", color = Bad) }
                }
            }
            is JobState.Done -> {
                Surface(shape = RoundedCornerShape(14.dp), color = Panel, border = BorderStroke(1.dp, Accent), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text("Done  ·  ${dur(j.durationUs)}  ·  ${bytes(j.size)}", color = Text0, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("Saved in Movies/DeepVideo", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { openVideo(ctx, j.uri) }, shape = RoundedCornerShape(10.dp)) { Text("Open") }
                            OutlinedButton(
                                onClick = { clips.clear(); Jobs.state.value = JobState.Idle },
                                shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, Line)
                            ) { Text("New merge", color = Text0) }
                        }
                    }
                }
            }
            is JobState.Failed -> Text(j.message, color = Bad, fontSize = 14.sp)
            JobState.Idle -> {}
        }

        Button(
            onClick = {
                ctx.startForegroundService(
                    Intent(ctx, MergeService::class.java)
                        .putStringArrayListExtra("uris", ArrayList(clips.map { it.uri.toString() }))
                )
            },
            enabled = clips.size >= 2 && compatible && !running,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Accent),
            modifier = Modifier.fillMaxWidth().height(54.dp).padding(top = 0.dp)
        ) { Text("Merge videos", fontSize = 16.sp) }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun SmallBtn(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.width(40.dp)) {
        Text(label, color = if (enabled) Text0 else Line, fontSize = 16.sp)
    }
}

private fun openVideo(ctx: android.content.Context, uri: Uri) {
    runCatching {
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    }
}
