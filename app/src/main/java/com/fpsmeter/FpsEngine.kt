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

    /** Layer SurfaceFlinger milik game; pilih yang paling baru menampilkan frame. */
    fun pickLayer(pkg: String): String? {
        val cands = ShizukuBridge.exec("dumpsys SurfaceFlinger --list")
            .lines().map { it.trim() }
            .filter { it.contains("$pkg/") && !it.startsWith("Background") }
            .sortedByDescending { it.startsWith("SurfaceView") }
            .take(4)
        return cands.maxByOrNull { readFrames(it).maxOrNull() ?: 0L }
    }

    /** Refresh rate layar + timestamp present dari ~127 frame terakhir. */
    fun read(layer: String): Latency =
        parseLatency(ShizukuBridge.exec("dumpsys SurfaceFlinger --latency '$layer'"))

    fun readFrames(layer: String): LongArray = read(layer).frames

    fun parseLatency(out: String): Latency {
        val period = out.lineSequence().firstOrNull()?.trim()?.toLongOrNull() ?: 0L
        val hz = if (period > 0) (1e9 / period).roundToInt() else 0
        val res = ArrayList<Long>()
        for (line in out.lineSequence().drop(1)) {
            val p = line.trim().split(Regex("\\s+"))
            if (p.size < 3) continue
            val t = p[1].toLongOrNull() ?: continue
            if (t > 0 && t != Long.MAX_VALUE) res.add(t)
        }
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
