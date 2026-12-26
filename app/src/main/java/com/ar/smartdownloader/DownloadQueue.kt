package com.ar.smartdownloader

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList

enum class TaskState { QUEUED, DOWNLOADING, PAUSED, DONE, FAILED }

class DownloadTask(
    val id: Int,
    val url: String,
    val audio: Boolean,
    val maxHeight: Int,
    val title: String,
    val thumbnail: String?
) {
    @Volatile var state = TaskState.QUEUED
    @Volatile var progress = 0
    @Volatile var speed = ""
    @Volatile var message = ""
    @Volatile var sizeText = ""
    @Volatile var savedUri: Uri? = null
    @Volatile var savedMime: String? = null
    @Volatile var pauseRequested = false

    /** Set when the user removes the download from the list (so no result notification is shown). */
    @Volatile var removed = false

    /** Progress value that was last written to the saved list (see DownloadQueue.persist). */
    @Volatile var persistedProgress = 0

    /** Same link + type + quality always uses the same temp folder, so a paused download can continue. */
    fun tmpName(): String = "dl_" + Integer.toHexString((url + "|" + audio + "|" + maxHeight).hashCode())
}

/**
 * The list of downloads shown on the Downloads page.
 * Finished, paused and failed downloads are saved, so they are still there after the app is closed
 * and stay until you remove them from the app.
 */
object DownloadQueue {

    private const val PREFS = "history"
    private const val KEY = "downloads"
    private const val OLD_KEY = "done"
    private const val MAX_SAVED = 200

    private val list = CopyOnWriteArrayList<DownloadTask>()
    private var nextId = 1
    private var restored = false

    /** Called from the worker threads whenever something changed. */
    @Volatile
    var listener: (() -> Unit)? = null

    fun tasks(): List<DownloadTask> = list.toList()

    fun changed() {
        listener?.invoke()
    }

    /** null if the same download is already in the list and not finished. */
    @Synchronized
    fun add(ctx: Context, url: String, audio: Boolean, maxHeight: Int, title: String, thumb: String?): DownloadTask? {
        restore(ctx)
        val duplicate = list.any {
            it.url == url && it.audio == audio && it.maxHeight == maxHeight &&
                (it.state == TaskState.QUEUED || it.state == TaskState.DOWNLOADING || it.state == TaskState.PAUSED)
        }
        if (duplicate) return null
        val task = DownloadTask(nextId++, url, audio, maxHeight, title, thumb)
        list.add(task)
        persist(ctx)
        changed()
        return task
    }

    fun nextQueued(): DownloadTask? = list.firstOrNull { it.state == TaskState.QUEUED }

    fun resume(task: DownloadTask) {
        if (task.state == TaskState.PAUSED || task.state == TaskState.FAILED) {
            task.state = TaskState.QUEUED
            task.message = ""
            changed()
        }
    }

    /** Removes one download from the list (and deletes its unfinished temp files). */
    fun remove(ctx: Context, task: DownloadTask) {
        task.removed = true
        list.remove(task)
        val base = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        java.io.File(base, task.tmpName()).deleteRecursively()
        persist(ctx)
        changed()
    }

    /** Clears the Completed list only; the files stay on the phone. */
    fun clearCompleted(ctx: Context) {
        for (t in list) if (t.state == TaskState.DONE) list.remove(t)
        persist(ctx)
        changed()
    }

    /** Loads the downloads saved by an earlier run of the app (once per start). */
    @Synchronized
    fun restore(ctx: Context) {
        if (restored) return
        restored = true
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Older versions saved only finished downloads under the key "done"
        val text = prefs.getString(KEY, null) ?: prefs.getString(OLD_KEY, null) ?: return
        try {
            val arr = JSONArray(text)
            var maxId = 0
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val thumb = o.optString("thumb")
                val t = DownloadTask(
                    o.getInt("id"),
                    o.optString("url"),
                    o.optBoolean("audio"),
                    o.optInt("height"),
                    o.optString("title"),
                    if (thumb.isEmpty()) null else thumb
                )
                val savedState = o.optString("state", "DONE")
                if (savedState == "DONE") {
                    val uri = Uri.parse(o.optString("uri"))
                    if (!Storage.exists(ctx, uri)) continue   // the video was deleted outside the app
                    t.state = TaskState.DONE
                    t.progress = 100
                    t.sizeText = o.optString("size")
                    t.savedUri = uri
                    t.savedMime = o.optString("mime")
                } else {
                    // Anything that was not finished comes back paused, ready to continue
                    t.state = if (savedState == "FAILED") TaskState.FAILED else TaskState.PAUSED
                    t.progress = o.optInt("progress", 0)
                    t.persistedProgress = t.progress
                    t.message = o.optString("message")
                }
                list.add(t)
                maxId = maxOf(maxId, t.id)
            }
            nextId = maxOf(nextId, maxId + 1)
        } catch (e: Throwable) {
            // A damaged list is simply ignored
        }
    }

    /** Saves the list so it is still there after the app is closed. */
    @Synchronized
    fun persist(ctx: Context) {
        restore(ctx)
        val arr = JSONArray()
        for (t in list.toList().takeLast(MAX_SAVED)) {
            val o = JSONObject()
            o.put("id", t.id)
            o.put("url", t.url)
            o.put("audio", t.audio)
            o.put("height", t.maxHeight)
            o.put("title", t.title)
            o.put("thumb", t.thumbnail ?: "")
            if (t.state == TaskState.DONE) {
                if (t.savedUri == null) continue
                o.put("state", "DONE")
                o.put("size", t.sizeText)
                o.put("uri", t.savedUri.toString())
                o.put("mime", t.savedMime ?: "")
            } else {
                // Queued or downloading downloads are saved as paused: if the app dies they can continue
                o.put("state", if (t.state == TaskState.FAILED) "FAILED" else "PAUSED")
                o.put("progress", t.progress)
                o.put("message", t.message.take(500))
            }
            arr.put(o)
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }
}
