package com.fpsmeter

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** Bahasa aplikasi: Indonesia atau English. Teks di Compose ikut berubah otomatis. */
object Lang {
    var code by mutableStateOf("id")
        private set

    private fun sp(c: Context) = c.getSharedPreferences("fps_ui", Context.MODE_PRIVATE)

    fun init(c: Context) {
        val def = if (Locale.getDefault().language in listOf("in", "id")) "id" else "en"
        code = sp(c).getString("lang", def) ?: def
    }

    fun set(c: Context, value: String) {
        code = value
        sp(c).edit().putString("lang", value).apply()
    }

    val locale: Locale get() = if (code == "en") Locale.ENGLISH else Locale("id")
}

fun tr(id: String, en: String): String = if (Lang.code == "en") en else id
