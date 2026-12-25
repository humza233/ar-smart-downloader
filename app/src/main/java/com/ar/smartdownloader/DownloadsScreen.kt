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
        body.addView(ui.header(tr("Downloads"), tr("Manage what's saving to your phone.")))
        segment = ui.segmented(listOf(tr("Active"), tr("Completed")), if (showCompleted) 1 else 0) {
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
            all.filter { it.state == TaskState.DONE }
                .sortedByDescending { it.savedUri?.lastPathSegment?.toLongOrNull() ?: 0L }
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
            val msg = if (showCompleted) tr("No completed downloads yet.") else tr("Nothing is downloading right now.")
            list.addView(ui.tv(msg, 14f, p.muted))
            return
        }
        if (showCompleted) {
            val top = ui.hbox()
            top.addView(ui.tv(tr("Completed") + ": ${shown.size}", 13f, p.muted), ui.lp(0, Ui.WRAP, weight = 1f))
            val clear = ui.tv(tr("Clear list"), 14f, p.link, 2)
            clear.setPadding(ui.dp(8), ui.dp(8), 0, ui.dp(8))
            clear.setOnClickListener { confirmClear() }
            top.addView(clear)
            list.addView(top)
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

        // Finished videos: open in the Gallery, share (WhatsApp...), delete from the phone
        val savedUri = t.savedUri
        if (t.state == TaskState.DONE && savedUri != null) {
            val mime = t.savedMime ?: "*/*"
            val actions = ui.hbox(8)
            actions.addView(
                ui.iconChip(tr("Gallery"), R.drawable.ic_image) { act.openInGallery(savedUri, mime) },
                ui.lp(0, Ui.WRAP, weight = 1f)
            )
            actions.addView(
                ui.iconChip(tr("Share"), R.drawable.ic_share) { act.shareFile(savedUri, mime) },
                ui.lp(0, Ui.WRAP, weight = 1f)
            )
            actions.addView(
                ui.iconChip(tr("Delete"), R.drawable.ic_trash, p.danger) { confirmDeleteFile(t) },
                ui.lp(0, Ui.WRAP, weight = 1f)
            )
            card.addView(actions, ui.lp(Ui.MATCH, Ui.WRAP, top = 12))
        }

        if (t.state != TaskState.DONE) {
            card.addView(ui.iconChip(tr("Cancel"), R.drawable.ic_trash, p.danger) {
                DownloadService.requestPause(t)
                DownloadQueue.remove(act, t)
            }, ui.lp(Ui.MATCH, Ui.WRAP, top = 12))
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
            val sb = StringBuilder(tr("Downloading"))
            if (t.progress > 0) sb.append(" · ").append(t.progress).append("%")
            if (t.speed.isNotEmpty()) sb.append(" · ").append(t.speed)
            if (t.message.isNotEmpty()) sb.append("\n").append(t.message)
            sb.toString()
        }
        TaskState.PAUSED -> tr("Paused · Tap to resume")
        TaskState.QUEUED -> tr("Waiting in queue")
        TaskState.FAILED -> tr("Failed · Tap to retry\n") + firstLine(t.message)
        TaskState.DONE -> if (t.sizeText.isNotEmpty()) tr("Completed") + " · " + t.sizeText else tr("Completed")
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

    private fun confirmClear() {
        AlertDialog.Builder(act)
            .setTitle("Clear the completed list?")
            .setMessage("The videos stay on your phone. Only this list is cleared.")
            .setPositiveButton(tr("Clear list")) { _, _ -> DownloadQueue.clearCompleted(act) }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }

    private fun confirmDeleteFile(t: DownloadTask) {
        AlertDialog.Builder(act)
            .setTitle("Delete this video from your phone?")
            .setMessage(t.title)
            .setPositiveButton(tr("Delete")) { _, _ ->
                val uri = t.savedUri
                val gone = uri == null || Storage.delete(act, uri) || !Storage.exists(act, uri)
                if (gone) {
                    DownloadQueue.remove(act, t)
                    act.toast("Deleted from your phone.")
                } else {
                    act.toast("Could not delete it. Delete it from the Files app.")
                }
            }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }

    private fun onLongPress(t: DownloadTask) {
        if (t.state == TaskState.DOWNLOADING) {
            act.toast("Pause it first, then you can remove it.")
            return
        }
        AlertDialog.Builder(act)
            .setTitle("Remove from the list?")
            .setMessage(
                if (t.state == TaskState.DONE) t.title
                else t.title + "\n\nThe unfinished download will be deleted too."
            )
            .setPositiveButton(tr("Remove")) { _, _ -> DownloadQueue.remove(act, t) }
            .setNegativeButton(tr("Cancel"), null)
            .show()
    }
}
