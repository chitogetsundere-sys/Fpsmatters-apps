package com.fpsmeter

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.widget.Toast
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private lateinit var overlay: Overlay

    /** Data tambahan overlay, dibaca di coroutine terpisah supaya hitungan FPS tidak tertahan. */
    private class Extras(val battery: Int = -1, val cpuTemp: Float = Float.NaN, val cpuUsage: Int = -1, val ramGb: Float = Float.NaN)
    @Volatile private var extras = Extras()
    @Volatile private var overlayVisible = false

    /** Diisi [cpuLoop] selama merekam. */
    @Volatile private var cpuReading: CpuReading? = null
    @Volatile private var cpuWanted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ShizukuBridge.init(applicationContext)
        Lang.init(applicationContext)
        overlay = Overlay(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        startFg()
        if (job == null) {
            Monitor.running.value = true
            job = scope.launch { loop() }
        }
        return START_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("fps", "Fpsmatters", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0, Intent(this, MonitorService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, "fps")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle(tr("Fpsmatters aktif", "Fpsmatters active"))
            .setContentText(tr("Memantau game via Shizuku", "Monitoring games via Shizuku"))
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    private fun labelOf(p: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString()
    } catch (e: Exception) { p }

    private suspend fun CoroutineScope.extrasLoop() {
        val ctx = this@MonitorService
        val cpu = CpuSampler()
        var n = 0
        while (isActive) {
            runCatching {
                if (n % 5 == 0) RefreshRate.enforce(ctx) // tiap ~10 dtk
                if (overlayVisible) {
                    // hanya baca yang memang ditampilkan
                    val on = OverlayCfg.enabled(ctx)
                    val old = extras
                    val cpuTemp = when {
                        OverlayItem.CPU_TEMP !in on -> Float.NaN
                        n % 2 == 0 || old.cpuTemp.isNaN() -> SysReader.cpuTemp()
                        else -> old.cpuTemp
                    }
                    val usage = if (OverlayItem.CPU_USAGE !in on) null
                    else cpu.sample().mapNotNull { it.usage }.takeIf { it.isNotEmpty() }?.average()?.toInt()
                    extras = Extras(
                        if (OverlayItem.BATTERY in on) SysReader.batteryLevel(ctx) else -1,
                        cpuTemp,
                        usage ?: -1,
                        if (OverlayItem.RAM in on) SysReader.ram(ctx).first / 1073741824f else Float.NaN
                    )
                }
            }
            n++
            delay(2000)
        }
    }

    /** Baca CPU tiap ~1 dtk selama merekam, terpisah supaya hitungan FPS tidak tertahan. */
    private suspend fun CoroutineScope.cpuLoop() {
        var sampler: CpuSampler? = null
        var temp = Float.NaN
        var n = 0
        var seq = 0L
        while (isActive) {
            val t0 = SystemClock.elapsedRealtime()
            if (cpuWanted) {
                runCatching {
                    // pembacaan pertama cuma jadi titik awal hitungan persentase
                    val first = sampler == null
                    val s = sampler ?: CpuSampler().also { sampler = it; n = 0; temp = Float.NaN }
                    val cores = s.sample()
                    if (n++ % 3 == 0) temp = SysReader.cpuTemp() // dumpsys ini lebih berat
                    if (!first) cpuReading = CpuReading(++seq, temp, cores)
                }
            } else {
                sampler = null
                cpuReading = null
            }
            delay((1000 - (SystemClock.elapsedRealtime() - t0)).coerceAtLeast(200))
        }
    }

    /** Mode Fokus: sekali per sesi game (proses game baru). Berjalan terpisah dari hitungan FPS. */
    private var focusedGame = ""
    private fun CoroutineScope.focus(game: String) = launch {
        val ctx = this@MonitorService
        runCatching {
            val key = game + " " + ShizukuBridge.exec("pidof $game").trim()
            if (key == focusedGame) return@runCatching
            val closed = Focus.run(ctx, game)
            if (closed >= 0) focusedGame = key
            val text = if (closed >= 0) tr("Mode Fokus: $closed app ditutup", "Focus mode: $closed apps closed")
            else tr("Mode Fokus gagal", "Focus mode failed")
            withContext(Dispatchers.Main) { Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show() }
        }
    }

    private suspend fun CoroutineScope.loop() {
        val ctx = this@MonitorService
        val tracker = FpsTracker()
        var pkg: String? = null
        var layer: String? = null
        var zeros = 0
        var n = 0
        var rec: Recorder? = null
        var openedAt = 0L
        var temp = Float.NaN
        var thermal = -1
        var tempAt = 0L
        var lastThermal = Thermal.State.OFF
        var hz = 0
        var cpuSeq = 0L
        val power = getSystemService(PowerManager::class.java)
        launch { extrasLoop() }
        launch { cpuLoop() }
        try {
            while (isActive) {
                val t0 = SystemClock.elapsedRealtime()

                if (ShizukuBridge.state.value != ShizukuState.READY || !ShizukuBridge.isBound) {
                    ShizukuBridge.refresh()
                    Monitor.fps.value = 0f
                    overlayVisible = false
                    cpuWanted = false
                    withContext(Dispatchers.Main) { overlay.hide() }
                    delay(1000)
                    continue
                }

                // deteksi app di depan tiap ~2 dtk (dumpsys ini cukup berat untuk sistem)
                if (n++ % 4 == 0) {
                    val fg = FpsEngine.foregroundPackage()
                    if (fg != null && fg != pkg) {
                        pkg = fg; layer = null; zeros = 0; hz = 0
                        openedAt = SystemClock.elapsedRealtime()
                        tracker.reset()
                        rec?.finish(); rec = null
                        Monitor.pkg.value = fg
                        if (Focus.enabled(ctx, fg)) focus(fg)
                    }
                }

                val p = pkg
                val show = p != null && p in Prefs.get(ctx, "overlay")
                val record = p != null && p in Prefs.get(ctx, "record")
                var fps: Float? = null

                val now = SystemClock.elapsedRealtime()
                if (tempAt == 0L || now - tempAt >= 5000) {
                    temp = batteryTemp(ctx)
                    thermal = power.currentThermalStatus
                    tempAt = now
                }
                // tweak status panas: hanya saat game terpilih di depan dan layar menyala
                val wantThermal = p != null && Thermal.enabled(ctx, p) && power.isInteractive
                // resolusi layar: hanya selama game terpilih di depan
                Resolution.updateGame(ctx, if (p != null) Resolution.gameWidth(ctx, p) else 0)
                val thermalState = Thermal.update(ctx, wantThermal, temp)
                // status asli tidak bisa dibaca saat ditimpa
                val statusUnknown = thermalState == Thermal.State.ACTIVE || thermalState != lastThermal
                if (thermalState != lastThermal) tempAt = 0L
                lastThermal = thermalState

                if (p != null && (show || record)) {
                    if (layer == null || zeros >= 4) {
                        layer = FpsEngine.pickLayer(p); zeros = 0; tracker.reset()
                    }
                    val l = layer
                    if (l != null) {
                        val latency = FpsEngine.read(l)
                        hz = latency.hz
                        val r = tracker.feed(latency.frames)
                        fps = r.fps
                        zeros = if (r.fps == 0f) zeros + 1 else 0
                        if (record) {
                            val active = rec ?: Recorder(ctx, p, labelOf(p), Tweak.label(ctx, p)).also { rec = it }
                            val cpu = cpuReading?.takeIf { cpuWanted && it.seq != cpuSeq }
                            if (cpu != null) cpuSeq = cpu.seq
                            active.add(r.fps, r.deltas, temp, if (statusUnknown) -1 else thermal, hz, cpu)
                        }
                    }
                }
                if (!record) { rec?.finish(); rec = null }
                cpuWanted = rec != null && OverlayCfg.cpuRecord(ctx)

                val shownFps = fps
                Monitor.fps.value = shownFps ?: 0f
                Monitor.recording.value = rec != null
                val recording = rec != null
                val elapsed = rec?.elapsed() ?: (SystemClock.elapsedRealtime() - openedAt)
                val degrees = if (temp.isNaN()) "" else " ${temp.toInt()}°"
                val note = when (thermalState) {
                    Thermal.State.OFF -> null
                    Thermal.State.ACTIVE -> "TH$degrees"
                    Thermal.State.TOO_HOT -> tr("PANAS", "HOT") + degrees
                    Thermal.State.FAILED -> "TH ✕"
                }
                val warn = thermalState == Thermal.State.TOO_HOT || thermalState == Thermal.State.FAILED
                overlayVisible = show
                val e = extras
                val data = OverlayData(
                    shownFps, hz, elapsed, recording,
                    e.battery, temp, e.cpuTemp, e.cpuUsage, e.ramGb, note, warn, cpuWanted, OverlayCfg.cpuRecord(ctx)
                )
                val items = OverlayCfg.enabled(ctx)
                val down = OverlayCfg.vertical(ctx)
                val opacity = OverlayCfg.opacity(ctx)
                val size = OverlayCfg.scale(ctx)
                withContext(Dispatchers.Main) {
                    if (show) overlay.show(data, items, down, opacity, size) else overlay.hide()
                }

                delay((500 - (SystemClock.elapsedRealtime() - t0)).coerceAtLeast(50))
            }
        } finally {
            Thermal.restore(ctx)
            Resolution.restoreGame(ctx)
            rec?.finish()
        }
    }

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        overlay.hide()
        Monitor.running.value = false
        Monitor.fps.value = 0f
        Monitor.recording.value = false
        super.onDestroy()
    }
}
