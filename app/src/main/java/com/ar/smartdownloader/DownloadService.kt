package com.ar.smartdownloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.UUID

/**
 * Foreground service that runs downloads in the background.
 * Several downloads can run at the same time; each one is a [Job].
 */
class DownloadService : Service() {

    companion object {
        const val EXTRA_JOB_ID = "job_id"
        private const val CHANNEL_ID = "downloads"
        private const val SUMMARY_ID = 1
        private const val DONE_BASE_ID = 1000
        private const val MAX_ATTEMPTS = 3
        private const val DONE_PREFIX = "Done!"
        private const val PAUSED_MESSAGE = "Paused. Tap Resume to continue from where it stopped."

        /** Starts a new download. Returns false if this same link and quality is already downloading. */
        fun start(
            context: Context,
            url: String,
            audio: Boolean,
            maxHeight: Int,
            title: String,
            thumbnail: String?
        ): Boolean {
            if (Jobs.hasActive(url, audio, maxHeight)) return false
            val job = Job(UUID.randomUUID().toString(), url, title.ifBlank { url }, thumbnail, audio, maxHeight)
            Jobs.add(job)
            launch(context, job)
            return true
        }

        /** Continues a paused or failed download from where it stopped. */
        fun resume(context: Context, job: Job) {
            if (job.state == JobState.RUNNING) return
            job.cancelRequested = false
            job.state = JobState.RUNNING
            job.message = "Resuming..."
            Jobs.changed(true)
            launch(context, job)
        }

        /** Stops a running download but keeps the partial file so it can be resumed. */
        fun pause(job: Job) {
            if (job.state != JobState.RUNNING || job.cancelRequested) return
            job.cancelRequested = true
            job.message = "Pausing..."
            Jobs.changed(true)
            try {
                YoutubeDL.getInstance().destroyProcessById(taskId(job))
            } catch (e: Throwable) {
                // The process may not have started yet; the download loop checks the flag itself
            }
        }

        private fun taskId(job: Job) = "dl_${job.id}"

        private fun launch(context: Context, job: Job) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, DownloadService::class.java).putExtra(EXTRA_JOB_ID, job.id)
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        startForeground(SUMMARY_ID, summaryNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

        val job = intent?.getStringExtra(EXTRA_JOB_ID)?.let { Jobs.find(it) }
        if (job != null && claim(job)) {
            Jobs.submit(Runnable { runJob(job) })
        }
        if (job == null) maybeStop()
        return START_NOT_STICKY
    }

    /** Makes sure one job only has one running thread. */
    private fun claim(job: Job): Boolean = synchronized(job) {
        if (job.threadStarted) {
            false
        } else {
            job.threadStarted = true
            true
        }
    }

    private fun runJob(job: Job) {
        var state = JobState.FAILED
        var message = ""
        try {
            message = download(job)
            state = if (message.startsWith(DONE_PREFIX)) JobState.DONE else JobState.FAILED
            if (state == JobState.DONE) job.progress = 100
        } catch (e: Throwable) {
            if (job.cancelRequested) {
                state = JobState.PAUSED
                message = PAUSED_MESSAGE
            } else {
                message = "Error: ${e.message}\n\nTap Resume to continue from where it stopped."
            }
        }
        job.message = message
        // Reset before the state changes, so Resume can start a new thread right away
        job.threadStarted = false
        job.state = state
        Jobs.changed(true)
        if (state != JobState.PAUSED) notifyDone(job, state)
        maybeStop()
    }

