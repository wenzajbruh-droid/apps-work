package com.appswork

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

val MUTED = Color.parseColor("#9AA6C8")
val CARD = Color.parseColor("#151B33")

class App(val name: String, val component: ComponentName, val icon: Drawable)

fun loadApps(context: Context): List<App> {
    val pm = context.packageManager
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(launcher, 0)
        .filter { it.activityInfo.packageName != context.packageName }
        .map {
            App(
                it.loadLabel(pm).toString(),
                ComponentName(it.activityInfo.packageName, it.activityInfo.name),
                it.loadIcon(pm),
            )
        }
        .sortedBy { it.name.lowercase() }
}

fun prefs(context: Context) = context.getSharedPreferences("apps-work", Context.MODE_PRIVATE)!!

fun recents(context: Context): List<String> =
    prefs(context).getString("recents", "")!!.split(';').filter { it.isNotEmpty() }

fun addRecent(context: Context, component: String) {
    val list = (listOf(component) + recents(context)).distinct().take(4)
    prefs(context).edit().putString("recents", list.joinToString(";")).apply()
}

fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

fun Context.round(color: Int, radius: Int) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radius).toFloat()
}

fun Context.card(radius: Int) = round(CARD, radius).apply { setStroke(dp(1), 0x22FFFFFF) }

fun Context.label(value: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
    text = value
    textSize = size
    setTextColor(color)
}

/** An app icon inside a glass bubble. */
fun Context.bubbleIcon(icon: Drawable?, size: Int) = ImageView(this).apply {
    setImageDrawable(icon)
    setBackgroundResource(R.drawable.logo)
    setPadding(dp(size / 6), dp(size / 6), dp(size / 6), dp(size / 6))
    layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
}

fun Context.appCell(app: App, reuse: View? = null): LinearLayout {
    val cell = reuse as LinearLayout? ?: LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(bubbleIcon(null, 60))
        addView(label("", 12f).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            minLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
    }
    (cell.getChildAt(0) as ImageView).setImageDrawable(app.icon)
    (cell.getChildAt(1) as TextView).text = app.name
    return cell
}

class AppAdapter(private val context: Context, private val all: List<App>) : BaseAdapter() {
    private var shown = all

    fun filter(query: String) {
        shown = all.filter { it.name.contains(query, ignoreCase = true) }
        notifyDataSetChanged()
    }

    override fun getCount() = shown.size
    override fun getItem(position: Int) = shown[position]
    override fun getItemId(position: Int) = position.toLong()
    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
        context.appCell(shown[position], convertView)
}

fun Context.searchBox(adapter: AppAdapter) = EditText(this).apply {
    hint = "Cari aplikasi..."
    isSingleLine = true
    setTextColor(Color.WHITE)
    setHintTextColor(MUTED)
    background = card(24)
    setPadding(dp(16), dp(12), dp(16), dp(12))
    addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = adapter.filter(s.toString())
        override fun afterTextChanged(s: Editable?) {}
    })
}
