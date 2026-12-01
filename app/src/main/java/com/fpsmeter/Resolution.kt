package com.fpsmeter

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Ubah resolusi layar lewat `wm size` dan `wm density` (Shizuku).
 * Density ikut diperkecil dengan perbandingan yang sama, jadi ukuran tampilan (dp) tidak berubah.
 *
 * - Per game: dipasang saat game di depan dan monitor berjalan, dikembalikan saat game ditutup.
 * - Global: dipasang manual dari tab Tampilan, dengan konfirmasi yang kembali otomatis.
 * Persentase selalu dihitung dari resolusi asli panel.
 */
object Resolution {
    val levels = listOf(90, 80, 70, 60)
    const val CONFIRM_MS = 15_000L

    class Info(val w: Int, val h: Int, val dpi: Int)

    /** Waktu (ms epoch) batas konfirmasi resolusi global; 0 kalau tidak ada yang menunggu. */
    val pending = MutableStateFlow(0L)

    private const val OK_FILE = "/data/local/tmp/fpsm_res_ok"

    private fun sp(c: Context) = c.getSharedPreferences("fps_res", Context.MODE_PRIVATE)

    fun gamePct(c: Context, pkg: String): Int = sp(c).getInt("game_$pkg", 0)

    fun setGamePct(c: Context, pkg: String, pct: Int) {
        val e = sp(c).edit()
        if (pct <= 0) e.remove("game_$pkg") else e.putInt("game_$pkg", pct)
        e.apply()
    }

    fun globalPct(c: Context): Int = sp(c).getInt("global", 0)

    // ---------- baca dan hitung ----------

    internal fun parseSize(text: String, key: String): Pair<Int, Int>? =
        Regex("$key size:\\s*(\\d+)x(\\d+)").find(text)?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() }

    internal fun parseDpi(text: String, key: String): Int? =
        Regex("$key density:\\s*(\\d+)").find(text)?.groupValues?.get(1)?.toInt()

    /** Resolusi dan density asli panel. */
    fun native(): Info? {
        val size = parseSize(ShizukuBridge.exec("wm size"), "Physical") ?: return null
        val dpi = parseDpi(ShizukuBridge.exec("wm density"), "Physical") ?: return null
        return Info(size.first, size.second, dpi)
    }

    /** Resolusi yang sedang dipakai, misal "864x1920 · 352 dpi". */
    fun describe(): String? {
        val s = ShizukuBridge.exec("wm size")
        val d = ShizukuBridge.exec("wm density")
        val size = parseSize(s, "Override") ?: parseSize(s, "Physical") ?: return null
        val dpi = parseDpi(d, "Override") ?: parseDpi(d, "Physical") ?: return null
        return "${size.first}x${size.second} · $dpi dpi"
    }

    private fun even(v: Float): Int = (Math.round(v) / 2) * 2

    fun scaled(n: Info, pct: Int): Info {
        val f = pct / 100f
        return Info(even(n.w * f), even(n.h * f), Math.round(n.dpi * f))
    }

    // ---------- perintah ----------

    private fun run(cmd: String): Boolean =
        ShizukuBridge.exec("$cmd 2>&1; echo \"RC=\$?\"").trim().endsWith("RC=0")

    private fun fail() = tr("Gagal mengubah resolusi layar.", "Could not change the screen resolution.")

    private fun commands(pct: Int, n: Info?): String? =
        if (pct <= 0 || pct >= 100) "wm size reset; wm density reset"
        else n?.let { scaled(it, pct) }?.let { "wm size ${it.w}x${it.h}; wm density ${it.dpi}" }

    /** pct 0 atau 100 = kembali ke asli. Mengembalikan null kalau berhasil, selain itu pesan error. */
    private fun set(pct: Int): String? {
        if (!ShizukuBridge.isBound) return tr("Shizuku belum aktif.", "Shizuku is not active.")
        if (pct <= 0 || pct >= 100) {
            val a = run("wm size reset")
            val b = run("wm density reset")
            return if (a && b) null else fail()
        }
        val n = native() ?: return fail()
        val s = scaled(n, pct)
        val a = run("wm size ${s.w}x${s.h}")
        val b = run("wm density ${s.dpi}")
        return if (a && b) null else fail()
    }

    // ---------- global (dengan konfirmasi) ----------

    fun pendingUntil(c: Context): Long = sp(c).getLong("p_until", 0L)

    /** Pasang resolusi, lalu tunggu konfirmasi [confirmGlobal]. Tanpa konfirmasi, kembali sendiri. */
    fun beginGlobal(c: Context, pct: Int): String? {
        val prev = globalPct(c)
        val n = native()
        set(pct)?.let { return it }
        // Cadangan di sisi shell, kalau app sempat mati sebelum sempat mengembalikan.
        val revert = commands(prev, n)
        if (revert != null) ShizukuBridge.exec(
            "rm -f $OK_FILE; (nohup sh -c 'sleep 22; [ -e $OK_FILE ] || { $revert; }; rm -f $OK_FILE' >/dev/null 2>&1 </dev/null &)"
        )
        val until = System.currentTimeMillis() + CONFIRM_MS
        sp(c).edit().putInt("p_prev", prev).putInt("p_new", pct).putLong("p_until", until).commit()
        pending.value = until
        return null
    }

    fun confirmGlobal(c: Context) {
        ShizukuBridge.exec("touch $OK_FILE")
        val e = sp(c).edit()
        val pct = sp(c).getInt("p_new", 0)
        if (pct <= 0) e.remove("global") else e.putInt("global", pct)
        e.remove("p_prev").remove("p_new").remove("p_until").commit()
        pending.value = 0L
    }

    fun revertGlobal(c: Context) {
        val prev = sp(c).getInt("p_prev", globalPct(c))
        set(prev)
        sp(c).edit().remove("p_prev").remove("p_new").remove("p_until").commit()
        pending.value = 0L
    }

    /** Kembali ke resolusi asli. Tanpa konfirmasi karena aman. */
    fun resetGlobal(c: Context): String? {
        val err = set(0)
        if (err == null) sp(c).edit().remove("global").commit()
        return err
    }

    // ---------- per game ----------

    @Volatile private var gameApplied = 0
    private var failedAt = 0L

    /** Panggil dari background thread. [want] = persen untuk game yang di depan, 0 kalau tidak ada. */
    @Synchronized
    fun updateGame(c: Context, want: Int): Boolean {
        if (want <= 0) { restoreGame(c); return false }
        if (gameApplied == want) return true
        val now = SystemClock.elapsedRealtime()
        if (failedAt != 0L && now - failedAt < 10_000) return false
        // Tandai dulu, supaya tetap dikembalikan kalau app mati di tengah jalan.
        sp(c).edit().putBoolean("game_active", true).commit()
        if (set(want) == null) {
            gameApplied = want
            failedAt = 0L
            return true
        }
        failedAt = now
        restoreGame(c)
        return false
    }

    /** Kembalikan ke resolusi global (atau asli) kalau resolusi game sempat dipasang. */
    @Synchronized
    fun restoreGame(c: Context) {
        if (gameApplied == 0 && !sp(c).getBoolean("game_active", false)) return
        if (set(globalPct(c)) == null) {
            gameApplied = 0
            sp(c).edit().remove("game_active").apply()
        }
    }
}
