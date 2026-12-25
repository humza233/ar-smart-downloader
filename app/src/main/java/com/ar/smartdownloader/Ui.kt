package com.ar.smartdownloader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Colours of the design, for the dark and the light theme. */
class Palette(val dark: Boolean) {
    val bg = c(if (dark) "#0E1116" else "#F6F8FB")
    val card = c(if (dark) "#1A1F27" else "#FFFFFF")
    val cardBorder = c(if (dark) "#1A1F27" else "#E2E8F0")
    val tile = c(if (dark) "#2A3340" else "#DCE6F5")
    val text = c(if (dark) "#F2F4F7" else "#0F172A")
    val muted = c(if (dark) "#9AA4B2" else "#5B6B80")
    val chipBorder = c(if (dark) "#2F3846" else "#CBD5E1")
    val navBorder = c(if (dark) "#222A35" else "#E2E8F0")
    val primary = c("#2563EB")
    val link = c(if (dark) "#8AB4FF" else "#1D4ED8")
    val green = c(if (dark) "#34D399" else "#0F9D6B")
    val segBg = c(if (dark) "#2A3340" else "#E7EEF9")
    val barTrack = c(if (dark) "#2A3340" else "#DCE6F5")
    val inputBg = c(if (dark) "#0E1116" else "#F1F5F9")
    val danger = c("#EF4444")

    private fun c(hex: String): Int = Color.parseColor(hex)
}

/** Thin rounded progress bar (6dp) like in the design. */
class ThinBar(ctx: Context, private val track: Int, private val fill: Int) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    var value: Int = 0
        set(v) {
            field = v.coerceIn(0, 100)
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val r = h / 2f
        paint.color = track
        canvas.drawRoundRect(0f, 0f, width.toFloat(), h, r, r, paint)
        if (value > 0) {
            paint.color = fill
            canvas.drawRoundRect(0f, 0f, width * value / 100f, h, r, r, paint)
        }
    }
}

/** A thumbnail tile: rounded box, picture on top, icon in the middle. */
class Thumb(val frame: FrameLayout, val image: ImageView, val icon: ImageView)

fun formatDuration(totalSec: Long): String {
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%d:%02d", m, s)
}

/** Builds the views of the design in code. */
class Ui(val ctx: Context, val p: Palette) {

    companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }

    fun dp(v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()
    fun dpf(v: Int): Float = v * ctx.resources.displayMetrics.density

    fun shape(color: Int, radiusDp: Int, strokeColor: Int = 0, strokeDp: Int = 0): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.RECTANGLE
        g.setColor(color)
        g.cornerRadius = dpf(radiusDp)
        if (strokeDp > 0) g.setStroke(dp(strokeDp), strokeColor)
        return g
    }

    /** Layout params for LinearLayout children. Sizes in px (use dp()), margins in dp. */
    fun lp(
        w: Int = MATCH,
        h: Int = WRAP,
        top: Int = 0,
        bottom: Int = 0,
        start: Int = 0,
        end: Int = 0,
        weight: Float = 0f
    ): LinearLayout.LayoutParams {
        val l = LinearLayout.LayoutParams(w, h, weight)
        l.setMargins(dp(start), dp(top), dp(end), dp(bottom))
        return l
    }

    fun tv(s: CharSequence, size: Float = 15f, color: Int = p.text, style: Int = 0): TextView {
        val t = TextView(ctx)
        t.text = s
        t.textSize = size
        t.setTextColor(color)
        if (style == 1) t.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        if (style == 2) t.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        return t
    }

    private fun gaps(l: LinearLayout, gapDp: Int, vertical: Boolean) {
        val d = GradientDrawable()
        d.setColor(Color.TRANSPARENT)
        if (vertical) d.setSize(1, dp(gapDp)) else d.setSize(dp(gapDp), 1)
        l.dividerDrawable = d
        l.showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
    }

    fun vbox(gapDp: Int = 0): LinearLayout {
        val l = LinearLayout(ctx)
        l.orientation = LinearLayout.VERTICAL
        if (gapDp > 0) gaps(l, gapDp, true)
        return l
    }

    fun hbox(gapDp: Int = 0): LinearLayout {
        val l = LinearLayout(ctx)
        l.orientation = LinearLayout.HORIZONTAL
        l.gravity = Gravity.CENTER_VERTICAL
        if (gapDp > 0) gaps(l, gapDp, false)
        return l
    }

    fun card(gapDp: Int = 12): LinearLayout {
        val c = vbox(gapDp)
        c.background = shape(p.card, 16, p.cardBorder, if (p.dark) 0 else 1)
        c.setPadding(dp(14), dp(14), dp(14), dp(14))
        return c
    }

    fun icon(res: Int, sizeDp: Int = 22, tint: Int = p.muted): ImageView {
        val v = ImageView(ctx)
        v.setImageResource(res)
        v.setColorFilter(tint)
        v.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        return v
    }

    fun logo(sizeDp: Int): ImageView {
        val v = ImageView(ctx)
        v.setImageResource(R.drawable.logo)
        v.scaleType = ImageView.ScaleType.FIT_CENTER
        v.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        return v
    }

    fun roundClip(v: View, radiusPx: Float) {
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
            }
        }
        v.clipToOutline = true
    }

    /** Page title (28sp bold) with a small grey line under it. */
    fun header(title: String, subtitle: String): LinearLayout {
        val h = vbox(4)
        h.addView(tv(title, 28f, p.text, 2))
        h.addView(tv(subtitle, 13f, p.muted))
        return h
    }

    /** A scrolling page with the design's side padding. */
    fun page(): Pair<ScrollView, LinearLayout> {
        val sv = ScrollView(ctx)
        val body = vbox(16)
        body.setPadding(dp(20), dp(28), dp(20), dp(24))
        sv.addView(body, ViewGroup.LayoutParams(MATCH, WRAP))
        return Pair(sv, body)
    }

    fun chip(label: String, selected: Boolean, onClick: () -> Unit): TextView {
        val t = tv(label, 14f, if (selected) Color.WHITE else p.text, 1)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(16), 0, dp(16), 0)
        t.minimumHeight = dp(44)
        t.background = if (selected) shape(p.primary, 22, p.primary, 1)
        else shape(Color.TRANSPARENT, 22, p.chipBorder, 1)
        t.setOnClickListener { onClick() }
        return t
    }

    fun primaryButton(label: String, onClick: () -> Unit): TextView {
        val t = tv(label, 16f, Color.WHITE, 2)
        t.gravity = Gravity.CENTER
        t.background = shape(p.primary, 14)
        t.setOnClickListener { onClick() }
        return t
    }

    fun outlineButton(label: String, color: Int = p.link, onClick: () -> Unit): TextView {
        val t = tv(label, 14f, color, 2)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(16), 0, dp(16), 0)
        t.background = shape(Color.TRANSPARENT, 12, p.chipBorder, 1)
        t.setOnClickListener { onClick() }
        return t
    }

    /** Pill with an icon and a label, like the tr("Save") buttons on the WhatsApp page. */
    fun iconChip(label: String, iconRes: Int, color: Int = p.link, onClick: () -> Unit): LinearLayout {
        val box = hbox(6)
        box.gravity = Gravity.CENTER
        box.minimumHeight = dp(44)
        box.setPadding(dp(8), 0, dp(8), 0)
        box.background = shape(Color.TRANSPARENT, 22, p.chipBorder, 1)
        box.addView(icon(iconRes, 18, color))
        box.addView(tv(label, 14f, color, 2))
        box.setOnClickListener { onClick() }
        return box
    }

    fun segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit): LinearLayout {
        val box = hbox()
        box.background = shape(p.segBg, 12)
        box.setPadding(dp(4), dp(4), dp(4), dp(4))
        val items = ArrayList<TextView>()
        fun paint(sel: Int) {
            for (i in items.indices) {
                val t = items[i]
                t.setTextColor(if (i == sel) Color.WHITE else p.muted)
                t.background = if (i == sel) shape(p.primary, 9) else null
            }
        }
        for (i in options.indices) {
            val t = tv(options[i], 14f, p.muted, 1)
            t.gravity = Gravity.CENTER
            t.setOnClickListener {
                paint(i)
                onSelect(i)
            }
            box.addView(t, lp(0, dp(44), weight = 1f))
            items.add(t)
        }
        paint(selected)
        box.tag = { sel: Int -> paint(sel) }
        return box
    }

    /** Moves the highlight of a segmented control from code (see segmented()). */
    fun selectSegment(box: View, index: Int) {
        val f = box.tag as? ((Int) -> Unit)
        if (f != null) f(index)
    }

    fun thumb(heightDp: Int, radiusDp: Int = 10, iconRes: Int = R.drawable.ic_play): Thumb {
        val frame = FrameLayout(ctx)
        frame.background = shape(p.tile, radiusDp)
        val img = ImageView(ctx)
        img.scaleType = ImageView.ScaleType.CENTER_CROP
        frame.addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
        val ic = icon(iconRes, 26, p.text)
        frame.addView(ic, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
        roundClip(frame, dpf(radiusDp))
        return Thumb(frame, img, ic)
    }

    /** Lays views out in rows of equal columns. */
    fun grid(cells: List<View>, columns: Int = 2, hGapDp: Int = 12, vGapDp: Int = 16): LinearLayout {
        val col = vbox(vGapDp)
        var i = 0
        while (i < cells.size) {
            val row = hbox(hGapDp)
            row.gravity = Gravity.TOP
            for (j in 0 until columns) {
                if (i + j < cells.size) row.addView(cells[i + j], lp(0, WRAP, weight = 1f))
                else row.addView(View(ctx), lp(0, 1, weight = 1f))
            }
            col.addView(row, lp(MATCH, WRAP))
            i += columns
        }
        return col
    }

    /** A row of a settings card: label on the left, something on the right. */
    fun settingRow(label: String, right: View?): LinearLayout {
        val r = hbox()
        r.minimumHeight = dp(44)
        r.addView(tv(label, 15f), lp(0, WRAP, weight = 1f))
        if (right != null) r.addView(right, lp(WRAP, WRAP))
        return r
    }
}
