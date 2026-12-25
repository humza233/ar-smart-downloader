package com.ar.smartdownloader

import android.text.TextUtils
import android.text.format.Formatter
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged

class LibraryScreen(act: MainActivity) : Screen(act) {

    private lateinit var search: EditText
    private lateinit var chipRow: LinearLayout
    private lateinit var results: LinearLayout

    private var items: List<Storage.Item> = emptyList()
    private var filter = 0   // 0 = all, 1 = video, 2 = audio

    override fun build(): View {
        val (scroll, body) = ui.page()
        body.addView(ui.header(tr("Library"), tr("Everything you've saved.")))

        val field = ui.hbox(8)
        field.background = ui.shape(p.card, 12, p.cardBorder, if (p.dark) 0 else 1)
        field.setPadding(ui.dp(12), 0, ui.dp(12), 0)
        field.addView(ui.icon(R.drawable.ic_search, 20, p.muted))
        search = EditText(act)
        search.background = null
        search.hint = tr("Search downloads")
        search.setHintTextColor(p.muted)
        search.setTextColor(p.text)
        search.textSize = 15f
        search.isSingleLine = true
        search.doAfterTextChanged { render() }
        field.addView(search, ui.lp(0, Ui.WRAP, weight = 1f))
        body.addView(field, ui.lp(Ui.MATCH, ui.dp(48)))

        chipRow = ui.hbox(8)
        body.addView(chipRow)
        renderChips()

        results = ui.vbox()
        body.addView(results)
        return scroll
    }

    override fun onShow() {
        items = Storage.list(act)
        render()
    }

    private fun renderChips() {
        chipRow.removeAllViews()
        val names = listOf(tr("All"), tr("Video"), tr("Audio"))
        for (i in names.indices) {
            chipRow.addView(ui.chip(names[i], i == filter) {
                filter = i
                renderChips()
                render()
            }, ui.lp(Ui.WRAP, ui.dp(44)))
        }
    }

    private fun render() {
        results.removeAllViews()
        val q = search.text.toString().trim().lowercase()
        val shown = items.filter { item ->
            val kindOk = when (filter) {
                1 -> item.mime.startsWith("video/")
                2 -> item.mime.startsWith("audio/")
                else -> true
            }
            kindOk && (q.isEmpty() || item.name.lowercase().contains(q))
        }
        if (shown.isEmpty()) {
            val msg = if (items.isEmpty()) "Nothing here yet. Your downloads will show up here."
            else "No files match your search."
            results.addView(ui.tv(msg, 14f, p.muted))
            return
        }
        results.addView(ui.grid(shown.map { cell(it) }))
    }

    private fun cell(item: Storage.Item): View {
        val box = ui.vbox(8)
        val isAudio = item.mime.startsWith("audio/")
        val th = ui.thumb(100, 10, if (isAudio) R.drawable.ic_music else R.drawable.ic_play)
        box.addView(th.frame, ui.lp(Ui.MATCH, ui.dp(100)))

        val title = ui.tv(item.name.substringBeforeLast('.'), 13f, p.text, 1)
        title.maxLines = 1
        title.ellipsize = TextUtils.TruncateAt.END
        val sizeText = Formatter.formatShortFileSize(act, item.size)
        val meta = ui.tv(sizeText, 12f, p.muted)
        val texts = ui.vbox(2)
        texts.addView(title)
        texts.addView(meta)
        box.addView(texts)

        Thumbs.loadMedia(act, item.uri, item.mime, th.image) { ms ->
            meta.text = sizeText + " · " + formatDuration(ms / 1000)
        }
        if (item.mime.startsWith("image/")) th.icon.visibility = View.GONE

        box.setOnClickListener { act.openFile(item.uri, item.mime) }
        box.setOnLongClickListener {
            confirmDelete(item)
            true
        }
        return box
    }

    private fun confirmDelete(item: Storage.Item) {
        AlertDialog.Builder(act)
            .setTitle("Delete this file?")
            .setMessage(item.name)
            .setPositiveButton(tr("Delete")) { _, _ ->
                if (Storage.delete(act, item.uri)) {
                    act.toast("File deleted.")
                } else {
                    act.toast("Could not delete it. It may belong to an earlier install; delete it from the Files app.")
                }
                items = Storage.list(act)
                render()
            }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }
}
