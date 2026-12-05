package com.fpsmeter

import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.Dp
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// Palet mengikuti ikon aplikasi: biru tua, cyan, dan putih kebiruan.
val Bg = Color(0xFF020611)
val Surf = Color(0xFF081226)
val Surf2 = Color(0xFF0F1F3F)
val Line = Color(0xFF16305A)
val Ink = Color(0xFFEAF4FF)
val Muted = Color(0xFF8CA3C7)
val Accent = Color(0xFF38D6FF)
val OnAccent = Color(0xFF02152A)
val Green = Color(0xFF4ADE80)
val Amber = Color(0xFFFBBF24)
val Red = Color(0xFFF87171)

fun fpsColor(f: Float) = if (f >= 50f) Green else if (f >= 30f) Amber else Red

val resumeTick = MutableStateFlow(0)
/** false saat aplikasi di latar belakang. */
val appVisible = MutableStateFlow(false)

class MainActivity : ComponentActivity() {
    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ShizukuBridge.init(applicationContext)
        Lang.init(applicationContext)
        if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { Theme { App() } }
    }

    override fun onStart() {
        super.onStart()
        appVisible.value = true
    }

    override fun onStop() {
        appVisible.value = false
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        ShizukuBridge.refresh()
        resumeTick.value++
    }
}

@Composable
fun Theme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Accent, onPrimary = OnAccent,
        secondary = Accent, onSecondary = OnAccent,
        tertiary = Accent, onTertiary = OnAccent,
        outline = Muted, outlineVariant = Line,
        surfaceContainer = Surf, surfaceContainerHigh = Surf, surfaceContainerHighest = Surf2,
        background = Bg, onBackground = Ink,
        surface = Surf, onSurface = Ink,
        surfaceVariant = Surf2, onSurfaceVariant = Muted,
        secondaryContainer = Surf2, onSecondaryContainer = Accent
    ),
    content = content
)

private class NavItem(val label: String, val icon: ImageVector)

/** Konfirmasi resolusi global: kalau tidak dijawab dalam 15 detik, kembali ke resolusi sebelumnya. */
@Composable
private fun ResolutionGuard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val until by Resolution.pending.collectAsState()
    LaunchedEffect(Unit) {
        // Kalau app sempat mati atau dibuka ulang saat menunggu konfirmasi.
        if (Resolution.pending.value == 0L) Resolution.pending.value = Resolution.pendingUntil(ctx)
    }
    if (until <= 0L) return
    var left by remember(until) { mutableStateOf((Resolution.CONFIRM_MS / 1000).toInt()) }
    var done by remember(until) { mutableStateOf(false) }
    fun finish(keep: Boolean) {
        if (done) return
        done = true
        scope.launch(Dispatchers.IO) { if (keep) Resolution.confirmGlobal(ctx) else Resolution.revertGlobal(ctx) }
    }
    LaunchedEffect(until) {
        while (!done) {
            val ms = until - System.currentTimeMillis()
            if (ms <= 0) break
            left = ((ms + 999) / 1000).toInt()
            delay(200)
        }
        finish(false)
    }
    AlertDialog(
        onDismissRequest = {},
        containerColor = Surf,
        title = { Text(tr("Simpan resolusi ini?", "Keep this resolution?")) },
        text = {
            Text(tr("Kembali otomatis dalam $left detik.", "Reverting automatically in $left seconds."))
        },
        confirmButton = { TextButton(enabled = !done, onClick = { finish(true) }) { Text(tr("Simpan", "Keep")) } },
        dismissButton = { TextButton(enabled = !done, onClick = { finish(false) }) { Text(tr("Kembalikan", "Revert")) } }
    )
}

private fun screenKey(tab: Int, open: Session?, compare: Boolean = false) =
    if (compare) "compare" else if (open != null) "detail:${open.file.name}" else "tab:$tab"

