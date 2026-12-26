package com.ar.smartdownloader

import android.net.Uri
import android.view.View
import android.widget.LinearLayout
import androidx.documentfile.provider.DocumentFile

/**
 * Lists the statuses that WhatsApp keeps in its own folder and saves copies to Downloads/ARSmartDownloader/WhatsApp.
 * Android only lets an app read that folder after the user picks it once.
 */
class WhatsAppScreen(act: MainActivity) : Screen(act) {

    private class StatusFile(val uri: Uri, val name: String, val mime: String, val modified: Long)

    private lateinit var results: LinearLayout

    private var showVideos = false
    private var files: List<StatusFile> = emptyList()
    private var loading = false
    private val saved: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    override fun build(): View {
        val (scroll, body) = ui.page()
        body.addView(ui.header(tr("WhatsApp Status"), tr("Save statuses you have viewed.")))
        body.addView(ui.segmented(listOf("WhatsApp", "Business"), if (Prefs.waBusiness(act)) 1 else 0) {
            Prefs.setWaBusiness(act, it == 1)
            files = emptyList()
            render()
            reload()
        })
        body.addView(ui.segmented(listOf(tr("Images"), tr("Videos")), 0) {
            showVideos = it == 1
            render()
        })
        results = ui.vbox(16)
        body.addView(results)

        val note = ui.card(0)
        val row = ui.hbox(10)
        row.gravity = android.view.Gravity.TOP
        row.addView(ui.icon(R.drawable.ic_info, 18, p.link))
        row.addView(
            ui.tv("Statuses disappear after 24 hours. Save only with the sender's permission.", 13f, p.muted),
            ui.lp(0, Ui.WRAP, weight = 1f)
        )
        note.addView(row)
        body.addView(note)

        render()
        return scroll
    }

    override fun onShow() = reload()

    fun reload() {
        if (!act.trialStatus.isActive) {
            files = emptyList()
            loading = false
            if (isBuilt) render()
            return
        }

        val tree = Prefs.whatsappTree(act)
        if (tree == null || loading) {
            if (isBuilt) render()
            return
        }
        loading = true
        Thread {
            val found = ArrayList<StatusFile>()
            var alreadySaved: Set<String> = emptySet()
            try {
                alreadySaved = Storage.namesIn(act, "WhatsApp")
                val root = DocumentFile.fromTreeUri(act, Uri.parse(tree))
                val children = root?.listFiles()
                if (children != null) {
                    for (f in children) {
                        val name = f.name ?: continue
                        val ext = name.substringAfterLast('.', "").lowercase()
                        if (ext in IMAGE_EXT || ext in VIDEO_EXT) {
                            found.add(StatusFile(f.uri, name, Storage.mimeFor(name), f.lastModified()))
                        }
                    }
                }
            } catch (e: Throwable) {
                // The saved folder is gone or access was revoked: the page asks for it again
            }
            act.runOnUiThread {
                loading = false
                saved.clear()
                saved.addAll(alreadySaved)
                if (!act.trialStatus.isActive) {
                    files = emptyList()
                    if (isBuilt) render()
                    return@runOnUiThread
                }
                if (tree != Prefs.whatsappTree(act)) {
                    reload()
                    return@runOnUiThread
                }
                files = found.sortedByDescending { it.modified }
                if (isBuilt) render()
            }
        }.start()
    }

