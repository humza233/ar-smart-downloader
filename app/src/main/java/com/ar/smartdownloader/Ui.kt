package com.ar.smartdownloader

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import java.util.concurrent.Executors

/** Colours for the current theme. Create it after the activity has been created. */
class Palette(ctx: Context) {
    val night = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    val bg = hex(if (night) "#0D1117" else "#F4F6FA")
    val card = hex(if (night) "#1A1F2B" else "#FFFFFF")
    val field = hex(if (night) "#0F131B" else "#EEF1F6")
    val text = hex(if (night) "#F9FAFB" else "#111827")
    val subText = hex(if (night) "#9CA3AF" else "#6B7280")
    val outline = hex(if (night) "#2E3644" else "#D5DBE5")
    val thumb = hex(if (night) "#2A3341" else "#DDE2EA")
    val accent = hex("#2563EB")
    val onAccent = hex("#FFFFFF")

    private fun hex(value: String): Int = Color.parseColor(value)
}

object Ui {
    const val TAB_HOME = 0
    const val TAB_DOWNLOADS = 1
    const val TAB_LIBRARY = 2
    const val TAB_STATUS = 3
    const val TAB_SETTINGS = 4

    const val THEME_SYSTEM = 0
    const val THEME_LIGHT = 1
    const val THEME_DARK = 2

    private const val PREFS = "ui"
    private const val KEY_THEME = "theme"
    private const val STATUS_FOLDER = "/ARSmartDownloader/Statuses"

    /** Downloads saved from links live here; saved WhatsApp statuses go into a sub-folder. */
    fun downloadsRelPath(): String = Environment.DIRECTORY_DOWNLOADS + "/ARSmartDownloader"
    fun statusRelPath(): String = Environment.DIRECTORY_DOWNLOADS + STATUS_FOLDER

    // ---------- Theme ----------

    fun savedTheme(ctx: Context): Int = prefs(ctx).getInt(KEY_THEME, THEME_SYSTEM)

    fun saveTheme(ctx: Context, value: Int) {
        prefs(ctx).edit().putInt(KEY_THEME, value).apply()
        AppCompatDelegate.setDefaultNightMode(modeFor(value))
    }

    /** Called at the start of every screen so the chosen theme is used. */
    fun applyTheme(ctx: Context) {
        val mode = modeFor(savedTheme(ctx))
        if (AppCompatDelegate.getDefaultNightMode() != mode) {
            AppCompatDelegate.setDefaultNightMode(mode)
        }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun modeFor(value: Int): Int = when (value) {
        THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
        THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
        else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
    }

    // ---------- Building blocks ----------

    fun dp(ctx: Context, value: Int): Int = (value * ctx.resources.displayMetrics.density).toInt()

    fun rounded(ctx: Context, color: Int, radiusDp: Int, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(ctx, radiusDp).toFloat()
            if (strokeColor != null) setStroke(dp(ctx, 1), strokeColor)
        }

    fun card(ctx: Context, p: Palette): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(ctx, p.card, 16)
        setPadding(dp(ctx, 16), dp(ctx, 16), dp(ctx, 16), dp(ctx, 16))
    }

