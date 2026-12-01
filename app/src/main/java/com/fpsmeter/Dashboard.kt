package com.fpsmeter

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

private class LoadSnapshot(val ramUsed: Long, val ramTotal: Long, val cores: List<CpuCore>)

private class TempSnapshot(val battery: Float, val cpu: Float)

private fun degrees(v: Float) = if (v.isNaN()) "-" else "${fmt1(v)}°C"

@Composable
fun SystemDashboard() {
    val ctx = LocalContext.current
    val visible by appVisible.collectAsState()
    val shizuku by ShizukuBridge.state.collectAsState()
    // Berhenti membaca saat aplikasi di latar belakang, supaya tidak membebani game.
    // RAM dan CPU tiap 0,5 dtk.
    val load by produceState<LoadSnapshot?>(null, visible, shizuku) {
        if (!visible) return@produceState
        val cpu = CpuSampler()
        withContext(Dispatchers.IO) { runCatching { cpu.sample() } }
        delay(250)
        while (true) {
            val t0 = SystemClock.elapsedRealtime()
            val next = withContext(Dispatchers.IO) {
                runCatching {
                    val ram = SysReader.ram(ctx)
                    LoadSnapshot(ram.first, ram.second, cpu.sample())
                }.getOrNull()
            }
            if (next != null) value = next
            delay((500 - (SystemClock.elapsedRealtime() - t0)).coerceAtLeast(100))
        }
    }
    // Suhu dibaca terpisah: pembacaannya lebih lambat dan nilainya jarang berubah.
    val temps by produceState<TempSnapshot?>(null, visible, shizuku) {
        if (!visible) return@produceState
        while (true) {
            val next = withContext(Dispatchers.IO) {
                runCatching { TempSnapshot(batteryTemp(ctx), SysReader.cpuTemp()) }.getOrNull()
            }
            if (next != null) value = next
            delay(2000)
        }
    }

    Panel {
        Text(tr("Dashboard sistem", "System dashboard"), fontWeight = FontWeight.Medium)
        val s = load
        if (s == null) {
            Text(tr("Membaca...", "Reading..."), color = Muted, fontSize = 12.sp)
            return@Panel
        }
        val used = if (s.ramTotal > 0) s.ramUsed.toFloat() / s.ramTotal else 0f
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp)) {
            Text("RAM", Modifier.weight(1f), color = Muted, fontSize = 12.sp)
            Text(
                "${fmt1(s.ramUsed / 1073741824f)} / ${fmt1(s.ramTotal / 1073741824f)} GB (${(used * 100).roundToInt()}%)",
                fontSize = 12.sp
            )
        }
        Bar(used, if (used >= 0.85f) Red else Accent)
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Stat(tr("SUHU BATERAI", "BATTERY TEMP"), degrees(temps?.battery ?: Float.NaN), Modifier.weight(1f), bg = Surf2)
            Stat(tr("SUHU CPU", "CPU TEMP"), degrees(temps?.cpu ?: Float.NaN), Modifier.weight(1f), bg = Surf2)
        }
        Text(
            tr("CPU per core", "CPU per core"),
            Modifier.padding(top = 14.dp), color = Muted, fontSize = 12.sp
        )
        s.cores.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                pair.forEach { CoreCell(it, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (shizuku != ShizukuState.READY) {
            Text(
                tr("Persentase CPU dan suhu CPU butuh Shizuku.", "CPU usage and CPU temperature need Shizuku."),
                Modifier.padding(top = 10.dp), color = Amber, fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun CoreCell(core: CpuCore, mod: Modifier) = Column(mod) {
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Text("CPU${core.index}", Modifier.weight(1f), color = Muted, fontSize = 11.sp)
        Text(
            when {
                !core.online -> "off"
                else -> core.usage?.let { "$it%" } ?: "-"
            },
            fontSize = 11.sp, fontWeight = FontWeight.Medium
        )
    }
    Bar((core.usage ?: 0) / 100f, Accent)
    Text(
        core.mhz?.let { String.format(Locale.US, "%.2f GHz", it / 1000f) } ?: "- GHz",
        Modifier.padding(top = 2.dp), color = Muted, fontSize = 10.sp
    )
}

@Composable
private fun Bar(fraction: Float, color: Color) {
    val shown = animateFloatAsState(fraction.coerceIn(0f, 1f), tween(400), label = "bar")
    // Nilai animasi dibaca saat menggambar saja, jadi tidak menyusun ulang tampilan tiap frame.
    Box(
        Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Surf2)
            .drawBehind { drawRect(color, size = Size(size.width * shown.value, size.height)) }
    )
}
