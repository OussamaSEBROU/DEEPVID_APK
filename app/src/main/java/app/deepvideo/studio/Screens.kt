package app.deepvideo.studio

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TopBar(title: String, onMenu: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onMenu), contentAlignment = Alignment.Center) { MenuIcon() }
        Text(title, style = DvType.h2, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
        Spacer(Modifier.width(44.dp))
    }
}

@Composable
fun Home(onMenu: () -> Unit, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("", onMenu)
        Column(Modifier.padding(horizontal = 22.dp)) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Logo(40.dp)
                Spacer(Modifier.width(12.dp))
                Text("DeepVideo", style = DvType.h1)
            }
            Spacer(Modifier.height(10.dp))
            Text("Fast, lossless video tools that run entirely on your phone.", style = DvType.caption.copy(fontSize = 15.sp))
            Spacer(Modifier.height(26.dp))
            ToolCard("Merge", "Join clips in any order with no quality loss.") { onOpen("merge") }
            Spacer(Modifier.height(12.dp))
            ToolCard("Trim", "Cut, split or remove parts. Lossless and instant.") { onOpen("trim") }
            Spacer(Modifier.height(28.dp))
            Text("COMING SOON", style = DvType.label)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SoonCard("Speed", "Slow motion and time-lapse", Modifier.weight(1f))
                SoonCard("Extract audio", "Save the soundtrack", Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SoonCard("Compress", "Smaller files, smart presets", Modifier.weight(1f))
                SoonCard("Rotate and crop", "Fix orientation and framing", Modifier.weight(1f))
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun ToolCard(title: String, text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = Dv.Shape,
        color = Dv.Panel,
        border = BorderStroke(1.dp, Dv.Line),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp)) {
            Text(title, style = DvType.h2)
            Spacer(Modifier.height(4.dp))
            Text(text, style = DvType.caption.copy(fontSize = 14.sp))
        }
    }
}

@Composable
private fun SoonCard(title: String, text: String, modifier: Modifier) {
    DvCard(modifier) {
        Column(Modifier.padding(14.dp)) {
            Text("SOON", style = DvType.label.copy(color = Dv.Accent))
            Spacer(Modifier.height(6.dp))
            Text(title, style = DvType.body.copy(color = Dv.Muted, fontSize = 15.sp))
            Text(text, style = DvType.caption.copy(fontSize = 12.sp))
        }
    }
}

@Composable
fun DoneCard(j: JobState.Done, onLibrary: () -> Unit, onNew: () -> Unit) {
    val ctx = LocalContext.current
    DvCard(Modifier.fillMaxWidth(), border = Dv.Accent) {
        Column(Modifier.padding(16.dp)) {
            Text(if (j.count == 1) "Your video is ready" else "Your videos are ready", style = DvType.h2)
            Text("${dur(j.durationUs)}  ·  ${bytes(j.size)}", style = DvType.caption, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.height(10.dp))
            Text("SAVED TO", style = DvType.label)
            Text(
                if (j.count == 1) "Movies/DeepVideo/${j.name}" else "Movies/DeepVideo  (${j.count} files)",
                style = DvType.body.copy(color = Dv.Ok, fontSize = 14.sp)
            )
            Text("Find it in Gallery, in the DeepVideo album, or in Files under Movies.", style = DvType.caption, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (j.count == 1) {
                    PrimaryButton("Play", Modifier.weight(1f)) { openVideo(ctx, j.uri) }
                    GhostButton("Share", Modifier.weight(1f)) { shareVideo(ctx, j.uri) }
                } else {
                    PrimaryButton("My videos", Modifier.weight(1f)) { onLibrary() }
                }
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (j.count == 1) GhostButton("My videos", Modifier.weight(1f)) { onLibrary() }
                GhostButton("Start over", Modifier.weight(1f)) { onNew() }
            }
        }
    }
}

