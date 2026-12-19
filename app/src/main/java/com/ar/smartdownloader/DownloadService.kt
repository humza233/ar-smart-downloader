package com.ar.smartdownloader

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

/**
 * Foreground service: downloads keep running when the app is minimised.
 * The notification shows progress and a "Pause" button.
 */
class DownloadService : Service() {

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_AUDIO = "audio"
        private const val EXTRA_HEIGHT = "height"
        private const val ACTION_PAUSE = "com.ar.smartdownloader.PAUSE"
        private const val TASK_ID = "ar_download_task"
        private const val CHANNEL_ID = "downloads"
        private const val ONGOING_ID = 1
        private const val DONE_ID = 2
        private const val MAX_ATTEMPTS = 3
        private const val DONE_PREFIX = "Done!"
        private const val PAUSED_MESSAGE = "Paused. Tap Resume to continue from where it stopped."

        @Volatile
        var running = false

        /** true after the user paused; the Resume button uses it. */
        @Volatile
        var paused = false

        // Pause is implemented by stopping the process; this flag tells the loop it was on purpose
        @Volatile
        var cancelRequested = false

        @Volatile
        var lastMessage = ""

        @Volatile
        var lastProgress = 0

        @Volatile
        var listener: ((String, Int) -> Unit)? = null

        // Remembered so that Resume can restart the very same download
        @Volatile
        private var lastUrl: String? = null

        @Volatile
        private var lastAudio = false

        @Volatile
        private var lastHeight = 0

