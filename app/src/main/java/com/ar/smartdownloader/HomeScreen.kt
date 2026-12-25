package com.ar.smartdownloader

import android.content.ClipboardManager
import android.content.Context
import android.text.InputType
import android.text.TextUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged

class HomeScreen(act: MainActivity) : Screen(act) {

    private class Option(val label: String, val height: Int, val audio: Boolean)

    private lateinit var input: EditText
    private lateinit var chipRow: LinearLayout
    private lateinit var previewCard: LinearLayout
    private lateinit var previewThumb: Thumb
    private lateinit var previewTitle: TextView
    private lateinit var previewMeta: TextView
    private lateinit var status: TextView
    private lateinit var engineBanner: TextView
    private lateinit var runningLabel: TextView

    private var info: MediaInfo? = null
    private var checkedUrl: String? = null
    private var pendingUrl: String? = null
    private var options: List<Option> = defaultOptions()
    private var selected = 0

    private fun defaultOptions(): List<Option> = listOf(
        Option("Best", 0, false),
        Option("1080p", 1080, false),
        Option("720p", 720, false),
        Option("480p", 480, false),
        Option("MP3", 0, true)
    )

    override fun build(): View {
        val (scroll, body) = ui.page()

        // Logo + title
        val head = ui.hbox(12)
        head.addView(ui.logo(46))
        val titles = ui.vbox(2)
        titles.addView(ui.tv("AR Smart Downloader", 22f, p.text, 2))
        titles.addView(ui.tv("Paste a link, pick a quality, download.", 13f, p.muted))
        head.addView(titles, ui.lp(0, Ui.WRAP, weight = 1f))
        body.addView(head)

        // Shown while the download engine starts and updates (every time the app opens)
        engineBanner = ui.tv("Starting the download engine...", 14f, p.link, 1)
        engineBanner.background = ui.shape(p.segBg, 12)
        engineBanner.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
        engineBanner.visibility = if (Engine.ready) View.GONE else View.VISIBLE
        body.addView(engineBanner)

        // Link card
        val card = ui.card()
        card.addView(ui.tv("Video link", 13f, p.muted))
        val inputRow = ui.hbox(8)
        val field = ui.hbox(8)
        field.background = ui.shape(p.inputBg, 12)
        field.setPadding(ui.dp(12), 0, ui.dp(12), 0)
        field.addView(ui.icon(R.drawable.ic_link, 20, p.muted))
        input = EditText(act)
        input.background = null
        input.hint = "Paste video URL"
        input.setHintTextColor(p.muted)
        input.setTextColor(p.text)
        input.textSize = 15f
        input.isSingleLine = true
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        input.imeOptions = EditorInfo.IME_ACTION_GO
        input.doAfterTextChanged { onTextChanged() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                check(null)
                true
            } else {
                false
            }
        }
        field.addView(input, ui.lp(0, Ui.WRAP, weight = 1f))
        inputRow.addView(field, ui.lp(0, ui.dp(48), weight = 1f))
        inputRow.addView(ui.outlineButton("Paste") { onPaste() }, ui.lp(Ui.WRAP, ui.dp(48)))
        card.addView(inputRow)
        body.addView(card)

        // Quality chips
        val scrollChips = HorizontalScrollView(act)
        scrollChips.isHorizontalScrollBarEnabled = false
        chipRow = ui.hbox(8)
        scrollChips.addView(chipRow)
        body.addView(scrollChips)
        renderChips()

        // Download button
        body.addView(ui.primaryButton("Download") { onDownload() }, ui.lp(Ui.MATCH, ui.dp(52)))

        // How many downloads are running right now
        runningLabel = ui.tv("", 14f, p.muted, 1)
        runningLabel.gravity = Gravity.CENTER
        body.addView(runningLabel)
        updateRunning()

        // Big message ("Checking the link...") shown where the preview card will appear
        status = ui.tv("", 20f, p.text, 1)
        status.visibility = View.GONE
        status.setPadding(0, ui.dp(8), 0, ui.dp(8))
        body.addView(status)

        // Preview card: stays hidden until the video details are known
        val preview = ui.card()
        previewCard = preview
        preview.visibility = View.GONE
        previewThumb = ui.thumb(170)
        preview.addView(previewThumb.frame, ui.lp(Ui.MATCH, ui.dp(170)))
        val texts = ui.vbox(2)
        previewTitle = ui.tv("Video details appear here", 15f, p.text, 1)
        previewTitle.maxLines = 2
        previewTitle.ellipsize = TextUtils.TruncateAt.END
        previewMeta = ui.tv("Paste a link to see its title and length.", 13f, p.muted)
        texts.addView(previewTitle)
        texts.addView(previewMeta)
        preview.addView(texts)
        body.addView(preview)

