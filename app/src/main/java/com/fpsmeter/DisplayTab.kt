package com.fpsmeter

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun DisplayTab() {
    val ctx = LocalContext.current
    // Bisa diubah dari overlay saat main, jadi dibaca ulang tiap aplikasi dibuka lagi.
    val tick by resumeTick.collectAsState()
    var cpuRec by remember(tick) { mutableStateOf(OverlayCfg.cpuRecord(ctx)) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OverlayPanel(cpuRec)
        RecordPanel(cpuRec) { cpuRec = it; OverlayCfg.setCpuRecord(ctx, it) }
        ResolutionPanel()
        RefreshPanel()
    }
}

private fun itemName(item: OverlayItem): String = when (item) {
    OverlayItem.FPS -> "FPS"
    OverlayItem.FRAMETIME -> tr("Frame time (ms)", "Frame time (ms)")
    OverlayItem.HZ -> tr("Refresh rate layar (Hz)", "Screen refresh rate (Hz)")
    OverlayItem.TIMER -> tr("Timer rekaman / sesi", "Recording / session timer")
    OverlayItem.CPU_TOGGLE -> tr("Toggle rekam data CPU", "CPU data recording toggle")
    OverlayItem.BATTERY -> tr("Persentase baterai", "Battery percentage")
    OverlayItem.BATTERY_TEMP -> tr("Suhu baterai", "Battery temperature")
    OverlayItem.CPU_TEMP -> tr("Suhu CPU", "CPU temperature")
    OverlayItem.CPU_USAGE -> tr("Pemakaian CPU (rata-rata)", "CPU usage (average)")
    OverlayItem.RAM -> tr("RAM terpakai", "RAM used")
    OverlayItem.THERMAL -> tr("Status tweak panas", "Thermal tweak status")
}

@Composable
private fun RecordPanel(on: Boolean, onChange: (Boolean) -> Unit) {
    Panel {
        Text(tr("Rekaman", "Recording"), fontWeight = FontWeight.Medium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Rekam data CPU ke CSV", "Record CPU data to CSV"), Modifier.weight(1f).padding(end = 8.dp), fontSize = 13.sp)
            Switch(
                checked = on,
                onCheckedChange = onChange
            )
        }
        Text(
            tr(
                "Usage dan clock tiap core serta suhu CPU. Saat main bisa di-on/off lewat toggle CPU di overlay. Matikan untuk mengurangi beban; untuk tes yang bersih, matikan juga item Suhu CPU dan Pemakaian CPU di overlay.",
                "Per-core usage and clock plus CPU temperature. While playing, use the CPU toggle on the overlay. Turn off to reduce load; for a clean test also turn off the CPU temperature and CPU usage overlay items."
            ),
            color = Muted, fontSize = 12.sp
        )
    }
}

@Composable
private fun OverlayPanel(cpuRec: Boolean) {
    val ctx = LocalContext.current
    var items by remember { mutableStateOf(OverlayCfg.enabled(ctx)) }
    var vertical by remember { mutableStateOf(OverlayCfg.vertical(ctx)) }
    var opacity by remember { mutableStateOf(OverlayCfg.opacity(ctx)) }
    var size by remember { mutableStateOf(OverlayCfg.scale(ctx)) }

    Panel {
        Text(tr("Tata letak overlay", "Overlay layout"), fontWeight = FontWeight.Medium)
        Text(tr("Pratinjau (angka contoh)", "Preview (sample values)"), color = Muted, fontSize = 12.sp)
        Box(
            Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(12.dp))
                .background(Surf2).padding(12.dp),
            contentAlignment = Alignment.Center
        ) { Preview(items, vertical, cpuRec, opacity, size) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip("Horizontal", !vertical) { vertical = false; OverlayCfg.setVertical(ctx, false) }
            Chip(tr("Vertikal", "Vertical"), vertical) { vertical = true; OverlayCfg.setVertical(ctx, true) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text("Opacity", Modifier.weight(1f), fontSize = 13.sp)
            Text("$opacity%", color = Muted, fontSize = 13.sp)
        }
        Slider(
            value = opacity.toFloat(),
            onValueChange = {
                opacity = it.roundToInt()
                OverlayCfg.setOpacity(ctx, opacity)
            },
            valueRange = OverlayCfg.MIN_OPACITY.toFloat()..100f
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(tr("Ukuran overlay", "Overlay size"), Modifier.weight(1f), fontSize = 13.sp)
            Text("$size%", color = Muted, fontSize = 13.sp)
        }
        Slider(
            value = size.toFloat(),
            onValueChange = {
                size = (it / 5).roundToInt() * 5
                OverlayCfg.setScale(ctx, size)
            },
            valueRange = OverlayCfg.MIN_SCALE.toFloat()..OverlayCfg.MAX_SCALE.toFloat()
        )
        OverlayItem.values().forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(itemName(item), Modifier.weight(1f).padding(end = 8.dp), fontSize = 13.sp)
                Switch(
                    checked = item in items,
                    onCheckedChange = {
                        OverlayCfg.set(ctx, item, it)
                        items = OverlayCfg.enabled(ctx)
                    }
                )
            }
        }
        Text(
            tr(
                "Perubahan langsung berlaku. Overlay muncul di game yang chip FPS-nya aktif. Peringatan panas tetap ditampilkan walau statusnya dimatikan.",
                "Changes apply immediately. The overlay appears on games with the FPS chip on. Heat warnings are shown even when the status is off."
            ),
            color = Muted, fontSize = 12.sp
        )
    }
}

