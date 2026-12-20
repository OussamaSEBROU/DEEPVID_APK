package app.deepvideo.studio

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent { DvTheme { Root() } }
    }
}

@Composable
private fun Root() {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    var screen by rememberSaveable { mutableStateOf("home") }
    var zen by remember { mutableStateOf(Prefs.zen(ctx)) }
    var ack by remember { mutableStateOf<Uri?>(null) }
    val job by Jobs.state.collectAsState()
    val j = job

    DiagnosticsDialog()

    val zenRunning = zen && j is JobState.Running
    val zenVisible = zenRunning || (zen && j is JobState.Done && ack != j.uri)

    DisposableEffect(zenRunning) {
        val window = ctx.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (zenRunning && window != null && controller != null) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    BackHandler(zenRunning) { ctx.findActivity()?.moveTaskToBack(true) }
    BackHandler(!zenVisible && drawer.isOpen) { scope.launch { drawer.close() } }
    BackHandler(!zenVisible && !drawer.isOpen && screen != "home") { screen = "home" }

    val openMenu: () -> Unit = { scope.launch { drawer.open() } }
    val goLibrary: () -> Unit = { ack = (j as? JobState.Done)?.uri; screen = "library" }

    Box(Modifier.fillMaxSize().background(Dv.Ink)) {
        ModalNavigationDrawer(
            drawerState = drawer,
            gesturesEnabled = !zenVisible,
            drawerContent = {
                Sidebar(
                    screen = screen,
                    zen = zen,
                    version = appVersion(ctx),
                    onZen = { zen = it; Prefs.setZen(ctx, it) },
                    go = { target -> screen = target; scope.launch { drawer.close() } },
                    contact = {
                        scope.launch { drawer.close() }
                        if (!contactSupport(ctx)) {
                            Toast.makeText(ctx, "No email app found. Write to $SUPPORT_EMAIL", Toast.LENGTH_LONG).show()
                        }
                    }
                )
            }
        ) {
            Box(Modifier.fillMaxSize().background(Dv.Ink).systemBarsPadding()) {
                when (screen) {
                    "merge" -> MergeScreen(openMenu) { screen = "library" }
                    "trim" -> TrimScreen(openMenu) { screen = "library" }
                    "library" -> LibraryScreen(openMenu)
                    else -> Home(openMenu) { screen = it }
                }
            }
        }
        if (zenVisible) {
            ZenOverlay(
                job = j,
                onCancel = { Engine.cancelled = true },
                onContinue = { ack = (j as? JobState.Done)?.uri },
                onLibrary = goLibrary
            )
        }
    }
}

@Composable
private fun DiagnosticsDialog() {
    val ctx = LocalContext.current
    var report by remember { mutableStateOf(CrashLog.read(ctx)) }
    val text = report ?: return
    AlertDialog(
        onDismissRequest = {},
        containerColor = Dv.Panel,
        titleContentColor = Dv.Text,
        textContentColor = Dv.Muted,
        shape = Dv.Shape,
        title = { Text("Diagnostic report", style = DvType.h2) },
        text = {
            Column {
                Text("DeepVideo recorded an error. Copy or share this report with the developer.", style = DvType.caption)
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().heightIn(max = 300.dp).clip(RoundedCornerShape(10.dp)).background(Dv.Ink)) {
                    Text(
                        text, color = Dv.Text, fontSize = 10.sp, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.verticalScroll(rememberScrollState()).padding(10.dp)
                    )
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = {
                    ctx.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("DeepVideo report", text))
                    Toast.makeText(ctx, "Report copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy", color = Dv.Accent) }
                TextButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_SUBJECT, "DeepVideo diagnostic report")
                        .putExtra(Intent.EXTRA_TEXT, text)
                    runCatching { ctx.startActivity(Intent.createChooser(send, "Share report")) }
                }) { Text("Share", color = Dv.Accent) }
            }
        },
        dismissButton = {
            TextButton(onClick = { CrashLog.clear(ctx); report = null }) { Text("Clear", color = Dv.Muted) }
        }
    )
}

@Composable
private fun Sidebar(
    screen: String,
    zen: Boolean,
    version: String,
    onZen: (Boolean) -> Unit,
    go: (String) -> Unit,
    contact: () -> Unit
) {
    ModalDrawerSheet(drawerContainerColor = Dv.Panel, drawerContentColor = Dv.Text) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 22.dp)) {
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Logo(40.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("DeepVideo", style = DvType.h2)
                    Text("Video tools", style = DvType.caption)
                }
            }
            Spacer(Modifier.height(24.dp))
            Label("TOOLS")
            Item("Merge", screen == "merge") { go("merge") }
            Item("Trim", screen == "trim") { go("trim") }
            Item("More tools", false, "Soon") {}
            Label("LIBRARY")
            Item("My videos", screen == "library") { go("library") }
            Label("PREFERENCES")
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Zen mode", style = DvType.body)
                    Text("Calm full-screen progress. Keeps the screen on while working.", style = DvType.caption.copy(fontSize = 12.sp))
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = zen,
                    onCheckedChange = onZen,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Dv.Accent,
                        uncheckedThumbColor = Dv.Muted,
                        uncheckedTrackColor = Dv.Line,
                        uncheckedBorderColor = Dv.Line
                    )
                )
            }
            Label("SUPPORT")
            Item("Contact us", false) { contact() }
            Spacer(Modifier.height(24.dp))
            Text("DeepVideo $version", style = DvType.caption, modifier = Modifier.padding(horizontal = 12.dp))
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = DvType.label, modifier = Modifier.padding(start = 12.dp, top = 18.dp, bottom = 6.dp))
}

@Composable
private fun Item(label: String, selected: Boolean, badge: String? = null, onClick: () -> Unit) {
    val badgeContent: (@Composable () -> Unit)? = if (badge != null) {
        { Text(badge, style = DvType.label.copy(color = Dv.Accent)) }
    } else null
    NavigationDrawerItem(
        label = { Text(label, style = DvType.body.copy(color = if (badge != null) Dv.Muted else Dv.Text)) },
        selected = selected,
        onClick = onClick,
        badge = badgeContent,
        colors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = Dv.Accent.copy(alpha = 0.18f),
            unselectedContainerColor = Color.Transparent,
            selectedTextColor = Dv.Text,
            unselectedTextColor = Dv.Text
        )
    )
}
