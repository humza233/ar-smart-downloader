package com.ar.smartdownloader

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
 * Foreground service: works through the download list one item at a time, even when the app is minimised.
 * The notification shows the percentage and a Pause button.
 */
class DownloadService : Service() {

    companion object {
        private const val ACTION_PAUSE = "com.ar.smartdownloader.PAUSE"
        private const val PROCESS_ID = "ar_download_task"
        private const val CHANNEL_ID = "downloads"
        private const val ONGOING_ID = 1
        private const val DONE_BASE = 1000
        private const val MAX_ATTEMPTS = 3

        private val lock = Any()

        @Volatile
        private var workerRunning = false

        @Volatile
        var current: DownloadTask? = null

        // Pause works by stopping the process on purpose; this flag tells the loop it was intended
        @Volatile
        private var pauseRequested = false

        /** Call after adding or resuming a task. */
        fun ensureRunning(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
        }

        /** Stops the running download but keeps the partial file so it can continue later. */
        fun requestPause(task: DownloadTask) {
            if (current?.id != task.id) return
            pauseRequested = true
            try {
                YoutubeDL.getInstance().destroyProcessById(PROCESS_ID)
            } catch (e: Throwable) {
                // The process has not started yet; download() checks the flag itself
            }
        }
    }

    private var lastNotifiedKey = ""

    private val logo by lazy { BitmapFactory.decodeResource(resources, R.drawable.logo_small) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // "Pause" button in the notification
        if (intent?.action == ACTION_PAUSE) {
            current?.let { requestPause(it) }
            if (!workerRunning) stopSelf()
            return START_NOT_STICKY
        }

        createChannel()
        startForeground(
            ONGOING_ID,
            buildOngoing(null),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )

        synchronized(lock) {
            if (workerRunning) return START_NOT_STICKY
            workerRunning = true
        }
        Thread { workerLoop() }.start()
        return START_NOT_STICKY
    }

    // ---------- The queue ----------

    private fun workerLoop() {
        while (true) {
            val task: DownloadTask? = synchronized(lock) {
                val next = DownloadQueue.nextQueued()
                if (next == null) workerRunning = false
                next
            }
            if (task == null) break
            runTask(task)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun runTask(task: DownloadTask) {
        current = task
        pauseRequested = false
        task.state = TaskState.DOWNLOADING
        task.speed = ""
        task.message = ""
        DownloadQueue.changed()
        updateNotification(task)

        var finished = false
        try {
            download(task)
            task.state = TaskState.DONE
            task.progress = 100
            task.speed = ""
            finished = true
        } catch (e: Throwable) {
            if (pauseRequested) {
                task.state = TaskState.PAUSED
                task.speed = ""
            } else {
                task.state = TaskState.FAILED
                task.message = describe(e, task)
            }
        }
        current = null
        DownloadQueue.changed()

        if (finished) notifyResult(task, true)
        else if (task.state == TaskState.FAILED) notifyResult(task, false)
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
        Engine.init(application)
        if (pauseRequested) throw IllegalStateException("paused")

        val baseDir = getExternalFilesDir(null) ?: filesDir
        cleanOldTempDirs(baseDir)
        val tmpDir = File(baseDir, task.tmpName())
        tmpDir.mkdirs()

        val request = YoutubeDLRequest(task.url)
        request.addOption("--no-playlist")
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

        // If an error happens midway (for example YouTube's 403), retry automatically from where it stopped
        var attempt = 1
        while (true) {
            try {
                Engine.withAutoUpdate(application, { }, { !pauseRequested }) {
                    YoutubeDL.getInstance().execute(request, PROCESS_ID) { progress, _, line ->
                        val p = progress.toInt()
                        if (p >= 0) {
                            task.progress = p
                            val speed = Regex("""\bat\s+(\S+/s)""").find(line)?.groupValues?.get(1)
                            if (speed != null) task.speed = speed
                            DownloadQueue.changed()
                            updateNotification(task)
                        }
                        if (pauseRequested) {
                            try {
                                YoutubeDL.getInstance().destroyProcessById(PROCESS_ID)
                            } catch (e: Throwable) {
                                // ignore
                            }
                        }
                    }
                }
                break
            } catch (e: Throwable) {
                if (pauseRequested || attempt >= MAX_ATTEMPTS) throw e
                attempt++
                task.message = "Retrying ($attempt/$MAX_ATTEMPTS)..."
                DownloadQueue.changed()
                Thread.sleep(2000)
            }
        }
        task.message = ""

        val files = tmpDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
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
        base.listFiles()
            ?.filter {
                it.isDirectory &&
                    (it.name.startsWith("dl_") || it.name.startsWith("tmp_")) &&
                    it.lastModified() < limit
            }
            ?.forEach { it.deleteRecursively() }
    }

    // ---------- Notifications ----------

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Downloads", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun updateNotification(task: DownloadTask) {
        val waiting = DownloadQueue.tasks().count { it.state == TaskState.QUEUED }
        val key = "${task.id}|${task.progress}|$waiting"
        if (key == lastNotifiedKey) return
        lastNotifiedKey = key
        getSystemService(NotificationManager::class.java).notify(ONGOING_ID, buildOngoing(task))
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun pauseIntent(): PendingIntent {
        val intent = Intent(this, DownloadService::class.java).setAction(ACTION_PAUSE)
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

    private fun buildOngoing(task: DownloadTask?) = run {
        val p = task?.progress ?: 0
        val waiting = DownloadQueue.tasks().count { it.state == TaskState.QUEUED }
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setLargeIcon(logo)
            // Percent goes in the title so it is visible even in the small notification
            .setContentTitle(if (p in 1..99) "Downloading: $p%" else "AR Smart Downloader")
            .setContentText(task?.title ?: "Starting download...")
            .setSubText(if (waiting > 0) "$waiting waiting" else null)
            .setProgress(100, p, p <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .addAction(R.drawable.ic_pause, "Pause", pauseIntent())
            .build()
    }

    private fun notifyResult(task: DownloadTask, success: Boolean) {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setLargeIcon(logo)
            .setContentTitle(if (success) "Download complete" else "Download failed")
            .setContentText(task.title)
            .setAutoCancel(true)
            .setContentIntent(if (success) viewIntent(task) else openAppIntent())
        if (!success) builder.setStyle(NotificationCompat.BigTextStyle().bigText(task.message))
        getSystemService(NotificationManager::class.java).notify(DONE_BASE + task.id, builder.build())
    }
}
