package com.fpsmeter

import android.util.TypedValue
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/** Pill kecil yang bisa digeser; posisinya diingat. Panggil hanya dari main thread. */
class Overlay(ctx: Context) {
    private val GRAY = 0xFF8CA3C7.toInt()
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val sp = ctx.getSharedPreferences("fps_ui", Context.MODE_PRIVATE)
    private val res = ctx.resources
    // Ukuran dihitung ulang tiap density layar atau skala overlay berubah (mis. resolusi layar diubah).
    private var density = res.displayMetrics.density
    private var scale = 100
    private fun px(v: Int) = Math.round(v * density * scale / 100f)
    private fun TextView.fit(size: Int) = setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())
    private fun wrap() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private val num = TextView(ctx).apply {
        fit(20)
        typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
        minWidth = px(28)
    }
    private val sub = TextView(ctx).apply {
        fit(9)
        setTextColor(GRAY)
        includeFontPadding = false
        letterSpacing = 0.08f
    }
    private val head = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(num)
        addView(sub, wrap().apply { marginStart = px(6) })
    }
    /** Satu TextView untuk tiap item selain FPS dan frame time. */
    private val extras: Map<OverlayItem, TextView> = OverlayItem.values()
        .filter { it != OverlayItem.FPS && it != OverlayItem.FRAMETIME && it != OverlayItem.CPU_TOGGLE }
        .associateWith {
            TextView(ctx).apply {
                fit(12)
                typeface = Typeface.MONOSPACE
                includeFontPadding = false
            }
        }
    private val trackShape = GradientDrawable().apply { cornerRadius = px(8).toFloat() }
    private val thumbShape = GradientDrawable().apply {
        cornerRadius = px(6).toFloat()
        setColor(0xFFFFFFFF.toInt())
    }
    private val thumb = View(ctx).apply { background = thumbShape }
    private val track = LinearLayout(ctx).apply {
        setPadding(px(2), px(2), px(2), px(2))
        background = trackShape
        addView(thumb, LinearLayout.LayoutParams(px(12), px(12)))
    }
    private val cpuLabel = TextView(ctx).apply {
        text = "CPU"
        fit(12)
        typeface = Typeface.MONOSPACE
        includeFontPadding = false
        setTextColor(0xFFEAF4FF.toInt())
    }
    private val cpuToggle = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(cpuLabel, wrap())
        addView(track, LinearLayout.LayoutParams(px(30), px(16)).apply { marginStart = px(5) })
    }
    private val rootShape = GradientDrawable().apply {
        cornerRadius = px(14).toFloat()
        setColor(0xD9020611.toInt())
        setStroke(px(1), 0x6638D6FF)
    }
    private val root = LinearLayout(ctx).apply {
        setPadding(px(12), px(7), px(12), px(7))
        background = rootShape
        addView(head, wrap())
        OverlayItem.values().forEach { item ->
            val v: View? = if (item == OverlayItem.CPU_TOGGLE) cpuToggle else extras[item]
            if (v != null) addView(v, wrap())
        }
    }
    private var vertical: Boolean? = null
    private val lp = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        // koordinat dihitung dari tepi layar asli, tidak terpengaruh status bar / panel notifikasi / poni
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        x = sp.getInt("x", px(16))
        y = sp.getInt("y", px(80))
    }
    private var shown = false
    private var metricsSig = 0
    private var reattachAt = 0L

    private var downX = 0
    private var downY = 0
    private var touchX = 0f
    private var touchY = 0f
    private var dragging = false
    private var onSwitch = false
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop

    /** Hitung ulang semua ukuran dari density layar dan skala overlay yang berlaku sekarang. */
    private fun relayout() {
        num.fit(20); num.minWidth = px(28)
        sub.fit(9)
        extras.values.forEach { it.fit(12) }
        cpuLabel.fit(12)
        rootShape.cornerRadius = px(14).toFloat()
        rootShape.setStroke(maxOf(1, px(1)), 0x6638D6FF)
        root.setPadding(px(12), px(7), px(12), px(7))
        trackShape.cornerRadius = px(8).toFloat()
        thumbShape.cornerRadius = px(6).toFloat()
        track.setPadding(px(2), px(2), px(2), px(2))
        thumb.layoutParams = LinearLayout.LayoutParams(px(12), px(12))
        track.layoutParams = LinearLayout.LayoutParams(px(30), px(16)).apply { marginStart = px(5) }
    }

    /** Resolusi layar berubah: posisi overlay ikut diskalakan supaya tidak keluar layar. */
    private fun syncScreen() {
        val m = res.displayMetrics
        val short = minOf(m.widthPixels, m.heightPixels)
        val saved = sp.getInt("ss", 0)
        if (saved > 0 && saved != short) {
            val f = short.toFloat() / saved
            lp.x = Math.round(lp.x * f)
            lp.y = Math.round(lp.y * f)
            sp.edit().putInt("x", lp.x).putInt("y", lp.y).putInt("ss", short).apply()
            if (shown) wm.updateViewLayout(root, lp)
        } else if (saved == 0) {
            sp.edit().putInt("ss", short).apply()
        }
    }

    private fun inSwitch(x: Float, y: Float): Boolean {
        val pad = px(8)
        return cpuToggle.visibility == View.VISIBLE &&
            x >= cpuToggle.left - pad && x <= cpuToggle.right + pad &&
            y >= cpuToggle.top - pad && y <= cpuToggle.bottom + pad
    }

    private fun drawSwitch(on: Boolean) {
        track.gravity = Gravity.CENTER_VERTICAL or if (on) Gravity.END else Gravity.START
        trackShape.setColor(if (on) 0xFF38D6FF.toInt() else 0xFF3E557E.toInt())
    }

    init {
        root.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = lp.x; downY = lp.y; touchX = e.rawX; touchY = e.rawY
                    dragging = false
                    onSwitch = inSwitch(e.x, e.y)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - touchX
                    val dy = e.rawY - touchY
                    // Getaran kecil jari tidak dianggap geser.
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) dragging = true
                    if (dragging) {
                        lp.x = downX + dx.toInt()
                        lp.y = downY + dy.toInt()
                        if (shown) wm.updateViewLayout(root, lp)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        sp.edit().putInt("x", lp.x).putInt("y", lp.y).apply()
                    } else if (onSwitch) {
                        val on = !OverlayCfg.cpuRecord(ctx)
                        OverlayCfg.setCpuRecord(ctx, on)
                        drawSwitch(on)
                    }
                }
            }
            true
        }
    }

    /** Susun ulang jarak antar item sesuai arah dan item yang terlihat. */
    private fun arrange(down: Boolean) {
        if (vertical != down) {
            vertical = down
            root.orientation = if (down) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            root.gravity = if (down) Gravity.START else Gravity.CENTER_VERTICAL
        }
        var first = true
        for (i in 0 until root.childCount) {
            val v = root.getChildAt(i)
            if (v.visibility != View.VISIBLE) continue
            val p = v.layoutParams as LinearLayout.LayoutParams
            val start = if (!down && !first) px(10) else 0
            val top = if (down && !first) px(4) else 0
            if (p.marginStart != start || p.topMargin != top) {
                p.marginStart = start
                p.topMargin = top
                v.layoutParams = p
            }
            first = false
        }
    }

    private fun TextView.put(value: String?) {
        visibility = if (value == null) View.GONE else View.VISIBLE
        text = value ?: ""
    }

    fun show(d: OverlayData, on: Set<OverlayItem>, down: Boolean, opacity: Int, scalePct: Int = 100) {
        val nowDensity = res.displayMetrics.density
        if (nowDensity != density || scalePct != scale) {
            density = nowDensity
            scale = scalePct
            relayout()
        }
        syncScreen()
        // Resolusi/density berubah: jendela overlay lama bisa macet (tidak tergambar sampai
        // panel notifikasi ditarik). Buat ulang jendelanya, sekali lagi setelah layar stabil.
        val m = res.displayMetrics
        val sig = m.widthPixels * 31 + m.heightPixels * 7 + m.densityDpi
        val now = android.os.SystemClock.elapsedRealtime()
        if (sig != metricsSig) {
            if (metricsSig != 0) { hide(); reattachAt = now + 1500 }
            metricsSig = sig
        } else if (reattachAt != 0L && now >= reattachAt) {
            reattachAt = 0L
            hide()
        }
        root.alpha = opacity / 100f
        val fps = overlayText(OverlayItem.FPS, on, d)
        val ft = overlayText(OverlayItem.FRAMETIME, on, d)
        val f = d.fps ?: 0f
        num.put(fps)
        num.setTextColor(when {
            f >= 50f -> 0xFF4ADE80.toInt()
            f >= 30f -> 0xFFFBBF24.toInt()
            else -> 0xFFF87171.toInt()
        })
        sub.put(listOfNotNull(if (fps != null) "FPS" else null, ft).joinToString("\n").ifEmpty { null })
        (sub.layoutParams as LinearLayout.LayoutParams).marginStart = if (fps != null) px(6) else 0
        head.visibility = if (fps == null && ft == null) View.GONE else View.VISIBLE

        extras.forEach { (item, view) ->
            view.put(overlayText(item, on, d))
            view.setTextColor(when {
                item == OverlayItem.TIMER && d.recording -> 0xFFF87171.toInt()
                item == OverlayItem.THERMAL -> if (d.warn) 0xFFF87171.toInt() else 0xFFFBBF24.toInt()
                else -> 0xFFEAF4FF.toInt()
            })
        }
        cpuToggle.visibility = if (OverlayItem.CPU_TOGGLE in on) View.VISIBLE else View.GONE
        drawSwitch(d.cpuOn)
        // Semua item mati: tidak ada yang perlu digambar.
        if (head.visibility == View.GONE && cpuToggle.visibility == View.GONE &&
            extras.values.none { it.visibility == View.VISIBLE }) {
            hide(); return
        }
        arrange(down)
        run {
            val mm = res.displayMetrics
            val maxX = (mm.widthPixels - px(40)).coerceAtLeast(0)
            val maxY = (mm.heightPixels - px(40)).coerceAtLeast(0)
            val cx = lp.x.coerceIn(0, maxX)
            val cy = lp.y.coerceIn(0, maxY)
            if (cx != lp.x || cy != lp.y) {
                lp.x = cx; lp.y = cy
                sp.edit().putInt("x", cx).putInt("y", cy).apply()
                if (shown) try { wm.updateViewLayout(root, lp) } catch (_: Exception) {}
            }
        }
        if (!shown) {
            try { wm.addView(root, lp); shown = true } catch (e: Exception) { return }
        }
    }

    fun hide() {
        if (!shown) return
        try { wm.removeView(root) } catch (_: Exception) {}
        shown = false
    }
}
