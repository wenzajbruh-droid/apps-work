package com.appswork

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku

class MainActivity : Activity() {
    private var apps = listOf<App>()
    private lateinit var status: TextView

    private val permissionResult = Shizuku.OnRequestPermissionResultListener { _, _ -> setUp() }
    private val shizukuStarted = Shizuku.OnBinderReceivedListener { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        apps = loadApps(this)
        val adapter = AppAdapter(this, apps)

        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(context).apply { setImageResource(R.drawable.logo) }, dp(48), dp(48))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
                addView(label("Apps Work", 22f).apply { paint.isFakeBoldText = true })
                addView(label("Aplikasi asli di jendela mengambang", 13f, MUTED))
            })
        }
        status = label("", 14f).apply {
            background = card(24)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { setUp() }
        }
        val grid = GridView(this).apply {
            numColumns = 4
            verticalSpacing = dp(16)
            this.adapter = adapter
            setOnItemClickListener { _, _, position, _ -> open(adapter.getItem(position)) }
            setOnItemLongClickListener { _, _, position, _ ->
                menu(adapter.getItem(position))
                true
            }
        }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(dp(16), dp(16), dp(16), 0)
            val gap = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
            addView(header)
            addView(status, gap)
            addView(settingsCard(), gap)
            addView(searchBox(adapter), gap)
            addView(grid, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12) })
        })

        Shizuku.addRequestPermissionResultListener(permissionResult)
        Shizuku.addBinderReceivedListenerSticky(shizukuStarted)
        if (savedInstanceState == null) openShortcut(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openShortcut(intent)
    }

    override fun onResume() {
        super.onResume()
        refresh()
        if (prefs(this).getBoolean("launcher", false) && missing() == null) send(FloatService.LAUNCHER)
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionResult)
        Shizuku.removeBinderReceivedListener(shizukuStarted)
        super.onDestroy()
    }

    private fun send(action: String, app: App? = null) {
        val intent = Intent(this, FloatService::class.java).setAction(action)
        if (app != null) intent.putExtra("component", app.component.flattenToString()).putExtra("title", app.name)
        startForegroundService(intent)
    }

    private fun settingsCard(): View {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        fun toggle(key: String, title: String, detail: String, changed: (Boolean) -> Unit) {
            val switch = Switch(this).apply {
                text = title
                setTextColor(Color.WHITE)
                isChecked = prefs(context).getBoolean(key, false)
                setPadding(0, dp(10), 0, 0)
                setOnCheckedChangeListener { _, on ->
                    prefs(context).edit().putBoolean(key, on).apply()
                    changed(on)
                }
            }
            content.addView(switch)
            content.addView(label(detail, 12f, MUTED))
        }
        toggle("launcher", "Gelembung peluncur", "Gelembung \"+\" selalu ada di atas aplikasi lain") {
            if (missing() == null) send(FloatService.LAUNCHER) else setUp()
        }
        toggle(
            "cards", "Kartu pesan mengambang",
            "Pesan WhatsApp, IG, Telegram, dll. muncul sebagai kartu; ketuk = buka di jendela",
        ) { on -> if (on) Shell.use { it.grantAccess(true) } || run { setUp(); false } }
        toggle(
            "quiet", "Matikan pop-up notifikasi",
            "Biar tidak dobel. Berlaku untuk SEMUA aplikasi; notifikasi tetap ada di bilah notifikasi",
        ) { on -> if (!Shell.use { it.setHeadsUp(!on) }) setUp() }

        val arrow = label("▾", 18f, MUTED)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = card(16)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label("Pengaturan", 15f).apply { paint.isFakeBoldText = true })
                    addView(label("Gelembung peluncur · Kartu pesan", 12f, MUTED))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(arrow)
                setOnClickListener {
                    val opening = content.visibility != View.VISIBLE
                    content.visibility = if (opening) View.VISIBLE else View.GONE
                    arrow.text = if (opening) "▴" else "▾"
                }
            })
            addView(content)
        }
    }

    /** The next thing the user still has to switch on, or null when all is ready. */
    private fun missing(): String? = when {
        !Shizuku.pingBinder() -> "Shizuku belum aktif. Ketuk untuk membukanya"
        !Shell.allowed() -> "Ketuk: beri izin Shizuku"
        !Settings.canDrawOverlays(this) -> "Ketuk untuk menyelesaikan izin"
        else -> null
    }

    private fun refresh() {
        val problem = missing()
        status.text = if (problem == null) "●  Siap — ketuk aplikasi untuk membukanya" else "○  $problem"
        status.setTextColor(Color.parseColor(if (problem == null) "#4ADE80" else "#FBBF24"))
    }

    private fun setUp() {
        when {
            !Shizuku.pingBinder() -> {
                val shizuku = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                startActivity(shizuku ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
            }
            !Shell.allowed() -> Shizuku.requestPermission(0)
            // Shizuku switches on the other permissions, so there are no more settings screens to visit
            else -> Shell.use {
                it.grantAccess(prefs(this).getBoolean("cards", false))
                status.postDelayed({
                    if (Settings.canDrawOverlays(this)) refresh() else startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                    )
                }, 500)
            }
        }
        refresh()
    }

    private fun open(app: App) {
        missing()?.let {
            refresh()
            Toast.makeText(this, it, Toast.LENGTH_LONG).show()
            return
        }
        send(FloatService.OPEN, app)
        moveTaskToBack(true)
    }

    // Any app can send this intent, so only apps that are in our own list are opened.
    private fun openShortcut(intent: Intent) {
        val wanted = intent.getStringExtra("component") ?: return
        intent.removeExtra("component")
        val app = apps.find { it.component.flattenToString() == wanted } ?: return
        // Shizuku may need a moment after a cold start
        window.decorView.postDelayed({ open(app) }, 300)
    }

    private fun menu(app: App) {
        val items = arrayOf("Buka di jendela mengambang", "Buat pintasan di layar utama", "Info aplikasi")
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(app.name)
            .setIcon(app.icon)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> open(app)
                    1 -> pin(app)
                    else -> startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${app.component.packageName}"),
                        )
                    )
                }
            }
            .show()
    }

    private fun pin(app: App) {
        val manager = getSystemService(ShortcutManager::class.java)
        val bitmap = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        app.icon.setBounds(0, 0, 192, 192)
        app.icon.draw(Canvas(bitmap))
        val intent = Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .putExtra("component", app.component.flattenToString())
        val shortcut = ShortcutInfo.Builder(this, app.component.flattenToString())
            .setShortLabel(app.name)
            .setIcon(Icon.createWithBitmap(bitmap))
            .setIntent(intent)
            .build()
        if (!manager.requestPinShortcut(shortcut, null)) {
            Toast.makeText(this, "Peluncur HP ini tidak mendukung pintasan", Toast.LENGTH_LONG).show()
        }
    }
}
