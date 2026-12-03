package com.fpsmeter

import androidx.compose.animation.Crossfade
import androidx.compose.runtime.saveable.rememberSaveable
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

// ---------- Game ----------

data class AppEntry(val pkg: String, val label: String, val game: Boolean)

fun loadApps(ctx: Context): List<AppEntry> {
    val pm = ctx.packageManager
    val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(i, 0)
        .map { it.activityInfo.applicationInfo }
        .distinctBy { it.packageName }
        .filter { it.packageName != ctx.packageName }
        .map {
            @Suppress("DEPRECATION")
            AppEntry(
                it.packageName, it.loadLabel(pm).toString(),
                it.category == ApplicationInfo.CATEGORY_GAME || (it.flags and ApplicationInfo.FLAG_IS_GAME) != 0
            )
        }
}

fun sortApps(apps: List<AppEntry>, selected: Set<String>): List<AppEntry> =
    apps.sortedWith(
        compareByDescending<AppEntry> { it.pkg in selected }
            .thenByDescending { it.game }
            .thenBy { it.label.lowercase() }
    )

@Composable
fun Chip(t: String, on: Boolean, click: () -> Unit) = FilterChip(
    selected = on, onClick = click, label = { Text(t, fontSize = 12.sp) },
    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent, selectedLabelColor = OnAccent)
)

@Composable
fun GamesTab() {
    val ctx = LocalContext.current
    var q by rememberSaveable { mutableStateOf("") }
    var fpsSet by remember { mutableStateOf(Prefs.get(ctx, "overlay")) }
    var recSet by remember { mutableStateOf(Prefs.get(ctx, "record")) }
    val tick by resumeTick.collectAsState()
    var tweakApp by remember { mutableStateOf<AppEntry?>(null) }
    val selected = remember { Prefs.get(ctx, "overlay") + Prefs.get(ctx, "record") }
    val initial = remember { sortApps(AppCache.apps, selected) }
    val apps by produceState(initial, tick) {
        val cached = withContext(Dispatchers.IO) { AppCache.cachedApps(ctx) }
        if (cached.isNotEmpty()) value = sortApps(cached, selected)
        value = withContext(Dispatchers.IO) { sortApps(AppCache.refreshApps(ctx), selected) }
    }
    val list = apps.filter { it.label.contains(q, true) || it.pkg.contains(q, true) }
    tweakApp?.let { TweakDialog(it) { tweakApp = null } }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = q, onValueChange = { q = it }, singleLine = true,
            placeholder = { Text(tr("Cari game / aplikasi", "Search games / apps")) },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().padding(16.dp, 12.dp)
        )
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(list, key = { it.pkg }) { a ->
                val icon by produceState(AppCache.peekIcon(a.pkg), a.pkg) {
                    if (value == null) value = withContext(Dispatchers.IO) { AppCache.icon(ctx, a.pkg) }
                }
                val tweaked = remember(tweakApp) { Tweak.applied(ctx, a.pkg) || Thermal.enabled(ctx, a.pkg) || Focus.enabled(ctx, a.pkg) || Resolution.gameWidth(ctx, a.pkg) > 0 }
                Row(
                    Modifier.fillMaxWidth().cardClick(14.dp) { tweakApp = a }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Surf2)) {
                        Crossfade(icon, label = "icon") { bmp ->
                            bmp?.let { Image(it, null, Modifier.fillMaxSize()) }
                        }
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(a.label, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(a.pkg, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (tweaked) tr("Tweak aktif · ketuk", "Tweak applied · tap")
                            else tr("Ketuk untuk tweak", "Tap to tweak"),
                            color = if (tweaked) Accent else Muted, fontSize = 11.sp
                        )
                    }
                    Chip("FPS", a.pkg in fpsSet) {
                        Prefs.toggle(ctx, "overlay", a.pkg); fpsSet = Prefs.get(ctx, "overlay")
                    }
                    Spacer(Modifier.width(6.dp))
                    Chip("REC", a.pkg in recSet) {
                        Prefs.toggle(ctx, "record", a.pkg); recSet = Prefs.get(ctx, "record")
                    }
                }
            }
        }
    }
}

// ---------- Rekaman ----------