    fun header(ctx: Context, p: Palette, title: String, subtitle: String): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(ctx, 8))
            addView(TextView(ctx).apply {
                text = title
                textSize = 28f
                setTextColor(p.text)
                setTypeface(null, Typeface.BOLD)
            })
            addView(TextView(ctx).apply {
                text = subtitle
                textSize = 14f
                setTextColor(p.subText)
            })
        }

    fun label(ctx: Context, p: Palette, value: String): TextView = TextView(ctx).apply {
        text = value
        textSize = 13f
        setTextColor(p.subText)
    }

    fun filledButton(ctx: Context, p: Palette, label: String, onClick: () -> Unit): Button =
        Button(ctx).apply {
            text = label
            isAllCaps = false
            setTextColor(p.onAccent)
            setTypeface(null, Typeface.BOLD)
            background = rounded(ctx, p.accent, 14)
            minHeight = dp(ctx, 52)
            setOnClickListener { onClick() }
        }

    fun outlineButton(ctx: Context, p: Palette, label: String, onClick: () -> Unit): Button =
        Button(ctx).apply {
            text = label
            isAllCaps = false
            setTextColor(p.accent)
            background = rounded(ctx, Color.TRANSPARENT, 14, p.outline)
            minHeight = dp(ctx, 44)
            setOnClickListener { onClick() }
        }

    fun textButton(ctx: Context, p: Palette, label: String, onClick: () -> Unit): TextView =
        TextView(ctx).apply {
            text = label
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.accent)
            setPadding(dp(ctx, 8), dp(ctx, 8), dp(ctx, 8), dp(ctx, 8))
            setOnClickListener { onClick() }
        }

    fun chip(ctx: Context, p: Palette, label: String, selected: Boolean, onClick: () -> Unit): TextView =
        TextView(ctx).apply {
            text = label
            textSize = 15f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (selected) p.onAccent else p.text)
            background = if (selected) {
                rounded(ctx, p.accent, 22)
            } else {
                rounded(ctx, Color.TRANSPARENT, 22, p.outline)
            }
            setPadding(dp(ctx, 18), dp(ctx, 10), dp(ctx, 18), dp(ctx, 10))
            setOnClickListener { onClick() }
        }

    /** Two-option switch (for example Images | Videos). */
    fun segmented(
        ctx: Context,
        p: Palette,
        left: String,
        right: String,
        rightSelected: Boolean,
        onLeft: () -> Unit,
        onRight: () -> Unit
    ): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        background = rounded(ctx, p.field, 14)
        setPadding(dp(ctx, 4), dp(ctx, 4), dp(ctx, 4), dp(ctx, 4))
        addView(
            segment(ctx, p, left, !rightSelected, onLeft),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        addView(
            segment(ctx, p, right, rightSelected, onRight),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
    }

    private fun segment(ctx: Context, p: Palette, label: String, selected: Boolean, onClick: () -> Unit): TextView =
        TextView(ctx).apply {
            text = label
            textSize = 15f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (selected) p.onAccent else p.subText)
            background = if (selected) rounded(ctx, p.accent, 11) else rounded(ctx, Color.TRANSPARENT, 11)
            setPadding(0, dp(ctx, 12), 0, dp(ctx, 12))
            setOnClickListener { onClick() }
        }

    /** Lays out cells in two columns, like the WhatsApp Status grid. */
    fun twoColumns(ctx: Context, cells: List<View>): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        cells.chunked(2).forEach { pair ->
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                pair.forEach { cell ->
                    addView(
                        cell,
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            setMargins(dp(ctx, 6), dp(ctx, 6), dp(ctx, 6), dp(ctx, 6))
                        }
                    )
                }
                if (pair.size == 1) addView(View(ctx), LinearLayout.LayoutParams(0, 0, 1f))
            })
        }
    }

    /** One grid cell: thumbnail (tap to open) with action buttons under it. */
    fun mediaCell(
        ctx: Context,
        p: Palette,
        uri: Uri,
        isVideo: Boolean,
        subtitle: String,
        actions: List<Pair<String, (Button) -> Unit>>,
        onThumbClick: () -> Unit
    ): LinearLayout {
        val thumb = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(if (isVideo) R.drawable.ic_play_placeholder else R.drawable.ic_image_placeholder)
            setColorFilter(p.subText)
            background = rounded(ctx, p.thumb, 14)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(ctx, 150)
            )
            setOnClickListener { onThumbClick() }
        }
        ThumbLoader.load(thumb, ctx, uri, isVideo)

        val buttons = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(ctx, 8), 0, 0)
            actions.forEachIndexed { index, (label, onClick) ->
                val button = outlineButton(ctx, p, label) {}
                button.setOnClickListener { onClick(button) }
                addView(
                    button,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (index > 0) marginStart = dp(ctx, 6)
                    }
                )
            }
        }

        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(thumb)
            if (subtitle.isNotEmpty()) {
                addView(TextView(ctx).apply {
                    text = subtitle
                    textSize = 12f
                    setTextColor(p.subText)
                    setPadding(0, dp(ctx, 6), 0, 0)
                })
            }
            addView(buttons)
        }
    }

    // ---------- Bottom navigation and screen frame ----------

    private data class NavTab(val label: String, val target: Class<out AppCompatActivity>, val icon: Int)

    private fun tabs(): List<NavTab> = listOf(
        NavTab("Home", MainActivity::class.java, R.drawable.ic_nav_home),
        NavTab("Downloads", DownloadsActivity::class.java, R.drawable.ic_nav_download),
        NavTab("Library", LibraryActivity::class.java, R.drawable.ic_nav_library),
        NavTab("WhatsApp Status", StatusActivity::class.java, R.drawable.ic_nav_whatsapp),
        NavTab("Settings", SettingsActivity::class.java, R.drawable.ic_nav_settings)
    )

    /** Wraps a screen's content with the bottom navigation bar. */
    fun frame(activity: AppCompatActivity, selected: Int, content: View): View {
        val p = Palette(activity)
        activity.window.statusBarColor = p.bg
        activity.window.navigationBarColor = p.card
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
        }
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(bottomNav(activity, p, selected))
        return root
    }

    private fun bottomNav(activity: AppCompatActivity, p: Palette, selected: Int): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(p.card)
            setPadding(0, dp(activity, 8), 0, dp(activity, 8))
            tabs().forEachIndexed { index, tab ->
                val color = if (index == selected) p.accent else p.subText
                val item = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setOnClickListener { navigate(activity, tab.target) }
                    addView(ImageView(activity).apply {
                        setImageResource(tab.icon)
                        setColorFilter(color)
                        layoutParams = LinearLayout.LayoutParams(dp(activity, 24), dp(activity, 24))
                    })
                    addView(TextView(activity).apply {
                        text = tab.label
                        textSize = 11f
                        gravity = Gravity.CENTER
                        setTextColor(color)
                    })
                }
                addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        }

    fun navigate(from: AppCompatActivity, target: Class<out AppCompatActivity>) {
        if (from.javaClass == target) return
        val intent = Intent(from, target).addFlags(
            Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        )
        from.startActivity(intent)
        from.overridePendingTransition(0, 0)
    }
}

