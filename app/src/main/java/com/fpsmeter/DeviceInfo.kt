package com.fpsmeter

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.view.Display
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private fun gb(bytes: Long) = fmt1(bytes / 1073741824f) + " GB"

fun deviceInfo(c: Context): List<Pair<String, String>> {
    val mem = ActivityManager.MemoryInfo()
    c.getSystemService(ActivityManager::class.java).getMemoryInfo(mem)
    val disk = StatFs(Environment.getDataDirectory().path)
    val display = c.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    val mode = display?.mode
    val battery = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val chip = if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE

    return listOf(
        tr("Perangkat", "Device") to "${Build.MANUFACTURER} ${Build.MODEL}",
        "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "Chipset" to chip,
        "CPU" to "${Runtime.getRuntime().availableProcessors()} core, ${Build.SUPPORTED_ABIS.firstOrNull() ?: "-"}",
        tr("Total RAM", "Total RAM") to gb(mem.totalMem),
        tr("Penyimpanan kosong", "Free storage") to "${gb(disk.availableBytes)} / ${gb(disk.totalBytes)}",
        tr("Resolusi", "Resolution") to (mode?.let { "${it.physicalWidth} x ${it.physicalHeight}" } ?: "-"),
        "Refresh rate" to (mode?.let { "${it.refreshRate.roundToInt()} Hz" } ?: "-"),
        tr("Baterai", "Battery") to (if (level >= 0 && scale > 0) "${level * 100 / scale}%" else "-")
    )
}

@Composable
fun DevicePanel() {
    val ctx = LocalContext.current
    val lang = Lang.code
    val visible by appVisible.collectAsState()
    val info by produceState(emptyList<Pair<String, String>>(), lang, visible) {
        while (visible) {
            value = withContext(Dispatchers.IO) { runCatching { deviceInfo(ctx) }.getOrDefault(emptyList()) }
            delay(3000)
        }
    }
    Panel {
        Text(tr("Info perangkat", "Device info"), fontWeight = FontWeight.Medium)
        info.forEach { (k, v) ->
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(k, Modifier.width(130.dp), color = Muted, fontSize = 12.sp)
                Text(v, Modifier.weight(1f), fontSize = 12.sp, textAlign = TextAlign.End)
            }
        }
    }
}

@Composable
fun DeviceTab() {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        DevicePanel()
        DeveloperPanel()
        AboutPanel()
    }
}

/** Versi yang terpasang, dibaca dari paket aplikasi. */
fun appVersion(c: Context): String = runCatching {
    val info = c.packageManager.getPackageInfo(c.packageName, 0)
    "${info.versionName} (build ${info.longVersionCode})"
}.getOrDefault("-")

@Composable
private fun AboutPanel() {
    val ctx = LocalContext.current
    Panel {
        Text(tr("Tentang aplikasi", "About the app"), fontWeight = FontWeight.Medium)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(tr("Versi Fpsmatters", "Fpsmatters version"), Modifier.weight(1f), color = Muted, fontSize = 12.sp)
            Text(appVersion(ctx), fontSize = 12.sp)
        }
    }
}

/** Buka Opsi pengembang; kalau belum aktif, buka "Tentang ponsel" untuk mengaktifkannya. */
private fun openDeveloperOptions(c: Context, enabled: Boolean) {
    val first = if (enabled) Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS
    else Settings.ACTION_DEVICE_INFO_SETTINGS
    listOf(first, Settings.ACTION_SETTINGS).any {
        runCatching { c.startActivity(Intent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }
}

@Composable
private fun DeveloperPanel() {
    val ctx = LocalContext.current
    val tick by resumeTick.collectAsState()
    val enabled = remember(tick) {
        Settings.Global.getInt(ctx.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
    }
    Panel {
        Text(tr("Opsi pengembang", "Developer options"), fontWeight = FontWeight.Medium)
        Text(
            if (enabled) tr("Aktif. Dipakai untuk Wireless debugging (Shizuku).", "Enabled. Used for Wireless debugging (Shizuku).")
            else tr(
                "Belum aktif. Di Tentang ponsel, ketuk Nomor build (atau versi MIUI) 7 kali.",
                "Not enabled. In About phone, tap Build number (or MIUI version) 7 times."
            ),
            color = Muted, fontSize = 12.sp
        )
        OutlinedButton(
            onClick = { openDeveloperOptions(ctx, enabled) },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
        ) {
            Text(
                if (enabled) tr("Buka Opsi pengembang", "Open Developer options")
                else tr("Buka Tentang ponsel", "Open About phone")
            )
        }
    }
}
