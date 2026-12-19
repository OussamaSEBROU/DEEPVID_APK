package app.deepvideo.studio

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { DvTheme { Root() } }
    }
}

// ───────────────────────── Root + navigation ─────────────────────────

@Composable
private fun Root() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    var screen by rememberSaveable { mutableStateOf("home") }
    var zen by remember { mutableStateOf(Prefs.zen(ctx)) }

    val openMenu: () -> Unit = { scope.launch { drawer.open() } }
    val go: (String) -> Unit = { target ->
        screen = target
        scope.launch { drawer.close() }
    }

    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
    BackHandler(enabled = screen != "home" && !drawer.isOpen) { screen = "home" }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            DrawerContent(
                screen = screen,
                zen = zen,
                onNavigate = go,
                onZen = { zen = it; Prefs.setZen(ctx, it) },
                onContact = {
                    scope.launch { drawer.close() }
                    if (!contactSupport(ctx)) Toast.makeText(ctx, "No email app found on this device.", Toast.LENGTH_LONG).show()
                }
            )
        }
    ) {
        Box(Modifier.fillMaxSize().background(Dv.Ink).systemBarsPadding()) {
            when (screen) {
                "merge" -> MergeScreen(zen = zen, onBack = { screen = "home" }, onMenu = openMenu)
                "exports" -> ExportsScreen(onBack = { screen = "home" }, onMenu = openMenu)
                else -> Home(zen = zen, onOpen = { screen = it }, onMenu = openMenu)
            }
        }
    }
}

// ───────────────────────── Sidebar ─────────────────────────

@Composable
private fun DrawerContent(
    screen: String,
    zen: Boolean,
    onNavigate: (String) -> Unit,
    onZen: (Boolean) -> Unit,
    onContact: () -> Unit
) {
    val ctx = LocalContext.current
    ModalDrawerSheet(
        modifier = Modifier.width(310.dp),
        drawerContainerColor = Dv.Ink,
        drawerContentColor = Dv.Text
    ) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 32.dp, bottom = 20.dp)) {
            Logo(46.dp)
            Spacer(Modifier.height(14.dp))
            Text("DeepVideo", style = DvType.h1)
            Spacer(Modifier.height(2.dp))
            Text("Version ${appVersion(ctx)}", style = DvType.caption)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Dv.Line))

        DrawerLabel("MENU")
        DrawerItem("Home", screen == "home") { onNavigate("home") }
        DrawerItem("Merge videos", screen == "merge") { onNavigate("merge") }
        DrawerItem("My exports", screen == "exports") { onNavigate("exports") }

        DrawerLabel("PREFERENCES")
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(Dv.Shape)
                .clickable { onZen(!zen) }.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Zen mode", style = DvType.body)
                Text("Minimal, distraction-free interface", style = DvType.caption)
            }
            Switch(
                checked = zen,
                onCheckedChange = onZen,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = Dv.Accent,
                    checkedThumbColor = Color.White,
                    uncheckedTrackColor = Dv.Line,
                    uncheckedThumbColor = Dv.Muted,
                    uncheckedBorderColor = Dv.Line
                )
            )
        }

        DrawerLabel("SUPPORT")
        DrawerItem("Contact support", false, onContact)
    }
}

@Composable
private fun DrawerLabel(text: String) {
    Text(text, style = DvType.label, modifier = Modifier.padding(start = 28.dp, top = 22.dp, bottom = 8.dp))
}

@Composable
private fun DrawerItem(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp).clip(Dv.Shape)
            .background(if (selected) Dv.Accent.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(if (selected) Dv.Accent else Dv.Line))
        Spacer(Modifier.width(14.dp))
        Text(
            label,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Dv.Text else Dv.Muted
        )
    }
}

@Composable
private fun MenuButton(onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        MenuIcon()
    }
}

@Composable
private fun TopBar(title: String, onBack: () -> Unit, backEnabled: Boolean, onMenu: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(64.dp), contentAlignment = Alignment.CenterStart) {
            TextButton(onClick = onBack, enabled = backEnabled) { Text("Back", color = Dv.Muted) }
        }
        Spacer(Modifier.weight(1f))
        Text(title, style = DvType.h2)
        Spacer(Modifier.weight(1f))
        Box(Modifier.width(64.dp), contentAlignment = Alignment.CenterEnd) { MenuButton(onMenu) }
    }
}

// ───────────────────────── Home ─────────────────────────

@Composable
private fun Home(zen: Boolean, onOpen: (String) -> Unit, onMenu: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(22.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            MenuButton(onMenu)
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Logo(38.dp)
            Spacer(Modifier.width(12.dp))
            Text("DeepVideo", style = DvType.h1)
        }
        if (!zen) {
            Spacer(Modifier.height(10.dp))
            Text("Fast, lossless video tools that run entirely on your phone.", color = Dv.Muted, fontSize = 15.sp)
        }
        Spacer(Modifier.height(28.dp))
        ToolCard("Merge", "Join clips in any order with no quality loss.", true) { onOpen("merge") }
        if (!zen) {
            Spacer(Modifier.height(12.dp))
            ToolCard("Trim", "Cut clips with frame-level precision.", false) {}
        }
    }
}

@Composable
private fun ToolCard(title: String, text: String, ready: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = ready,
        shape = Dv.Shape,
        color = Dv.Panel,
        border = BorderStroke(1.dp, Dv.Line),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = if (ready) Dv.Text else Dv.Muted)
                Spacer(Modifier.height(4.dp))
                Text(text, fontSize = 14.sp, color = Dv.Muted)
            }
            if (!ready) Text("Soon", color = Dv.Muted, fontSize = 12.sp)
        }
    }
}

