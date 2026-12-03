package com.fpsmeter

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas as GCanvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

// ---------- teks bersama (layar dan gambar bagikan) ----------

private val SERIES = listOf(
    Color(0xFF38D6FF), Color(0xFFFBBF24), Color(0xFF4ADE80), Color(0xFFF472B6), Color(0xFFC084FC)
)

private fun letter(i: Int) = ('A' + i).toString()

private fun metricLabel(id: String): String = when (id) {
    "avg" -> tr("FPS rata-rata", "Average FPS")
    "median" -> tr("FPS median", "Median FPS")
    "p5" -> tr("5% terendah (p5)", "5th percentile (p5)")
    "ge45" -> tr("Waktu ≥ 45 FPS", "Time ≥ 45 FPS")
    "ge55" -> tr("Waktu ≥ 55 FPS", "Time ≥ 55 FPS")
    "lt30" -> tr("Waktu < 30 FPS", "Time < 30 FPS")
    "lag" -> tr("Frame lag (> 100 ms)", "Frame lag (> 100 ms)")
    "tempAvg" -> tr("Suhu baterai rata-rata", "Avg battery temp")
    "tempMax" -> tr("Suhu baterai maks", "Max battery temp")
    "cpuBig" -> tr("CPU core besar", "Big-core CPU load")
    "cpuLittle" -> tr("CPU core kecil", "Little-core CPU load")
    "cpuTemp" -> tr("Suhu CPU", "CPU temp")
    else -> id
}

private fun num(v: Float, unit: String): String = when {
    v.isNaN() -> "-"
    unit == "%" -> "${v.roundToInt()}%"
    unit == "°" -> fmt1(v) + "°"
    else -> fmt1(v)
}

private fun signed(d: Float, unit: String): String {
    val s = if (d >= 0f) "+" else "-"
    val a = abs(d)
    return s + when (unit) {
        "%" -> "${a.roundToInt()}"
        else -> fmt1(a)
    } + (if (unit == "°") "°" else if (unit == "%") " pt" else "")
}

private fun summaryText(r: Compare.Result): String? {
    val s = Compare.summary(r.metrics) ?: return null
    val a = letter(0)
    val b = letter(s.other)
    val pctTxt = (if (s.dAvgPct >= 0f) "+" else "") + s.dAvgPct.roundToInt() + "%"
    val fpsTxt = (if (s.dAvg >= 0f) "+" else "-") + fmt1(abs(s.dAvg))
    return when (s.verdict) {
        1 -> {
            val lag = if (s.lagChangePct <= -10f)
                tr(", frame lag turun ${abs(s.lagChangePct).roundToInt()}%", ", frame lag down ${abs(s.lagChangePct).roundToInt()}%")
            else ""
            tr("$b lebih baik dari $a: $fpsTxt FPS rata-rata ($pctTxt)$lag.", "$b beats $a: $fpsTxt average FPS ($pctTxt)$lag.")
        }
        -1 -> tr("$b lebih buruk dari $a: $fpsTxt FPS rata-rata ($pctTxt).", "$b is worse than $a: $fpsTxt average FPS ($pctTxt).")
        else -> tr(
            "Tidak ada beda berarti antara $a dan $b (selisih rata-rata ${fmt1(abs(s.dAvg))} FPS).",
            "No meaningful difference between $a and $b (average differs by ${fmt1(abs(s.dAvg))} FPS)."
        )
    }
}

private fun warningText(w: Compare.Warning): String = when (w.kind) {
    Compare.Kind.GAME -> tr("Game-nya berbeda, perbandingan kurang berarti.", "Different games, the comparison is of little use.")
    Compare.Kind.DURATION -> tr(
        "Durasi main beda ${w.value.roundToInt()}%. Aktifkan \"Samakan durasi\" supaya adil.",
        "Play time differs by ${w.value.roundToInt()}%. Turn on \"Equalize duration\" to keep it fair."
    )
    Compare.Kind.TEMP -> tr(
        "Suhu awal beda ${fmt1(w.value)}°. HP yang lebih panas biasanya lebih lambat.",
        "Start temperatures differ by ${fmt1(w.value)}°. A hotter phone is usually slower."
    )
    Compare.Kind.HZ -> tr("Refresh rate layar berbeda antar rekaman.", "Screen refresh rate differs between recordings.")
    Compare.Kind.SHORT -> tr("Ada rekaman dengan gameplay kurang dari 30 dtk, hasilnya kurang pasti.", "A recording has under 30 s of gameplay, so results are uncertain.")
}

private fun toInput(s: Session) = Compare.Input(
    s.times, s.fps, s.ft, s.temps, s.cpuBig, s.cpuLittle, s.cpuT, s.hz, s.pkg
)

private fun verdictColor(v: Int) = when (v) { 1 -> Green; -1 -> Red; else -> Muted }

