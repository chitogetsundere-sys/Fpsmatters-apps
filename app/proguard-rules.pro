# Shizuku memuat ShellService lewat nama kelas di proses lain, jadi jangan di-obfuscate.
-keep class com.fpsmeter.ShellService { *; }
-keep class com.fpsmeter.IShellService { *; }
-keep class com.fpsmeter.IShellService$Stub { *; }
-keep class com.fpsmeter.IShellService$Stub$Proxy { *; }
-keep class rikka.shizuku.** { *; }
-dontwarn rikka.**