@Composable
private fun Preview(on: Set<OverlayItem>, vertical: Boolean, cpuRec: Boolean, opacity: Int, size: Int) {
    val k = size / 100f
    val sample = OverlayData(45f, 90, 754_000, true, 85, 36f, 52f, 43, 4.2f, "TH 36°", false, cpuRec, cpuRec)
    val fps = overlayText(OverlayItem.FPS, on, sample)
    val ft = overlayText(OverlayItem.FRAMETIME, on, sample)
    val others = OverlayItem.values()
        .filter { it != OverlayItem.FPS && it != OverlayItem.FRAMETIME }
        .mapNotNull { item -> overlayText(item, on, sample)?.let { item to it } }
    if (fps == null && ft == null && others.isEmpty()) {
        Text(tr("Overlay kosong", "Overlay is empty"), color = Muted, fontSize = 12.sp)
        return
    }
    val content: @Composable () -> Unit = {
        if (fps != null || ft != null) Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (fps != null) Text(fps, color = Amber, fontSize = (20 * k).sp, fontWeight = FontWeight.Bold)
            Text(
                listOfNotNull(if (fps != null) "FPS" else null, ft).joinToString("\n"),
                color = Muted, fontSize = (9 * k).sp, lineHeight = (11 * k).sp
            )
        }
        others.forEach { (item, text) ->
            if (item == OverlayItem.CPU_TOGGLE) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(text, color = Ink, fontSize = (12 * k).sp, fontFamily = FontFamily.Monospace)
                    val knob by animateDpAsState(if (cpuRec) (14 * k).dp else 0.dp, label = "knob")
                    val trackColor by animateColorAsState(if (cpuRec) Accent else Color(0xFF3E557E), label = "track")
                    Box(
                        Modifier.size((30 * k).dp, (16 * k).dp).clip(CircleShape).background(trackColor).padding((2 * k).dp),
                        contentAlignment = Alignment.CenterStart
                    ) { Box(Modifier.padding(start = knob).size((12 * k).dp).clip(CircleShape).background(Color.White)) }
                }
            } else {
                val color = when (item) {
                    OverlayItem.TIMER -> Red
                    OverlayItem.THERMAL -> Amber
                    else -> Ink
                }
                Text(text, color = color, fontSize = (12 * k).sp, fontFamily = FontFamily.Monospace)
            }
        }
    }
    val box = Modifier.alpha(opacity / 100f).card(14.dp, Bg).padding((12 * k).dp, (7 * k).dp)
    if (vertical) {
        Column(box, verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    } else {
        // Overlay asli melebar satu baris; di pratinjau dibungkus supaya muat.
        FlowingRow(box) { content() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowingRow(mod: Modifier, content: @Composable () -> Unit) =
    FlowRow(
        mod,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) { content() }

@Composable
private fun ResolutionPanel() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tick by resumeTick.collectAsState()
    val shizuku by ShizukuBridge.state.collectAsState()
    val pend by Resolution.pending.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    val selected = remember(pend, tick, busy) { Resolution.globalWidth(ctx) }
    val nat by produceState(Resolution.cachedNative(ctx), tick, shizuku) {
        if (shizuku == ShizukuState.READY) withContext(Dispatchers.IO) { Resolution.refreshNative(ctx) }?.let { value = it }
    }
    val now by produceState<String?>(null, tick, pend, busy, shizuku) {
        value = withContext(Dispatchers.IO) { if (shizuku == ShizukuState.READY) Resolution.describe() else null }
    }

    fun choose(width: Int) {
        if (busy || pend > 0L || width == selected) return
        if (shizuku != ShizukuState.READY) {
            msg = tr("Aktifkan Shizuku dulu di tab Home.", "Enable Shizuku on the Home tab first.")
            return
        }
        busy = true
        scope.launch {
            msg = withContext(Dispatchers.IO) {
                if (width == 0) Resolution.resetGlobal(ctx) else Resolution.beginGlobal(ctx, width)
            } ?: ""
            busy = false
        }
    }

    Panel {
        Text(tr("Resolusi layar (seluruh HP)", "Screen resolution (whole phone)"), fontWeight = FontWeight.Medium)
        Text(tr("Sekarang: ", "Now: ") + (now ?: "-"), color = Muted, fontSize = 12.sp)
        (listOf(0) + Resolution.presets(nat).map { it.width }).chunked(2).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                line.forEach { w ->
                    Chip(if (w == 0) "Default" + (nat?.let { " ${it.w}x${it.h}" } ?: "") else Resolution.nameOf(w), selected == w) { choose(w) }
                }
            }
        }
        if (nat == null) Text(
            tr("Aktifkan Shizuku supaya pilihan resolusi untuk HP ini muncul.", "Enable Shizuku so the resolution options for this phone appear."),
            color = Amber, fontSize = 12.sp
        )
        Text(
            tr(
                "Tinggi mengikuti aspect ratio asli HP, dan density ikut diperkecil supaya tampilan tidak berantakan. Setelah memilih, konfirmasi dalam 15 detik, kalau tidak resolusi kembali sendiri. Untuk resolusi sementara per game, atur di tab Game. Pilih Default sebelum uninstall.",
                "Height follows the phone's native aspect ratio, and density is scaled too so the UI does not break. After choosing, confirm within 15 seconds or it reverts by itself. For per-game resolution use the Game tab. Choose Default before uninstalling."
            ),
            color = if (selected != 0) Amber else Muted, fontSize = 12.sp
        )
        if (msg.isNotEmpty()) Text(msg, Modifier.padding(top = 6.dp), fontSize = 12.sp)
    }
}