// ---------- layar ----------

@Composable
fun CompareScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val list by produceState(SessionCache.last) {
        value = withContext(Dispatchers.IO) { Store.list(ctx) }.also { SessionCache.last = it }
    }
    var sel by remember { mutableStateOf(listOf<String>()) }
    var showResult by remember { mutableStateOf(false) }
    var game by remember { mutableStateOf<String?>(null) }
    var equalize by remember { mutableStateOf(true) }

    BackHandler { if (showResult) showResult = false else onBack() }

    val chosen = sel.mapNotNull { name -> list.firstOrNull { it.file.name == name } }
    if (showResult && chosen.size >= 2) {
        CompareResult(chosen, equalize, { equalize = it }) { showResult = false }
        return
    }

    val games = list.map { it.pkg to it.label }.distinct()
    val shown = if (game == null) list else list.filter { it.pkg == game }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp, 8.dp, 16.dp, 0.dp)) {
            TextButton(onClick = onBack) { Text(tr("← Kembali", "← Back"), color = Accent) }
            Text(tr("Bandingkan rekaman", "Compare recordings"), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(
                tr(
                    "Centang 2 sampai ${Compare.MAX} rekaman. Yang dicentang pertama (A) jadi pembanding.",
                    "Tick 2 to ${Compare.MAX} recordings. The first one ticked (A) is the baseline."
                ),
                color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)
            )
            if (games.size > 1) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Chip(tr("Semua", "All"), game == null) { game = null }
                    games.forEach { (p, l) -> Chip(l, game == p) { game = p } }
                }
            }
        }
        if (list.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                Text(tr("Belum ada rekaman.", "No recordings yet."), color = Muted)
            }
        } else LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(shown, key = { it.file.name }) { s ->
                val idx = sel.indexOf(s.file.name)
                val on = idx >= 0
                fun toggle() {
                    sel = if (on) sel - s.file.name
                    else if (sel.size < Compare.MAX) sel + s.file.name else sel
                }
                Row(
                    Modifier.fillMaxWidth()
                        .card(14.dp, if (on) Surf2 else Surf)
                        .clickable { toggle() }
                        .padding(start = 4.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = on, onCheckedChange = { toggle() },
                        colors = CheckboxDefaults.colors(checkedColor = Accent, uncheckedColor = Muted, checkmarkColor = Bg)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(s.label, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${date(s.start)} · ${dur(s.durMs)}", color = Muted, fontSize = 12.sp)
                        tweakName(s.tweak)?.let { Text(it, color = Muted, fontSize = 12.sp, maxLines = 2) }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        if (on) Text(letter(idx), color = SERIES[idx % SERIES.size], fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("${s.avg.roundToInt()} FPS", color = fpsColor(s.avg), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(16.dp, 4.dp, 16.dp, 12.dp)) {
            Button(
                onClick = { showResult = true },
                enabled = chosen.size in 2..Compare.MAX,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Bg)
            ) { Text(tr("Bandingkan (${chosen.size})", "Compare (${chosen.size})")) }
        }
    }
}

@Composable
private fun CompareResult(
    chosen: List<Session>, equalize: Boolean, setEqualize: (Boolean) -> Unit, onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val res = remember(chosen.map { it.file.name }, equalize) {
        Compare.run(chosen.map { toInput(it) }, equalize)
    }
    val summary = summaryText(res)
    var msg by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack) { Text(tr("← Pilih ulang", "← Change selection"), color = Accent) }
        Text(tr("Hasil perbandingan", "Comparison"), fontSize = 22.sp, fontWeight = FontWeight.Bold)

        Panel {
            chosen.forEachIndexed { i, s ->
                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                    Box(Modifier.padding(top = 3.dp).size(12.dp).clip(CircleShape).background(SERIES[i % SERIES.size]))
                    Column(Modifier.padding(start = 10.dp)) {
                        Text("${letter(i)} · ${s.label}" + if (i == 0) tr(" (pembanding)", " (baseline)") else "", fontWeight = FontWeight.Medium)
                        Text("${date(s.start)} · ${tweakName(s.tweak) ?: "-"}", color = Muted, fontSize = 12.sp)
                    }
                }
            }
        }

        if (summary != null) Panel {
            Text(summary, fontWeight = FontWeight.Medium)
        }

        res.warnings.forEach {
            Column(Modifier.fillMaxWidth().card(14.dp).padding(12.dp)) {
                Text("⚠ " + warningText(it), color = Amber, fontSize = 12.sp)
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Samakan durasi", "Equalize duration"), fontWeight = FontWeight.Medium)
                Text(
                    if (equalize && res.trimmedMs > 0)
                        tr("Dipotong ${res.trimmedMs / 1000} dtk dari yang terpanjang.", "Trimmed ${res.trimmedMs / 1000} s off the longest.")
                    else tr("Hanya gameplay yang dihitung, loading dibuang.", "Only gameplay counts, loading is dropped."),
                    color = Muted, fontSize = 12.sp
                )
            }
            Switch(
                checked = equalize, onCheckedChange = setEqualize,
                colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = Bg)
            )
        }

        Panel {
            Row(Modifier.fillMaxWidth()) {
                Text("", Modifier.weight(1.5f))
                chosen.indices.forEach {
                    Text(letter(it), Modifier.weight(1f), color = SERIES[it % SERIES.size], fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                }
            }
            Compare.rows.forEach { row ->
                val vals = res.metrics.map { row.get(it) }
                if (vals.all { it.isNaN() }) return@forEach
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.Top) {
                    Text(metricLabel(row.id), Modifier.weight(1.5f).padding(end = 6.dp), fontSize = 12.sp, color = Muted)
                    vals.forEachIndexed { i, v ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(num(v, row.unit), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            if (i > 0 && !v.isNaN() && !vals[0].isNaN()) {
                                val vd = Compare.verdict(vals[0], v, row.higherBetter, row.absTol, row.relTol)
                                Text(
                                    if (vd == 0 && row.higherBetter != null) "≈" else signed(v - vals[0], row.unit),
                                    color = verdictColor(vd), fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }
            Text(
                tr(
                    "Dihitung dari sampel 0,5 dtk. ≈ berarti selisihnya terlalu kecil untuk dianggap beda.",
                    "Computed from 0.5 s samples. ≈ means the difference is too small to count."
                ),
                color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 10.dp)
            )
        }

        Column(Modifier.fillMaxWidth().card(16.dp).padding(16.dp)) {
            Text("FPS", color = Muted, fontSize = 12.sp)
            val top = ceil(max(res.metrics.maxOf { it.series.maxOrNull() ?: 0f }, 30f) / 30f) * 30f
            OverlayChart(res.metrics.map { Compare.downsample(it.series, 240) }, top)
        }

        OutlinedButton(
            onClick = {
                val bmp = CompareImage.render(chosen, res, summary)
                msg = if (CompareImage.share(ctx, bmp)) "" else tr("Gagal membagikan gambar", "Could not share the image")
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(tr("Bagikan sebagai gambar", "Share as image")) }
        if (msg.isNotEmpty()) Text(msg, color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun OverlayChart(series: List<FloatArray>, top: Float) {
    Row(Modifier.fillMaxWidth().height(160.dp)) {
        Column(Modifier.fillMaxHeight().padding(end = 6.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(top.roundToInt().toString(), color = Muted, fontSize = 10.sp)
            Text("0", color = Muted, fontSize = 10.sp)
        }
        Canvas(Modifier.weight(1f).fillMaxSize()) {
            for (k in 0..4) {
                val y = size.height * k / 4
                drawLine(Surf2, Offset(0f, y), Offset(size.width, y), 1f)
            }
            series.forEachIndexed { si, v ->
                if (v.size > 1) {
                    val path = Path()
                    v.forEachIndexed { i, f ->
                        val x = size.width * i / (v.size - 1)
                        val y = size.height * (1f - (f / top).coerceIn(0f, 1f))
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, SERIES[si % SERIES.size], style = Stroke(width = 2.5f, join = StrokeJoin.Round))
                }
            }
        }
    }
}

// ---------- gambar untuk dibagikan ----------

object CompareImage {
    private const val W = 1080
    private const val M = 40f

    fun render(chosen: List<Session>, res: Compare.Result, summary: String?): Bitmap {
        val rows = Compare.rows.filter { r -> res.metrics.any { !r.get(it).isNaN() } }
        val chartH = 320f
        val h = (M + 70f + chosen.size * 52f + 30f + (if (summary != null) 110f else 0f) +
            62f + rows.size * 72f + 30f + chartH + M + 40f).toInt()
        val bmp = Bitmap.createBitmap(W, h, Bitmap.Config.ARGB_8888)
        val c = GCanvas(bmp)
        c.drawColor(0xFF020611.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        var y = M

        p.color = 0xFFEAF4FF.toInt(); p.textSize = 44f; p.typeface = Typeface.DEFAULT_BOLD
        c.drawText("Fpsmatters · " + tr("Perbandingan", "Comparison"), M, y + 44f, p)
        y += 70f

        p.textSize = 28f
        chosen.forEachIndexed { i, s ->
            p.color = SERIES[i % SERIES.size].toArgb()
            p.typeface = Typeface.DEFAULT_BOLD
            c.drawText(letter(i), M, y + 30f, p)
            p.color = 0xFFEAF4FF.toInt(); p.typeface = Typeface.DEFAULT
            c.drawText(ellipsize(p, "${s.label} · ${tweakName(s.tweak) ?: "-"}", W - 2 * M - 50f), M + 50f, y + 30f, p)
            y += 52f
        }
        y += 30f

        if (summary != null) {
            p.color = 0xFF38D6FF.toInt(); p.textSize = 30f; p.typeface = Typeface.DEFAULT_BOLD
            val top0 = y
            for ((k, line) in wrap(p, summary, W - 2 * M).take(3).withIndex()) c.drawText(line, M, top0 + 30f + 38f * k, p)
            y = top0 + 110f
        }

        val labelW = 380f
        val colW = (W - 2 * M - labelW) / chosen.size
        p.textSize = 30f; p.typeface = Typeface.DEFAULT_BOLD; p.textAlign = Paint.Align.CENTER
        chosen.indices.forEach { i ->
            p.color = SERIES[i % SERIES.size].toArgb()
            c.drawText(letter(i), M + labelW + colW * i + colW / 2, y + 30f, p)
        }
        y += 62f

        rows.forEach { row ->
            val vals = res.metrics.map { row.get(it) }
            p.textAlign = Paint.Align.LEFT; p.typeface = Typeface.DEFAULT; p.textSize = 26f; p.color = 0xFF8CA3C7.toInt()
            c.drawText(ellipsize(p, metricLabel(row.id), labelW - 10f), M, y + 28f, p)
            vals.forEachIndexed { i, v ->
                val cx = M + labelW + colW * i + colW / 2
                p.textAlign = Paint.Align.CENTER; p.typeface = Typeface.DEFAULT_BOLD; p.textSize = 28f; p.color = 0xFFEAF4FF.toInt()
                c.drawText(num(v, row.unit), cx, y + 28f, p)
                if (i > 0 && !v.isNaN() && !vals[0].isNaN()) {
                    val vd = Compare.verdict(vals[0], v, row.higherBetter, row.absTol, row.relTol)
                    p.typeface = Typeface.DEFAULT; p.textSize = 22f
                    p.color = verdictColor(vd).toArgb()
                    c.drawText(if (vd == 0 && row.higherBetter != null) "≈" else signed(v - vals[0], row.unit), cx, y + 56f, p)
                }
            }
            y += 72f
        }
        y += 30f

        // grafik
        val top = ceil(max(res.metrics.maxOf { it.series.maxOrNull() ?: 0f }, 30f) / 30f) * 30f
        val gx = M + 60f
        val gw = W - M - gx
        p.textAlign = Paint.Align.RIGHT; p.textSize = 22f; p.color = 0xFF8CA3C7.toInt(); p.typeface = Typeface.DEFAULT
        c.drawText(top.roundToInt().toString(), gx - 10f, y + 20f, p)
        c.drawText("0", gx - 10f, y + chartH, p)
        p.textAlign = Paint.Align.LEFT
        p.strokeWidth = 1.5f
        for (k in 0..4) {
            p.color = 0xFF0F1F3F.toInt()
            val gy = y + chartH * k / 4
            c.drawLine(gx, gy, gx + gw, gy, p)
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = 3.5f; p.strokeJoin = Paint.Join.ROUND
        res.metrics.forEachIndexed { si, m ->
            val v = Compare.downsample(m.series, 300)
            if (v.size > 1) {
                val path = android.graphics.Path()
                v.forEachIndexed { i, f ->
                    val x = gx + gw * i / (v.size - 1)
                    val yy = y + chartH * (1f - (f / top).coerceIn(0f, 1f))
                    if (i == 0) path.moveTo(x, yy) else path.lineTo(x, yy)
                }
                p.color = SERIES[si % SERIES.size].toArgb()
                c.drawPath(path, p)
            }
        }
        return bmp
    }

    private fun ellipsize(p: Paint, s: String, w: Float): String {
        if (p.measureText(s) <= w) return s
        var e = s.length
        while (e > 1 && p.measureText(s.substring(0, e) + "…") > w) e--
        return s.substring(0, e) + "…"
    }

    private fun wrap(p: Paint, s: String, w: Float): List<String> {
        val out = ArrayList<String>()
        var line = ""
        for (word in s.split(' ')) {
            val t = if (line.isEmpty()) word else "$line $word"
            if (p.measureText(t) <= w || line.isEmpty()) line = t else { out.add(line); line = word }
        }
        if (line.isNotEmpty()) out.add(line)
        return out
    }

    /** Simpan ke Pictures/Fpsmatters lalu buka menu bagikan. */
    fun share(ctx: Context, bmp: Bitmap): Boolean = try {
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "Fpsmatters_compare_${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Fpsmatters")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)!!
        ctx.contentResolver.openOutputStream(uri)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(
            Intent.createChooser(send, String.format(Locale.US, "Fpsmatters"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        true
    } catch (e: Exception) { false }
}