internal fun date(ms: Long) = SimpleDateFormat("d MMM, HH:mm", Lang.locale).format(Date(ms))
internal fun dur(ms: Long) = String.format(Locale.US, "%d:%02d", ms / 60000, ms / 1000 % 60)

internal fun tweakName(v: String?): String? {
    if (v == null) return null
    val name = when (val b = v.substringBefore('+')) {
        "off" -> tr("Tanpa downscale", "No downscale")
        "perf" -> "Performance"
        else -> "Downscale $b"
    }
    val extra = listOfNotNull(
        if ("+th" in v) tr("tweak panas", "thermal tweak") else null,
        if ("+focus" in v) tr("Mode Fokus", "Focus mode") else null,
        Regex("\\+res(\\d+)").find(v)?.let { tr("Resolusi layar ", "Screen resolution ") + Resolution.nameOf(it.groupValues[1].toInt()) },
        Regex("\\+gres(\\d+)").find(v)?.let { tr("Resolusi HP ", "Phone resolution ") + Resolution.nameOf(it.groupValues[1].toInt()) }
    )
    return (listOf(name) + extra).joinToString(" + ")
}

private fun thermalName(v: Int): String = when (v) {
    0 -> tr("Normal", "Normal")
    1 -> tr("Ringan", "Light")
    2 -> tr("Sedang", "Moderate")
    3 -> tr("Berat", "Severe")
    4 -> tr("Kritis", "Critical")
    5 -> tr("Darurat", "Emergency")
    6 -> "Shutdown"
    else -> "-"
}

/** "60 Hz", atau pembagian waktunya kalau berubah-ubah. */
private fun hzSummary(v: IntArray): String? {
    if (v.isEmpty()) return null
    val groups = v.toList().groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
    if (groups.size == 1) return "${groups[0].key} Hz"
    return groups.take(3).joinToString(", ") { "${it.key} Hz (${(it.value * 100f / v.size).roundToInt()}%)" }
}