    private fun maybeStop() {
        if (Jobs.activeCount() == 0) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } else {
            updateSummary()
        }
    }

    private fun report(job: Job, message: String, progress: Int) {
        job.message = message
        job.progress = progress
        Jobs.changed(false)
    }

    // ---------- Download ----------

    private fun download(job: Job): String {
        report(job, "Preparing engine...", job.progress)
        Engine.init(application) { report(job, it, job.progress) }

        if (job.cancelRequested) throw IllegalStateException("paused")

        val baseDir = getExternalFilesDir(null) ?: filesDir
        cleanOldTempDirs(baseDir)

        // Same link + type + quality always uses the same folder, so a stopped download continues where it left off
        val key = Integer.toHexString((job.url + "|" + job.audio + "|" + job.maxHeight).hashCode())
        val tmpDir = File(baseDir, "dl_$key")
        tmpDir.mkdirs()

        val request = YoutubeDLRequest(job.url)
        request.addOption("--no-playlist")
        request.addOption("-o", "${tmpDir.absolutePath}/%(title).80s.%(ext)s")
        if (job.audio) {
            request.addOption("-x")
            request.addOption("--audio-format", "mp3")
        } else {
            // Prefer H.264 video + M4A audio so the video plays on every phone
            val format = if (job.maxHeight > 0) {
                "bv*[height<=${job.maxHeight}]+ba/b[height<=${job.maxHeight}]/b"
            } else {
                "bv*+ba/b"
            }
            request.addOption("-f", format)
            request.addOption("-S", "vcodec:h264,res,acodec:m4a")
            request.addOption("--merge-output-format", "mp4")
        }

        report(job, "Starting download...", 0)

        // If an error happens midway (for example YouTube's 403), retry automatically from where it stopped
        var attempt = 1
        while (true) {
            try {
                Engine.withAutoUpdate(application, { report(job, it, job.progress) }, { !job.cancelRequested }) {
                    YoutubeDL.getInstance().execute(request, taskId(job)) { progress, _, _ ->
                        val p = progress.toInt()
                        if (p >= 0) report(job, "Downloading video: $p%", p)
                        if (job.cancelRequested) {
                            try {
                                YoutubeDL.getInstance().destroyProcessById(taskId(job))
                            } catch (e: Throwable) {
                                // ignore
                            }
                        }
                    }
                }
                break
            } catch (e: Throwable) {
                if (job.cancelRequested || attempt >= MAX_ATTEMPTS) throw e
                attempt++
                report(job, "Error. Retrying ($attempt/$MAX_ATTEMPTS)...", job.progress)
                Thread.sleep(2000)
            }
        }

        val files = tmpDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
            ?: emptyList()

        if (files.isEmpty()) {
            tmpDir.deleteRecursively()
            return "Download finished but no file was created."
        }

        report(job, "Saving file to your phone...", 100)
        val saved = files.map { saveToDownloads(it) }
        job.openUri = saved.first().first
        job.openMime = saved.first().second
        tmpDir.deleteRecursively()

        return "$DONE_PREFIX Saved in Downloads/ARSmartDownloader:\n" +
            files.joinToString("\n") { it.name }
    }

    private fun saveToDownloads(file: File): Pair<Uri, String> {
        val ext = file.extension.lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"

        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, file.name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/ARSmartDownloader")
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not create the file in Downloads")

        contentResolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { input -> input.copyTo(out) }
        }
        return Pair(uri, mime)
    }

    // ---------- Notifications ----------

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Downloads", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** The ongoing notification that keeps the service alive. */
    private fun summaryNotification(): Notification {
        val active = Jobs.activeCount()
        val text = if (active <= 1) "Downloading video..." else "Downloading $active videos"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("AR Smart Downloader")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent(0))
            .build()
    }

    private fun updateSummary() {
        getSystemService(NotificationManager::class.java).notify(SUMMARY_ID, summaryNotification())
    }

    private fun notifyDone(job: Job, state: JobState) {
        val title = if (state == JobState.DONE) "Download complete" else "Download failed"
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(job.title)
            .setStyle(NotificationCompat.BigTextStyle().bigText("${job.title}\n${job.message}"))
            .setAutoCancel(true)
            .setContentIntent(if (state == JobState.DONE) viewIntent(job) else openAppIntent(job.id.hashCode()))
            .build()
        getSystemService(NotificationManager::class.java)
            .notify(DONE_BASE_ID + (job.id.hashCode() and 0xFFFF), notification)
    }

    /** Tapping a finished notification opens the file directly in a player. */
    private fun viewIntent(job: Job): PendingIntent {
        val uri = job.openUri ?: return openAppIntent(job.id.hashCode())
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, job.openMime ?: "*/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return PendingIntent.getActivity(
            this, job.id.hashCode(), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun openAppIntent(requestCode: Int): PendingIntent {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(this, requestCode, intent, PendingIntent.FLAG_IMMUTABLE)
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
}
