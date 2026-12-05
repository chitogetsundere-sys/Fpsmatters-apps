package com.fpsmeter

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Diagnostik FPS: kumpulkan data SurfaceFlinger saat game berjalan supaya penyebab FPS terbaca 0
 * bisa dicari. Hasilnya file teks di Download/FpsMeter.
 */
object Diagnostics {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Pesan status untuk ditampilkan di UI; kosong = tidak ada yang berjalan. */
    val status = MutableStateFlow("")
    @Volatile private var busy = false

    /** Hitung mundur supaya sempat membuka game, lalu kumpulkan data. */
    fun start(ctx: Context, seconds: Int = 15) {
        if (busy) return
        busy = true
        val app = ctx.applicationContext
        scope.launch {
            try {
                for (s in seconds downTo 1) {
                    status.value = tr("Buka game sekarang. Diagnostik jalan dalam $s dtk…", "Open the game now. Diagnostics run in $s s…")
                    delay(1000)
                }
                status.value = tr("Mengumpulkan data…", "Collecting data…")
                val text = collect(app)
                val name = save(app, text)
                status.value = if (name != null) tr("Tersimpan: Download/FpsMeter/$name", "Saved: Download/FpsMeter/$name")
                else tr("Gagal menyimpan file diagnostik.", "Could not save the diagnostics file.")
            } catch (e: Exception) {
                status.value = tr("Diagnostik gagal: ", "Diagnostics failed: ") + (e.message ?: "")
            } finally {
                busy = false
            }
        }
    }

    private fun sh(cmd: String, maxLines: Int = 200): String =
        ShizukuBridge.exec(cmd).lines().take(maxLines).joinToString("\n").trim()

    private fun ignored(name: String): Boolean =
        name.startsWith("Background") || name.startsWith("Bounds for") || name.isBlank()

    fun collect(ctx: Context): String {
        val b = StringBuilder()
        fun h(t: String) { b.append("\n=== ").append(t).append(" ===\n") }

        val fg = FpsEngine.foregroundPackage()
        val pkg = fg ?: Monitor.pkg.value
        b.append("Fpsmatters diagnostics ").append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())).append('\n')
        b.append("app=").append(appVersion(ctx)).append("  android=").append(Build.VERSION.SDK_INT)
            .append("  device=").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
        b.append("foreground=").append(fg).append("  monitorPkg=").append(Monitor.pkg.value).append('\n')

        h("ResumedActivity")
        b.append(sh("dumpsys activity activities | grep -E 'ResumedActivity|topResumedActivity|mFocusedApp'", 10)).append('\n')
        h("window focus")
        b.append(sh("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp|mFocusedWindow'", 10)).append('\n')

        val list = ShizukuBridge.exec("dumpsys SurfaceFlinger --list")
        h("SurfaceFlinger --list")
        b.append(list.lines().take(300).joinToString("\n")).append('\n')

        if (pkg != null) {
            h("layers matching $pkg")
            val c = FpsEngine.layerCandidates(pkg, list)
            if (c.isEmpty()) b.append("(none)\n")
            c.take(8).forEach { l ->
                val raw = ShizukuBridge.exec("dumpsys SurfaceFlinger --latency '$l'")
                b.append("--- ").append(l).append('\n')
                b.append(raw.lines().take(14).joinToString("\n")).append('\n')
                val r = FpsEngine.parseLatency(raw)
                b.append("parsed: hz=").append(r.hz).append(" frames=").append(r.frames.size).append('\n')
            }
            h("gfxinfo $pkg")
            b.append(sh("dumpsys gfxinfo $pkg | head -25", 25)).append('\n')
            h("processes $pkg")
            b.append(sh("ps -A -o PID,NAME | grep '$pkg'", 20)).append('\n')
        }

        // Layer yang benar-benar aktif menggambar, walau namanya tidak memuat nama paket.
        h("active layers (valid frame timestamps)")
        list.lines().map { it.trim() }.filter { !ignored(it) }.take(60).forEach { l ->
            val r = FpsEngine.parseLatency(ShizukuBridge.exec("dumpsys SurfaceFlinger --latency '$l'"))
            if (r.frames.size >= 2) b.append(r.frames.size).append(" frames  ").append(l).append('\n')
        }
        return b.toString()
    }

    /** Nama file kalau berhasil. */
    fun save(ctx: Context, text: String): String? = try {
        val name = "fpsm_diag_${System.currentTimeMillis()}.txt"
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/FpsMeter")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
        ctx.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
        name
    } catch (e: Exception) { null }
}
