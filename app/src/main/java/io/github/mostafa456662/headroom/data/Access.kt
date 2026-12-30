package io.github.mostafa456662.headroom.data

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import io.github.mostafa456662.headroom.BuildConfig
import io.github.mostafa456662.headroom.IMonitor
import io.github.mostafa456662.headroom.monitor.MonitorService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import rikka.shizuku.Shizuku

enum class Access { NotInstalled, NotRunning, NeedsPermission, Denied, Connecting, Ready }

/** Owns the connection to Shizuku and, through it, to [MonitorService]. */
class ShizukuAccess(private val context: Context) {
    private val _state = MutableStateFlow(Access.NotRunning)
    val state: StateFlow<Access> = _state

    @Volatile var monitor: IMonitor? = null
        private set
    @Volatile private var binding = false
    private val main = Handler(Looper.getMainLooper())

    private val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, MonitorService::class.java.name))
        .daemon(false)
        .processNameSuffix("monitor")
        .debuggable(BuildConfig.DEBUG)
        .version(BuildConfig.VERSION_CODE)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            binding = false
            if (binder.pingBinder()) {
                monitor = IMonitor.Stub.asInterface(binder)
                _state.value = Access.Ready
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            monitor = null
            // Shizuku clears its list of connections right after this call returns, so binding again
            // from here would be lost. Keep "binding" set and start over once it is done.
            binding = true
            _state.value = Access.Connecting
            main.postDelayed(::retry, 400)
        }
    }

    private val received = Shizuku.OnBinderReceivedListener { refresh() }
    private val dead = Shizuku.OnBinderDeadListener { monitor = null; binding = false; refresh() }
    private val permission = Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }

    fun start() {
        Shizuku.addBinderReceivedListenerSticky(received)
        Shizuku.addBinderDeadListener(dead)
        Shizuku.addRequestPermissionResultListener(permission)
        refresh()
    }

    fun stop() {
        main.removeCallbacksAndMessages(null)
        Shizuku.removeBinderReceivedListener(received)
        Shizuku.removeBinderDeadListener(dead)
        Shizuku.removeRequestPermissionResultListener(permission)
        runCatching { Shizuku.unbindUserService(args, connection, true) }
        monitor = null
    }

    @Synchronized
    fun refresh() {
        if (!Shizuku.pingBinder()) {
            monitor = null
            _state.value = if (installed()) Access.NotRunning else Access.NotInstalled
            return
        }
        val granted = runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
        when {
            !granted -> _state.value =
                if (runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)) Access.Denied
                else Access.NeedsPermission
            monitor?.asBinder()?.pingBinder() == true -> _state.value = Access.Ready
            !binding -> {
                binding = true
                _state.value = Access.Connecting
                runCatching { Shizuku.bindUserService(args, connection) }.onFailure {
                    binding = false
                    _state.value = Access.NotRunning
                }
            }
        }
    }

    /** Called when connecting takes too long, so the next refresh starts over. */
    fun retry() { binding = false; refresh() }

    fun requestPermission() { runCatching { Shizuku.requestPermission(1) } }

    private fun installed() =
        runCatching { context.packageManager.getPackageInfo(SHIZUKU, 0) }.isSuccess

    companion object { const val SHIZUKU = "moe.shizuku.privileged.api" }
}
