package com.appswork

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku

class MainActivity : Activity() {
    private class App(val name: String, val component: ComponentName, val icon: Drawable)

    private var all = listOf<App>()
    private var shown = listOf<App>()
    private lateinit var status: TextView

    private val permissionResult = Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun card(radius: Int) = GradientDrawable().apply {
        setColor(Color.parseColor("#151B33"))
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), 0x22FFFFFF)
    }

    private fun label(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val muted = Color.parseColor("#9AA6C8")

        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(context).apply { setImageResource(R.drawable.logo) }, dp(48), dp(48))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
                addView(label("Apps Work", 22f, Color.WHITE).apply { paint.isFakeBoldText = true })
                addView(label("Aplikasi asli di jendela mengambang", 13f, muted))
            })
        }
        status = label("", 14f, Color.WHITE).apply {
            background = card(24)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { fixSetup() }
        }
        val search = EditText(this).apply {
            hint = "Cari aplikasi..."
            isSingleLine = true
            setTextColor(Color.WHITE)
            setHintTextColor(muted)
            background = card(24)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val grid = GridView(this).apply {
            numColumns = 4
            verticalSpacing = dp(16)
        }
        grid.adapter = adapter
        grid.setOnItemClickListener { _, _, position, _ -> open(shown[position]) }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = filter(s.toString())
            override fun afterTextChanged(s: Editable?) {}
        })

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(dp(16), dp(16), dp(16), 0)
            val gap = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
            addView(header)
            addView(status, gap)
            addView(search, gap)
            addView(grid, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12) })
        })

        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        all = packageManager.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map {
                App(
                    it.loadLabel(packageManager).toString(),
                    ComponentName(it.activityInfo.packageName, it.activityInfo.name),
                    it.loadIcon(packageManager),
                )
            }
            .sortedBy { it.name.lowercase() }
        filter("")
        Shizuku.addRequestPermissionResultListener(permissionResult)
        if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 0)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionResult)
        super.onDestroy()
    }

    /** The next thing the user still has to switch on, or null when all is ready. */
    private fun missing(): String? = when {
        !Settings.canDrawOverlays(this) -> "Ketuk: izinkan \"Tampil di atas aplikasi lain\""
        !Shizuku.pingBinder() -> "Shizuku belum aktif. Ketuk untuk membukanya"
        Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> "Ketuk: beri izin Shizuku"
        else -> null
    }

    private fun refresh() {
        val problem = missing()
        status.text = if (problem == null) "●  Siap — ketuk aplikasi untuk membukanya" else "○  $problem"
        status.setTextColor(Color.parseColor(if (problem == null) "#4ADE80" else "#FBBF24"))
    }

    private fun fixSetup() {
        when {
            !Settings.canDrawOverlays(this) ->
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            !Shizuku.pingBinder() -> {
                val shizuku = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                startActivity(shizuku ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
            }
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> Shizuku.requestPermission(0)
        }
        refresh()
    }

    private fun open(app: App) {
        missing()?.let {
            refresh()
            Toast.makeText(this, it, Toast.LENGTH_LONG).show()
            return
        }
        startForegroundService(
            Intent(this, FloatService::class.java)
                .putExtra("component", app.component.flattenToString())
                .putExtra("title", app.name)
        )
        moveTaskToBack(true)
    }

    private fun filter(query: String) {
        shown = all.filter { it.name.contains(query, ignoreCase = true) }
        adapter.notifyDataSetChanged()
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val cell = convertView as LinearLayout? ?: LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(ImageView(context).apply {
                    setBackgroundResource(R.drawable.logo)
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                }, dp(60), dp(60))
                addView(label("", 12f, Color.WHITE).apply {
                    gravity = Gravity.CENTER
                    maxLines = 2
                    minLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                })
            }
            (cell.getChildAt(0) as ImageView).setImageDrawable(shown[position].icon)
            (cell.getChildAt(1) as TextView).text = shown[position].name
            return cell
        }
    }
}
