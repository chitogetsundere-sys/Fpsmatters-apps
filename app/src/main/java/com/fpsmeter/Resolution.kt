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
 * Pilihannya berupa standar resolusi (QHD+, FHD+, HD+, qHD, SD) berdasarkan lebar layar;
 * tinggi mengikuti aspect ratio asli HP supaya tampilan tidak berantakan.
 */
object Resolution {
    const val CONFIRM_MS = 15_000L

    class Info(val w: Int, val h: Int, val dpi: Int)

    class Preset(val width: Int, val name: String)

    /** Lebar layar (mode potret) dan namanya. */
    private val steps = listOf(1440 to "QHD+", 1080 to "FHD+", 900 to "900p", 720 to "HD+", 540 to "qHD", 480 to "SD")

    /** Pilihan yang lebih kecil dari resolusi asli HP ini. */
    fun presets(n: Info?): List<Preset> =
        if (n == null) emptyList() else steps.filter { it.first < n.w }.map { Preset(it.first, it.second) }

    /** Nama untuk ditampilkan, misal "HD+ 720". 0 = default. */
    fun nameOf(width: Int): String =
        steps.firstOrNull { it.first == width }?.let { "${it.second} ${it.first}" } ?: "${width}p"

    /** Waktu (ms epoch) batas konfirmasi resolusi global; 0 kalau tidak ada yang menunggu. */
    val pending = MutableStateFlow(0L)

    private const val OK_FILE = "/data/local/tmp/fpsm_res_ok"

    private fun sp(c: Context) = c.getSharedPreferences("fps_res", Context.MODE_PRIVATE)

    /** Lebar layar yang dipilih untuk game ini; 0 = tidak diubah. */
    fun gameWidth(c: Context, pkg: String): Int = sp(c).getInt("gw_$pkg", 0)

    fun setGameWidth(c: Context, pkg: String, width: Int) {
        val e = sp(c).edit()
        if (width <= 0) e.remove("gw_$pkg") else e.putInt("gw_$pkg", width)
        e.apply()
    }

    /** Lebar layar global yang sedang dipakai; 0 = default. */
    fun globalWidth(c: Context): Int = sp(c).getInt("gl_w", 0)

    /** Resolusi asli, disimpan supaya pilihan bisa ditampilkan tanpa Shizuku. */
    fun cachedNative(c: Context): Info? {
        val p = sp(c)
        val w = p.getInt("nat_w", 0)
        return if (w > 0) Info(w, p.getInt("nat_h", 0), p.getInt("nat_d", 0)) else null
    }

    /** Baca dari layar lalu simpan. Panggil dari background thread. */
    fun refreshNative(c: Context): Info? {
        val n = native() ?: return null
        sp(c).edit().putInt("nat_w", n.w).putInt("nat_h", n.h).putInt("nat_d", n.dpi).apply()
        return n
    }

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

    /** Lebar [width], tinggi mengikuti aspect ratio asli, density ikut diperkecil. */
    fun scaled(n: Info, width: Int): Info {
        val f = width.toFloat() / n.w
        return Info(even(width.toFloat()), even(n.h * f), Math.round(n.dpi * f))
    }

    // ---------- perintah ----------

    private fun run(cmd: String): Boolean =
        ShizukuBridge.exec("$cmd 2>&1; echo \"RC=\$?\"").trim().endsWith("RC=0")

    private fun fail() = tr("Gagal mengubah resolusi layar.", "Could not change the screen resolution.")

    private fun commands(width: Int, n: Info?): String? =
        if (width <= 0 || (n != null && width >= n.w)) "wm size reset; wm density reset"
        else n?.let { scaled(it, width) }?.let { "wm size ${it.w}x${it.h}; wm density ${it.dpi}" }

    /** width 0 (atau tidak lebih kecil dari asli) = kembali ke asli. Mengembalikan null kalau berhasil, selain itu pesan error. */
    private fun set(width: Int): String? {
        if (!ShizukuBridge.isBound) return tr("Shizuku belum aktif.", "Shizuku is not active.")
        val n = if (width > 0) native() ?: return fail() else null
        if (width <= 0 || n == null || width >= n.w) {
            val a = run("wm size reset")
            val b = run("wm density reset")
            return if (a && b) null else fail()
        }
        val s = scaled(n, width)
        val a = run("wm size ${s.w}x${s.h}")
        val b = run("wm density ${s.dpi}")
        return if (a && b) null else fail()
    }

    // ---------- global (dengan konfirmasi) ----------

    fun pendingUntil(c: Context): Long = sp(c).getLong("p_until", 0L)

    /** Pasang resolusi, lalu tunggu konfirmasi [confirmGlobal]. Tanpa konfirmasi, kembali sendiri. */
    fun beginGlobal(c: Context, width: Int): String? {
        val prev = globalWidth(c)
        val n = native()
        set(width)?.let { return it }
        // Cadangan di sisi shell, kalau app sempat mati sebelum sempat mengembalikan.
        val revert = commands(prev, n)
        if (revert != null) ShizukuBridge.exec(
            "rm -f $OK_FILE; (nohup sh -c 'sleep 22; [ -e $OK_FILE ] || { $revert; }; rm -f $OK_FILE' >/dev/null 2>&1 </dev/null &)"
        )
        val until = System.currentTimeMillis() + CONFIRM_MS
        sp(c).edit().putInt("p_prev", prev).putInt("p_new", width).putLong("p_until", until).commit()
        pending.value = until
        return null
    }

    fun confirmGlobal(c: Context) {
        ShizukuBridge.exec("touch $OK_FILE")
        val e = sp(c).edit()
        val width = sp(c).getInt("p_new", 0)
        if (width <= 0) e.remove("gl_w") else e.putInt("gl_w", width)
        e.remove("p_prev").remove("p_new").remove("p_until").commit()
        pending.value = 0L
    }

    fun revertGlobal(c: Context) {
        val prev = sp(c).getInt("p_prev", globalWidth(c))
        set(prev)
        sp(c).edit().remove("p_prev").remove("p_new").remove("p_until").commit()
        pending.value = 0L
    }

    /** Kembali ke resolusi asli. Tanpa konfirmasi karena aman. */
    fun resetGlobal(c: Context): String? {
        val err = set(0)
        if (err == null) sp(c).edit().remove("gl_w").commit()
        return err
    }

    // ---------- per game ----------

    @Volatile private var gameApplied = 0 // lebar yang sedang dipasang untuk game
    private var failedAt = 0L

    /** Panggil dari background thread. [want] = lebar untuk game yang di depan, 0 kalau tidak ada. */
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
        if (set(globalWidth(c)) == null) {
            gameApplied = 0
            sp(c).edit().remove("game_active").apply()
        }
    }
}