@Composable
fun SessionsTab(onCompare: () -> Unit, onOpen: (Session) -> Unit) {
    val ctx = LocalContext.current
    val tick by resumeTick.collectAsState()
    val list by produceState(SessionCache.last, tick) {
        value = withContext(Dispatchers.IO) { Store.list(ctx) }.also { SessionCache.last = it }
    }
    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            Text(tr("Belum ada rekaman.\nAktifkan REC di tab Game.", "No recordings yet.\nEnable REC in the Game tab."), color = Muted, textAlign = TextAlign.Center)
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (list.size >= 2) item(key = "compare") {
            OutlinedButton(onClick = onCompare, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Bandingkan rekaman", "Compare recordings"), color = Accent)
            }
        }
        items(list, key = { it.file.name }) { s ->
            Row(
                Modifier.fillMaxWidth().cardClick(14.dp) { onOpen(s) }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(s.label, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${date(s.start)} · ${dur(s.durMs)}", color = Muted, fontSize = 12.sp)
                    val extra = listOfNotNull(
                        tweakName(s.tweak),
                        s.temps.maxOrNull()?.let { "max ${fmt1(it)} °C" }
                    ).joinToString(" · ")
                    if (extra.isNotEmpty()) Text(extra, color = Muted, fontSize = 12.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("${s.avg.roundToInt()} FPS", color = fpsColor(s.avg), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("1% low ${if (s.low1.isNaN()) "-" else s.low1.roundToInt().toString()}", color = Muted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun Stat(label: String, value: String, mod: Modifier, color: Color = Ink, bg: Color = Surf) =
    Column(mod.card(14.dp, bg).padding(12.dp)) {
        Text(label, color = Muted, fontSize = 11.sp, letterSpacing = 1.sp)
        Text(value, color = color, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }

@Composable
fun Chart(v: FloatArray, color: Color, top: Float) {
    Row(Modifier.fillMaxWidth().height(120.dp)) {
        Column(Modifier.fillMaxHeight().padding(end = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(top.roundToInt().toString(), color = Muted, fontSize = 10.sp)
            Text("0", color = Muted, fontSize = 10.sp)
        }
        Canvas(Modifier.weight(1f).fillMaxHeight()) {
            for (k in 0..4) {
                val y = size.height * k / 4
                drawLine(Surf2, Offset(0f, y), Offset(size.width, y), 1f)
            }
            if (v.size > 1) {
                val path = Path()
                v.forEachIndexed { i, f ->
                    val x = size.width * i / (v.size - 1)
                    val y = size.height * (1f - (f / top).coerceIn(0f, 1f))
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color, style = Stroke(width = 3f, join = StrokeJoin.Round))
            }
        }
    }
}

@Composable
fun Detail(s: Session, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var msg by remember { mutableStateOf("") }
    val topFps = ceil(max(s.fps.maxOrNull() ?: 0f, 30f) / 30f) * 30f
    val topFt = ceil(max(s.ft.maxOrNull() ?: 0f, 20f) / 10f) * 10f

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack) { Text(tr("← Kembali", "← Back"), color = Accent) }
        Text(s.label, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("${date(s.start)} · ${dur(s.durMs)}", color = Muted, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat("AVG", fmt1(s.avg), Modifier.weight(1f), fpsColor(s.avg))
            Stat(
                "1% LOW", if (s.low1.isNaN()) "-" else fmt1(s.low1), Modifier.weight(1f),
                if (s.low1.isNaN()) Ink else fpsColor(s.low1)
            )
            Stat("STUTTER", if (s.stutter < 0) "-" else s.stutter.toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat("MIN", fmt1(s.min), Modifier.weight(1f))
            Stat("MAX", fmt1(s.max), Modifier.weight(1f))
            Stat(tr("DURASI", "DURATION"), dur(s.durMs), Modifier.weight(1f))
        }
        if (s.temps.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat(tr("SUHU AWAL", "START TEMP"), "${fmt1(s.temps.first())}°", Modifier.weight(1f))
                Stat(tr("SUHU AKHIR", "END TEMP"), "${fmt1(s.temps.last())}°", Modifier.weight(1f))
                Stat(tr("SUHU MAKS", "MAX TEMP"), "${fmt1(s.temps.maxOrNull() ?: 0f)}°", Modifier.weight(1f))
            }
        }
        Panel {
            Text(
                tr("Statistik tanpa loading. Gameplay terhitung: ", "Stats exclude loading. Gameplay counted: ") +
                    "${dur(s.playMs)} / ${dur(s.durMs)}",
                color = Muted, fontSize = 12.sp
            )
            tweakName(s.tweak)?.let { Text("Tweak: $it", color = Muted, fontSize = 12.sp) }
            hzSummary(s.hz)?.let {
                Text(tr("Refresh rate layar: ", "Screen refresh rate: ") + it, color = Muted, fontSize = 12.sp)
            }
            if (s.tweak?.contains("+th") == true) Text(
                tr("Status thermal tidak dicatat saat tweak panas aktif.", "Thermal status is not recorded while the thermal tweak is active."),
                color = Muted, fontSize = 12.sp
            )
            if (s.thermal >= 0) Text(
                tr("Status thermal tertinggi: ", "Highest thermal status: ") + thermalName(s.thermal),
                color = Muted, fontSize = 12.sp
            )
            if (s.low1.isNaN()) Text(
                tr("1% low dan stutter tidak tersedia untuk rekaman ini.", "1% low and stutter are not available for this recording."),
                color = Muted, fontSize = 12.sp
            )
        }
        Column(Modifier.fillMaxWidth().card(16.dp).padding(16.dp)) {
            Text("FPS", color = Muted, fontSize = 12.sp)
            Chart(s.fps, Accent, topFps)
        }
        Column(Modifier.fillMaxWidth().card(16.dp).padding(16.dp)) {
            Text(tr("Frame time terburuk (ms)", "Worst frame time (ms)"), color = Muted, fontSize = 12.sp)
            Chart(s.ft, Amber, topFt)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { msg = if (Store.export(ctx, s.file)) tr("Tersimpan di Download/FpsMeter", "Saved to Download/FpsMeter") else tr("Gagal ekspor", "Export failed") },
                modifier = Modifier.weight(1f)
            ) { Text(tr("Ekspor CSV", "Export CSV")) }
            OutlinedButton(
                onClick = { s.file.delete(); SessionCache.remove(s.file); onBack() },
                modifier = Modifier.weight(1f)
            ) { Text(tr("Hapus", "Delete"), color = Red) }
        }
        if (msg.isNotEmpty()) Text(msg, color = Muted, fontSize = 12.sp)
    }
}
