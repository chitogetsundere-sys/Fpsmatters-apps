package com.fpsmeter

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import java.io.File
import kotlin.math.roundToInt

/** Parser teks sistem. Murni Kotlin. */
object SysParse {
    private val temp = Regex("""Temperature\{mValue=(-?[\d.]+), mType=(\d+),""")

    /** /proc/stat -> core ke (total, idle). Core yang offline tidak muncul. */
    fun stat(text: String): Map<Int, Pair<Long, Long>> {
        val out = HashMap<Int, Pair<Long, Long>>()
        for (line in text.lineSequence()) {
            if (!line.startsWith("cpu")) continue
            val p = line.trim().split(Regex("\\s+"))
            val core = p[0].removePrefix("cpu").toIntOrNull() ?: continue
            val v = p.drop(1).take(8).mapNotNull { it.toLongOrNull() }
            if (v.size < 5) continue
            out[core] = v.sum() to (v[3] + v[4]) // idle + iowait
        }
        return out
    }

    fun usage(prev: Pair<Long, Long>?, cur: Pair<Long, Long>?): Int? {
        if (prev == null || cur == null) return null
        val total = cur.first - prev.first
        if (total <= 0) return null
        val idle = cur.second - prev.second
        return (100f * (total - idle) / total).roundToInt().coerceIn(0, 100)
    }

    private fun plausible(v: Float) = v > 10f && v < 130f

    /** Suhu CPU tertinggi dari `dumpsys thermalservice` (type 0 = CPU). */
    fun halCpuTemp(text: String): Float {
        val i = text.indexOf("Current temperatures from HAL")
        var part = if (i >= 0) text.substring(i) else text
        val end = part.indexOf("Current cooling devices")
        if (end > 0) part = part.substring(0, end)
        var best = Float.NaN
        for (m in temp.findAll(part)) {
            if (m.groupValues[2] != "0") continue
            val v = m.groupValues[1].toFloatOrNull() ?: continue
            if (plausible(v) && (best.isNaN() || v > best)) best = v
        }
        return best
    }

    /** Baris "tipe nilai" dari /sys/class/thermal. */
    fun zoneCpuTemp(text: String): Float {
        var best = Float.NaN
        for (line in text.lineSequence()) {
            val p = line.trim().split(' ')
            if (p.size != 2 || !p[0].contains("cpu", true)) continue
            var v = p[1].toFloatOrNull() ?: continue
            if (v > 1000f) v /= 1000f else if (v > 200f) v /= 10f
            if (plausible(v) && (best.isNaN() || v > best)) best = v
        }
        return best
    }
}

/** usage null = tidak terbaca (butuh Shizuku). */
class CpuCore(val index: Int, val usage: Int?, val mhz: Int?, val online: Boolean)

/** Satu pembacaan CPU untuk direkam ke CSV. */
class CpuReading(val seq: Long, val temp: Float, val cores: List<CpuCore>)

/** Kolom CSV per core, dipisah `|`: kosong = tidak terbaca, `x` = core offline. */
object CpuCsv {
    fun usage(cores: List<CpuCore>): String =
        cores.joinToString("|") { if (!it.online) "x" else it.usage?.toString() ?: "" }

    fun mhz(cores: List<CpuCore>): String =
        cores.joinToString("|") { if (!it.online) "x" else it.mhz?.toString() ?: "" }
}

/** Pemakaian CPU dihitung dari selisih dua pembacaan. Panggil dari background thread. */
class CpuSampler {
    private var prev: Map<Int, Pair<Long, Long>> = emptyMap()

    fun sample(): List<CpuCore> {
        val text = if (ShizukuBridge.isBound) ShizukuBridge.exec("cat /proc/stat")
        else runCatching { File("/proc/stat").readText() }.getOrDefault("")
        val cur = SysParse.stat(text)
        val count = maxOf(SysReader.coreCount, (cur.keys.maxOrNull() ?: -1) + 1)
        val cores = (0 until count).map { i ->
            val online = cur.isEmpty() || i in cur
            CpuCore(i, SysParse.usage(prev[i], cur[i]), if (online) SysReader.mhz(i) else null, online)
        }
        prev = cur
        return cores
    }
}

object SysReader {
    val coreCount: Int by lazy {
        File("/sys/devices/system/cpu").list()?.count { it.matches(Regex("cpu\\d+")) }?.takeIf { it > 0 }
            ?: Runtime.getRuntime().availableProcessors()
    }

    fun mhz(core: Int): Int? = runCatching {
        File("/sys/devices/system/cpu/cpu$core/cpufreq/scaling_cur_freq").readText().trim().toInt() / 1000
    }.getOrNull()

    /** Clock maksimum tiap core (MHz), untuk membedakan core besar dan kecil. */
    fun maxMhz(): String = (0 until coreCount).joinToString("|") { core ->
        runCatching {
            (File("/sys/devices/system/cpu/cpu$core/cpufreq/cpuinfo_max_freq").readText().trim().toInt() / 1000).toString()
        }.getOrDefault("")
    }

    /** NaN kalau tidak terbaca. Panggil dari background thread. */
    fun cpuTemp(): Float {
        if (!ShizukuBridge.isBound) return Float.NaN
        val hal = SysParse.halCpuTemp(ShizukuBridge.exec("dumpsys thermalservice"))
        if (!hal.isNaN()) return hal
        return SysParse.zoneCpuTemp(
            ShizukuBridge.exec("for z in /sys/class/thermal/thermal_zone*; do echo \"\$(cat \$z/type) \$(cat \$z/temp)\"; done")
        )
    }

    /** (terpakai, total) dalam byte. */
    fun ram(c: Context): Pair<Long, Long> {
        val m = ActivityManager.MemoryInfo()
        c.getSystemService(ActivityManager::class.java).getMemoryInfo(m)
        return (m.totalMem - m.availMem) to m.totalMem
    }

    /** Persentase baterai, -1 kalau tidak terbaca. */
    fun batteryLevel(c: Context): Int =
        c.getSystemService(BatteryManager::class.java)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            .let { if (it in 0..100) it else -1 }
}
