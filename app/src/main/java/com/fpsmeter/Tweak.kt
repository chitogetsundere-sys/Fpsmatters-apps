package com.fpsmeter

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/** Game Mode + downscale resolusi lewat shell Shizuku (Android 12+). */
object Tweak {
    val scales = listOf("off", "0.9", "0.8", "0.7", "0.6", "0.5", "0.4", "0.35", "0.3")

    val supported: Boolean get() = Build.VERSION.SDK_INT >= 31

    private fun sp(c: Context) = c.getSharedPreferences("fps_tweak", Context.MODE_PRIVATE)

    fun scale(c: Context, pkg: String): String = sp(c).getString("scale_$pkg", "off") ?: "off"
    fun performance(c: Context, pkg: String): Boolean = sp(c).getBoolean("perf_$pkg", false)
    fun applied(c: Context, pkg: String): Boolean = sp(c).contains("orig_$pkg")

    /** Label tweak yang disimpan app ini, dicatat di rekaman. */
    fun label(c: Context, pkg: String): String =
        base(c, pkg) + (if (Thermal.enabled(c, pkg)) "+th" else "") +
            (if (Focus.enabled(c, pkg)) "+focus" else "") +
            (Resolution.gameWidth(c, pkg).let { if (it > 0) "+res$it" else "" }) +
            (Resolution.globalWidth(c).let { if (it > 0) "+gres$it" else "" })

    private fun base(c: Context, pkg: String): String = when {
        !applied(c, pkg) -> "off"
        scale(c, pkg) != "off" -> scale(c, pkg)
        performance(c, pkg) -> "perf"
        else -> "off"
    }

    private fun freeRam(c: Context): String {
        val info = ActivityManager.MemoryInfo()
        c.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        return fmt1(info.availMem / 1073741824f) + " GB"
    }

    /** Tutup proses latar belakang. Panggil dari background thread. */
    fun cleanRam(c: Context): Pair<Boolean, String> {
        if (!ShizukuBridge.isBound) return false to tr("Shizuku belum aktif.", "Shizuku is not active.")
        val before = freeRam(c)
        val out = shell("am kill-all")
        if (!out.ok) return false to fail(out.text)
        Thread.sleep(1000)
        return true to tr("RAM tersedia: ", "Free RAM: ") + "$before → ${freeRam(c)}"
    }

    private class Out(val ok: Boolean, val text: String)

    private fun shell(cmd: String): Out {
        val raw = ShizukuBridge.exec("$cmd 2>&1; echo \"RC=\$?\"").trim()
        val code = raw.substringAfterLast("RC=", "")
        return Out(code == "0", raw.substringBeforeLast("RC=").trim())
    }

    private fun readOverlay(pkg: String): Out = shell("device_config get game_overlay $pkg")

