package com.fpsmeter

import android.content.pm.ApplicationInfo
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Daftar pengecualian Mode Fokus: app yang dicentang dibiarkan tetap berjalan. */
@Composable
fun FocusDialog(game: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(Focus.allowed(ctx)) }
    var q by remember { mutableStateOf("") }
    val apps by produceState<List<AppEntry>?>(null) {
        value = withContext(Dispatchers.IO) {
            val hidden = Focus.alwaysKept(ctx.packageName) + game
            val installed = AppCache.cachedApps(ctx).ifEmpty { AppCache.refreshApps(ctx) }
            val chosen = Focus.allowed(ctx)
            installed.filter { a ->
                a.pkg !in hidden && runCatching {
                    ctx.packageManager.getApplicationInfo(a.pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM == 0
                }.getOrDefault(false)
            }.sortedWith(compareByDescending<AppEntry> { it.pkg in chosen }.thenBy { it.label.lowercase() })
        }
    }
    val list = apps?.filter { it.label.contains(q, true) || it.pkg.contains(q, true) }

    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Surf,
        title = { Text(tr("Pengecualian", "Exceptions")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    tr(
                        "Centang app yang tetap berjalan. Berlaku untuk semua game. Shizuku, Fpsmatters, game, launcher, keyboard, dan app sistem otomatis dibiarkan.",
                        "Tick the apps that stay running. Applies to all games. Shizuku, Fpsmatters, the game, launcher, keyboard and system apps are kept automatically."
                    ),
                    color = Muted, fontSize = 12.sp
                )
                OutlinedTextField(
                    value = q, onValueChange = { q = it }, singleLine = true,
                    placeholder = { Text(tr("Cari aplikasi", "Search apps")) },
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                )
                if (list == null) Text(tr("Memuat...", "Loading..."), color = Muted, fontSize = 12.sp)
                LazyColumn(Modifier.fillMaxWidth().height(320.dp)) {
                    items(list ?: emptyList(), key = { it.pkg }) { a ->
                        val icon by produceState(AppCache.peekIcon(a.pkg), a.pkg) {
                            if (value == null) value = withContext(Dispatchers.IO) { AppCache.icon(ctx, a.pkg) }
                        }
                        fun flip() { Focus.toggleAllowed(ctx, a.pkg); allowed = Focus.allowed(ctx) }
                        Row(
                            Modifier.fillMaxWidth().clickable { flip() }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(Surf2)) {
                                icon?.let { Image(it, null, Modifier.fillMaxSize()) }
                            }
                            Text(
                                a.label, Modifier.weight(1f).padding(horizontal = 10.dp),
                                fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Checkbox(checked = a.pkg in allowed, onCheckedChange = { flip() })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text(tr("Selesai", "Done") + " (${allowed.size})") }
        }
    )
}
