package com.ar.smartdownloader

import android.net.Uri
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

enum class JobState { RUNNING, PAUSED, DONE, FAILED }

/** One download. Several jobs can run at the same time. */
class Job(
    val id: String,
    val url: String,
    val title: String,
    val thumbnail: String?,
    val audio: Boolean,
    val maxHeight: Int
) {
    @Volatile var state = JobState.RUNNING
    @Volatile var progress = 0
    @Volatile var message = "Starting..."
    @Volatile var cancelRequested = false
    @Volatile var threadStarted = false
    @Volatile var openUri: Uri? = null
    @Volatile var openMime: String? = null
}

object Jobs {
    private val list = CopyOnWriteArrayList<Job>()
    private val pool: ExecutorService = Executors.newFixedThreadPool(4)

    /** UI listener. true = a download was added, removed or changed state; false = only progress changed. */
    @Volatile var listener: ((Boolean) -> Unit)? = null

    fun all(): List<Job> = list.toList()

    fun find(id: String): Job? = list.firstOrNull { it.id == id }

    fun activeCount(): Int = list.count { it.state == JobState.RUNNING }

    fun hasActive(url: String, audio: Boolean, maxHeight: Int): Boolean =
        list.any { it.url == url && it.audio == audio && it.maxHeight == maxHeight && it.state == JobState.RUNNING }

    fun add(job: Job) {
        list.add(job)
        changed(true)
    }

    /** Only finished, failed or paused downloads can be removed from the list. */
    fun remove(job: Job) {
        if (job.state != JobState.RUNNING) {
            list.remove(job)
            changed(true)
        }
    }

    fun changed(structural: Boolean) {
        listener?.invoke(structural)
    }

    fun submit(task: Runnable) {
        pool.execute(task)
    }
}
