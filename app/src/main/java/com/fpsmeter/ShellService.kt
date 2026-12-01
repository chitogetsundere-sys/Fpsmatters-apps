package com.fpsmeter

import kotlin.system.exitProcess

/** Berjalan di proses Shizuku (uid shell), jadi boleh `dumpsys SurfaceFlinger`. */
class ShellService : IShellService.Stub() {
    override fun destroy() { exitProcess(0) }

    override fun exec(cmd: String): String = try {
        val p = ProcessBuilder("sh", "-c", "($cmd) 2>/dev/null").start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        out
    } catch (e: Exception) {
        ""
    }
}
