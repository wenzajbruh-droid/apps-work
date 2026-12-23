package com.appswork

import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import kotlin.system.exitProcess

/** Runs inside Shizuku with shell (uid 2000) rights, not inside the app. */
class ShellService(context: Context) : IShell.Stub() {
    // The system checks that the package name matches the calling uid.
    private val shell = object : ContextWrapper(context) {
        override fun getPackageName() = "com.android.shell"
        override fun getOpPackageName() = "com.android.shell"
        override fun getAttributionSource(): AttributionSource =
            AttributionSource.Builder(2000).setPackageName("com.android.shell").build()
    }
    private val displays = HashMap<Int, VirtualDisplay>()

    override fun destroy() {
        displays.values.forEach { it.release() }
        exitProcess(0)
    }

    override fun createDisplay(surface: Surface, width: Int, height: Int, dpi: Int): Int = try {
        // public | own content only | touch | destroy content on removal
        var flags = 1 or 8 or (1 shl 6) or (1 shl 8)
        // trusted | own display group | always unlocked: shell may only ask for these on Android 13+
        if (Build.VERSION.SDK_INT >= 33) flags = flags or (1 shl 10) or (1 shl 11) or (1 shl 12)
        val manager = DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
            .apply { isAccessible = true }.newInstance(shell)
        val display = manager.createVirtualDisplay("appswork", width, height, dpi, surface, flags)!!
        val id = display.display.displayId
        displays[id] = display
        id
    } catch (e: Exception) {
        Log.e("AppsWork", "createDisplay", e)
        -1
    }

    override fun resizeDisplay(id: Int, width: Int, height: Int, dpi: Int) {
        displays[id]?.resize(width, height, dpi)
    }

    override fun releaseDisplay(id: Int) {
        displays.remove(id)?.release()
    }

    override fun launch(id: Int, component: String): Boolean {
        // argument array, so nothing in the component name is read by a shell
        val process = ProcessBuilder(
            "am", "start", "--display", id.toString(), "-f", "0x10000000", "-n", component
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        val ok = process.waitFor() == 0 && !output.contains("Error") && !output.contains("Exception")
        if (!ok) Log.e("AppsWork", output)
        return ok
    }

    override fun grantAccess(notifications: Boolean) {
        val app = BuildConfig.APPLICATION_ID
        run("appops", "set", app, "SYSTEM_ALERT_WINDOW", "allow")
        if (Build.VERSION.SDK_INT >= 33) run("pm", "grant", app, "android.permission.POST_NOTIFICATIONS")
        if (notifications) run("cmd", "notification", "allow_listener", "$app/com.appswork.MessageListener")
    }

    override fun setHeadsUp(enabled: Boolean) {
        run("settings", "put", "global", "heads_up_notifications_enabled", if (enabled) "1" else "0")
    }

    private fun run(vararg command: String) {
        ProcessBuilder(*command).redirectErrorStream(true).start().apply { inputStream.readBytes() }.waitFor()
    }

    // shortcut: only asks whether some keyboard is up, not whose; check the client display if that ever matters
    override fun hideKeyboard(id: Int) {
        val state = ProcessBuilder("dumpsys", "input_method").start().inputStream.bufferedReader().readText()
        if (state.contains("mInputShown=true")) back(id)
    }

    override fun touch(id: Int, event: MotionEvent) = inject(id, event)

    override fun back(id: Int) {
        val now = SystemClock.uptimeMillis()
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val key = KeyEvent(now, now, action, KeyEvent.KEYCODE_BACK, 0)
            key.source = InputDevice.SOURCE_KEYBOARD
            inject(id, key)
        }
    }

    private fun inject(id: Int, event: InputEvent) {
        try {
            InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType).invoke(event, id)
            val name = if (Build.VERSION.SDK_INT >= 34) "android.hardware.input.InputManagerGlobal"
            else "android.hardware.input.InputManager"
            val type = Class.forName(name)
            val input = type.getMethod("getInstance").invoke(null)
            type.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
                .invoke(input, event, 0)
        } catch (e: Exception) {
            Log.e("AppsWork", "inject", e)
        }
    }
}
