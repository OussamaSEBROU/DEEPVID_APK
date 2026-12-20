package app.deepvideo.studio

import android.content.Intent
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

private suspend fun loadThumbs(ctx: android.content.Context, clip: Clip, count: Int): List<ImageBitmap> =
    withContext(Dispatchers.IO) {
        val r = MediaMetadataRetriever()
        val out = ArrayList<ImageBitmap>()
        try {
            r.setDataSource(ctx, clip.uri)
            val turned = clip.rotation % 180 != 0
            val ow = if (turned) clip.height else clip.width
            val oh = if (turned) clip.width else clip.height
            val h = 96
            val w = (h * ow.toFloat() / oh.coerceAtLeast(1)).toInt().coerceIn(16, 256)
            for (i in 0 until count) {
                val t = clip.durationUs * (2L * i + 1) / (2L * count)
                val b = r.getScaledFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, w, h)
                if (b != null) out.add(b.asImageBitmap())
            }
        } catch (_: Exception) {
        } finally {
            runCatching { r.release() }
        }
        out
    }

@Composable
private fun Pills(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    Row(modifier.clip(Dv.Shape).background(Dv.Panel).padding(3.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(11.dp))
                    .background(if (on) Dv.Accent else Color.Transparent)
                    .clickable { onSelect(i) }.padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, style = DvType.body.copy(fontSize = 13.sp, color = if (on) Color.White else Dv.Muted))
            }
        }
    }
}

@Composable
private fun TimeField(label: String, valueUs: Long, modifier: Modifier, onCommit: (Long) -> Unit) {
    var text by remember(valueUs) { mutableStateOf(dur(valueUs)) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(label) },
        singleLine = true,
        modifier = modifier,
        textStyle = TextStyle(fontSize = 14.sp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = {
            val v = parseTime(text)
            if (v != null) onCommit(v) else text = dur(valueUs)
        }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Dv.Accent,
            unfocusedBorderColor = Dv.Line,
            focusedTextColor = Dv.Text,
            unfocusedTextColor = Dv.Text,
            focusedLabelColor = Dv.Accent,
            unfocusedLabelColor = Dv.Muted,
            cursorColor = Dv.Accent
        )
    )
}

@Composable
private fun Timeline(
    total: Long,
    selStart: Long,
    selEnd: Long,
    pos: Long,
    thumbs: List<ImageBitmap>,
    keyframes: LongArray,
    segs: List<Seg>,
    removeMode: Boolean,
    onStart: (Long) -> Unit,
    onEnd: (Long) -> Unit,
    onSeek: (Long) -> Unit
) {
    var w by remember { mutableStateOf(1f) }
    val grab = with(LocalDensity.current) { 32.dp.toPx() }
    val curS by rememberUpdatedState(selStart)
    val curE by rememberUpdatedState(selEnd)
    val cbStart by rememberUpdatedState(onStart)
    val cbEnd by rememberUpdatedState(onEnd)
    val cbSeek by rememberUpdatedState(onSeek)
    val d = total.coerceAtLeast(1L)

    Box(
        Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(10.dp)).background(Dv.Panel)
            .onSizeChanged { w = it.width.toFloat().coerceAtLeast(1f) }
    ) {
        Row(Modifier.fillMaxSize()) {
            thumbs.forEach {
                Image(bitmap = it, contentDescription = null, modifier = Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop)
            }
        }
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(d) {
                    var target = 0
                    detectHorizontalDragGestures(
                        onDragStart = { o ->
                            val ds = abs(o.x - curS.toFloat() / d * w)
                            val de = abs(o.x - curE.toFloat() / d * w)
                            target = if (minOf(ds, de) <= grab) (if (ds <= de) 1 else 2) else 3
                            if (target == 3) cbSeek((o.x / w * d).toLong().coerceIn(0L, d))
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val t = (change.position.x / w * d).toLong().coerceIn(0L, d)
                            when (target) {
                                1 -> cbStart(t)
                                2 -> cbEnd(t)
                                else -> cbSeek(t)
                            }
                        }
                    )
                }
                .pointerInput(d) { detectTapGestures { o -> cbSeek((o.x / w * d).toLong().coerceIn(0L, d)) } }
        ) {
            val sw = size.width
            val sh = size.height
            val xs = selStart.toFloat() / d * sw
            val xe = selEnd.toFloat() / d * sw
            val dim = Dv.Ink.copy(alpha = 0.65f)
            drawRect(dim, Offset(0f, 0f), Size(xs, sh))
            drawRect(dim, Offset(xe, 0f), Size(sw - xe, sh))
            if (keyframes.size in 1..400) {
                keyframes.forEach {
                    val x = it.toFloat() / d * sw
                    drawLine(Color.White.copy(alpha = 0.28f), Offset(x, sh - 8.dp.toPx()), Offset(x, sh), 1f)
                }
            }
            segs.forEach { s ->
                drawRect(
                    (if (removeMode) Dv.Bad else Dv.Ok).copy(alpha = 0.75f),
                    Offset(s.start.toFloat() / d * sw, 0f),
                    Size((s.end - s.start).toFloat() / d * sw, 5.dp.toPx())
                )
            }
            drawRect(Dv.Accent, Offset(xs, 0f), Size(xe - xs, sh), style = Stroke(3.dp.toPx()))
            val hw = 10.dp.toPx()
            drawRoundRect(Dv.Accent, Offset(xs - hw / 2, 0f), Size(hw, sh), CornerRadius(4.dp.toPx()))
            drawRoundRect(Dv.Accent, Offset(xe - hw / 2, 0f), Size(hw, sh), CornerRadius(4.dp.toPx()))
            val xp = pos.toFloat() / d * sw
            drawLine(Color.White, Offset(xp, 0f), Offset(xp, sh), 2.dp.toPx())
        }
    }
}

