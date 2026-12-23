package com.appswork

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.LinearLayout

/** The "+" panel: recent apps, search and all apps, drawn over whatever is on screen. */
class LauncherPanel(private val context: Context, private val open: (App) -> Unit) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private var view: FrameLayout? = null

    fun show() = with(context) {
        if (view != null) return
        val apps = loadApps(this)
        val adapter = AppAdapter(this, apps)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = card(20)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            isClickable = true
        }
        box.addView(label("Buka di jendela mengambang", 16f).apply { paint.isFakeBoldText = true })
        val recent = recents(this).mapNotNull { id -> apps.find { it.component.flattenToString() == id } }
        if (recent.isNotEmpty()) {
            box.addView(label("Terakhir dipakai", 12f, MUTED).apply { setPadding(0, dp(8), 0, dp(6)) })
            val row = LinearLayout(this)
            recent.forEach { app ->
                val cell = appCell(app)
                cell.setOnClickListener { pick(app) }
                row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
            }
            repeat(4 - recent.size) { row.addView(FrameLayout(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            box.addView(row)
        }
        box.addView(searchBox(adapter), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val grid = GridView(this).apply {
            numColumns = 4
            verticalSpacing = dp(12)
            this.adapter = adapter
            setOnItemClickListener { _, _, position, _ -> pick(adapter.getItem(position)) }
        }
        box.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12) })

        val dim = object : FrameLayout(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
                if (event.action == KeyEvent.ACTION_UP) hide()
                return true
            }
        }
        dim.setBackgroundColor(0x99000000.toInt())
        dim.setOnClickListener { hide() }
        val screen = resources.displayMetrics
        dim.addView(box, FrameLayout.LayoutParams(
            minOf((screen.widthPixels * 0.9f).toInt(), dp(400)), (screen.heightPixels * 0.7f).toInt(), Gravity.CENTER,
        ))
        // focusable, so the keyboard works in the search box
        wm.addView(dim, WindowManager.LayoutParams(
            -1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, 0, PixelFormat.TRANSLUCENT,
        ))
        dim.isFocusableInTouchMode = true
        dim.requestFocus()
        view = dim
    }

    fun hide() {
        view?.let { wm.removeView(it) }
        view = null
    }

    private fun pick(app: App) {
        hide()
        open(app)
    }
}
