# Fpsmatters

FPS meter, perekam performa, dan alat tweak game untuk Android **tanpa root**, memakai [Shizuku](https://shizuku.rikka.app/).
Non-root FPS meter, performance recorder and game tweak tool for Android, powered by Shizuku.

## Fitur / Features
- Overlay FPS, frame time, refresh rate, baterai, suhu, RAM, CPU
- Rekam sesi ke CSV, statistik AVG / 1% low / stutter, grafik
- Downscale resolusi + Game Mode (Android 12+), Mode Fokus, tweak status panas
- Pengatur refresh rate layar, resolusi layar (preset FHD+ sampai SD, global dan per game), ukuran overlay bisa diatur, dashboard sistem, info perangkat
- Bahasa Indonesia & English

## Pasang / Install
1. Unduh APK terbaru di halaman [Releases](../../releases/latest).
2. Pasang [Shizuku](https://shizuku.rikka.app/) dan jalankan lewat Wireless debugging.
3. Buka Fpsmatters, beri izin Shizuku dan izin overlay, pilih game di tab **Game**, lalu **Mulai monitor**.

Butuh Android 10+ (tweak game: Android 12+). Di MIUI aktifkan "USB debugging (Security settings)".

## Build sendiri / Build it yourself
```
gradle assembleRelease
```
Perlu JDK 17 dan Gradle 8.7. Tanpa kunci rilis, APK ditandatangani kunci debug.
Untuk kunci sendiri, set `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

## Rilis / Release (maintainer)
Isi GitHub Secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`, ubah `versionName` dan `versionCode` di `app/build.gradle.kts`, lalu:
```
git tag v2.2 && git push --tags
```
Workflow membuat GitHub Release berisi `Fpsmatters-vX.Y.apk` dan checksum SHA-256.

## Peringatan / Disclaimer
Dipakai dengan risiko sendiri. Downscale, Mode Fokus (force stop app lain), dan tweak status panas mengubah perilaku sistem; hasil tergantung HP dan game.

## Lisensi / License
MIT