@Composable
fun RunningBar(j: JobState.Running) {
    Column(Modifier.fillMaxWidth()) {
        LinearProgressIndicator(
            progress = { j.progress },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
            color = Dv.Accent,
            trackColor = Dv.Line
        )
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${j.label} ${(j.progress * 100).toInt()}%  ·  you can leave the app",
                style = DvType.caption,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { Engine.cancelled = true }) { Text("Cancel", color = Dv.Bad) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MergeScreen(onMenu: () -> Unit, onLibrary: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clips = remember { mutableStateListOf<Clip>() }
    val job by Jobs.state.collectAsState()
    var skipped by remember { mutableStateOf(0) }
    var look by rememberSaveable { mutableStateOf("none") }
    var confirm by remember { mutableStateOf(false) }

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
    val sameStream = clips.map { it.csd }.distinct().size <= 1
    val j = job
    val running = j is JobState.Running

    val startMerge: (Boolean) -> Unit = { reencode ->
        runCatching {
            ctx.startForegroundService(
                Intent(ctx, MergeService::class.java).putExtra("op", "merge")
                    .putExtra("mode", if (reencode) "reencode" else "lossless")
                    .putExtra("look", look)
                    .putStringArrayListExtra("uris", ArrayList(clips.map { it.uri.toString() }))
            )
        }.onFailure { Jobs.state.value = JobState.Failed("Could not start processing. Please try again.") }
    }

    if (confirm && clips.isNotEmpty()) {
        val f = clips.maxByOrNull { it.width.toLong() * it.height } ?: clips.first()
        val turned = f.rotation == 90 || f.rotation == 270
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = Dv.Panel,
            titleContentColor = Dv.Text,
            textContentColor = Dv.Muted,
            shape = Dv.Shape,
            title = { Text("These videos are different", style = DvType.h2) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    formatGroups(clips).forEach { Text(it, style = DvType.body.copy(fontSize = 13.sp)) }
                    Text(
                        "To merge them, DeepVideo will re-encode every clip to match the largest one " +
                            "(${if (turned) f.height else f.width}×${if (turned) f.width else f.height}). " +
                            "This takes longer and is no longer lossless.",
                        style = DvType.caption.copy(fontSize = 14.sp), modifier = Modifier.padding(top = 6.dp)
                    )
                    Text("Do you want to merge them anyway?", style = DvType.body.copy(fontSize = 14.sp))
                }
            },
            confirmButton = {
                TextButton(onClick = { confirm = false; startMerge(true) }) { Text("Merge anyway", color = Dv.Accent) }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text("Cancel", color = Dv.Muted) }
            }
        )
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Merge", onMenu)
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            GhostButton("Add videos", Modifier.fillMaxWidth().height(60.dp), enabled = !running) { picker.launch(arrayOf("video/*")) }
            if (skipped > 0) Text("$skipped file(s) could not be read.", style = DvType.caption.copy(color = Dv.Warn), modifier = Modifier.padding(top = 8.dp))

            LazyColumn(Modifier.weight(1f).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(clips, key = { _, c -> c.id }) { i, c ->
                    DvCard(Modifier.fillMaxWidth().animateItemPlacement()) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(Dv.Line), contentAlignment = Alignment.Center) {
                                Text("${i + 1}", style = DvType.body.copy(fontSize = 13.sp, color = Dv.Text))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.name, style = DvType.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(dur(c.durationUs), style = DvType.caption.copy(fontSize = 12.sp))
                                Text("${c.width}×${c.height}  ·  ${bytes(c.size)}", style = DvType.caption.copy(fontSize = 12.sp))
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
                DvCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${clips.size} clips", style = DvType.caption)
                            Text(bytes(clips.sumOf { it.size }), style = DvType.caption)
                        }
                        Text("Total length", style = DvType.caption.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 6.dp))
                        Text(dur(clips.sumOf { it.durationUs }), style = DvType.h1.copy(fontSize = 22.sp))
                        if (!compatible) Text(
                            "These clips use different formats. You will be asked to confirm before they are merged.",
                            style = DvType.caption.copy(color = Dv.Warn), modifier = Modifier.padding(top = 8.dp)
                        ) else if (!sameStream) Text(
                            "These clips were encoded with different settings. The joint may show a brief glitch.",
                            style = DvType.caption.copy(color = Dv.Warn), modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            }

            if (clips.isNotEmpty() && !running) {
                Text("LOOK", style = DvType.label, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LOOKS.forEach { (key, label) -> LookChip(label, look == key) { look = key } }
                }
                if (look != "none") Text("Looks re-encode the video: slower, not lossless.", style = DvType.caption, modifier = Modifier.padding(top = 6.dp))
            }

            Spacer(Modifier.height(12.dp))
            when (j) {
                is JobState.Running -> RunningBar(j)
                is JobState.Done -> DoneCard(j, onLibrary) { clips.clear(); Jobs.state.value = JobState.Idle }
                is JobState.Failed -> DvCard(Modifier.fillMaxWidth(), border = Dv.Bad) {
                    Text(j.message, style = DvType.body.copy(color = Dv.Bad, fontSize = 14.sp), modifier = Modifier.padding(14.dp))
                }
                JobState.Idle -> {}
            }
            Spacer(Modifier.height(10.dp))
            PrimaryButton(
                if (compatible) "Merge videos" else "Review & merge",
                Modifier.fillMaxWidth(),
                enabled = clips.size >= 2 && !running
            ) {
                if (!compatible) confirm = true else startMerge(look != "none")
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun LookChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(10.dp))
            .background(if (selected) Dv.Accent.copy(alpha = 0.16f) else Dv.Panel)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp)
    ) {
        Text(label, style = DvType.body.copy(fontSize = 13.sp, color = if (selected) Dv.Text else Dv.Muted))
    }
}

