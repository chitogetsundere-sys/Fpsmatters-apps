package com.fpsmeter

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import kotlin.math.roundToInt

/**
 * Memilih dan mengunci refresh rate layar lewat `settings` (shell Shizuku).
 * Berlaku untuk seluruh sistem sampai dikembalikan ke Default.
 * Nilai asli disimpan dulu supaya bisa dipulihkan.
 */
object RefreshRate {
    private class Key(val ns: String, val name: String, val miui: Boolean)

    private val keys = listOf(
        Key("system", "min_refresh_rate", false),
        Key("system", "peak_refresh_rate", false),
        Key("system", "user_refresh_rate", true),
        Key("secure", "miui_refresh_rate", true)
    )

    private class Out(val ok: Boolean, val text: String)

    private fun sp(c: Context) = c.getSharedPreferences("fps_display", Context.MODE_PRIVATE)

    /** 0 = Default (tidak dikunci). */
    fun selected(c: Context): Int = sp(c).getInt("hz", 0)

    private fun display(c: Context): Display? =
        c.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)

    /** Pilihan yang dilaporkan layar pada resolusi sekarang. */
    fun supported(c: Context): List<Int> {
        val d = display(c) ?: return emptyList()
        val now = d.mode
        return d.supportedModes
            .filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
            .map { it.refreshRate.roundToInt() }
            .distinct()
            .sorted()
    }

    fun current(c: Context): Int = display(c)?.refreshRate?.roundToInt() ?: 0

    private fun shell(cmd: String): Out {
        val raw = ShizukuBridge.exec("$cmd 2>&1; echo \"RC=\$?\"").trim()
        val code = raw.substringAfterLast("RC=", "")
        return Out(code == "0", raw.substringBeforeLast("RC=").trim())
    }

    private fun saved(c: Context): List<Key> = keys.filter { sp(c).contains("orig_${it.name}") }

    private fun put(k: Key, hz: Int): Out =
        shell("settings put ${k.ns} ${k.name} ${if (k.miui) "$hz" else "$hz.0"}")

    /** Panggil dari background thread. Hasilnya pesan untuk ditampilkan. */
    @Synchronized
    fun apply(c: Context, hz: Int): String {
        if (!ShizukuBridge.isBound) return tr("Shizuku belum aktif.", "Shizuku is not active.")
        if (saved(c).isEmpty()) {
            val xiaomi = Build.MANUFACTURER.contains("xiaomi", true)
            val e = sp(c).edit()
            for (k in keys) {
                val cur = shell("settings get ${k.ns} ${k.name}")
                if (!cur.ok) return fail(cur.text)
                // Kunci khusus MIUI hanya disentuh di HP Xiaomi atau kalau memang sudah ada.
                if (k.miui && !xiaomi && cur.text == "null") continue
                e.putString("orig_${k.name}", cur.text)
            }
            e.commit()
        }
        for (k in saved(c)) {
            val r = put(k, hz)
            if (!r.ok) {
                reset(c)
                return fail(r.text) + "\n" + tr(
                    "Di MIUI, aktifkan \"USB debugging (Security settings)\" di Opsi pengembang.",
                    "On MIUI, enable \"USB debugging (Security settings)\" in Developer options."
                )
            }
        }
        sp(c).edit().putInt("hz", hz).apply()
        Thread.sleep(1200)
        return tr("Perintah terkirim. Layar sekarang: ", "Command sent. Screen is now: ") + "${current(c)} Hz"
    }

    /** Kembalikan nilai asli. Panggil dari background thread. */
    @Synchronized
    fun reset(c: Context): String {
        if (!ShizukuBridge.isBound) return tr("Shizuku belum aktif.", "Shizuku is not active.")
        sp(c).edit().putInt("hz", 0).apply()
        val list = saved(c)
        if (list.isEmpty()) return tr("Sudah memakai pengaturan asli.", "Already using the original setting.")
        var error: String? = null
        for (k in list) {
            val old = sp(c).getString("orig_${k.name}", null) ?: continue
            val r = if (old.isEmpty() || old == "null") shell("settings delete ${k.ns} ${k.name}")
            else shell("settings put ${k.ns} ${k.name} '${old.replace("'", "")}'")
            if (r.ok) sp(c).edit().remove("orig_${k.name}").apply() else error = r.text
        }
        return error?.let { fail(it) } ?: tr("Sudah dikembalikan.", "Restored.")
    }

    /** Dipanggil monitor secara berkala: tulis ulang kalau sistem / game mengubahnya. */
    @Synchronized
    fun enforce(c: Context) {
        val hz = selected(c)
        if (hz == 0 || !ShizukuBridge.isBound) return
        for (k in saved(c)) {
            val cur = shell("settings get ${k.ns} ${k.name}")
            if (cur.ok && cur.text.toFloatOrNull()?.roundToInt() != hz) put(k, hz)
        }
    }

    private fun fail(detail: String) = tr("Gagal: ", "Failed: ") + detail.take(300)
}