/** Loads photo and video thumbnails in the background. */
object ThumbLoader {
    private const val MAX_PX = 360
    private val pool = Executors.newFixedThreadPool(3)

    fun load(view: ImageView, ctx: Context, uri: Uri, isVideo: Boolean) {
        pool.execute {
            val bitmap = try {
                if (isVideo) videoThumb(ctx, uri) else photoThumb(ctx, uri)
            } catch (e: Throwable) {
                null
            }
            if (bitmap != null) {
                view.post {
                    view.scaleType = ImageView.ScaleType.CENTER_CROP
                    view.clearColorFilter()
                    view.setImageBitmap(bitmap)
                }
            }
        }
    }

    private fun photoThumb(ctx: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > MAX_PX * 2 || bounds.outHeight / sample > MAX_PX * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        return bitmap?.let { scaleDown(it) }
    }

    private fun videoThumb(ctx: Context, uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(ctx, uri)
            retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { scaleDown(it) }
        } finally {
            retriever.release()
        }
    }

    private fun scaleDown(bitmap: Bitmap): Bitmap {
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= MAX_PX) return bitmap
        val factor = MAX_PX.toFloat() / largest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * factor).toInt().coerceAtLeast(1),
            (bitmap.height * factor).toInt().coerceAtLeast(1),
            true
        )
    }
}