    private fun writeOverlay(pkg: String, value: String): Out =
        if (value.isEmpty() || value == "null") shell("device_config delete game_overlay $pkg")
        else shell("device_config put game_overlay $pkg '${value.replace("'", "")}'")

    /**
     * Android menolak "standard" untuk game yang tidak punya mode Performance / Battery.
     * Game seperti itu memang sudah berjalan standar, jadi penolakan itu bukan kegagalan.
     */
    private fun standardMode(pkg: String): Out {
        val out = shell("cmd game mode standard $pkg")
        return if (!out.ok && out.text.contains("standard not supported", ignoreCase = true)) Out(true, "")
        else out
    }

    /** Buang semua downscaleFactor dari konfigurasi (format: "mode=2,downscaleFactor=0.5:mode=3,..."). */
    private fun clean(v: String): String {
        if (v.isEmpty() || v == "null") return v
        return v.split(':').map { g ->
            g.split(',').filter { !it.trim().startsWith("downscaleFactor") }.joinToString(",")
        }.filter { it.isNotBlank() }.joinToString(":")
    }

    /** Pastikan tidak ada sisa downscale: hapus override game dan verifikasi hasilnya. */
    private fun purgeDownscale(pkg: String, base: String) {
        val target = clean(base)
        writeOverlay(pkg, target)
        shell("cmd game reset $pkg")
        if (readOverlay(pkg).text.contains("downscaleFactor")) writeOverlay(pkg, "null")
    }

    /** Panggil dari background thread. Hasilnya pesan untuk ditampilkan. */
    fun apply(c: Context, pkg: String, scale: String, performance: Boolean): String {
        if (!ShizukuBridge.isBound) return tr("Shizuku belum aktif.", "Shizuku is not active.")

        // Simpan konfigurasi asli (bawaan HP) sekali saja, untuk Reset.
        val original = sp(c).getString("orig_$pkg", null) ?: run {
            val cur = readOverlay(pkg)
            if (!cur.ok) return fail(cur.text)
            sp(c).edit().putString("orig_$pkg", cur.text).apply()
            cur.text
        }

        // Downscale hanya berlaku di mode Performance/Battery, jadi pakai Performance.
        val usePerf = performance || scale != "off"

        // Kembali ke standard harus dilakukan selagi mode lain masih tersedia.
        if (!usePerf) {
            val back = standardMode(pkg)
            if (!back.ok) return fail(back.text)
        }

        val noOriginal = original.isEmpty() || original == "null"
        val overlay = when {
            scale != "off" -> writeOverlay(pkg, "mode=2,downscaleFactor=$scale")
            // game tanpa konfigurasi bawaan perlu didaftarkan dulu supaya Performance bisa dipilih
            usePerf && noOriginal -> writeOverlay(pkg, "mode=2")
            else -> writeOverlay(pkg, clean(original))
        }
        if (!overlay.ok) return fail(overlay.text)
        if (!usePerf) purgeDownscale(pkg, original)

        if (scale != "off" && !readOverlay(pkg).text.contains("downscaleFactor=$scale")) {
            return fail(tr("Nilai downscale tidak tersimpan.", "Downscale value was not saved."))
        }

        val mode = if (usePerf) shell("cmd game mode performance $pkg") else Out(true, "")
        if (!mode.ok) return fail(mode.text)

        shell("am force-stop $pkg")
        sp(c).edit().putString("scale_$pkg", scale).putBoolean("perf_$pkg", usePerf).apply()

        val done = tr(
            "Perintah terkirim. Game ditutup, buka lagi lalu cek hasilnya.",
            "Command sent. The game was closed; reopen it and check the result."
        )
        return if (mode.text.isEmpty()) done else "$done\n${mode.text}"
    }

    fun reset(c: Context, pkg: String): String {
        val hadThermal = Thermal.enabled(c, pkg)
        val hadFocus = Focus.enabled(c, pkg)
        val hadRes = Resolution.gameWidth(c, pkg) > 0
        Focus.setEnabled(c, pkg, false)
        Resolution.setGameWidth(c, pkg, 0)
        Thermal.setEnabled(c, pkg, false)
        if (!ShizukuBridge.isBound) return tr("Shizuku belum aktif.", "Shizuku is not active.")
        if (!Monitor.running.value) { Thermal.restore(c); Resolution.restoreGame(c) }
        val original = sp(c).getString("orig_$pkg", null)
            ?: return if (hadThermal || hadFocus || hadRes) tr("Sudah dikembalikan.", "Restored.")
            else tr("Belum ada tweak untuk direset.", "No tweak to reset.")
        val mode = standardMode(pkg)
        if (!mode.ok) return fail(mode.text)
        val overlay = writeOverlay(pkg, clean(original))
        if (!overlay.ok) return fail(overlay.text)
        purgeDownscale(pkg, original)
        shell("am force-stop $pkg")
        sp(c).edit().remove("orig_$pkg").remove("scale_$pkg").remove("perf_$pkg").apply()
        return tr("Sudah dikembalikan.", "Restored.")
    }

    private fun fail(detail: String) = tr("Gagal: ", "Failed: ") + detail.take(300)
}
