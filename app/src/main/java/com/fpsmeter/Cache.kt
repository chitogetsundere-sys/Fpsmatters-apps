package com.fpsmeter

import android.content.Context
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Cache daftar app (memori + file), ikon (memori), dan rekaman yang sudah dibaca. */
object AppCache {
    @Volatile var apps: List<AppEntry> = emptyList()
        private set

    private val icons = LruCache<String, ImageBitmap>(200)

    private fun file(c: Context) = File(c.cacheDir, "apps.tsv")

    /** Cepat: dari memori, atau dari file cache saat app baru dibuka. */
    fun cachedApps(c: Context): List<AppEntry> {
        if (apps.isEmpty()) {
            apps = runCatching {
                file(c).readLines().mapNotNull { line ->
                    val p = line.split('\t')
                    if (p.size == 3) AppEntry(p[0], p[1], p[2] == "1") else null
                }
            }.getOrDefault(emptyList())
        }
        return apps
    }

    /** Baca ulang dari sistem (app baru terpasang / dihapus) lalu simpan. */
    fun refreshApps(c: Context): List<AppEntry> {
        val fresh = loadApps(c)
        apps = fresh
        runCatching {
            file(c).writeText(fresh.joinToString("\n") {
                val label = it.label.replace('\t', ' ').replace('\n', ' ')
                "${it.pkg}\t$label\t${if (it.game) "1" else "0"}"
            })
        }
        return fresh
    }

    fun peekIcon(pkg: String): ImageBitmap? = icons.get(pkg)

    fun icon(c: Context, pkg: String): ImageBitmap? =
        icons.get(pkg) ?: runCatching {
            c.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
        }.getOrNull()?.also { icons.put(pkg, it) }
}

object SessionCache {
    private class Entry(val modified: Long, val size: Long, val session: Session)

    private val map = ConcurrentHashMap<String, Entry>()

    @Volatile var last: List<Session> = emptyList()

    /** File CSV hanya di-parse ulang kalau berubah. */
    fun load(f: File): Session? {
        val modified = f.lastModified()
        val size = f.length()
        map[f.path]?.let { if (it.modified == modified && it.size == size) return it.session }
        return Store.load(f)?.also { map[f.path] = Entry(modified, size, it) }
    }

    fun remove(f: File) {
        map.remove(f.path)
        last = last.filter { it.file.path != f.path }
    }
}
