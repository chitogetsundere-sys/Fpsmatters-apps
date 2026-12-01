package com.fpsmeter

/** Memisahkan gameplay dari loading, lalu menghitung statistik. Murni Kotlin. */
object Gameplay {
    private const val PLAY_FPS = 20f       // dianggap sudah main
    private const val START_MS = 20_000L   // harus stabil selama ini
    private const val LOAD_FPS = 10f       // di bawah ini ...
    private const val LOAD_MS = 2_500L     // ... selama ini = loading
    private const val MARGIN_MS = 2_000L   // buang juga transisinya

    class Summary(
        val avg: Float, val low1: Float, val min: Float, val max: Float,
        val stutter: Int, val playMs: Long
    )

    /** true = sampel dihitung sebagai gameplay. */
    fun mask(t: LongArray, fps: FloatArray): BooleanArray {
        val n = fps.size
        val keep = BooleanArray(n) { true }
        if (n == 0) return keep

        // 1. Buang semua sebelum gameplay stabil pertama.
        var start = 0
        var i = 0
        while (i < n) {
            if (fps[i] < PLAY_FPS) { i++; continue }
            var j = i
            while (j + 1 < n && fps[j + 1] >= PLAY_FPS) j++
            if (t[j] - t[i] >= START_MS) { start = i; break }
            i = j + 1
        }
        for (k in 0 until start) keep[k] = false

        // 2. Buang loading di tengah. Drop singkat tetap dihitung.
        i = start
        while (i < n) {
            if (fps[i] >= LOAD_FPS) { i++; continue }
            var j = i
            while (j + 1 < n && fps[j + 1] < LOAD_FPS) j++
            if (t[j] - t[i] >= LOAD_MS) {
                for (k in start until n) {
                    if (t[k] >= t[i] - MARGIN_MS && t[k] <= t[j] + MARGIN_MS) keep[k] = false
                }
            }
            i = j + 1
        }

        // 3. Buang ekor saat keluar dari game.
        var e = n - 1
        while (e >= 0 && fps[e] < PLAY_FPS) { keep[e] = false; e-- }

        // Kalau tidak ada yang tersisa, pakai semua sampel yang ada frame-nya.
        if (keep.none { it }) for (k in 0 until n) keep[k] = fps[k] > 0f
        return keep
    }

    /** frames = frame time per sampel (rekaman baru). Tanpa itu, 1% low dan stutter tidak tersedia. */
    fun summarize(t: LongArray, fps: FloatArray, keep: BooleanArray, frames: List<FloatArray>?): Summary {
        val used = ArrayList<Float>()
        val deltas = ArrayList<Float>()
        var playMs = 0L
        for (i in fps.indices) {
            if (!keep[i]) continue
            used.add(fps[i])
            frames?.get(i)?.forEach { deltas.add(it) }
            if (i > 0) playMs += (t[i] - t[i - 1]).coerceIn(0L, 1500L)
        }
        var avg = if (used.isEmpty()) 0f else used.sum() / used.size
        var low1 = Float.NaN
        var stutter = -1
        if (deltas.isNotEmpty()) {
            val d = deltas.sorted()
            avg = d.size * 1000f / d.sum()
            val worst = d.takeLast(maxOf(1, d.size / 100))
            low1 = 1000f / (worst.sum() / worst.size)
            val median = d[d.size / 2]
            stutter = d.count { it > median * 2 }
        }
        val nonZero = used.filter { it > 0f }
        return Summary(avg, low1, nonZero.minOrNull() ?: 0f, nonZero.maxOrNull() ?: 0f, stutter, playMs)
    }
}