@Composable
fun App() {
    var tab by rememberSaveable { mutableStateOf(0) }
    var open by remember { mutableStateOf<Session?>(null) }
    var comparing by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    ResolutionGuard()
    Surface(Modifier.fillMaxSize().systemBarsPadding(), color = Bg, contentColor = Ink) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(16.dp, 10.dp, 16.dp, 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Image(
                    painterResource(R.drawable.logo), contentDescription = null,
                    modifier = Modifier.size(40.dp)
                )
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = Accent)) { append("Fps") }
                            append("matters")
                        },
                        fontSize = 22.sp, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic
                    )
                    Text("v" + remember { appVersion(ctx) }, color = Muted, fontSize = 11.sp)
                }
                Chip("ID", Lang.code == "id") { Lang.set(ctx, "id") }
                Chip("EN", Lang.code == "en") { Lang.set(ctx, "en") }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                // Posisi scroll tiap layar diingat saat pindah tab atau kembali dari detail.
                val screens = rememberSaveableStateHolder()
                AnimatedContent(
                    targetState = Triple(tab, open, comparing),
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        val forward = targetState.first > initialState.first ||
                            (targetState.first == initialState.first && (targetState.second != null || targetState.third))
                        val dir = if (forward) 1 else -1
                        (fadeIn(tween(220, delayMillis = 60)) +
                            slideInHorizontally(tween(280)) { dir * it / 10 }) togetherWith fadeOut(tween(90))
                    },
                    contentKey = { screenKey(it.first, it.second, it.third) },
                    label = "screen"
                ) { (t, o, cmp) ->
                    screens.SaveableStateProvider(screenKey(t, o, cmp)) {
                        when {
                            t == 0 -> HomeTab()
                            t == 1 -> GamesTab()
                            t == 2 -> if (cmp) CompareScreen { comparing = false }
                                else if (o != null) Detail(o) { open = null }
                                else SessionsTab({ comparing = true }) { open = it }
                            t == 3 -> DisplayTab()
                            else -> DeviceTab()
                        }
                    }
                }
            }
            val nav = listOf(
                NavItem("Home", Icons.Filled.Home),
                NavItem("Game", Icons.Filled.PlayArrow),
                NavItem(tr("Rekaman", "Records"), Icons.Filled.List),
                NavItem(tr("Tampilan", "Display"), Icons.Filled.Build),
                NavItem("Device Info", Icons.Filled.Info)
            )
            NavigationBar(containerColor = Surf) {
                nav.forEachIndexed { i, item ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i; open = null; comparing = false },
                        icon = { Icon(item.icon, contentDescription = null) },
                        label = { Text(item.label, fontSize = 10.sp, maxLines = 1, softWrap = false) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Accent, selectedTextColor = Accent, indicatorColor = Surf2,
                            unselectedIconColor = Muted, unselectedTextColor = Muted
                        )
                    )
                }
            }
        }
    }
}

@Composable
fun Panel(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().card(16.dp).animateContentSize().padding(16.dp),
    content = content
)

/** Latar kartu dengan garis tepi tipis. */
fun Modifier.card(radius: Dp, color: Color = Surf): Modifier {
    val shape = RoundedCornerShape(radius)
    return clip(shape).background(color).border(1.dp, Line, shape)
}

/** Kartu yang bisa diketuk dan sedikit mengecil saat ditekan. */
@Composable
fun Modifier.cardClick(radius: Dp, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, label = "press")
    return graphicsLayer { scaleX = scale; scaleY = scale }
        .card(radius)
        .clickable(interactionSource = source, indication = LocalIndication.current, onClick = onClick)
}

@Composable
fun StatusRow(title: String, text: String, ok: Boolean, action: String?, onAction: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (ok) Green else Amber))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(text, color = Muted, fontSize = 12.sp)
        }
        if (action != null) TextButton(onClick = onAction) { Text(action, color = Accent) }
    }
}