// ───────────────────────── Merge ─────────────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MergeScreen(zen: Boolean, onBack: () -> Unit, onMenu: () -> Unit) {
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
        TopBar("Merge", onBack, !running, onMenu)

        OutlinedButton(
            onClick = { picker.launch(arrayOf("video/*")) },
            enabled = !running,
            shape = Dv.Shape,
            border = BorderStroke(1.5.dp, Dv.Line),
            modifier = Modifier.fillMaxWidth().height(64.dp).padding(top = 4.dp)
        ) { Text("Add videos", color = Dv.Text, fontSize = 16.sp) }

        if (skipped > 0) Text("$skipped file(s) could not be read.", color = Dv.Warn, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))

        LazyColumn(Modifier.weight(1f).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(clips, key = { _, c -> c.id }) { i, c ->
                Surface(
                    shape = Dv.Shape,
                    color = Dv.Panel,
                    border = BorderStroke(1.dp, Dv.Line),
                    modifier = Modifier.fillMaxWidth().animateItemPlacement()
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(Dv.Line), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Dv.Text)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name, color = Dv.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (zen) dur(c.durationUs) else "${dur(c.durationUs)}  ·  ${c.width}×${c.height}  ·  ${bytes(c.size)}",
                                color = Dv.Muted, fontSize = 12.sp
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
            DvCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    if (!zen) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${clips.size} clips", color = Dv.Muted, fontSize = 13.sp)
                            Text(bytes(clips.sumOf { it.size }), color = Dv.Muted, fontSize = 13.sp)
                        }
                    }
                    Text(
                        if (zen) "${clips.size} clips  ·  total length" else "Total length",
                        color = Dv.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = if (zen) 0.dp else 6.dp)
                    )
                    Text(dur(clips.sumOf { it.durationUs }), color = Dv.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    if (!compatible) Text(
                        "These clips use different codecs or resolutions. Lossless merge needs identical formats.",
                        color = Dv.Warn, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)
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
                    color = Dv.Accent, trackColor = Dv.Line
                )
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Processing ${(j.progress * 100).toInt()}%  ·  you can leave the app", color = Dv.Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { Engine.cancelled = true }) { Text("Cancel", color = Dv.Bad) }
                }
            }
            is JobState.Done -> {
                DvCard(Modifier.fillMaxWidth(), border = Dv.Ok) {
                    Column(Modifier.padding(14.dp)) {
                        Text("Merge complete", color = Dv.Ok, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("FINAL VIDEO LOCATION", style = DvType.label, modifier = Modifier.padding(top = 10.dp))
                        Text("Movies/DeepVideo/${j.name}", style = DvType.body, modifier = Modifier.padding(top = 2.dp))
                        Text("${dur(j.durationUs)}  ·  ${bytes(j.size)}", style = DvType.caption, modifier = Modifier.padding(top = 2.dp))
                        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton("Open", Modifier.weight(1f)) { openVideo(ctx, j.uri) }
                            GhostButton("Share", Modifier.weight(1f)) { shareVideo(ctx, j.uri) }
                            GhostButton("New", Modifier.weight(1f)) { clips.clear(); Jobs.state.value = JobState.Idle }
                        }
                    }
                }
            }
            is JobState.Failed -> Text(j.message, color = Dv.Bad, fontSize = 14.sp)
            JobState.Idle -> {}
        }

        Spacer(Modifier.height(10.dp))
        PrimaryButton(
            text = "Merge videos",
            modifier = Modifier.fillMaxWidth(),
            enabled = clips.size >= 2 && compatible && !running
        ) {
            ctx.startForegroundService(
                Intent(ctx, MergeService::class.java)
                    .putStringArrayListExtra("uris", ArrayList(clips.map { it.uri.toString() }))
            )
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun SmallBtn(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.width(40.dp)) {
        Text(label, color = if (enabled) Dv.Text else Dv.Line, fontSize = 16.sp)
    }
}

// ───────────────────────── Exports ─────────────────────────

@Composable
private fun ExportsScreen(onBack: () -> Unit, onMenu: () -> Unit) {
    val ctx = LocalContext.current
    var list by remember { mutableStateOf<List<Export>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val job by Jobs.state.collectAsState()

    LaunchedEffect(job is JobState.Done) {
        list = withContext(Dispatchers.IO) { loadExports(ctx) }
        loading = false
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        TopBar("My exports", onBack, true, onMenu)
        Spacer(Modifier.height(8.dp))
        Text("Saved in Movies/DeepVideo", style = DvType.caption)
        Spacer(Modifier.height(10.dp))
        when {
            loading -> Text("Loading…", style = DvType.caption)
            list.isEmpty() -> Text("No exported videos yet.", style = DvType.caption)
            else -> LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(list, key = { it.uri.toString() }) { e ->
                    DvCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text(e.name, style = DvType.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${dur(e.durationMs * 1000)}  ·  ${bytes(e.size)}", style = DvType.caption, modifier = Modifier.padding(top = 2.dp))
                            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                GhostButton("Open", Modifier.weight(1f)) { openVideo(ctx, e.uri) }
                                GhostButton("Share", Modifier.weight(1f)) { shareVideo(ctx, e.uri) }
                            }
                        }
                    }
                }
            }
        }
    }
}
