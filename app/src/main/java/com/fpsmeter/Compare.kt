package com.fpsmeter

import kotlin.math.abs
import kotlin.math.max

/** Perbandingan beberapa rekaman. Murni Kotlin supaya bisa dites tanpa Android. */
object Compare {
    const val MAX = 5
    const val T1 = 45f
    const val T2 = 55f
    private const val LAG_MS = 100f

    class Input(
        val t: LongArray, val fps: FloatArray, val ft: FloatArray, val temps: FloatArray,
        val cpuBig: FloatArray, val cpuLittle: FloatArray, val cpuT: FloatArray, val hz: IntArray,
        val pkg: String
    )

    class Metrics(
        val n: Int, val playMs: Long,
        val avg: Float, val median: Float, val p5: Float, val p1: Float,
        val ge45: Float, val ge55: Float, val lt30: Float, val lag: Float,
        val tempStart: Float, val tempAvg: Float, val tempMax: Float,
        val cpuBig: Float, val cpuLittle: Float, val cpuTemp: Float,
        val hz: Int, val series: FloatArray
    )

    enum class Kind { GAME, DURATION, TEMP, HZ, SHORT }
    class Warning(val kind: Kind, val value: Float = 0f)

    class Result(val metrics: List<Metrics>, val warnings: List<Warning>, val trimmedMs: Long)

    /** Indeks sampel yang dihitung sebagai gameplay (tanpa loading). */
    private fun kept(i: Input): List<Int> {
        val m = Gameplay.mask(i.t, i.fps)
        return m.indices.filter { m[it] }
    }

    private fun avgOf(v: FloatArray, idx: List<Int>): Float {
        if (v.size < (idx.maxOrNull() ?: -1) + 1) return Float.NaN
        val x = idx.map { v[it] }.filter { !it.isNaN() }
        return if (x.isEmpty()) Float.NaN else x.sum() / x.size
    }

    private fun pct(count: Int, n: Int) = if (n == 0) 0f else 100f * count / n

    private fun metrics(i: Input, idx: List<Int>): Metrics {
        val f = idx.map { i.fps[it] }
        val s = f.sorted()
        val n = f.size
        var play = 0L
        for (k in idx) if (k > 0) play += (i.t[k] - i.t[k - 1]).coerceIn(0L, 1500L)
        val aligned = i.temps.size == i.t.size
        val tv = if (aligned) idx.map { i.temps[it] } else emptyList()
        val hz = i.hz.toList().groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: 0
        return Metrics(
            n, play,
            if (n == 0) 0f else f.sum() / n,
            if (n == 0) 0f else s[n / 2],
            if (n == 0) 0f else s[n * 5 / 100],
            if (n == 0) 0f else s[n / 100],
            pct(f.count { it >= T1 }, n), pct(f.count { it >= T2 }, n), pct(f.count { it < 30f }, n),
            pct(idx.count { i.ft[it] > LAG_MS }, n),
            tv.firstOrNull() ?: Float.NaN,
            if (tv.isEmpty()) Float.NaN else tv.sum() / tv.size,
            tv.maxOrNull() ?: Float.NaN,
            avgOf(i.cpuBig, idx), avgOf(i.cpuLittle, idx), avgOf(i.cpuT, idx),
            hz, f.toFloatArray()
        )
    }