private fun formatName(sig: String): String {
    val p = sig.split("|")
    val codec = p.getOrNull(0)?.substringAfter('/')?.uppercase() ?: "?"
    val w = p.getOrNull(1)?.toIntOrNull() ?: 0
    val h = p.getOrNull(2)?.toIntOrNull() ?: 0
    val rot = p.getOrNull(3)?.toIntOrNull() ?: 0
    val turned = rot == 90 || rot == 270
    val audio = p.getOrNull(4)?.takeIf { it != "null" }?.substringAfter('/')?.uppercase()
    val hz = p.getOrNull(5) ?: ""
    return "$codec · ${if (turned) h else w}×${if (turned) w else h} · " + (if (audio == null) "no audio" else "$audio $hz Hz")
}

private fun formatGroups(clips: List<Clip>): List<String> =
    clips.withIndex()
        .groupBy({ it.value.signature }, { it.index + 1 })
        .map { (sig, idx) -> "Clip ${idx.joinToString(", ")}: ${formatName(sig)}" }

@Composable
fun SmallBtn(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.width(40.dp)) {
        Text(label, color = if (enabled) Dv.Text else Dv.Line, fontSize = 16.sp)
    }
}

@Composable
fun LibraryScreen(onMenu: () -> Unit) {
    val ctx = LocalContext.current
    val job by Jobs.state.collectAsState()
    var items by remember { mutableStateOf<List<Export>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(job is JobState.Done) {
        loading = true
        items = withContext(Dispatchers.IO) { loadExports(ctx) }
        loading = false
    }
    val fmt = remember { SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US) }
    Column(Modifier.fillMaxSize()) {
        TopBar("My videos", onMenu)
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            DvCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("LOCATION", style = DvType.label)
                    Text("Movies/DeepVideo", style = DvType.h2)
                    Text("Gallery, DeepVideo album. Or Files, then Movies, then DeepVideo.", style = DvType.caption, modifier = Modifier.padding(top = 2.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            if (!loading && items.isEmpty()) Text("No exported videos yet.", style = DvType.caption.copy(fontSize = 14.sp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(items, key = { it.uri.toString() }) { e ->
                    DvCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text(e.name, style = DvType.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${fmt.format(Date(e.added * 1000))}  ·  ${dur(e.durationMs * 1000)}  ·  ${bytes(e.size)}",
                                style = DvType.caption.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 2.dp)
                            )
                            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                PrimaryButton("Play", Modifier.weight(1f)) { openVideo(ctx, e.uri) }
                                GhostButton("Share", Modifier.weight(1f)) { shareVideo(ctx, e.uri) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ZenOverlay(job: JobState, onCancel: () -> Unit, onContinue: () -> Unit, onLibrary: () -> Unit) {
    val ctx = LocalContext.current
    Box(Modifier.fillMaxSize().background(Dv.Ink).systemBarsPadding().padding(28.dp), contentAlignment = Alignment.Center) {
        when (job) {
            is JobState.Running -> {
                val t = rememberInfiniteTransition(label = "zen")
                val breathe by t.animateFloat(
                    initialValue = 0.90f,
                    targetValue = 1.06f,
                    animationSpec = infiniteRepeatable(tween(3200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                    label = "breathe"
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(250.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            val stroke = 10.dp.toPx()
                            val inset = Offset(stroke / 2, stroke / 2)
                            val arc = Size(size.width - stroke, size.height - stroke)
                            drawCircle(Dv.Accent.copy(alpha = 0.07f), radius = size.minDimension / 2f * breathe)
                            drawArc(Dv.Line, 0f, 360f, false, topLeft = inset, size = arc, style = Stroke(stroke))
                            drawArc(
                                Dv.Accent, -90f, 360f * job.progress, false, topLeft = inset, size = arc,
                                style = Stroke(stroke, cap = StrokeCap.Round)
                            )
                        }
                        Text("${(job.progress * 100).toInt()}%", style = DvType.display)
                    }
                    Spacer(Modifier.height(28.dp))
                    Text(job.label, style = DvType.h2)
                    Spacer(Modifier.height(6.dp))
                    Text("Stay calm. Everything runs on your phone.", style = DvType.caption, textAlign = TextAlign.Center)
                    Text("You can leave the app, processing continues.", style = DvType.caption, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(30.dp))
                    GhostButton("Cancel", Modifier.width(160.dp)) { onCancel() }
                }
            }
            is JobState.Done -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawCircle(Dv.Ok.copy(alpha = 0.12f))
                            val p = Path().apply {
                                moveTo(size.width * 0.28f, size.height * 0.52f)
                                lineTo(size.width * 0.44f, size.height * 0.67f)
                                lineTo(size.width * 0.72f, size.height * 0.36f)
                            }
                            drawPath(p, Dv.Ok, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    }
                    Spacer(Modifier.height(22.dp))
                    Text(if (job.count == 1) "Your video is ready" else "Your videos are ready", style = DvType.h1.copy(fontSize = 24.sp))
                    Spacer(Modifier.height(6.dp))
                    Text("${dur(job.durationUs)}  ·  ${bytes(job.size)}", style = DvType.caption)
                    Spacer(Modifier.height(14.dp))
                    Text("SAVED TO", style = DvType.label)
                    Text(
                        if (job.count == 1) "Movies/DeepVideo/${job.name}" else "Movies/DeepVideo  (${job.count} files)",
                        style = DvType.body.copy(color = Dv.Ok, fontSize = 14.sp), textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(26.dp))
                    if (job.count == 1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PrimaryButton("Play", Modifier.width(140.dp)) { openVideo(ctx, job.uri) }
                            GhostButton("Share", Modifier.width(140.dp)) { shareVideo(ctx, job.uri) }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GhostButton("My videos", Modifier.width(140.dp)) { onLibrary() }
                        GhostButton("Continue", Modifier.width(140.dp)) { onContinue() }
                    }
                }
            }
            else -> {}
        }
    }
}
