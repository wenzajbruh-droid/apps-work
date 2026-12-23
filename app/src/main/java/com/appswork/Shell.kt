package com.appswork

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku

/** The one connection to [ShellService], shared by the screen and the windows. */
object Shell {
    var service: IShell? = null
        private set
    var onLost: (() -> Unit)? = null
    private val waiting = ArrayList<(IShell) -> Unit>()

    private val args = Shizuku.UserServiceArgs(
        ComponentName(BuildConfig.APPLICATION_ID, ShellService::class.java.name)
    ).daemon(false).processNameSuffix("shell").version(BuildConfig.VERSION_CODE)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val connected = IShell.Stub.asInterface(binder)
            service = connected
            waiting.toList().also { waiting.clear() }.forEach { it(connected) }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
            onLost?.invoke()
        }
    }

    fun allowed() = Shizuku.pingBinder() &&
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    /** Runs [block] on the main thread once connected; false when Shizuku is off or not allowed. */
    fun use(block: (IShell) -> Unit): Boolean {
        if (!allowed()) return false
        val current = service
        if (current != null) block(current) else {
            waiting.add(block)
            Shizuku.bindUserService(args, connection)
        }
        return true
    }
}