    /** [equalize]: semua rekaman dipotong ke gameplay terpendek supaya adil. */
    fun run(inputs: List<Input>, equalize: Boolean): Result {
        val all = inputs.map { kept(it) }
        val minN = all.minOfOrNull { it.size } ?: 0
        val use = if (equalize) all.map { it.take(minN) } else all
        val ms = inputs.indices.map { metrics(inputs[it], use[it]) }

        val w = ArrayList<Warning>()
        if (inputs.map { it.pkg }.distinct().size > 1) w.add(Warning(Kind.GAME))
        val full = inputs.indices.map { metrics(inputs[it], all[it]).playMs }
        val longest = full.maxOrNull() ?: 0L
        val shortest = full.minOrNull() ?: 0L
        if (longest > 0 && (longest - shortest).toFloat() / longest > 0.2f) {
            w.add(Warning(Kind.DURATION, (longest - shortest) * 100f / longest))
        }
        val starts = ms.map { it.tempStart }.filter { !it.isNaN() }
        if (starts.size > 1 && starts.max() - starts.min() > 3f) w.add(Warning(Kind.TEMP, starts.max() - starts.min()))
        if (ms.map { it.hz }.filter { it > 0 }.distinct().size > 1) w.add(Warning(Kind.HZ))
        if (ms.any { it.playMs < 30_000L }) w.add(Warning(Kind.SHORT))

        val trimmed = if (equalize) (full.max() - ms.maxOf { it.playMs }).coerceAtLeast(0L) else 0L
        return Result(ms, w, trimmed)
    }

    /** +1 membaik, -1 memburuk, 0 tidak ada beda berarti. higherBetter null = netral. */
    fun verdict(base: Float, v: Float, higherBetter: Boolean?, absTol: Float, relTol: Float): Int {
        if (higherBetter == null || base.isNaN() || v.isNaN()) return 0
        val d = v - base
        if (abs(d) <= max(absTol, relTol * abs(base))) return 0
        return if ((d > 0) == higherBetter) 1 else -1
    }

    class Row(
        val id: String, val higherBetter: Boolean?, val absTol: Float, val relTol: Float,
        val unit: String, val get: (Metrics) -> Float
    )

    val rows: List<Row> = listOf(
        Row("avg", true, 0.5f, 0.02f, "") { it.avg },
        Row("median", true, 0.5f, 0.02f, "") { it.median },
        Row("p5", true, 0.5f, 0.02f, "") { it.p5 },
        Row("ge45", true, 1f, 0f, "%") { it.ge45 },
        Row("ge55", true, 1f, 0f, "%") { it.ge55 },
        Row("lt30", false, 1f, 0f, "%") { it.lt30 },
        Row("lag", false, 1f, 0f, "%") { it.lag },
        Row("tempAvg", false, 1f, 0f, "°") { it.tempAvg },
        Row("tempMax", false, 1f, 0f, "°") { it.tempMax },
        Row("cpuBig", null, 0f, 0f, "%") { it.cpuBig },
        Row("cpuLittle", null, 0f, 0f, "%") { it.cpuLittle },
        Row("cpuTemp", false, 1f, 0f, "°") { it.cpuTemp }
    )

    class Summary(val other: Int, val dAvg: Float, val dAvgPct: Float, val lagChangePct: Float, val verdict: Int)

    /** Rekaman pertama = pembanding. Dibandingkan dengan yang rata-ratanya paling tinggi. */
    fun summary(ms: List<Metrics>): Summary? {
        if (ms.size < 2) return null
        val other = (1 until ms.size).maxByOrNull { ms[it].avg } ?: 1
        val a = ms[0]
        val b = ms[other]
        val d = b.avg - a.avg
        val dp = if (a.avg > 0f) d * 100f / a.avg else 0f
        val lag = if (a.lag >= 1f) (b.lag - a.lag) * 100f / a.lag else 0f
        return Summary(other, d, dp, lag, verdict(a.avg, b.avg, true, 0.5f, 0.02f))
    }

    /** Titik grafik: maksimal [maxPts] per rekaman, supaya ringan digambar. */
    fun downsample(v: FloatArray, maxPts: Int): FloatArray {
        if (v.size <= maxPts) return v
        val step = v.size.toFloat() / maxPts
        return FloatArray(maxPts) { k ->
            val a = (k * step).toInt()
            val b = max(a + 1, ((k + 1) * step).toInt()).coerceAtMost(v.size)
            var s = 0f
            for (j in a until b) s += v[j]
            s / (b - a)
        }
    }
}
