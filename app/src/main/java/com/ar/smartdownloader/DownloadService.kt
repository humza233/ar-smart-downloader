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
 * Foreground service: app minimize hone par bhi download chalta rehta hai,
 * notification mein progress aur "Roko" button dikhta hai.
 */
class DownloadService : Service() {

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_AUDIO = "audio"
        private const val EXTRA_HEIGHT = "height"
        private const val ACTION_CANCEL = "com.ar.smartdownloader.CANCEL"
        private const val TASK_ID = "ar_download_task"
        private const val MAX_ATTEMPTS = 3
        private const val CHANNEL_ID = "downloads"
        private const val ONGOING_ID = 1
        private const val DONE_ID = 2

        @Volatile
        var running = false

        @Volatile
        var cancelRequested = false

        @Volatile
        var lastMessage = ""

        @Volatile
        var lastProgress = 0

        @Volatile
        var listener: ((String, Int) -> Unit)? = null

        /** true agar download shuru hua, false agar pehle se koi download chal raha hai. maxHeight 0 = best quality. */
        fun start(context: Context, url: String, audio: Boolean, maxHeight: Int): Boolean {
            if (running) return false
            running = true
            cancelRequested = false
            lastMessage = ""
            lastProgress = 0
            val intent = Intent(context, DownloadService::class.java)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_AUDIO, audio)
                .putExtra(EXTRA_HEIGHT, maxHeight)
            ContextCompat.startForegroundService(context, intent)
            return true
        }

        /** Chalte hue download ko roko. Adhoora hissa mehfooz rehta hai, dobara dabane par wahin se jaari hoga. */
        fun requestCancel() {
            if (!running) return
            cancelRequested = true
            try {
                YoutubeDL.getInstance().destroyProcessById(TASK_ID)
            } catch (e: Throwable) {
                // process abhi shuru nahi hua, download() khud cancel dekh lega
            }
        }
    }

    private var lastNotifiedKey = ""

    // Download khatam hone par notification dabane se yehi file khulegi
    @Volatile
    private var openUri: Uri? = null

    @Volatile
    private var openMime: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Notification ke "Roko" button se aane wali request
        if (intent?.action == ACTION_CANCEL) {
            requestCancel()
            if (!running) stopSelf()
            return START_NOT_STICKY
        }

        val url = intent?.getStringExtra(EXTRA_URL)
        val audio = intent?.getBooleanExtra(EXTRA_AUDIO, false) ?: false
        val maxHeight = intent?.getIntExtra(EXTRA_HEIGHT, 0) ?: 0

        createChannel()
        startForeground(
            ONGOING_ID,
            buildOngoing("Download shuru ho raha hai...", 0),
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
                success = message.startsWith("Mukammal")
            } catch (e: Throwable) {
                if (cancelRequested) {
                    message = "Download roka gaya. Dobara download dabane par wahin se jaari hoga."
                } else {
                    val reason = e.message ?: ""
                    val ytHint =
                        if (url.contains("youtube.com", true) || url.contains("youtu.be", true))
                            "\n\nNote: YouTube ne downloads par sakhti ki hui hai, is liye is par ye masla aa sakta hai. Doosri sites (Facebook waghera) par aam taur par ye nahi aata."
                        else ""
                    message = "Masla aaya: $reason\n\nDobara download dabane par jitna ho chuka hai wahan se jaari karne ki koshish hogi.$ytHint"
                }
            }

            val cancelled = cancelRequested && !success
            val finalProgress = if (success) 100 else lastProgress
            lastMessage = message
            lastProgress = finalProgress
            listener?.invoke(message, finalProgress)

            running = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            notifyDone(message, success, cancelled)
            stopSelf()
        }.start()

        return START_NOT_STICKY
    }

    // ---------- Download ----------

    private fun download(url: String, audio: Boolean, maxHeight: Int): String {
        report("Engine tayyar ho raha hai...", 0)
        Engine.init(application) { report(it, 0) }

        if (cancelRequested) throw IllegalStateException("cancelled")

        val baseDir = getExternalFilesDir(null) ?: filesDir
        cleanOldTempDirs(baseDir)

        // Same link + same type + same quality ke liye hamesha wahi folder, taake ruka hua download wahin se jaari ho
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
            // H.264 video + M4A audio ko tarjeeh do taake har phone par video chale
            val format = if (maxHeight > 0) {
                "bv*[height<=$maxHeight]+ba/b[height<=$maxHeight]/b"
            } else {
                "bv*+ba/b"
            }
            request.addOption("-f", format)
            request.addOption("-S", "vcodec:h264,res,acodec:m4a")
            request.addOption("--merge-output-format", "mp4")
        }

        report("Download shuru ho raha hai...", 0)

        // Beech mein error aaye (jaise YouTube ka 403) to khud wahin se dobara koshish karo
        var attempt = 1
        while (true) {
            try {
                Engine.withAutoUpdate(application, { report(it, lastProgress) }, { !cancelRequested }) {
                    YoutubeDL.getInstance().execute(request, TASK_ID) { progress, _, _ ->
                        val p = progress.toInt()
                        if (p >= 0) {
                            report("Download ho raha hai: $p%", p)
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
                report("Masla aaya, wahin se dobara koshish ho rahi hai ($attempt/$MAX_ATTEMPTS)...", lastProgress)
                Thread.sleep(2000)
            }
        }

        val files = tmpDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
            ?: emptyList()

        if (files.isEmpty()) {
            tmpDir.deleteRecursively()
            return "Download mukammal hua lekin koi file nahi bani."
        }

        report("File phone mein save ho rahi hai...", 100)
        val saved = files.map { saveToDownloads(it) }
        openUri = saved.first().first
        openMime = saved.first().second
        tmpDir.deleteRecursively()

        return "Mukammal! Downloads/ARSmartDownloader folder mein save ho gaya:\n" +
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
            ?: throw IllegalStateException("Downloads mein file nahi ban saki")

        contentResolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { input -> input.copyTo(out) }
        }
        return Pair(uri, mime)
    }

    // ---------- Progress aur notifications ----------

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

    /** Mukammal download ki notification dabane par video/audio seedha player mein khule. */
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

    /** Notification ke "Roko" button ke liye. */
    private fun cancelIntent(): PendingIntent {
        val intent = Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL)
        return PendingIntent.getService(this, 2, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    /** 3 din se purane adhoore download ke temp folders saaf kar do. */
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
            // Percent title mein dikhao taake chhoti notification mein bhi nazar aaye
            .setContentTitle(
                if (progress in 1..99) "Download: $progress%" else "AR Smart Downloader"
            )
            .setContentText(if (progress in 1..99) "AR Smart Downloader" else text)
            .setSubText(if (progress in 1..99) "$progress%" else null)
            .setProgress(100, progress, progress <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Roko", cancelIntent())
            .build()

    private fun notifyDone(message: String, success: Boolean, cancelled: Boolean) {
        val title = when {
            success -> "Download mukammal"
            cancelled -> "Download roka gaya"
            else -> "Download nakaam"
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(
                if (success) android.R.drawable.stat_sys_download_done
                else android.R.drawable.stat_notify_error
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