        /** true if the download started, false if another download is already running. maxHeight 0 = best quality. */
        fun start(context: Context, url: String, audio: Boolean, maxHeight: Int): Boolean {
            if (running) return false
            running = true
            cancelRequested = false
            paused = false
            lastMessage = ""
            lastProgress = 0
            lastUrl = url
            lastAudio = audio
            lastHeight = maxHeight
            val intent = Intent(context, DownloadService::class.java)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_AUDIO, audio)
                .putExtra(EXTRA_HEIGHT, maxHeight)
            ContextCompat.startForegroundService(context, intent)
            return true
        }

        /** Restarts the paused download; yt-dlp continues from the partial file. */
        fun resume(context: Context): Boolean {
            val url = lastUrl ?: return false
            return start(context, url, lastAudio, lastHeight)
        }

        /** Stops the running download but keeps the partial file so it can be resumed. */
        fun requestPause() {
            if (!running) return
            paused = true
            cancelRequested = true
            try {
                YoutubeDL.getInstance().destroyProcessById(TASK_ID)
            } catch (e: Throwable) {
                // The process has not started yet; download() checks the flag itself
            }
        }
    }

    private var lastNotifiedKey = ""

    // The file that opens when the "complete" notification is tapped
    @Volatile
    private var openUri: Uri? = null

    @Volatile
    private var openMime: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Request from the "Pause" button in the notification
        if (intent?.action == ACTION_PAUSE) {
            requestPause()
            if (!running) stopSelf()
            return START_NOT_STICKY
        }

        val url = intent?.getStringExtra(EXTRA_URL)
        val audio = intent?.getBooleanExtra(EXTRA_AUDIO, false) ?: false
        val maxHeight = intent?.getIntExtra(EXTRA_HEIGHT, 0) ?: 0

        createChannel()
        startForeground(
            ONGOING_ID,
            buildOngoing("Starting download...", 0),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )

        if (url == null) {
            running = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        Thread {
            var message: String
            var success = false
            try {
                message = download(url, audio, maxHeight)
                success = message.startsWith(DONE_PREFIX)
            } catch (e: Throwable) {
                if (cancelRequested) {
                    message = PAUSED_MESSAGE
                } else {
                    val reason = e.message ?: ""
                    val ytHint =
                        if (url.contains("youtube.com", true) || url.contains("youtu.be", true))
                            "\n\nNote: YouTube has tightened its restrictions, so this may fail. Other sites (like Facebook) usually work."
                        else ""
                    message = "Error: $reason\n\nTap Download again to continue from where it stopped.$ytHint"
                }
            }

            val pausedNow = cancelRequested && !success
            val finalProgress = if (success) 100 else lastProgress
            lastMessage = message
            lastProgress = finalProgress
            paused = pausedNow
            running = false
            listener?.invoke(message, finalProgress)

            stopForeground(STOP_FOREGROUND_REMOVE)
            notifyDone(message, success, pausedNow)
            stopSelf()
        }.start()

        return START_NOT_STICKY
    }

    // ---------- Download ----------

    private fun download(url: String, audio: Boolean, maxHeight: Int): String {
        report("Preparing engine...", 0)
        Engine.init(application) { report(it, 0) }

        if (cancelRequested) throw IllegalStateException("paused")

        val baseDir = getExternalFilesDir(null) ?: filesDir
        cleanOldTempDirs(baseDir)

        // Same link + type + quality always uses the same folder, so a stopped download continues where it left off
        val key = Integer.toHexString((url + "|" + audio + "|" + maxHeight).hashCode())
        val tmpDir = File(baseDir, "dl_$key")
        tmpDir.mkdirs()

        val request = YoutubeDLRequest(url)
        request.addOption("--no-playlist")
        request.addOption("-o", "${tmpDir.absolutePath}/%(title).80s.%(ext)s")
        if (audio) {
            request.addOption("-x")
            request.addOption("--audio-format", "mp3")
        } else {
            // Prefer H.264 video + M4A audio so the video plays on every phone
            val format = if (maxHeight > 0) {
                "bv*[height<=$maxHeight]+ba/b[height<=$maxHeight]/b"
            } else {
                "bv*+ba/b"
            }
            request.addOption("-f", format)
            request.addOption("-S", "vcodec:h264,res,acodec:m4a")
            request.addOption("--merge-output-format", "mp4")
        }

        report("Starting download...", 0)

        // If an error happens midway (for example YouTube's 403), retry automatically from where it stopped
        var attempt = 1
        while (true) {
            try {
                Engine.withAutoUpdate(application, { report(it, lastProgress) }, { !cancelRequested }) {
                    YoutubeDL.getInstance().execute(request, TASK_ID) { progress, _, _ ->
                        val p = progress.toInt()
                        if (p >= 0) {
                            report("Downloading: $p%", p)
                        }
                        if (cancelRequested) {
                            try {
                                YoutubeDL.getInstance().destroyProcessById(TASK_ID)
                            } catch (e: Throwable) {
                                // ignore
                            }
                        }
                    }
                }
                break
            } catch (e: Throwable) {
                if (cancelRequested || attempt >= MAX_ATTEMPTS) throw e
                attempt++
                report("Error. Retrying from where it stopped ($attempt/$MAX_ATTEMPTS)...", lastProgress)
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

        report("Saving file to your phone...", 100)
        val saved = files.map { saveToDownloads(it) }
        openUri = saved.first().first
        openMime = saved.first().second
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
            put(
                MediaStore.Downloads.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/ARSmartDownloader"
            )
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not create the file in Downloads")

        contentResolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { input -> input.copyTo(out) }
        }
        return Pair(uri, mime)
    }

    // ---------- Progress and notifications ----------

    private fun report(message: String, progress: Int) {
        lastMessage = message
        lastProgress = progress
        listener?.invoke(message, progress)

        val key = "$progress|$message"
        if (key != lastNotifiedKey) {
            lastNotifiedKey = key
            getSystemService(NotificationManager::class.java)
                .notify(ONGOING_ID, buildOngoing(message, progress))
        }
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Downloads",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** Tapping the "complete" notification opens the video/audio directly in a player. */
    private fun viewIntent(): PendingIntent {
        val uri = openUri ?: return openAppIntent()
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, openMime ?: "*/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return PendingIntent.getActivity(
            this, 1, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    /** For the "Pause" button in the notification. */
    private fun pauseIntent(): PendingIntent {
        val intent = Intent(this, DownloadService::class.java).setAction(ACTION_PAUSE)
        return PendingIntent.getService(this, 2, intent, PendingIntent.FLAG_IMMUTABLE)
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

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun buildOngoing(text: String, progress: Int) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            // Percent goes in the title so it is visible even in the small notification
            .setContentTitle(
                if (progress in 1..99) "Download: $progress%" else "AR Smart Downloader"
            )
            .setContentText(if (progress in 1..99) "AR Smart Downloader" else text)
            .setSubText(if (progress in 1..99) "$progress%" else null)
            .setProgress(100, progress, progress <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .addAction(android.R.drawable.ic_media_pause, "Pause", pauseIntent())
            .build()

    private fun notifyDone(message: String, success: Boolean, pausedNow: Boolean) {
        val title = when {
            success -> "Download complete"
            pausedNow -> "Download paused"
            else -> "Download failed"
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(
                when {
                    success -> android.R.drawable.stat_sys_download_done
                    pausedNow -> android.R.drawable.ic_media_pause
                    else -> android.R.drawable.stat_notify_error
                }
            )
            .setContentTitle(title)
            .setContentText(message.lineSequence().firstOrNull() ?: message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(if (success) viewIntent() else openAppIntent())
            .build()
        getSystemService(NotificationManager::class.java).notify(DONE_ID, notification)
    }
}
