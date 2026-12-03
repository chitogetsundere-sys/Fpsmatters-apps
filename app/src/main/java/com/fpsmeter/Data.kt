package com.fpsmeter

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.BufferedWriter
import java.io.File
import java.util.Locale

fun fmt1(x: Float): String = String.format(Locale.US, "%.1f", x)

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("fps", Context.MODE_PRIVATE)
    fun get(c: Context, key: String): Set<String> =
        sp(c).getStringSet(key, emptySet())?.toSet() ?: emptySet()

    fun toggle(c: Context, key: String, pkg: String) {
        val s = get(c, key).toMutableSet()
        if (!s.add(pkg)) s.remove(pkg)
        sp(c).edit().putStringSet(key, s).apply()
    }
}

/** State live yang dibaca UI. */
object Monitor {
    val running = MutableStateFlow(false)
    val pkg = MutableStateFlow<String?>(null)
    val fps = MutableStateFlow(0f)
    val recording = MutableStateFlow(false)
}

class Session(
    val file: File, val pkg: String, val label: String, val start: Long,
    val avg: Float, val low1: Float, val min: Float, val max: Float,
    val stutter: Int, val durMs: Long, val playMs: Long,
    val fps: FloatArray, val ft: FloatArray,
    val temps: FloatArray, val thermal: Int, val tweak: String?,
    val hz: IntArray,
    // sejajar dengan baris CSV (NaN kalau kosong): dipakai untuk perbandingan
    val times: LongArray = LongArray(0), val cpuBig: FloatArray = FloatArray(0),
    val cpuLittle: FloatArray = FloatArray(0), val cpuT: FloatArray = FloatArray(0)
)

/** Suhu baterai dalam °C, NaN kalau tidak terbaca. */
fun batteryTemp(c: Context): Float {
    val i = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val t = i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
    return if (t > 0) t / 10f else Float.NaN
}

/** Tulis CSV: header (#key=value), sampel tiap 0,5 dtk, lalu ringkasan di akhir. */
class Recorder(ctx: Context, pkg: String, label: String, tweak: String) {
    private val t0 = SystemClock.elapsedRealtime()
    private val file: File
    private val w: BufferedWriter
    private val times = ArrayList<Long>()
    private val samples = ArrayList<Float>()
    private val frames = ArrayList<FloatArray>()
    private var closed = false

    init {
        val start = System.currentTimeMillis()
        file = File(Store.dir(ctx), "${pkg}_$start.csv")
        w = file.bufferedWriter()
        w.write("#v=2\n#pkg=$pkg\n#label=${label.replace('\n', ' ')}\n#start=$start\n#tweak=$tweak\n")
        w.write("#cpu_max_mhz=${SysReader.maxMhz()}\n")
        w.write("t_ms,fps,max_frame_ms,battery_c,thermal,refresh_hz,cpu_c,cpu_usage,cpu_mhz\n")
    }

    fun elapsed(): Long = SystemClock.elapsedRealtime() - t0

    /** [cpu] hanya diisi pada baris yang punya pembacaan CPU baru (~1 dtk sekali). */
    fun add(fps: Float, d: List<Float>, temp: Float, thermal: Int, hz: Int, cpu: CpuReading? = null) {
        if (closed) return
        val t = elapsed()
        times.add(t)
        samples.add(fps)
        frames.add(d.toFloatArray())
        try {
            val c = if (temp.isNaN()) "" else fmt1(temp)
            val cpuC = if (cpu == null || cpu.temp.isNaN()) "" else fmt1(cpu.temp)
            val use = cpu?.let { CpuCsv.usage(it.cores) } ?: ""
            val mhz = cpu?.let { CpuCsv.mhz(it.cores) } ?: ""
            w.write("$t,${fmt1(fps)},${fmt1(d.maxOrNull() ?: 0f)},$c,$thermal,$hz,$cpuC,$use,$mhz\n")
            w.flush()
        } catch (_: Exception) {}
    }

    fun finish() {
        if (closed) return
        closed = true
        try {
            if (samples.size < 4 || frames.all { it.isEmpty() }) { w.close(); file.delete(); return }
            val t = times.toLongArray()
            val f = samples.toFloatArray()
            val r = Gameplay.summarize(t, f, Gameplay.mask(t, f), frames)
            w.write("#avg=${fmt1(r.avg)}\n")
            w.write("#low1=${fmt1(r.low1)}\n")
            w.write("#stutter=${r.stutter}\n")
            w.write("#dur=${elapsed()}\n")
            w.close()
        } catch (_: Exception) {}
    }
}

