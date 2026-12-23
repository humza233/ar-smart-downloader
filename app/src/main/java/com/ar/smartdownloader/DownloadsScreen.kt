package com.ar.smartdownloader

import android.text.TextUtils
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog

class DownloadsScreen(act: MainActivity) : Screen(act) {

    private class RowViews(val task: DownloadTask, val bar: ThinBar?, val status: TextView)

    private lateinit var list: LinearLayout
    private lateinit var segment: LinearLayout
    private var showCompleted = false
    private var signature = ""
    private val rows = ArrayList<RowViews>()

    override fun build(): View {
        val (scroll, body) = ui.page()
        body.addView(ui.header("Downloads", "Manage what's saving to your phone."))
        segment = ui.segmented(listOf("Active", "Completed"), if (showCompleted) 1 else 0) {
            showCompleted = it == 1
            signature = ""
            refresh()
        }
        body.addView(segment)
        list = ui.vbox(12)
        body.addView(list)
        refresh()
        return scroll
    }

    override fun onShow() = refresh()

    /** Called when a new download was added, so the running one is visible and not the Completed list. */
    fun showActive() {
        showCompleted = false
        if (isBuilt) {
            ui.selectSegment(segment, 0)
            signature = ""
            refresh()
        }
    }

    override fun onDownloadsChanged() = refresh()

    private fun refresh() {
        val all = DownloadQueue.tasks()
        val shown = if (showCompleted) {
            all.filter { it.state == TaskState.DONE }.reversed()
        } else {
            all.filter { it.state != TaskState.DONE }
        }
        val sig = (if (showCompleted) "C" else "A") + shown.joinToString(",") { "${it.id}:${it.state}" }
        if (sig != signature) {
            signature = sig
            rebuild(shown)
        } else {
            updateRows()
        }
    }

    private fun rebuild(shown: List<DownloadTask>) {
        list.removeAllViews()
        rows.clear()
        if (shown.isEmpty()) {
            val msg = if (showCompleted) "No completed downloads yet." else "Nothing is downloading right now."
            list.addView(ui.tv(msg, 14f, p.muted))
            return
        }
        for (t in shown) list.addView(taskCard(t))
        updateRows()
    }

    private fun taskCard(t: DownloadTask): View {
        val card = ui.card(0)
        val line = ui.hbox(12)

        val th = ui.thumb(64, 10, if (t.audio) R.drawable.ic_music else R.drawable.ic_play)
        if (!t.thumbnail.isNullOrEmpty()) {
            Thumbs.loadUrl(t.thumbnail, th.image)
            th.icon.visibility = View.GONE
        }
        line.addView(th.frame, ui.lp(ui.dp(64), ui.dp(64)))

        val col = ui.vbox(8)
        val title = ui.tv(t.title, 14f, p.text, 1)
        title.maxLines = 1
        title.ellipsize = TextUtils.TruncateAt.END
        col.addView(title)

        var bar: ThinBar? = null
        if (t.state != TaskState.DONE) {
            bar = ThinBar(act, p.barTrack, p.green)
            col.addView(bar, ui.lp(Ui.MATCH, ui.dp(6)))
        }
        val status = ui.tv("", 12f, p.muted)
        status.maxLines = 3
        status.ellipsize = TextUtils.TruncateAt.END
        col.addView(status)
        line.addView(col, ui.lp(0, Ui.WRAP, weight = 1f))
        card.addView(line)

        // Finished videos get a button that opens them in the Gallery
        val savedUri = t.savedUri
        if (t.state == TaskState.DONE && savedUri != null) {
            val gallery = ui.iconChip("Open in Gallery", R.drawable.ic_image) {
                act.openInGallery(savedUri, t.savedMime ?: "*/*")
            }
            card.addView(gallery, ui.lp(Ui.MATCH, Ui.WRAP, top = 12))
        }

        card.setOnClickListener { onTap(t) }
        card.setOnLongClickListener {
            onLongPress(t)
            true
        }
        rows.add(RowViews(t, bar, status))
        return card
    }

    private fun updateRows() {
        for (r in rows) {
            r.bar?.value = r.task.progress
            r.status.text = statusLine(r.task)
        }
    }

    private fun statusLine(t: DownloadTask): String = when (t.state) {
        TaskState.DOWNLOADING -> {
            val sb = StringBuilder("Downloading")
            if (t.progress > 0) sb.append(" · ").append(t.progress).append("%")
            if (t.speed.isNotEmpty()) sb.append(" · ").append(t.speed)
            if (t.message.isNotEmpty()) sb.append("\n").append(t.message)
            sb.toString()
        }
        TaskState.PAUSED -> "Paused · Tap to resume"
        TaskState.QUEUED -> "Waiting in queue"
        TaskState.FAILED -> "Failed · Tap to retry\n" + firstLine(t.message)
        TaskState.DONE -> if (t.sizeText.isNotEmpty()) "Completed · " + t.sizeText else "Completed"
    }

    private fun firstLine(s: String): String {
        val line = s.lineSequence().firstOrNull { it.isNotBlank() } ?: ""
        return if (line.length > 140) line.take(140) + "..." else line
    }

    private fun onTap(t: DownloadTask) {
        when (t.state) {
            TaskState.DOWNLOADING -> DownloadService.requestPause(t)
            TaskState.PAUSED, TaskState.FAILED -> act.resumeTask(t)
            TaskState.QUEUED -> act.toast("Waiting in the queue.")
            TaskState.DONE -> {
                val uri = t.savedUri
                if (uri != null) act.openFile(uri, t.savedMime ?: "*/*")
            }
        }
    }

    private fun onLongPress(t: DownloadTask) {
        if (t.state == TaskState.DOWNLOADING) {
            act.toast("Pause it first, then you can remove it.")
            return
        }
        AlertDialog.Builder(act)
            .setTitle("Remove from the list?")
            .setMessage(t.title)
            .setPositiveButton("Remove") { _, _ -> DownloadQueue.remove(act, t) }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
