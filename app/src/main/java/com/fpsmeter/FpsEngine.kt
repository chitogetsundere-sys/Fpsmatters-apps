package com.fpsmeter

import kotlin.math.roundToInt

/** Isi `--latency`: baris pertama periode refresh layar, sisanya timestamp present (ns). */
class Latency(val hz: Int, val frames: LongArray)

/** Semua lewat `dumpsys` (shell via Shizuku). */
object FpsEngine {
    private val fgRegex = Regex("""u\d+ ([\w.]+)/""")

    fun foregroundPackage(): String? {
        val out = ShizukuBridge.exec("dumpsys activity activities | grep -m1 'ResumedActivity'")
        return fgRegex.find(out)?.groupValues?.get(1)
    }

    /** Semua layer yang namanya memuat nama paket (bukan awalan paket lain), SurfaceView lebih dulu. */
    fun layerCandidates(pkg: String, list: String = ShizukuBridge.exec("dumpsys SurfaceFlinger --list")): List<String> {
        val re = Regex(Regex.escape(pkg) + "(?![\\w.])")
        return list.lines().map { it.trim() }
            .filter { re.containsMatchIn(it) && !it.startsWith("Background") && !it.startsWith("Bounds for") }
            .sortedByDescending { it.startsWith("SurfaceView") }
    }

    /** Layer SurfaceFlinger milik game; pilih yang paling baru menampilkan frame. */
    fun pickLayer(pkg: String): String? =
        layerCandidates(pkg).take(10).maxByOrNull { readFrames(it).maxOrNull() ?: 0L }

    /** Refresh rate layar + timestamp present dari ~127 frame terakhir. */
    fun read(layer: String): Latency =
        parseLatency(ShizukuBridge.exec("dumpsys SurfaceFlinger --latency '$layer'"))

    fun readFrames(layer: String): LongArray = read(layer).frames

    fun parseLatency(out: String): Latency {
        val period = out.lineSequence().firstOrNull()?.trim()?.toLongOrNull() ?: 0L
        val hz = if (period > 0) (1e9 / period).roundToInt() else 0
        // Kolom: 0 = diminta tampil, 1 = benar-benar tampil, 2 = frame siap.
        // Sebagian game tidak mengisi kolom 1, jadi kolom lain dipakai sebagai cadangan.
        val cols = Array(3) { ArrayList<Long>() }
        for (line in out.lineSequence().drop(1)) {
            val p = line.trim().split(Regex("\\s+"))
            if (p.size < 3) continue
            for (c in 0..2) {
                val t = p[c].toLongOrNull() ?: continue
                if (t > 0 && t != Long.MAX_VALUE) cols[c].add(t)
            }
        }
        val res = listOf(1, 2, 0).map { cols[it] }.firstOrNull { it.size >= 2 } ?: cols[1]
        return Latency(if (hz in 20..260) hz else 0, res.toLongArray())
    }
}

class FpsTracker {
    class Result(val fps: Float, val deltas: List<Float>)

    private var last = 0L
    private val win = ArrayDeque<Long>()

    fun reset() { last = 0L; win.clear() }

    fun feed(ts: LongArray): Result {
        val fresh = ts.filter { it > last }.sorted()
        val d = ArrayList<Float>()
        var prev = last
        for (t in fresh) {
            if (prev > 0) {
                val ms = (t - prev) / 1e6f
                if (ms > 0.1f && ms <= 1000f) d.add(ms)
            }
            prev = t
        }
        if (fresh.isNotEmpty()) last = fresh.last()
        win.addAll(fresh)
        val cut = System.nanoTime() - 1_000_000_000L
        while (win.isNotEmpty() && win.first() < cut) win.removeFirst()
        return Result(win.size.toFloat(), d)
    }
}
