package com.ar.smartdownloader

import android.content.Context
import android.net.Uri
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

    /** Same link + type + quality always uses the same temp folder, so a paused download can continue. */
    fun tmpName(): String = "dl_" + Integer.toHexString((url + "|" + audio + "|" + maxHeight).hashCode())
}

/** The list of downloads shown on the Downloads page; the service works through it one by one. */
object DownloadQueue {

    private val list = CopyOnWriteArrayList<DownloadTask>()
    private var nextId = 1

    /** Called from the worker thread whenever something changed. */
    @Volatile
    var listener: (() -> Unit)? = null

    fun tasks(): List<DownloadTask> = list.toList()

    fun changed() {
        listener?.invoke()
    }

    /** null if the same download is already in the list and not finished. */
    @Synchronized
    fun add(url: String, audio: Boolean, maxHeight: Int, title: String, thumb: String?): DownloadTask? {
        val duplicate = list.any {
            it.url == url && it.audio == audio && it.maxHeight == maxHeight &&
                (it.state == TaskState.QUEUED || it.state == TaskState.DOWNLOADING || it.state == TaskState.PAUSED)
        }
        if (duplicate) return null
        val task = DownloadTask(nextId++, url, audio, maxHeight, title, thumb)
        list.add(task)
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

    fun remove(ctx: Context, task: DownloadTask) {
        list.remove(task)
        val base = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        java.io.File(base, task.tmpName()).deleteRecursively()
        changed()
    }
}
