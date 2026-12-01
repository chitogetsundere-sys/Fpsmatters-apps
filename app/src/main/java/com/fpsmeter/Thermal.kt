package com.fpsmeter

import android.content.Context
import android.os.SystemClock

/**
 * Menimpa status panas yang dilaporkan Android (berlaku untuk seluruh sistem).
 * Hanya diaktifkan selama game terpilih ada di depan, lalu direset.
 * Pembatasan panas dari kernel / pabrikan tetap berjalan.
 */
object Thermal {
    const val CUTOFF = 43f              // suhu baterai: matikan tweak
    private const val RESUME = 40f      // boleh aktif lagi setelah turun ke sini

    enum class State { OFF, ACTIVE, TOO_HOT, FAILED }

    private var confirmed = false
    private var hot = false
    private var failedAt = 0L

    private fun sp(c: Context) = c.getSharedPreferences("fps_tweak", Context.MODE_PRIVATE)

    fun enabled(c: Context, pkg: String): Boolean = sp(c).getBoolean("thermal_$pkg", false)

    fun setEnabled(c: Context, pkg: String, on: Boolean) {
        sp(c).edit().putBoolean("thermal_$pkg", on).apply()
    }

    /** Panggil dari background thread. */
    @Synchronized
    fun update(c: Context, wanted: Boolean, temp: Float): State {
        if (!wanted) { restore(c); return State.OFF }
        if (temp >= CUTOFF) hot = true else if (temp <= RESUME) hot = false
        if (hot) { restore(c); return State.TOO_HOT }
        // Suhu tidak terbaca = jangan diaktifkan.
        if (temp.isNaN()) { restore(c); return State.FAILED }
        if (confirmed) return State.ACTIVE
        val now = SystemClock.elapsedRealtime()
        if (failedAt != 0L && now - failedAt < 10_000) return State.FAILED
        // Tandai dulu, supaya tetap direset kalau app mati di tengah jalan.
        sp(c).edit().putBoolean("thermal_active", true).commit()
        if (command("cmd thermalservice override-status 0")) {
            confirmed = true
            failedAt = 0L
            return State.ACTIVE
        }
        failedAt = now
        restore(c)
        return State.FAILED
    }

    /** Kembalikan ke normal kalau pernah ditimpa. Panggil dari background thread. */
    @Synchronized
    fun restore(c: Context) {
        if (!confirmed && !sp(c).getBoolean("thermal_active", false)) return
        if (command("cmd thermalservice reset")) {
            confirmed = false
            sp(c).edit().putBoolean("thermal_active", false).apply()
        }
    }

    private fun command(cmd: String): Boolean =
        ShizukuBridge.exec("$cmd 2>&1; echo \"RC=\$?\"").trim().endsWith("RC=0")
}