        return scroll
    }

    // ---------- Engine start-up message ----------

    fun setEngineBanner(message: String) {
        if (!isBuilt) return
        engineBanner.text = message
        engineBanner.visibility = View.VISIBLE
    }

    // ---------- How many downloads run ----------

    override fun onShow() = updateRunning()

    override fun onDownloadsChanged() = updateRunning()

    private fun updateRunning() {
        val tasks = DownloadQueue.tasks()
        val running = tasks.count { it.state == TaskState.DOWNLOADING }
        val waiting = tasks.count { it.state == TaskState.QUEUED }
        runningLabel.text = if (running == 0 && waiting == 0) {
            "No videos downloading right now"
        } else {
            (if (running == 1) "1 video downloading now" else "$running videos downloading now") +
                (if (waiting > 0) " · $waiting waiting" else "")
        }
        runningLabel.setTextColor(if (running > 0) p.green else p.muted)
    }

    // ---------- Link input ----------

    fun setLink(link: String, check: Boolean) {
        input.setText(link)
        input.setSelection(0)
        if (check) check(link)
    }

    private fun extractLink(raw: String): String =
    Regex("""https?://\S+""").find(raw)?.value
        ?: raw.trim().takeUnless { it.startsWith("-") }
        ?: ""

    private fun onPaste() {
        val clipboard = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(act)
            ?.toString()
            ?.trim()
        if (text.isNullOrEmpty()) {
            setStatus("The clipboard is empty. Copy a link first.")
            return
        }
        setLink(extractLink(text), true)
    }

    private fun onTextChanged() {
        val now = extractLink(input.text.toString())
        if (checkedUrl != null && now != checkedUrl) resetPreview()
        else if (checkedUrl == null) setStatus("")   // an old message no longer applies to the new text
    }

    private fun resetPreview() {
        info = null
        checkedUrl = null
        options = defaultOptions()
        selected = pickDefault()
        renderChips()
        previewThumb.image.setImageDrawable(null)
        previewThumb.icon.visibility = View.VISIBLE
        previewCard.visibility = View.GONE
        setStatus("")
    }

    /** Shows a message in the place of the preview card; an empty text hides it. */
    private fun setStatus(message: String, size: Float = 16f) {
        status.text = message
        status.textSize = size
        status.setTextColor(if (size >= 20f) p.text else p.muted)
        status.visibility = if (message.isEmpty()) View.GONE else View.VISIBLE
        if (message.isNotEmpty()) previewCard.visibility = View.GONE
    }

    // ---------- Checking a link ----------

    fun onEngineReady() {
        if (!isBuilt) return
        if (Engine.lastUpdateFailed) {
            engineBanner.text = "Could not update the engine (no internet?). Using the installed version."
            engineBanner.visibility = View.VISIBLE
            engineBanner.postDelayed({ engineBanner.visibility = View.GONE }, 4000)
        } else {
            engineBanner.visibility = View.GONE
        }
        val u = pendingUrl
        if (u != null) {
            pendingUrl = null
            check(u)
        }
    }

    private fun check(urlOverride: String?) {
        val url = extractLink(urlOverride ?: input.text.toString())
        if (url.isEmpty()) {
            setStatus("Paste a link first.")
            return
        }
        if (!Engine.ready) {
            pendingUrl = url
            setStatus("The engine is starting. Your link will be checked in a moment...", 20f)
            return
        }
        setStatus("Checking the link...", 20f)
        Thread {
            try {
                val result = InfoFetcher.fetch(act.application, url)
                act.runOnUiThread { showInfo(url, result) }
            } catch (e: Throwable) {
                val yt = url.contains("youtube.com", true) || url.contains("youtu.be", true)
act.runOnUiThread {
    if (yt) setStatus("Click on Download button", 20f)
    else setStatus("Could not read this link. " + shorten(e.message))
}
            }
        }.start()
    }

    private fun shorten(message: String?): String {
        val text = message ?: return ""
        val line = text.lineSequence().firstOrNull { it.startsWith("ERROR") }
            ?: text.lineSequence().firstOrNull { it.isNotBlank() }
            ?: ""
        return if (line.length > 200) line.take(200) + "..." else line
    }

    private fun showInfo(url: String, result: MediaInfo) {
        if (extractLink(input.text.toString()) != url) return   // the link was changed meanwhile
        info = result
        checkedUrl = url

        val list = ArrayList<Option>()
        list.add(Option("Best", 0, false))
        for (h in result.heights) list.add(Option("${h}p", h, false))
        list.add(Option("MP3", 0, true))
        options = list
        selected = pickDefault()
        renderChips()

        previewTitle.text = result.title
        Thumbs.loadUrl(result.thumbnail, previewThumb.image)
        previewThumb.icon.visibility = if (result.thumbnail == null) View.VISIBLE else View.GONE
        updateMeta()
        setStatus("")
        previewCard.visibility = View.VISIBLE
    }

    private fun updateMeta() {
        val i = info ?: return
        val parts = ArrayList<String>()
        if (i.channel.isNotEmpty()) parts.add(i.channel)
        if (i.durationSec > 0) parts.add(formatDuration(i.durationSec))
        val opt = options[selected]
        val size: Long = when {
            opt.audio -> i.audioSize
            opt.height > 0 -> i.sizeByHeight[opt.height] ?: 0L
            else -> i.heights.firstOrNull()?.let { i.sizeByHeight[it] } ?: 0L
        }
        if (size > 0) parts.add("~" + Formatter.formatShortFileSize(act, size))
        previewMeta.text = parts.joinToString(" · ")
    }

    // ---------- Quality chips ----------

    private fun pickDefault(): Int {
        val wanted = Prefs.defaultHeight(act)
        val index = options.indexOfFirst { !it.audio && it.height == wanted }
        return if (index >= 0) index else 0
    }

    private fun renderChips() {
        chipRow.removeAllViews()
        for (i in options.indices) {
            val chip = ui.chip(options[i].label, i == selected) {
                selected = i
                renderChips()
                updateMeta()
            }
            chipRow.addView(chip, ui.lp(Ui.WRAP, ui.dp(44)))
        }
    }

    // ---------- Download ----------

    private fun onDownload() {
        if (!Engine.ready) {
            act.toast("The download engine is updating. Please wait a moment.")
            return
        }
        val url = extractLink(input.text.toString())
        if (url.isEmpty()) {
            setStatus("Paste a link first.")
            return
        }
        val opt = options[selected]
        val known = if (checkedUrl == url) info else null
        val ok = act.enqueue(url, opt.audio, opt.height, known?.title ?: url, known?.thumbnail)
        if (ok) {
            act.toast("Added to Downloads")
            act.openActiveDownloads()
        }
    }
}