@Composable
fun HomeTab() {
    val ctx = LocalContext.current
    val tick by resumeTick.collectAsState()
    val sh by ShizukuBridge.state.collectAsState()
    val running by Monitor.running.collectAsState()
    val fps by Monitor.fps.collectAsState()
    val pkg by Monitor.pkg.collectAsState()
    val rec by Monitor.recording.collectAsState()
    val overlayOk = remember(tick) { Settings.canDrawOverlays(ctx) }
    val ready = sh == ShizukuState.READY && overlayOk

    // Kalau app sempat mati saat tweak panas aktif, kembalikan begitu Shizuku siap.
    LaunchedEffect(sh, running) {
        if (!running) repeat(10) {
            if (ShizukuBridge.isBound) {
                withContext(Dispatchers.IO) { Thermal.restore(ctx); Resolution.restoreGame(ctx) }
                return@LaunchedEffect
            }
            delay(500)
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel {
            StatusRow(
                "Shizuku",
                when (sh) {
                    ShizukuState.READY -> tr("Aktif", "Active")
                    ShizukuState.NO_PERMISSION -> tr("Berjalan, belum diberi izin", "Running, permission not granted")
                    ShizukuState.OFFLINE -> tr("Belum berjalan. Start lewat ADB / Wireless debugging.", "Not running. Start it via ADB / Wireless debugging.")
                },
                sh == ShizukuState.READY,
                when (sh) {
                    ShizukuState.READY -> null
                    ShizukuState.NO_PERMISSION -> tr("Izinkan", "Allow")
                    ShizukuState.OFFLINE -> tr("Buka", "Open")
                }
            ) {
                when (sh) {
                    ShizukuState.NO_PERMISSION -> ShizukuBridge.requestPermission()
                    ShizukuState.OFFLINE -> ctx.startActivity(
                        (ctx.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                            ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    else -> {}
                }
            }
            Spacer(Modifier.height(8.dp))
            StatusRow(
                "Overlay",
                if (overlayOk) tr("Diizinkan", "Allowed") else tr("Perlu izin tampil di atas aplikasi lain", "Needs permission to display over other apps"),
                overlayOk,
                if (overlayOk) null else tr("Izinkan", "Allow")
            ) {
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                )
            }
        }
        Panel {
            if (running) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(pkg ?: "-", color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    if (rec) Text("● REC", color = Red, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    if (fps > 0f) fps.roundToInt().toString() else "--",
                    color = if (fps > 0f) fpsColor(fps) else Muted,
                    fontSize = 56.sp, fontWeight = FontWeight.Bold
                )
                Text("FPS", color = Muted, fontSize = 12.sp)
            } else {
                Text(tr("Monitor mati", "Monitor is off"), color = Muted)
                Text(tr("Pilih game di tab Game, mulai monitor, lalu buka gamenya.", "Pick a game in the Game tab, start the monitor, then open the game."), color = Muted, fontSize = 12.sp)
            }
        }
        val buttonColor by animateColorAsState(if (running) Surf2 else Accent, label = "monitor")
        Button(
            onClick = {
                val i = Intent(ctx, MonitorService::class.java)
                if (running) ctx.stopService(i) else ContextCompat.startForegroundService(ctx, i)
            },
            enabled = ready || running,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = buttonColor,
                contentColor = if (running) Ink else OnAccent
            )
        ) { Text(if (running) tr("Hentikan monitor", "Stop monitor") else tr("Mulai monitor", "Start monitor"), fontWeight = FontWeight.Bold) }
        val diag by Diagnostics.status.collectAsState()
        androidx.compose.material3.OutlinedButton(
            onClick = { Diagnostics.start(ctx) },
            enabled = sh == ShizukuState.READY,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(14.dp)
        ) { Text(tr("Diagnostik FPS", "FPS diagnostics"), color = Accent) }
        Text(
            if (diag.isNotEmpty()) diag else tr(
                "FPS game terbaca 0? Tekan, buka game dalam 15 dtk, lalu kirim file hasilnya.",
                "FPS reads 0 in a game? Tap, open the game within 15 s, then send the result file."
            ),
            color = Muted, fontSize = 12.sp
        )
        SystemDashboard()
    }
}
