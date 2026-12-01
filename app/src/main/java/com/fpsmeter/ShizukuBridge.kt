package com.fpsmeter

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import rikka.shizuku.Shizuku

enum class ShizukuState { OFFLINE, NO_PERMISSION, READY }

object ShizukuBridge {
    private val _state = MutableStateFlow(ShizukuState.OFFLINE)
    val state: StateFlow<ShizukuState> = _state

    @Volatile private var shell: IShellService? = null
    @Volatile private var binding = false
    private var args: Shizuku.UserServiceArgs? = null
    private var inited = false

    val isBound: Boolean get() = shell != null

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            binding = false
            shell = if (binder != null && binder.pingBinder()) IShellService.Stub.asInterface(binder) else null
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            binding = false
            shell = null
        }
    }

    private val onBinder = Shizuku.OnBinderReceivedListener { refresh() }
    private val onDead = Shizuku.OnBinderDeadListener { shell = null; binding = false; refresh() }
    private val onPerm = Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }

    fun init(ctx: Context) {
        if (inited) return
        inited = true
        args = Shizuku.UserServiceArgs(ComponentName(ctx.packageName, ShellService::class.java.name))
            .processNameSuffix("shell")
            .daemon(false)
            .version(1)
        Shizuku.addBinderReceivedListenerSticky(onBinder)
        Shizuku.addBinderDeadListener(onDead)
        Shizuku.addRequestPermissionResultListener(onPerm)
        refresh()
    }

    fun refresh() {
        val s = try {
            when {
                !Shizuku.pingBinder() -> ShizukuState.OFFLINE
                Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> ShizukuState.NO_PERMISSION
                else -> ShizukuState.READY
            }
        } catch (e: Throwable) { ShizukuState.OFFLINE }
        _state.value = s
        if (s == ShizukuState.READY && shell == null && !binding) {
            binding = true
            try { Shizuku.bindUserService(args!!, conn) } catch (e: Throwable) { binding = false }
        }
    }

    fun requestPermission() {
        try { if (Shizuku.pingBinder()) Shizuku.requestPermission(100) } catch (_: Throwable) {}
    }

    fun exec(cmd: String): String = try { shell?.exec(cmd) ?: "" } catch (e: Throwable) { "" }
}
