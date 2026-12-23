package com.appswork

import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.hypot

/** Owns the floating windows, the bubble stack and the message cards. */
class FloatService : Service() {
    companion object {
        const val OPEN = "open"
        const val LAUNCHER = "launcher"
        const val MESSAGE = "message"
        const val STOP = "stop"
    }

    private class Win(
        val component: String,
        val root: FrameLayout,
        val texture: TextureView,
        val params: WindowManager.LayoutParams,
        val bubble: View,
    ) {
        var display = -1
        var surfaceTexture: SurfaceTexture? = null
        var surface: Surface? = null
        var minimized = false
        // a tapped notification, waiting for the app to be up
        var pending: PendingIntent? = null
    }

    private class Card(val view: View, val text: View, val params: WindowManager.LayoutParams) {
        var count = 0
        var intent: PendingIntent? = null
    }

    private val windows = LinkedHashMap<String, Win>()
    private val cards = LinkedHashMap<String, Card>()
    private var active: Win? = null
    private var plus: View? = null
    private var plusParams: WindowManager.LayoutParams? = null
    private var dockX = -1
    private var dockY = -1
    private val main = Handler(Looper.getMainLooper())
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private val dpi by lazy { (resources.displayMetrics.densityDpi * 0.65f).toInt() }
    private val panel by lazy { LauncherPanel(this) { open(it.component.flattenToString(), it.name) } }
    private val bubbleSize by lazy { dp(52) }
    private val screenWidth get() = resources.displayMetrics.widthPixels
    private val screenHeight get() = resources.displayMetrics.heightPixels

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("float", "Jendela", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0, Intent(this, FloatService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        startForeground(
            1, Notification.Builder(this, "float").setSmallIcon(R.drawable.logo)
                .setContentTitle("Apps Work berjalan")
                .addAction(Notification.Action.Builder(null, "Tutup semua", stop).build())
                .build()
        )
        Shell.onLost = {
            toast("Shizuku terputus. Jendela ditutup.")
            closeAll()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            OPEN -> {
                val component = intent.getStringExtra("component")
                if (component != null) open(component, intent.getStringExtra("title") ?: "")
            }
            LAUNCHER -> layoutStack()
            MESSAGE -> addMessage(intent)
            STOP -> {
                closeAll()
                stopSelf()
            }
        }
        stopIfIdle()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        closeAll()
        panel.hide()
        plus?.let { wm.removeView(it) }
        plus = null
        Shell.onLost = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // the phone rotated (a full screen game, say): pull everything back on screen
        dockX = -1
        windows.values.forEach {
            it.params.width = clampSize(it.params.width, dp(140), screenWidth)
            it.params.height = clampSize(it.params.height, dp(140), screenHeight)
            it.params.x = it.params.x.coerceIn(0, screenWidth - it.params.width)
            it.params.y = it.params.y.coerceIn(0, screenHeight - it.params.height)
            wm.updateViewLayout(it.root, it.params)
        }
        layoutStack()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun stopIfIdle() {
        if (windows.isEmpty() && cards.isEmpty() && !prefs(this).getBoolean("launcher", false)) stopSelf()
    }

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

    // ---- windows ----

    private fun open(component: String, title: String, pending: PendingIntent? = null) {
        val name = ComponentName.unflattenFromString(component) ?: return
        windows[component]?.let {
            it.pending = pending
            restore(it)
            return
        }
        val info = runCatching { packageManager.getApplicationInfo(name.packageName, 0) }.getOrNull() ?: return
        // games start wide; a second window starts below the first
        val game = info.category == ApplicationInfo.CATEGORY_GAME
        val short = minOf(screenWidth, screenHeight)
        val width = (short * if (game) 0.85f else 0.6f).toInt()
        val height = if (game) width * 9 / 16 else minOf((screenHeight * 0.55f).toInt(), width * 16 / 10)
        val y = screenHeight / 8 + (windows.size % 2) * (height + dp(8))
        val params = overlayParams(width, height, (screenWidth - width) / 3, y.coerceAtMost(screenHeight - height))

        val root = FrameLayout(this).apply {
            background = round(Color.BLACK, 16)
            clipToOutline = true
        }
        root.addView(label("Membuka $title...", 14f).apply { gravity = Gravity.CENTER })
        val bubble = bubbleIcon(packageManager.getApplicationIcon(info), 52).apply { contentDescription = title }
        val texture = TextureView(this)
        val win = Win(component, root, texture, params, bubble)
        win.pending = pending
        windows[component] = win
        active = win
        addRecent(this, component)

        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) = start(win, st, w, h)
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                st.setDefaultBufferSize(w, h)
                if (win.display >= 0) runCatching { Shell.service?.resizeDisplay(win.display, w, h, dpi) }
            }
            // kept, so the app keeps its screen while the window is re-attached to come to the front
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture) = false
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        texture.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN && active != win) {
                active = win
                layoutStack()
            }
            if (win.display >= 0) {
                val copy = localCopy(e)
                runCatching { Shell.service?.touch(win.display, copy) }
                copy.recycle()
            }
            true
        }
        root.addView(texture, FrameLayout.LayoutParams(-1, -1).apply {
            topMargin = dp(18)
            bottomMargin = dp(28)
        })
        addHandles(win)

        wm.addView(root, params)
        root.alpha = 0f
        root.scaleX = 0.85f
        root.scaleY = 0.85f
        root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start()

        addBubble(win)
        layoutStack()
    }

    private fun start(win: Win, st: SurfaceTexture, w: Int, h: Int) {
        st.setDefaultBufferSize(w, h)
        win.surfaceTexture = st
        val surface = Surface(st)
        win.surface = surface
        val connected = Shell.use { service ->
            if (windows[win.component] !== win) return@use
            win.display = runCatching { service.createDisplay(surface, w, h, dpi) }.getOrDefault(-1)
            if (win.display < 0) {
                toast("HP ini menolak membuat jendela.")
                close(win.component)
            } else launch(win)
        }
        // posted: we are still inside addView here
        if (!connected) main.post {
            toast("Shizuku belum aktif atau belum diizinkan.")
            close(win.component)
        }
    }

    private fun launch(win: Win) {
        val service = Shell.service ?: return
        val id = win.display
        if (id < 0) return
        thread {
            val ok = runCatching { service.launch(id, win.component) }.getOrDefault(false)
            main.post {
                if (windows[win.component] !== win) return@post
                if (!ok) {
                    toast("Aplikasi ini tidak bisa dibuka di jendela.")
                    close(win.component)
                } else if (win.pending != null) {
                    // give the app a moment to start, then let the notification pick the chat
                    main.postDelayed({ sendPending(win) }, 800)
                }
            }
        }
    }

    private fun sendPending(win: Win) {
        val intent = win.pending ?: return
        win.pending = null
        val options = ActivityOptions.makeBasic().setLaunchDisplayId(win.display)
        if (Build.VERSION.SDK_INT >= 34) {
            options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        }
        runCatching { intent.send(this, 0, null, null, null, null, options.toBundle()) }
            .onFailure { Log.w("AppsWork", "notification", it) }
    }

    /** Show a window again and bring it in front of the others. */
    private fun restore(win: Win) {
        setMinimized(win, false)
        active = win
        if (windows.size > 1) {
            wm.removeViewImmediate(win.root)
            win.surfaceTexture?.let { if (win.texture.surfaceTexture !== it) win.texture.setSurfaceTexture(it) }
            wm.addView(win.root, win.params)
            // bubbles stay on top of every window
            (windows.values.map { it.bubble }).forEach { raise(it) }
            plus?.let { raise(it) }
        }
        // brings the app back if it was opened on the phone screen in the meantime
        launch(win)
        layoutStack()
    }

    private fun raise(view: View) {
        val params = view.layoutParams
        wm.removeViewImmediate(view)
        wm.addView(view, params)
    }

    // Invisible instead of removed, so the surface lives on and the app keeps running.
    private fun setMinimized(win: Win, minimized: Boolean) {
        win.minimized = minimized
        if (minimized && win.display >= 0) runCatching { Shell.service?.hideKeyboard(win.display) }
        win.params.alpha = if (minimized) 0f else 1f
        win.params.flags = if (minimized) win.params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        else win.params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        wm.updateViewLayout(win.root, win.params)
    }

    private fun close(component: String) {
        val win = windows.remove(component) ?: return
        wm.removeViewImmediate(win.root)
        wm.removeView(win.bubble)
        if (win.display >= 0) runCatching { Shell.service?.releaseDisplay(win.display) }
        win.surface?.release()
        win.surfaceTexture?.release()
        if (active == win) active = windows.values.lastOrNull { !it.minimized }
        layoutStack()
        stopIfIdle()
    }

    private fun closeAll() {
        windows.keys.toList().forEach(::close)
        cards.keys.toList().forEach(::removeCard)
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
        fun control(symbol: String, name: String, gravity: Int) = label(symbol, 18f).apply {
            this.gravity = Gravity.CENTER
            background = round(0x99151B33.toInt(), 12)
            contentDescription = name
            win.root.addView(this, FrameLayout.LayoutParams(dp(48), dp(28), gravity))
        }

        // a wide invisible strip with a small pill drawn in it, so it is easy to grab
        val move = FrameLayout(this).apply { contentDescription = "Geser jendela" }
        move.addView(
            View(this).apply { background = round(0x99FFFFFF.toInt(), 4) },
            FrameLayout.LayoutParams(dp(56), dp(5), Gravity.CENTER),
        )
        win.root.addView(move, FrameLayout.LayoutParams(dp(120), dp(18), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        drag(move, win.params, win.root, onMove = {
            active = win
            layoutStack()
        })

        control("‹", "Kembali", Gravity.BOTTOM or Gravity.LEFT).setOnClickListener {
            if (win.display >= 0) runCatching { Shell.service?.back(win.display) }
        }

        var startX = 0f
        var startY = 0f
        var startW = 0
        var startH = 0
        control("◢", "Ubah ukuran", Gravity.BOTTOM or Gravity.RIGHT).setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = e.rawX; startY = e.rawY
                    startW = win.params.width; startH = win.params.height
                }
                MotionEvent.ACTION_MOVE -> {
                    win.params.width = clampSize(startW + (e.rawX - startX).toInt(), dp(140), screenWidth)
                    win.params.height = clampSize(startH + (e.rawY - startY).toInt(), dp(140), screenHeight)
                    wm.updateViewLayout(win.root, win.params)
                    active = win
                    layoutStack()
                }
            }
            true
        }
    }

    // ---- bubbles ----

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

    /** A bubble that can be thrown on the X at the bottom of the screen. */
    private fun dismissable(
        view: View, params: WindowManager.LayoutParams,
        onDismiss: () -> Unit, onTap: () -> Unit, onDrop: () -> Unit, onMove: () -> Unit = {},
    ) {
        val cross = label("✕", 24f).apply { gravity = Gravity.CENTER }
        var shown = false
        val size = dp(64)
        fun crossX() = (screenWidth - size) / 2
        fun crossY() = screenHeight - size * 2
        fun over() = hypot(
            (params.x + bubbleSize / 2 - crossX() - size / 2).toFloat(),
            (params.y + bubbleSize / 2 - crossY() - size / 2).toFloat(),
        ) < size

        drag(view, params, view, onMove = {
            cross.background = round(if (over()) Color.RED else 0xCC151B33.toInt(), 32)
            val scale = if (over()) 1.25f else 1f
            cross.scaleX = scale
            cross.scaleY = scale
            if (!shown) {
                wm.addView(cross, overlayParams(size, size, crossX(), crossY()))
                shown = true
            }
            onMove()
        }) { tapped ->
            if (shown) {
                wm.removeView(cross)
                shown = false
            }
            when {
                tapped -> onTap()
                over() -> onDismiss()
                else -> onDrop()
            }
        }
    }

    private fun addBubble(win: Win) {
        val params = overlayParams(bubbleSize, bubbleSize, screenWidth - bubbleSize, screenHeight / 4)
        dismissable(
            win.bubble, params,
            onDismiss = { close(win.component) },
            onTap = {
                if (!win.minimized && active == win) {
                    setMinimized(win, true)
                    active = windows.values.lastOrNull { !it.minimized }
                    layoutStack()
                } else restore(win)
            },
            onDrop = { layoutStack() },
        )
        wm.addView(win.bubble, params)
    }

    private fun place(view: View, params: WindowManager.LayoutParams, x: Int, y: Int) {
        params.x = x
        params.y = y
        wm.updateViewLayout(view, params)
    }

    private fun addPlus() {
        val view = label("+", 26f).apply {
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.logo)
            alpha = 0.85f
            contentDescription = "Buka aplikasi"
        }
        val params = overlayParams(bubbleSize, bubbleSize, screenWidth - bubbleSize, screenHeight / 4)
        // dragging "+" carries the whole stack
        dismissable(
            view, params,
            onDismiss = {
                closeAll()
                stopSelf()
            },
            onTap = { panel.show() },
            onDrop = {
                if (windows.values.all { it.minimized }) {
                    dockX = if (params.x + bubbleSize / 2 < screenWidth / 2) 0 else screenWidth - bubbleSize
                    dockY = params.y - windows.size * bubbleSize
                }
                layoutStack()
            },
            onMove = {
                windows.values.reversed().forEachIndexed { i, win ->
                    val p = win.bubble.layoutParams as WindowManager.LayoutParams
                    place(win.bubble, p, params.x, params.y - (i + 1) * bubbleSize)
                }
            },
        )
        wm.addView(view, params)
        plus = view
        plusParams = params
    }

    /** The column of bubbles sits beside the active window, or at the screen edge when all are minimised. */
    private fun layoutStack() {
        if (windows.isEmpty() && !prefs(this).getBoolean("launcher", false)) {
            plus?.let { wm.removeView(it) }
            plus = null
            return
        }
        if (plus == null) addPlus()
        if (dockX < 0) {
            dockX = screenWidth - bubbleSize
            dockY = screenHeight / 4
        }
        val count = windows.size + 1
        val win = active?.takeIf { !it.minimized }
        val (x, y) = if (win != null) {
            stackPosition(win.params.x, win.params.y, win.params.width, count, bubbleSize, screenWidth, screenHeight)
        } else stackPosition(dockX - bubbleSize, dockY, bubbleSize, count, bubbleSize, screenWidth, screenHeight)
        windows.values.forEachIndexed { i, w ->
            place(w.bubble, w.bubble.layoutParams as? WindowManager.LayoutParams ?: return@forEachIndexed, x, y + i * bubbleSize)
        }
        place(plus!!, plusParams!!, x, y + windows.size * bubbleSize)
    }

    // ---- message cards ----

    private fun addMessage(intent: Intent) {
        val app = intent.getStringExtra("package") ?: return
        val component = packageManager.getLaunchIntentForPackage(app)?.component?.flattenToString() ?: return
        val title = intent.getStringExtra("title") ?: return
        val message = intent.getStringExtra("text") ?: ""
        @Suppress("DEPRECATION")
        val tap = intent.getParcelableExtra<PendingIntent>("intent")
        val card = cards[app] ?: newCard(app, component, title)
        card.count++
        card.intent = tap
        val box = card.view as LinearLayout
        (card.text as LinearLayout).apply {
            (getChildAt(0) as TextView).text = title
            (getChildAt(1) as TextView).text = message
            visibility = View.VISIBLE
        }
        ((box.getChildAt(1) as FrameLayout).getChildAt(1) as TextView).text = card.count.toString()
        main.removeCallbacksAndMessages(card)
        main.postAtTime({
            card.text.visibility = View.GONE
        }, card, android.os.SystemClock.uptimeMillis() + 6000)
    }

    private fun newCard(app: String, component: String, title: String): Card {
        val text = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = card(20)
            setPadding(dp(14), dp(6), dp(14), dp(6))
        }
        repeat(2) { line ->
            text.addView(label("", 13f).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = dp(180)
                if (line == 0) paint.isFakeBoldText = true
            })
        }
        val icon = FrameLayout(this)
        icon.addView(bubbleIcon(packageManager.getApplicationIcon(app), 52))
        icon.addView(label("", 11f).apply {
            gravity = Gravity.CENTER
            background = round(Color.RED, 10)
        }, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP or Gravity.RIGHT))
        val box = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.RIGHT
            addView(text)
            addView(icon, dp(52), dp(52))
            contentDescription = "Pesan baru"
        }
        // anchored to the right edge: x is the distance from it
        val params = overlayParams(-2, -2, 0, screenHeight / 8 + cards.size * dp(60))
        params.gravity = Gravity.TOP or Gravity.RIGHT
        val card = Card(box, text, params)
        cards[app] = card
        var downX = 0f
        var downY = 0f
        box.setOnTouchListener { _, e ->
            // tap opens the chat, a swipe removes the card
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                downX = e.rawX
                downY = e.rawY
            } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                val tap = card.intent
                val swiped = hypot(e.rawX - downX, e.rawY - downY) > dp(40)
                removeCard(app)
                if (!swiped) {
                    val name = packageManager.getApplicationLabel(packageManager.getApplicationInfo(app, 0))
                    open(component, name.toString(), tap)
                }
                stopIfIdle()
            }
            true
        }
        wm.addView(box, params)
        return card
    }

    private fun removeCard(app: String) {
        val card = cards.remove(app) ?: return
        main.removeCallbacksAndMessages(card)
        wm.removeView(card.view)
    }
}
