package com.fpsmeter

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TweakDialog(app: AppEntry, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sh by ShizukuBridge.state.collectAsState()
    var scale by remember(app.pkg) { mutableStateOf(Tweak.scale(ctx, app.pkg)) }
    var perf by remember(app.pkg) { mutableStateOf(Tweak.performance(ctx, app.pkg)) }
    var thermalOn by remember(app.pkg) { mutableStateOf(Thermal.enabled(ctx, app.pkg)) }
    var focusOn by remember(app.pkg) { mutableStateOf(Focus.enabled(ctx, app.pkg)) }
    var resW by remember(app.pkg) { mutableStateOf(Resolution.gameWidth(ctx, app.pkg)) }
    val nat by produceState(Resolution.cachedNative(ctx), sh) {
        if (sh == ShizukuState.READY) withContext(Dispatchers.IO) { Resolution.refreshNative(ctx) }?.let { value = it }
    }
    var picking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    val usable = Tweak.supported && sh == ShizukuState.READY && !busy

    fun work(block: () -> String) {
        busy = true
        scope.launch {
            msg = withContext(Dispatchers.IO) { block() }
            scale = Tweak.scale(ctx, app.pkg)
            perf = Tweak.performance(ctx, app.pkg)
            thermalOn = Thermal.enabled(ctx, app.pkg)
            focusOn = Focus.enabled(ctx, app.pkg)
            resW = Resolution.gameWidth(ctx, app.pkg)
            busy = false
        }
    }

    if (picking) FocusDialog(app.pkg) { picking = false }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        containerColor = Surf,
        title = { Text(app.label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!Tweak.supported) {
                    Text(tr("Butuh Android 12 atau lebih baru.", "Requires Android 12 or newer."), color = Amber)
                } else if (sh != ShizukuState.READY) {
                    Text(tr("Aktifkan Shizuku dulu di tab Home.", "Enable Shizuku on the Home tab first."), color = Amber)
                }
                Text(tr("Downscale resolusi", "Resolution downscale"), fontSize = 13.sp)
                Tweak.scales.chunked(3).forEach { line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        line.forEach { s -> Chip(if (s == "off") "Off" else s, scale == s) { scale = s } }
                    }
                }
                Text("Game Mode", fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip("Standard", !perf && scale == "off") { perf = false; scale = "off" }
                    Chip("Performance", perf || scale != "off") { perf = true }
                }
                Text(
                    tr(
                        "Downscale otomatis memakai mode Performance. Apply dan Reset akan menutup game. Hasil tergantung HP dan game.",
                        "Downscale uses Performance mode. Apply and Reset close the game. Results depend on the phone and game."
                    ),
                    color = Muted, fontSize = 12.sp
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        tr("Matikan status panas (eksperimen)", "Disable thermal status (experimental)"),
                        Modifier.weight(1f).padding(end = 8.dp), fontSize = 13.sp
                    )
                    Switch(
                        checked = thermalOn, enabled = !busy,
                        onCheckedChange = { thermalOn = it; Thermal.setEnabled(ctx, app.pkg, it) }
                    )
                }
                Text(
                    tr(
                        "Aktif hanya saat monitor berjalan dan game ini di depan. Mati otomatis di suhu baterai 43°C. Pembatasan panas dari pabrikan tetap berjalan. Kalau Shizuku mati saat aktif, restart HP.",
                        "Active only while the monitor runs and this game is in front. Turns off at 43°C battery temperature. Vendor throttling still applies. If Shizuku stops while it is active, reboot the phone."
                    ),
                    color = if (thermalOn) Amber else Muted, fontSize = 12.sp
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        tr("Mode Fokus", "Focus mode"),
                        Modifier.weight(1f).padding(end = 8.dp), fontSize = 13.sp
                    )
                    Switch(
                        checked = focusOn, enabled = !busy,
                        onCheckedChange = { focusOn = it; Focus.setEnabled(ctx, app.pkg, it) }
                    )
                }
                Text(
                    tr(
                        "Saat game dibuka dan monitor berjalan, app lain yang aktif ditutup paksa (force stop). App yang ditutup tidak mengirim notifikasi sampai dibuka lagi, dan pengingat / alarmnya bisa batal.",
                        "When the game is opened while the monitor runs, other running apps are force-stopped. Stopped apps send no notifications until reopened, and their reminders / alarms may be cancelled."
                    ),
                    color = if (focusOn) Amber else Muted, fontSize = 12.sp
                )
                Text(tr("Resolusi layar saat main", "Screen resolution while playing"), fontSize = 13.sp)
                val resOptions = (listOf(0) + Resolution.presets(nat).map { it.width }).let {
                    if (resW > 0 && resW !in it) it + resW else it
                }
                resOptions.chunked(2).forEach { line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        line.forEach { w ->
                            Chip(if (w == 0) "Off" else Resolution.nameOf(w), resW == w) {
                                resW = w; Resolution.setGameWidth(ctx, app.pkg, w)
                            }
                        }
                    }
                }
                if (nat == null) Text(
                    tr("Aktifkan Shizuku sekali supaya pilihan resolusi untuk HP ini muncul.", "Enable Shizuku once so the resolution options for this phone appear."),
                    color = Amber, fontSize = 12.sp
                )
                Text(
                    tr(
                        "Aspect ratio mengikuti layar HP" + (nat?.let { " (${it.w}x${it.h})" } ?: "") + ". Berlaku untuk seluruh layar, hanya selama game ini di depan dan monitor berjalan, lalu kembali normal. Game bisa memuat ulang sekali saat resolusi berubah. Jangan dipakai bersamaan dengan resolusi global yang lebih rendah.",
                        "Aspect ratio follows the phone screen" + (nat?.let { " (${it.w}x${it.h})" } ?: "") + ". Applies to the whole screen, only while this game is in front and the monitor runs, then returns to normal. The game may reload once when the resolution changes. Avoid combining with a lower global resolution."
                    ),
                    color = if (resW > 0) Amber else Muted, fontSize = 12.sp
                )
                OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("Pilih pengecualian", "Choose exceptions"))
                }
                OutlinedButton(
                    enabled = sh == ShizukuState.READY && !busy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        busy = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { Tweak.cleanRam(ctx) }
                            msg = result.second
                            busy = false
                            val launch = ctx.packageManager.getLaunchIntentForPackage(app.pkg)
                            if (result.first && launch != null) {
                                ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
                    }
                ) { Text(tr("Bersihkan RAM & buka game", "Free RAM & open game")) }
                if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = usable, onClick = {
                val s = scale
                val p = perf
                work { Tweak.apply(ctx, app.pkg, s, p) }
            }) { Text("Apply") }
        },
        dismissButton = {
            Row {
                TextButton(enabled = usable, onClick = { work { Tweak.reset(ctx, app.pkg) } }) { Text("Reset") }
                TextButton(enabled = !busy, onClick = onClose) { Text(tr("Tutup", "Close")) }
            }
        }
    )
}
