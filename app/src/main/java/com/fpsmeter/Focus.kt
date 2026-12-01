package com.fpsmeter

import android.content.Context

/**
 * Mode Fokus: force stop aplikasi pihak ketiga yang sedang berjalan saat game dibuka.
 * Aplikasi sistem tidak pernah ditutup paksa. Hanya app yang punya ikon di launcher yang jadi sasaran,
 * jadi semuanya bisa dilihat dan dikecualikan lewat daftar.
 */
object Focus {
    private const val SHIZUKU = "moe.shizuku.privileged.api"
    private val packageName = Regex("""[A-Za-z]\w*(?:\.\w+)+""")

    private fun sp(c: Context) = c.getSharedPreferences("fps_focus", Context.MODE_PRIVATE)

    fun enabled(c: Context, pkg: String): Boolean = sp(c).getBoolean("on_$pkg", false)

    fun setEnabled(c: Context, pkg: String, on: Boolean) {
        sp(c).edit().putBoolean("on_$pkg", on).apply()
    }

    /** Pengecualian pilihan pengguna, berlaku untuk semua game. */
    fun allowed(c: Context): Set<String> =
        sp(c).getStringSet("allow", emptySet())?.toSet() ?: emptySet()

    fun toggleAllowed(c: Context, pkg: String) {
        val s = allowed(c).toMutableSet()
        if (!s.add(pkg)) s.remove(pkg)
        sp(c).edit().putStringSet("allow", s).apply()
    }

    /** Selalu dibiarkan hidup, di luar daftar pengguna. */
    fun alwaysKept(own: String): Set<String> = setOf(own, SHIZUKU)

    /** Semua nama paket yang disebut di output perintah. Kelebihan melindungi tidak masalah. */
    fun packagesIn(out: String): Set<String> = packageName.findAll(out).map { it.value }.toSet()

    /**
     * @param ps output `ps -A -o NAME`
     * @param third output `pm list packages -3`
     */
    fun targets(ps: String, third: String, launcher: Set<String>, keep: Set<String>): List<String> {
        val running = ps.lineSequence().map { it.trim().substringBefore(':') }.toSet()
        return third.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("package:") }
            .map { it.removePrefix("package:") }
            .filter { it.matches(packageName) && it in running && it in launcher && it !in keep }
            .sorted()
            .toList()
    }

    /** Launcher, keyboard, aksesibilitas, SMS/telepon, wallpaper, VPN. null = tidak terbaca. */
    private fun systemRoles(): Set<String>? {
        val keyboard = ShizukuBridge.exec("settings get secure default_input_method")
        val home = ShizukuBridge.exec(
            "cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME"
        )
        // Tanpa dua data ini lebih aman tidak menutup apa pun.
        if (packagesIn(keyboard).isEmpty() || packagesIn(home).isEmpty()) return null
        val rest = listOf(
            "enabled_input_methods", "enabled_accessibility_services",
            "sms_default_application", "dialer_default_application", "always_on_vpn_app"
        ).joinToString("; ") { "settings get secure $it" }
        val other = ShizukuBridge.exec("$rest; dumpsys wallpaper | grep 'mWallpaperComponent'")
        return packagesIn("$keyboard\n$home\n$other")
    }

    /** Panggil dari background thread. Jumlah app yang ditutup, atau -1 kalau gagal. */
    fun run(c: Context, game: String): Int {
        if (!ShizukuBridge.isBound) return -1
        val third = ShizukuBridge.exec("pm list packages -3")
        val ps = ShizukuBridge.exec("ps -A -o NAME")
        if (!third.contains("package:") || ps.isBlank()) return -1
        val roles = systemRoles() ?: return -1
        val launcher = runCatching { loadApps(c).map { it.pkg }.toSet() }.getOrNull() ?: return -1
        val keep = alwaysKept(c.packageName) + game + allowed(c) + roles
        val list = targets(ps, third, launcher, keep)
        if (list.isNotEmpty()) {
            ShizukuBridge.exec(list.joinToString("; ") { "am force-stop $it" })
        }
        // sisa proses cache (termasuk app sistem) dibersihkan dengan cara biasa
        ShizukuBridge.exec("am kill-all")
        return list.size
    }
}