/** Pisahkan core kecil dan besar dari frekuensi maksimal tiap core di header CSV. */
object CpuGroups {
    /** (indeks core kecil, indeks core besar). Kalau semua sama, semuanya dianggap besar. */
    fun split(header: String?, n: Int): Pair<List<Int>, List<Int>> {
        val m = header?.split('|')?.mapNotNull { it.toIntOrNull() } ?: emptyList()
        if (m.size != n || n == 0) return emptyList<Int>() to (0 until n).toList()
        val top = m.max()
        if (top == m.min()) return emptyList<Int>() to (0 until n).toList()
        return (0 until n).filter { m[it] < top } to (0 until n).filter { m[it] >= top }
    }

    fun avg(v: List<Float>, idx: List<Int>): Float =
        if (idx.isEmpty()) Float.NaN else idx.map { v[it] }.average().toFloat()
}

object Store {
    fun dir(ctx: Context): File =
        File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "sessions").apply { mkdirs() }

    fun list(ctx: Context): List<Session> =
        dir(ctx).listFiles { f -> f.extension == "csv" }
            ?.mapNotNull { SessionCache.load(it) }
            ?.sortedByDescending { it.start } ?: emptyList()

    fun load(f: File): Session? = try {
        val meta = HashMap<String, String>()
        val times = ArrayList<Long>()
        val fps = ArrayList<Float>()
        val ft = ArrayList<Float>()
        val temps = ArrayList<Float>()
        val hz = ArrayList<Int>()
        val big = ArrayList<Float>()
        val little = ArrayList<Float>()
        val cpuT = ArrayList<Float>()
        var thermal = -1
        f.forEachLine { l ->
            if (l.startsWith("#")) {
                val i = l.indexOf('=')
                if (i > 0) meta[l.substring(1, i)] = l.substring(i + 1)
            } else {
                val p = l.split(',')
                if (p.size >= 3) {
                    val t = p[0].toLongOrNull()
                    val a = p[1].toFloatOrNull()
                    val b = p[2].toFloatOrNull()
                    if (t != null && a != null && b != null) {
                        times.add(t); fps.add(a); ft.add(b)
                        p.getOrNull(3)?.toFloatOrNull()?.let { temps.add(it) }
                        p.getOrNull(4)?.toIntOrNull()?.let { thermal = maxOf(thermal, it) }
                        p.getOrNull(5)?.toIntOrNull()?.let { if (it > 0) hz.add(it) }
                        cpuT.add(p.getOrNull(6)?.toFloatOrNull() ?: Float.NaN)
                        val u = p.getOrNull(7)?.takeIf { it.isNotEmpty() }?.split('|')?.mapNotNull { it.toFloatOrNull() }
                        val g = CpuGroups.split(meta["cpu_max_mhz"], u?.size ?: 0)
                        big.add(if (u == null) Float.NaN else CpuGroups.avg(u, g.second))
                        little.add(if (u == null) Float.NaN else CpuGroups.avg(u, g.first))
                    }
                }
            }
        }
        if (fps.isEmpty()) null else {
            val t = times.toLongArray()
            val v = fps.toFloatArray()
            val r = Gameplay.summarize(t, v, Gameplay.mask(t, v), null)
            // Ringkasan di file lama masih ikut menghitung loading, jadi hanya v2 yang dipakai.
            val saved = meta["v"] == "2" && "avg" in meta
            Session(
                f, meta["pkg"] ?: "", meta["label"] ?: f.nameWithoutExtension,
                meta["start"]?.toLongOrNull() ?: f.lastModified(),
                (if (saved) meta["avg"]?.toFloatOrNull() else null) ?: r.avg,
                (if (saved) meta["low1"]?.toFloatOrNull() else null) ?: Float.NaN,
                r.min, r.max,
                (if (saved) meta["stutter"]?.toIntOrNull() else null) ?: -1,
                meta["dur"]?.toLongOrNull() ?: t.last(), r.playMs,
                v, ft.toFloatArray(),
                temps.toFloatArray(), thermal, meta["tweak"],
                hz.toIntArray(),
                t, big.toFloatArray(), little.toFloatArray(), cpuT.toFloatArray()
            )
        }
    } catch (e: Exception) { null }

    /** Salin ke Download/FpsMeter supaya gampang diambil. */
    fun export(ctx: Context, f: File): Boolean = try {
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, f.name)
            put(MediaStore.Downloads.MIME_TYPE, "text/csv")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/FpsMeter")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
        ctx.contentResolver.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
        true
    } catch (e: Exception) { false }
}
