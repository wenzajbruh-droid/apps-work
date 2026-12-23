package com.appswork

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.hypot

/** Owns every floating window and its bubble. */
class FloatService : Service() {
    private class Win(
        val component: String,
        val root: FrameLayout,
        val params: WindowManager.LayoutParams,
        val bubble: View,
    ) {
        var display = -1
        var surface: Surface? = null
    }

    private val windows = LinkedHashMap<String, Win>()
    private val waiting = ArrayList<() -> Unit>()
    private var shell: IShell? = null
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private val dpi by lazy { (resources.displayMetrics.densityDpi * 0.65f).toInt() }

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(packageName, ShellService::class.java.name))
            .daemon(false).processNameSuffix("shell").version(1)
    }
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            shell = IShell.Stub.asInterface(binder)
            waiting.forEach { it() }
            waiting.clear()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            shell = null
            toast("Shizuku terputus. Jendela ditutup.")
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("float", "Jendela", NotificationManager.IMPORTANCE_LOW))
        startForeground(
            1, Notification.Builder(this, "float").setSmallIcon(R.drawable.logo)
                .setContentTitle("Apps Work berjalan").build()
        )
        Shizuku.bindUserService(args, connection)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val component = intent?.getStringExtra("component") ?: return START_NOT_STICKY
        val title = intent.getStringExtra("title") ?: ""
        val open = { show(component, title) }
        if (shell == null) waiting.add(open) else open()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        windows.keys.toList().forEach(::close)
        Shizuku.unbindUserService(args, connection, true)
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun overlayParams(w: Int, h: Int, x: Int, y: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).also {
        it.gravity = Gravity.TOP or Gravity.LEFT
        it.x = x
        it.y = y
    }

    private fun round(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun show(component: String, title: String) {
        windows[component]?.let { setMinimized(it, false); return }
        val screen = resources.displayMetrics
        val params = overlayParams(
            (screen.widthPixels * 0.6f).toInt(), (screen.heightPixels * 0.5f).toInt(),
            screen.widthPixels / 8, screen.heightPixels / 6,
        )
        val root = FrameLayout(this).apply {
            background = round(Color.BLACK, 16)
            clipToOutline = true
        }
        val loading = TextView(this).apply {
            text = "Membuka $title..."
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        root.addView(loading)

        val bubble = ImageView(this).apply {
            setImageDrawable(packageManager.getActivityIcon(ComponentName.unflattenFromString(component)!!))
            setBackgroundResource(R.drawable.logo)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = title
        }
        val win = Win(component, root, params, bubble)
        windows[component] = win

        val texture = TextureView(this)
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) = start(win, st, w, h)
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                st.setDefaultBufferSize(w, h)
                if (win.display >= 0) shell?.resizeDisplay(win.display, w, h, dpi)
            }
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture) = true
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        texture.setOnTouchListener { _, e ->
            if (win.display >= 0) {
                val copy = localCopy(e)
                shell?.touch(win.display, copy)
                copy.recycle()
            }
            true
        }
        root.addView(texture)
        addHandles(win)

        wm.addView(root, params)
        addBubble(win)
    }

    private fun start(win: Win, st: SurfaceTexture, w: Int, h: Int) {
        val service = shell ?: return
        st.setDefaultBufferSize(w, h)
        val surface = Surface(st)
        win.surface = surface
        win.display = service.createDisplay(surface, w, h, dpi)
        if (win.display < 0) {
            toast("HP ini menolak membuat jendela.")
            close(win.component)
            return
        }
        val id = win.display
        thread {
            val ok = runCatching { service.launch(id, win.component) }.getOrDefault(false)
            if (!ok) win.root.post {
                toast("Aplikasi ini tidak bisa dibuka di jendela.")
                close(win.component)
            }
        }
    }

    /** Same gesture, with coordinates relative to the window instead of the phone screen. */
    private fun localCopy(e: MotionEvent): MotionEvent {
        val props = Array(e.pointerCount) { i ->
            MotionEvent.PointerProperties().also { e.getPointerProperties(i, it) }
        }
        val coords = Array(e.pointerCount) { i ->
            MotionEvent.PointerCoords().also { e.getPointerCoords(i, it) }
        }
        return MotionEvent.obtain(
            e.downTime, e.eventTime, e.action, e.pointerCount, props, coords,
            e.metaState, e.buttonState, 1f, 1f, 0, 0, e.source, 0,
        )
    }

    private fun addHandles(win: Win) {
        val move = View(this).apply {
            background = round(0x99FFFFFF.toInt(), 4)
            contentDescription = "Geser jendela"
        }
        win.root.addView(move, FrameLayout.LayoutParams(dp(64), dp(8), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        drag(move, win.params, win.root)

        val back = TextView(this).apply {
            text = "‹"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = round(0x99151B33.toInt(), 16)
            contentDescription = "Kembali"
            setOnClickListener { if (win.display >= 0) shell?.back(win.display) }
        }
        win.root.addView(back, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.BOTTOM or Gravity.LEFT))

        val resize = TextView(this).apply {
            text = "◢"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = round(0x99151B33.toInt(), 8)
            contentDescription = "Ubah ukuran"
        }
        win.root.addView(resize, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.BOTTOM or Gravity.RIGHT))
        var startX = 0f
        var startY = 0f
        var startW = 0
        var startH = 0
        resize.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = e.rawX; startY = e.rawY
                    startW = win.params.width; startH = win.params.height
                }
                MotionEvent.ACTION_MOVE -> {
                    val screen = resources.displayMetrics
                    win.params.width = clampSize(startW + (e.rawX - startX).toInt(), dp(140), screen.widthPixels)
                    win.params.height = clampSize(startH + (e.rawY - startY).toInt(), dp(140), screen.heightPixels)
                    wm.updateViewLayout(win.root, win.params)
                }
            }
            true
        }
    }

    /** Drags an overlay window by [handle]; a touch that does not move is reported as a tap. */
    private fun drag(
        handle: View, params: WindowManager.LayoutParams, target: View,
        onMove: () -> Unit = {}, onUp: (tapped: Boolean) -> Unit = {},
    ) {
        var downX = 0f
        var downY = 0f
        var x = 0
        var y = 0
        var moved = false
        handle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; x = params.x; y = params.y; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    if (moved) {
                        params.x = x + dx.toInt()
                        params.y = y + dy.toInt()
                        wm.updateViewLayout(target, params)
                        onMove()
                    }
                }
                MotionEvent.ACTION_UP -> onUp(!moved)
                MotionEvent.ACTION_CANCEL -> onUp(false)
            }
            true
        }
    }

    private fun addBubble(win: Win) {
        val screen = resources.displayMetrics
        val size = dp(52)
        val params = overlayParams(size, size, screen.widthPixels - size, screen.heightPixels / 6 + (windows.size - 1) * size)
        val cross = TextView(this).apply {
            text = "✕"
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }
        val crossSize = dp(64)
        val crossParams = overlayParams(
            crossSize, crossSize, (screen.widthPixels - crossSize) / 2, screen.heightPixels - crossSize * 2,
        )
        var crossShown = false
        fun overCross() = hypot(
            (params.x + size / 2 - crossParams.x - crossSize / 2).toFloat(),
            (params.y + size / 2 - crossParams.y - crossSize / 2).toFloat(),
        ) < crossSize

        drag(win.bubble, params, win.bubble, onMove = {
            cross.background = round(if (overCross()) Color.RED else 0xCC151B33.toInt(), 32)
            if (!crossShown) {
                wm.addView(cross, crossParams)
                crossShown = true
            }
        }) { tapped ->
            if (crossShown) {
                wm.removeView(cross)
                crossShown = false
            }
            when {
                tapped -> setMinimized(win, win.params.alpha != 0f)
                overCross() -> close(win.component)
                else -> {
                    params.x = if (params.x + size / 2 < screen.widthPixels / 2) 0 else screen.widthPixels - size
                    wm.updateViewLayout(win.bubble, params)
                }
            }
        }
        wm.addView(win.bubble, params)
    }

    // Invisible instead of removed, so the surface lives on and the app keeps running.
    private fun setMinimized(win: Win, minimized: Boolean) {
        win.params.alpha = if (minimized) 0f else 1f
        win.params.flags = if (minimized) win.params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        else win.params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        wm.updateViewLayout(win.root, win.params)
    }

    private fun close(component: String) {
        val win = windows.remove(component) ?: return
        wm.removeView(win.root)
        wm.removeView(win.bubble)
        if (win.display >= 0) runCatching { shell?.releaseDisplay(win.display) }
        win.surface?.release()
        if (windows.isEmpty()) stopSelf()
    }
}