@Composable
fun TrimScreen(onMenu: () -> Unit, onLibrary: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val job by Jobs.state.collectAsState()
    val j = job
    var clip by remember { mutableStateOf<Clip?>(null) }
    var keyframes by remember { mutableStateOf(LongArray(0)) }
    var scanning by remember { mutableStateOf(false) }
    var thumbs by remember { mutableStateOf<List<ImageBitmap>>(emptyList()) }
    var selStart by remember { mutableStateOf(0L) }
    var selEnd by remember { mutableStateOf(0L) }
    var pos by remember { mutableStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var removeMode by remember { mutableStateOf(false) }
    var joined by remember { mutableStateOf(true) }
    var snap by remember { mutableStateOf(0) }
    var showParts by remember { mutableStateOf(false) }
    var parts by remember { mutableStateOf(3) }
    var error by remember { mutableStateOf<String?>(null) }
    val segs = remember { mutableStateListOf<Seg>() }
    val holder = remember { arrayOfNulls<VideoView>(1) }
    val playerRef = remember { arrayOfNulls<MediaPlayer>(1) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) scope.launch {
            runCatching { ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val c = withContext(Dispatchers.IO) { Engine.probe(ctx, u) }
            if (c == null) {
                error = "This video could not be read."
                return@launch
            }
            if (job is JobState.Done || job is JobState.Failed) Jobs.state.value = JobState.Idle
            error = null
            playing = false
            playerRef[0] = null
            segs.clear()
            clip = c
            selStart = 0L
            selEnd = c.durationUs
            pos = 0L
            thumbs = emptyList()
            keyframes = LongArray(0)
            scanning = true
            launch { thumbs = loadThumbs(ctx, c, 10) }
            keyframes = withContext(Dispatchers.IO) { Engine.keyframes(ctx, u) }
            scanning = false
        }
    }

    val c = clip
    Column(Modifier.fillMaxSize()) {
        TopBar("Trim", onMenu)
        if (c == null) {
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                DvCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp)) {
                        Text("Cut without losing quality", style = DvType.h2)
                        Text(
                            "Keep the parts you want, remove the parts you don't, or split a long video into pieces. " +
                                "Nothing is re-encoded, so the result is instant and identical in quality.",
                            style = DvType.caption.copy(fontSize = 14.sp), modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                PrimaryButton("Select a video", Modifier.fillMaxWidth()) { picker.launch(arrayOf("video/*")) }
                error?.let { Text(it, style = DvType.caption.copy(color = Dv.Bad), modifier = Modifier.padding(top = 10.dp)) }
                Spacer(Modifier.height(18.dp))
                SoonTrim()
            }
        } else {
            val total = c.durationUs
            val step = 1_000_000L / c.fps.coerceAtLeast(1)
            val vUri = c.uri

            fun seek(us: Long) {
                val t = us.coerceIn(0L, total)
                pos = t
                val mp = playerRef[0]
                if (mp != null) mp.seekTo(t / 1000, MediaPlayer.SEEK_CLOSEST) else holder[0]?.seekTo((t / 1000).toInt())
            }

            LaunchedEffect(playing) {
                while (playing) {
                    val v = holder[0]
                    if (v != null) {
                        pos = v.currentPosition * 1000L
                        if (pos >= selEnd) {
                            v.pause()
                            playing = false
                            seek(selEnd)
                        }
                    }
                    delay(40)
                }
            }

            val effective = if (segs.isEmpty()) listOf(Seg(selStart, selEnd)) else segs.toList()
            val merged = mergeRanges(effective, total)
            val outRanges = if (removeMode) invertRanges(merged, total) else merged
            val outLen = outRanges.sumOf { it[1] - it[0] }
            val running = j is JobState.Running

            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Text(c.name, style = DvType.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${dur(total)}  ·  ${c.width}×${c.height}  ·  ${c.fps} fps  ·  ${bytes(c.size)}", style = DvType.caption.copy(fontSize = 12.sp))
                Spacer(Modifier.height(10.dp))

                AndroidView(
                    factory = { ctx2 ->
                        VideoView(ctx2).apply {
                            setOnPreparedListener { mp -> playerRef[0] = mp }
                            setOnCompletionListener { playing = false }
                            holder[0] = this
                        }
                    },
                    update = { v ->
                        if (v.tag != vUri) {
                            v.tag = vUri
                            playerRef[0] = null
                            v.setVideoURI(vUri)
                            v.seekTo(1)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(250.dp).clip(Dv.Shape).background(Color.Black)
                )
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("‹ Frame", Modifier.weight(1f)) { seek(pos - step) }
                    PrimaryButton(if (playing) "Pause" else "Play", Modifier.weight(1.2f)) {
                        val v = holder[0]
                        if (v != null) {
                            if (playing) {
                                v.pause()
                                playing = false
                            } else {
                                if (pos < selStart || pos >= selEnd - step) seek(selStart)
                                v.start()
                                playing = true
                            }
                        }
                    }
                    GhostButton("Frame ›", Modifier.weight(1f)) { seek(pos + step) }
                }
                Text("${dur(pos)}  /  ${dur(total)}", style = DvType.caption, modifier = Modifier.padding(vertical = 8.dp))

                Timeline(
                    total, selStart, selEnd, pos, thumbs, keyframes, segs, removeMode,
                    onStart = { t -> selStart = t.coerceAtMost(selEnd - MIN_PART_US).coerceAtLeast(0L); seek(selStart) },
                    onEnd = { t -> selEnd = t.coerceAtLeast(selStart + MIN_PART_US).coerceAtMost(total); seek(selEnd) },
                    onSeek = { t -> seek(t) }
                )
                Text(
                    if (scanning) "Analyzing keyframes..." else "${keyframes.size} keyframes found. Drag the handles to select, tap to move the playhead.",
                    style = DvType.caption.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 6.dp)
                )
                Spacer(Modifier.height(10.dp))

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TimeField("Start", selStart, Modifier.weight(1f)) { v -> selStart = v.coerceIn(0L, selEnd - MIN_PART_US); seek(selStart) }
                    TimeField("End", selEnd, Modifier.weight(1f)) { v -> selEnd = v.coerceIn(selStart + MIN_PART_US, total); seek(selEnd) }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostButton("Set start here", Modifier.weight(1f)) { selStart = pos.coerceIn(0L, selEnd - MIN_PART_US) }
                    GhostButton("Set end here", Modifier.weight(1f)) { selEnd = pos.coerceIn(selStart + MIN_PART_US, total) }
                }

                Spacer(Modifier.height(16.dp))
                Pills(listOf("Keep parts", "Remove parts"), if (removeMode) 1 else 0, Modifier.fillMaxWidth()) {
                    removeMode = it == 1
                    if (removeMode) joined = true
                }
                Text(
                    if (removeMode) "Selected parts are cut out. The rest is joined into one video."
                    else "Selected parts are exported. Add several parts to export many.",
                    style = DvType.caption.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 6.dp)
                )
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(if (removeMode) "Add cut" else "Add part", Modifier.weight(1f)) {
                        if (selEnd - selStart >= MIN_PART_US) segs.add(Seg(selStart, selEnd))
                    }
                    if (!removeMode) GhostButton("Split here", Modifier.weight(1f)) {
                        val t = pos
                        if (t > MIN_PART_US && t < total - MIN_PART_US) {
                            if (segs.isEmpty()) {
                                segs.add(Seg(0L, t))
                                segs.add(Seg(t, total))
                            } else {
                                val i = segs.indexOfFirst { t > it.start + MIN_PART_US && t < it.end - MIN_PART_US }
                                if (i >= 0) {
                                    val s = segs.removeAt(i)
                                    segs.add(i, Seg(s.start, t))
                                    segs.add(i + 1, Seg(t, s.end))
                                }
                            }
                        }
                    }
                }
                if (!removeMode) {
                    Spacer(Modifier.height(8.dp))
                    GhostButton("Split into equal parts", Modifier.fillMaxWidth()) { showParts = true }
                }

                if (segs.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (removeMode) "CUTS" else "PARTS", style = DvType.label, modifier = Modifier.weight(1f))
                        TextButton(onClick = { segs.clear() }) { Text("Clear all", color = Dv.Muted, fontSize = 13.sp) }
                    }
                    segs.sortedBy { it.start }.forEachIndexed { i, s ->
                        DvCard(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                            Row(Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${i + 1}   ${dur(s.start)}  →  ${dur(s.end)}", style = DvType.body.copy(fontSize = 13.sp))
                                    Text("Length ${dur(s.end - s.start)}", style = DvType.caption.copy(fontSize = 12.sp))
                                }
                                TextButton(onClick = { selStart = s.start; selEnd = s.end; seek(s.start) }) { Text("Edit", color = Dv.Accent, fontSize = 13.sp) }
                                SmallBtn("✕", true) { segs.removeAll { it.id == s.id } }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text("EXPORT", style = DvType.label)
                Spacer(Modifier.height(8.dp))
                if (!removeMode) {
                    Pills(listOf("One file", "Separate files"), if (joined) 0 else 1, Modifier.fillMaxWidth()) { joined = it == 0 }
                    Spacer(Modifier.height(8.dp))
                }
                Text("Cut precision", style = DvType.caption.copy(fontSize = 12.sp), modifier = Modifier.padding(bottom = 6.dp))
                Pills(listOf("Nearest", "Earlier", "Later"), snap, Modifier.fillMaxWidth()) { snap = it }
                Text(
                    "Lossless cuts start on a keyframe. Nearest is closest to your point, Earlier keeps every frame you selected, Later never shows extra frames.",
                    style = DvType.caption.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 6.dp)
                )

                Spacer(Modifier.height(14.dp))
                DvCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            val files = if (joined || removeMode) 1 else outRanges.size
                            Text("${outRanges.size} part(s)  ·  $files file(s)", style = DvType.caption)
                            Text("~${bytes((c.size.toDouble() * outLen / total.coerceAtLeast(1L)).toLong())}", style = DvType.caption)
                        }
                        Text("Output length", style = DvType.caption.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 6.dp))
                        Text(dur(outLen), style = DvType.h1.copy(fontSize = 22.sp))
                        outRanges.take(6).forEachIndexed { i, r ->
                            val s0 = Engine.snap(keyframes, r[0], snap)
                            Text("${i + 1}   ${dur(s0)}  →  ${dur(r[1])}", style = DvType.caption.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 4.dp))
                        }
                        if (outRanges.size > 6) Text("+${outRanges.size - 6} more", style = DvType.caption.copy(fontSize = 12.sp))
                        if (!scanning && keyframes.size <= 1) Text(
                            "This video has almost no keyframes. Cuts can only begin at the start.",
                            style = DvType.caption.copy(color = Dv.Warn), modifier = Modifier.padding(top = 8.dp)
                        )
                        if (segs.isEmpty()) Text(
                            "No parts added yet. The current selection will be used.",
                            style = DvType.caption.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                when (j) {
                    is JobState.Running -> RunningBar(j)
                    is JobState.Done -> DoneCard(j, onLibrary) {
                        Jobs.state.value = JobState.Idle
                        clip = null
                        segs.clear()
                    }
                    is JobState.Failed -> DvCard(Modifier.fillMaxWidth(), border = Dv.Bad) {
                        Text(j.message, style = DvType.body.copy(color = Dv.Bad, fontSize = 14.sp), modifier = Modifier.padding(14.dp))
                    }
                    JobState.Idle -> {}
                }
                Spacer(Modifier.height(10.dp))
                PrimaryButton(
                    "Export",
                    Modifier.fillMaxWidth(),
                    enabled = !running && !scanning && keyframes.isNotEmpty() && outRanges.isNotEmpty()
                ) {
                    playing = false
                    holder[0]?.pause()
                    val flat = LongArray(outRanges.size * 2)
                    outRanges.forEachIndexed { i, r ->
                        flat[i * 2] = r[0]
                        flat[i * 2 + 1] = r[1]
                    }
                    runCatching {
                        ctx.startForegroundService(
                            Intent(ctx, MergeService::class.java)
                                .putExtra("op", "trim")
                                .putExtra("uri", c.uri.toString())
                                .putExtra("name", c.name)
                                .putExtra("size", c.size)
                                .putExtra("dur", c.durationUs)
                                .putExtra("rot", c.rotation)
                                .putExtra("ranges", flat)
                                .putExtra("joined", joined || removeMode)
                                .putExtra("snap", snap)
                        )
                    }.onFailure { Jobs.state.value = JobState.Failed("Could not start processing. Please try again.") }
                }
                Spacer(Modifier.height(10.dp))
                GhostButton("Choose another video", Modifier.fillMaxWidth(), enabled = !running) { picker.launch(arrayOf("video/*")) }
                Spacer(Modifier.height(18.dp))
                SoonTrim()
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showParts && c != null) {
        AlertDialog(
            onDismissRequest = { showParts = false },
            containerColor = Dv.Panel,
            title = { Text("Split into equal parts", style = DvType.h2) },
            text = {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GhostButton("−", Modifier.width(56.dp)) { if (parts > 2) parts-- }
                        Text("$parts", style = DvType.h1.copy(fontSize = 26.sp), modifier = Modifier.padding(horizontal = 20.dp))
                        GhostButton("+", Modifier.width(56.dp)) { if (parts < 50) parts++ }
                    }
                    Text("About ${dur(c.durationUs / parts)} per part, saved as separate files.", style = DvType.caption, modifier = Modifier.padding(top = 10.dp))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val n = parts.coerceIn(2, 50)
                    val each = c.durationUs / n
                    segs.clear()
                    for (i in 0 until n) segs.add(Seg(i * each, if (i == n - 1) c.durationUs else (i + 1) * each))
                    removeMode = false
                    joined = false
                    showParts = false
                }) { Text("Create", color = Dv.Accent) }
            },
            dismissButton = { TextButton(onClick = { showParts = false }) { Text("Cancel", color = Dv.Muted) } }
        )
    }
}

@Composable
private fun SoonTrim() {
    DvCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text("COMING TO TRIM", style = DvType.label.copy(color = Dv.Accent))
            Spacer(Modifier.height(6.dp))
            Text("Frame-accurate cut with smart re-encode", style = DvType.caption.copy(fontSize = 13.sp))
            Text("Fade in and out", style = DvType.caption.copy(fontSize = 13.sp))
            Text("Chapter markers and named parts", style = DvType.caption.copy(fontSize = 13.sp))
            Text("Export presets for social platforms", style = DvType.caption.copy(fontSize = 13.sp))
        }
    }
}