@Composable
private fun RefreshPanel() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tick by resumeTick.collectAsState()
    val visible by appVisible.collectAsState()
    val shizuku by ShizukuBridge.state.collectAsState()
    var selected by remember { mutableStateOf(RefreshRate.selected(ctx)) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    val modes = remember(tick) { RefreshRate.supported(ctx) }
    val current by produceState(RefreshRate.current(ctx), visible) {
        while (visible) {
            value = RefreshRate.current(ctx)
            delay(1000)
        }
    }

    fun choose(hz: Int) {
        if (busy) return
        if (shizuku != ShizukuState.READY) {
            msg = tr("Aktifkan Shizuku dulu di tab Home.", "Enable Shizuku on the Home tab first.")
            return
        }
        busy = true
        scope.launch {
            msg = withContext(Dispatchers.IO) {
                if (hz == 0) RefreshRate.reset(ctx) else RefreshRate.apply(ctx, hz)
            }
            selected = RefreshRate.selected(ctx)
            busy = false
        }
    }

    Panel {
        Text(tr("Refresh rate layar", "Screen refresh rate"), fontWeight = FontWeight.Medium)
        Text(tr("Sekarang: ", "Now: ") + "$current Hz", color = Muted, fontSize = 12.sp)
        (listOf(0) + modes).chunked(3).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                line.forEach { hz -> Chip(if (hz == 0) "Default" else "$hz Hz", selected == hz) { choose(hz) } }
            }
        }
        Text(
            tr(
                "Berlaku untuk seluruh sistem sampai dikembalikan ke Default (pilih Default sebelum uninstall). Selama monitor berjalan, nilainya dikunci ulang kalau berubah. Sebagian HP / game tetap memakai refresh rate sendiri, jadi cek item Hz di overlay saat main.",
                "Applies system-wide until set back to Default (choose Default before uninstalling). While the monitor runs, the value is re-applied if it changes. Some phones / games still use their own rate, so check the Hz overlay item while playing."
            ),
            color = if (selected != 0) Amber else Muted, fontSize = 12.sp
        )
        if (msg.isNotEmpty()) Text(msg, Modifier.padding(top = 6.dp), fontSize = 12.sp)
    }
}