    private fun render() {
        results.removeAllViews()

        if (!act.trialStatus.isActive) {
            val card = ui.card()
            card.addView(ui.tv(tr("Trial expired"), 16f, p.text, 1))
            card.addView(
                ui.tv(
                    "Free trial expired. Buy Full Version in Settings to view and save WhatsApp statuses.",
                    14f, p.muted
                )
            )
            card.addView(
                ui.primaryButton(tr("Buy Full Version")) {
                    act.selectTab(MainActivity.TAB_SETTINGS)
                },
                ui.lp(Ui.MATCH, ui.dp(48))
            )
            results.addView(card)
            return
        }

        val tree = Prefs.whatsappTree(act)

        if (tree == null) {
            results.addView(permissionCard(tr("Allow access to your WhatsApp statuses"), firstTime = true))
            return
        }
        if (loading) {
            results.addView(ui.tv(tr("Loading statuses..."), 14f, p.muted))
            return
        }

        val shown = files.filter {
            if (showVideos) it.mime.startsWith("video/") else it.mime.startsWith("image/")
        }
        if (shown.isEmpty()) {
            results.addView(
                ui.tv(
                    if (files.isEmpty()) "No statuses found. Open WhatsApp, view some statuses, then come back."
                    else if (showVideos) "No video statuses right now." else "No image statuses right now.",
                    14f, p.muted
                )
            )
            results.addView(permissionCard(tr("Choose a different folder"), firstTime = false))
            return
        }
        results.addView(ui.outlineButton(tr("Save All")) { saveAll(shown) }, ui.lp(Ui.MATCH, ui.dp(48)))
        results.addView(ui.grid(shown.map { cell(it) }))
    }

    private fun permissionCard(buttonText: String, firstTime: Boolean): View {
        val card = ui.card()
        if (firstTime) {
            card.addView(ui.tv("Android keeps WhatsApp's statuses in a protected folder, so you need to allow access once.", 14f, p.text))
            card.addView(
                ui.tv(
                    "On the next screen, tap \"Use this folder\" for the .Statuses folder. " +
                        "View the statuses in WhatsApp first so they appear here.",
                    13f, p.muted
                )
            )
        }
        card.addView(ui.outlineButton(buttonText) { act.pickWhatsAppFolder() }, ui.lp(Ui.MATCH, ui.dp(48)))
        return card
    }

    private fun cell(f: StatusFile): View {
        val box = ui.vbox(8)
        val isVideo = f.mime.startsWith("video/")
        val th = ui.thumb(90, 10, if (isVideo) R.drawable.ic_play else R.drawable.ic_image)
        box.addView(th.frame, ui.lp(Ui.MATCH, ui.dp(90)))
        Thumbs.loadMedia(act, f.uri, f.mime, th.image)
        th.frame.setOnClickListener { act.openFile(f.uri, f.mime) }

        val done = saved.contains(f.name)
        val label = if (done) tr("Saved") else tr("Save")
        val button = ui.iconChip(label, R.drawable.ic_download) {
            if (!saved.contains(f.name)) saveStatus(f)
        }
        box.addView(button, ui.lp(Ui.MATCH, Ui.WRAP))
        return box
    }

    private fun saveAll(list: List<StatusFile>) {
        if (!act.trialStatus.isActive) {
            render()
            act.toast("Free trial expired. Downloads are locked.")
            return
        }
        val todo = list.filter { saved.add(it.name) }
        if (todo.isEmpty()) return act.toast("Already saved.")
        act.toast("Saving...")
        Thread {
            var ok = 0
            for (f in todo) {
                try {
                    Storage.copyUri(act, f.uri, f.name, f.mime, "WhatsApp")
                    ok++
                } catch (e: Throwable) {
                    saved.remove(f.name)
                }
            }
            act.runOnUiThread {
                act.toast("Saved $ok of ${todo.size}")
                render()
            }
        }.start()
    }

    private fun saveStatus(f: StatusFile) {
        if (!act.trialStatus.isActive) {
            render()
            act.toast("Free trial expired. Downloads are locked.")
            return
        }
        Thread {
            try {
                Storage.copyUri(act, f.uri, f.name, f.mime, "WhatsApp")
                saved.add(f.name)
                act.runOnUiThread {
                    act.toast("Saved to Downloads/ARSmartDownloader/WhatsApp")
                    render()
                }
            } catch (e: Throwable) {
                act.runOnUiThread { act.toast("Could not save this status.") }
            }
        }.start()
    }

    companion object {
        private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp")
        private val VIDEO_EXT = setOf("mp4", "3gp", "mkv", "webm", "gif")
    }
}
