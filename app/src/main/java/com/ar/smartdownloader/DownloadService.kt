package com.ar.smartdownloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.IBinder
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File

/**
 * Foreground service: every download you add starts right away (several at the same time),
 * even when the app is minimised. The notification shows the percentage and a Pause button.
 */
class DownloadService : Service() {

    companion object {
        private const val ACTION_PAUSE_ALL = "com.ar.smartdownloader.PAUSE_ALL"
        private const val CHANNEL_ID = "downloads"
        private const val ONGOING_ID = 1
        private const val DONE_BASE = 1000
        private const val MAX_ATTEMPTS = 3

        // Safety limit so a phone is not overloaded; extra downloads wait for a free place
        private const val MAX_PARALLEL = 6

        private val lock = Any()
        private var activeCount = 0   // only touched while holding lock

        /** Call after adding or resuming a download. */
        fun ensureRunning(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
            } catch (e: Exception) {
                // Android refused to start the service (background limits). The download stays in the
                // list and starts the next time the app is opened.
            }
        }

        /** Stops one running download but keeps its partial file so it can continue later. */
        fun requestPause(task: DownloadTask) {
            if (task.state != TaskState.DOWNLOADING) return
            task.pauseRequested = true
            try {
                YoutubeDL.getInstance().destroyProcessById(processId(task))
            } catch (e: Throwable) {
                // The process has not started yet; download() checks the flag itself
            }
        }

