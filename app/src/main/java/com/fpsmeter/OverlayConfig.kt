package com.fpsmeter

import android.content.Context
import java.util.Locale
import kotlin.math.roundToInt

/** Item yang bisa dinyalakan / dimatikan di overlay. Urutan di sini = urutan tampil. */
enum class OverlayItem(val key: String, val default: Boolean) {
    FPS("fps", true),
    FRAMETIME("ft", true),
    HZ("hz", true),
    TIMER("timer", true),
    CPU_TOGGLE("cputgl", true),
    BATTERY("batt", true),
    BATTERY_TEMP("btemp", false),
    CPU_TEMP("ctemp", false),
    CPU_USAGE("cpu", false),
    RAM("ram", false),
    THERMAL("th", true)
}

object OverlayCfg {
    private fun sp(c: Context) = c.getSharedPreferences("fps_ui", Context.MODE_PRIVATE)

    fun enabled(c: Context): Set<OverlayItem> {
        val s = sp(c)
        return OverlayItem.values().filter { s.getBoolean("ov_${it.key}", it.default) }.toSet()
    }

    fun set(c: Context, item: OverlayItem, on: Boolean) {
        sp(c).edit().putBoolean("ov_${item.key}", on).apply()
    }

    fun vertical(c: Context): Boolean = sp(c).getBoolean("ov_vertical", false)

    const val MIN_OPACITY = 20

    /** Opacity seluruh overlay dalam persen. Ada batas bawah supaya overlay tidak hilang. */
    fun opacity(c: Context): Int = sp(c).getInt("ov_opacity", 100).coerceIn(MIN_OPACITY, 100)

    fun setOpacity(c: Context, percent: Int) {
        sp(c).edit().putInt("ov_opacity", percent.coerceIn(MIN_OPACITY, 100)).apply()
    }

    const val MIN_SCALE = 60
    const val MAX_SCALE = 160

    /** Ukuran overlay dalam persen (100 = normal). */
    fun scale(c: Context): Int = sp(c).getInt("ov_scale", 100).coerceIn(MIN_SCALE, MAX_SCALE)

    fun setScale(c: Context, percent: Int) {
        sp(c).edit().putInt("ov_scale", percent.coerceIn(MIN_SCALE, MAX_SCALE)).apply()
    }

    /** Ikut merekam data CPU ke CSV. Bisa dimatikan untuk membandingkan bebannya. */
    fun cpuRecord(c: Context): Boolean = sp(c).getBoolean("rec_cpu", true)

    fun setCpuRecord(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("rec_cpu", on).apply()
    }

    fun setVertical(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("ov_vertical", on).apply()
    }
}

/** Angka mentah yang ditampilkan. -1 / NaN = belum terbaca. */
class OverlayData(
    val fps: Float?, val hz: Int, val elapsedMs: Long, val recording: Boolean,
    val battery: Int, val batteryTemp: Float, val cpuTemp: Float, val cpuUsage: Int, val ramGb: Float,
    val note: String?, val warn: Boolean, val cpuRec: Boolean = false,
    /** Posisi toggle rekam data CPU. */
    val cpuOn: Boolean = true
)

/** Isi tiap item, dipakai overlay asli dan pratinjau. null = disembunyikan. */
fun overlayText(item: OverlayItem, on: Set<OverlayItem>, d: OverlayData): String? {
    val show = item in on
    fun degrees(v: Float) = if (v.isNaN()) "--" else "${v.roundToInt()}"
    return when (item) {
        OverlayItem.FPS -> if (!show) null else d.fps?.roundToInt()?.toString() ?: "--"
        OverlayItem.FRAMETIME -> {
            val f = d.fps ?: 0f
            if (!show) null else if (f > 0f) String.format(Locale.US, "%.1f ms", 1000f / f) else "-- ms"
        }
        OverlayItem.HZ -> if (!show) null else if (d.hz > 0) "${d.hz} Hz" else "-- Hz"
        OverlayItem.TIMER -> {
            val sec = d.elapsedMs / 1000
            val clock = String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)
            // Titik rekam (dan penanda data CPU) tetap muncul walau timer dimatikan.
            val mark = if (d.cpuRec && OverlayItem.CPU_TOGGLE !in on) " CPU" else ""
            if (d.recording) (if (show) "● $clock$mark" else "●$mark") else if (show) clock else null
        }
        // Digambar sebagai toggle; teks ini hanya penanda tampil / tidak.
        OverlayItem.CPU_TOGGLE -> if (!show) null else "CPU"
        OverlayItem.BATTERY -> if (!show) null else if (d.battery >= 0) "BAT ${d.battery}%" else "BAT --"
        OverlayItem.BATTERY_TEMP -> if (!show) null else "BAT ${degrees(d.batteryTemp)}°"
        OverlayItem.CPU_TEMP -> if (!show) null else "CPU ${degrees(d.cpuTemp)}°"
        OverlayItem.CPU_USAGE -> if (!show) null else if (d.cpuUsage >= 0) "CPU ${d.cpuUsage}%" else "CPU --%"
        OverlayItem.RAM -> if (!show) null else if (d.ramGb.isNaN()) "RAM --" else "RAM ${fmt1(d.ramGb)}G"
        // Peringatan (panas / gagal) selalu ditampilkan.
        OverlayItem.THERMAL -> if (show || d.warn) d.note else null
    }
}