        private fun processId(task: DownloadTask): String = "ar_download_" + task.id
    }

    private var lastNotifiedKey = ""

    private val logo by lazy { BitmapFactory.decodeResource(resources, R.drawable.logo_small) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // "Pause" button in the notification
        if (intent?.action == ACTION_PAUSE_ALL) {
            pauseAll()
            return START_NOT_STICKY
        }

        Lang.load(this)
        createChannel()
        startForeground(
            ONGOING_ID,
            buildOngoing(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
        dispatch()
        return START_NOT_STICKY
    }

    // ---------- Pause all (notification button) ----------

    /** Waiting downloads become paused too, so they do not start when a running one stops. */
    private fun pauseAll() {
        for (t in DownloadQueue.tasks()) {
            if (t.state == TaskState.QUEUED) t.state = TaskState.PAUSED else requestPause(t)
        }
        DownloadQueue.persist(this)
        DownloadQueue.changed()
        synchronized(lock) {
            if (activeCount == 0) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    // ---------- Starting downloads ----------

    /** Starts every waiting download (up to the safety limit) and stops the service when nothing is left. */
    private fun dispatch() {
        synchronized(lock) {
            while (activeCount < MAX_PARALLEL) {
                val next = DownloadQueue.nextQueued() ?: break
                // Claim it right away so that no other call picks the same download
                next.state = TaskState.DOWNLOADING
                next.pauseRequested = false
                next.persistedProgress = next.progress
                next.speed = ""
                next.message = ""
                activeCount++
                Thread { runTask(next) }.start()
            }
            if (activeCount == 0) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
        }
        DownloadQueue.changed()
        updateNotification()
    }

    private fun runTask(task: DownloadTask) {
        var ok = false
        try {
            download(task)
            task.state = TaskState.DONE
            task.progress = 100
            task.speed = ""
            ok = true
        } catch (e: Throwable) {
            if (task.pauseRequested) {
                task.state = TaskState.PAUSED
                task.speed = ""
            } else {
                task.state = TaskState.FAILED
                task.message = describe(e, task)
            }
        }
        synchronized(lock) { activeCount-- }
        if (!task.removed) {
            DownloadQueue.persist(this)
            DownloadQueue.changed()
            if (ok) notifyResult(task, true)
            else if (task.state == TaskState.FAILED) notifyResult(task, false)
        }

        dispatch()
    }

    private fun describe(e: Throwable, task: DownloadTask): String {
        val reason = e.message ?: "Unknown error"
        val yt = task.url.contains("youtube.com", true) || task.url.contains("youtu.be", true)
        val hint = if (yt) {
            "\n\nNote: YouTube has tightened its restrictions, so this may fail. Other sites (like Facebook) usually work."
        } else ""
        return "Error: $reason$hint"
    }

    // ---------- One download ----------

    private fun download(task: DownloadTask) {
        DownloadQueue.restore(this)
        Engine.init(application)
        if (task.pauseRequested) throw IllegalStateException("paused")

        val baseDir = getExternalFilesDir(null) ?: filesDir
        cleanOldTempDirs(baseDir)
        val tmpDir = File(baseDir, task.tmpName())
        tmpDir.mkdirs()

        val request = YoutubeDLRequest(task.url)
        request.addOption("--no-playlist")
        request.addOption("--ignore-config")
        request.addOption("--no-exec")
        request.addOption("-o", "${tmpDir.absolutePath}/%(title).80s.%(ext)s")
        if (task.audio) {
            request.addOption("-x")
            request.addOption("--audio-format", "mp3")
        } else {
            // Prefer H.264 video + M4A audio so the video plays on every phone
            val h = task.maxHeight
            val format = if (h > 0) "bv*[height<=$h]+ba/b[height<=$h]/b" else "bv*+ba/b"
            request.addOption("-f", format)
            request.addOption("-S", "vcodec:h264,res,acodec:m4a")
            request.addOption("--merge-output-format", "mp4")
        }

        val pid = processId(task)

        // If an error happens midway (for example YouTube's 403), retry automatically from where it stopped
        var attempt = 1
        while (true) {
            try {
                Engine.withAutoUpdate(application, { }, { !task.pauseRequested }) {
                    YoutubeDL.getInstance().execute(request, pid) { progress, _, line ->
                        val p = progress.toInt()
                        if (p >= 0) {
                            task.progress = p
                            val speed = Regex("""\bat\s+(\S+/s)""").find(line)?.groupValues?.get(1)
                            if (speed != null) task.speed = speed
                            DownloadQueue.changed()
                            updateNotification()
                            if (p >= task.persistedProgress + 5) {
                                task.persistedProgress = p
                                DownloadQueue.persist(this)
                            }
                        }
                        if (task.pauseRequested) {
                            try {
                                YoutubeDL.getInstance().destroyProcessById(pid)
                            } catch (e: Throwable) {
                                // ignore
                            }
                        }
                    }
                }
                break
            } catch (e: Throwable) {
                if (task.pauseRequested || attempt >= MAX_ATTEMPTS) throw e
                attempt++
                task.message = "Retrying ($attempt/$MAX_ATTEMPTS)..."
                DownloadQueue.changed()
                Thread.sleep(2000)
            }
        }
        task.message = ""

        // Every finished media file is saved, whatever its type. Leftovers that are not the
        // final file (partial downloads, format fragments, subtitles, info files) are skipped.
        val files = tmpDir.listFiles()
            ?.filter { Links.isFinishedMedia(it) }
            ?: emptyList()
        if (files.isEmpty()) {
            tmpDir.deleteRecursively()
            throw IllegalStateException("The download finished but no file was created.")
        }

        val saved = files.map { Storage.saveFile(this, it) }
        task.savedUri = saved.first().first
        task.savedMime = saved.first().second
        task.sizeText = Formatter.formatShortFileSize(this, files.sumOf { it.length() })
        tmpDir.deleteRecursively()
    }

    /** Remove temp folders of unfinished downloads that are older than 3 days. */
    private fun cleanOldTempDirs(base: File) {
        val limit = System.currentTimeMillis() - 3L * 24 * 60 * 60 * 1000
        val inUse = DownloadQueue.tasks().map { it.tmpName() }.toSet()
        base.listFiles()
            ?.filter {
                it.isDirectory &&
                    it.name !in inUse &&
                    (it.name.startsWith("dl_") || it.name.startsWith("tmp_")) &&
                    it.lastModified() < limit
            }
            ?.forEach { it.deleteRecursively() }
    }

    // ---------- Notifications ----------

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, tr("Downloads"), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun updateNotification() {
        val tasks = DownloadQueue.tasks()
        val active = tasks.filter { it.state == TaskState.DOWNLOADING }
        val waiting = tasks.count { it.state == TaskState.QUEUED }
        val avg = if (active.isEmpty()) 0 else active.sumOf { it.progress } / active.size
        val key = "${active.size}|$avg|$waiting|${active.firstOrNull()?.id}"
        synchronized(this) {
            if (key == lastNotifiedKey) return
            lastNotifiedKey = key
        }
        getSystemService(NotificationManager::class.java).notify(ONGOING_ID, buildOngoing())
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true)
        return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun pauseIntent(): PendingIntent {
        val intent = Intent(this, DownloadService::class.java).setAction(ACTION_PAUSE_ALL)
        return PendingIntent.getService(this, 2, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    /** Tapping a finished download opens the video/audio directly in a player. */
    private fun viewIntent(task: DownloadTask): PendingIntent {
        val uri: Uri = task.savedUri ?: return openAppIntent()
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, task.savedMime ?: "*/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return PendingIntent.getActivity(
            this, 100 + task.id, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun buildOngoing(): Notification {
        val tasks = DownloadQueue.tasks()
        val active = tasks.filter { it.state == TaskState.DOWNLOADING }
        val waiting = tasks.count { it.state == TaskState.QUEUED }
        val avg = if (active.isEmpty()) 0 else active.sumOf { it.progress } / active.size

        // The percentage goes in the title so it is visible even in the small notification
        val title = when {
            active.isEmpty() -> "AR Smart Downloader"
            active.size == 1 -> if (avg in 1..99) "Downloading: $avg%" else "AR Smart Downloader"
            else -> "Downloading ${active.size} files: $avg%"
        }
        val text = when {
            active.isEmpty() -> "Starting download..."
            active.size == 1 -> active[0].title
            else -> active[0].title + " +" + (active.size - 1) + " more"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setLargeIcon(logo)
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(if (waiting > 0) "$waiting waiting" else null)
            .setProgress(100, avg, avg <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .addAction(R.drawable.ic_pause, if (active.size > 1) "Pause all" else "Pause", pauseIntent())
            .build()
    }

    private fun notifyResult(task: DownloadTask, success: Boolean) {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setLargeIcon(logo)
            .setContentTitle(if (success) tr("Download complete") else tr("Download failed"))
            .setContentText(task.title)
            .setAutoCancel(true)
            .setContentIntent(if (success) viewIntent(task) else openAppIntent())
        if (!success) builder.setStyle(NotificationCompat.BigTextStyle().bigText(task.message))
        getSystemService(NotificationManager::class.java).notify(DONE_BASE + task.id, builder.build())
    }
}
