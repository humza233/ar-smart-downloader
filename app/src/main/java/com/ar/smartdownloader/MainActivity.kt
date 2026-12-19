package com.ar.smartdownloader

import android.content.ContentValues
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var linkInput: EditText
    private lateinit var status: TextView
    private lateinit var progressBar: ProgressBar
    private val buttons = mutableListOf<Button>()

    @Volatile
    private var engineReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        startEngine()
    }

    // ---------- UI ----------

    private fun buildUi() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }

        linkInput = EditText(this).apply {
            hint = "Video ya audio ka link paste karein"
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
        }

        status = TextView(this).apply {
            text = "Engine start ho raha hai, thora intezar karein..."
            textSize = 16f
            setPadding(0, 32, 0, 0)
        }

        layout.addView(linkInput)
        layout.addView(makeButton("Info dekhein") { onInfo() })
        layout.addView(makeButton("Video download (MP4)") { onDownload(audio = false) })
        layout.addView(makeButton("Audio download (MP3)") { onDownload(audio = true) })
        layout.addView(makeButton("Engine update karein") { onUpdateEngine() })
        layout.addView(progressBar)
        layout.addView(status)

        val scroll = ScrollView(this)
        scroll.addView(layout)
        setContentView(scroll)
    }

    private fun makeButton(label: String, onClick: () -> Unit): Button {
        val b = Button(this).apply {
            text = label
            setOnClickListener { onClick() }
        }
        buttons.add(b)
        return b
    }

    private fun setStatus(message: String) {
        runOnUiThread { status.text = message }
    }

    private fun setBusy(busy: Boolean) {
        runOnUiThread { buttons.forEach { it.isEnabled = !busy } }
    }

    // ---------- Engine ----------

    private fun startEngine() {
        Thread {
            try {
                YoutubeDL.getInstance().init(application)
                FFmpeg.getInstance().init(application)
                engineReady = true
                setStatus("Engine tayyar hai. Link paste karein.")
            } catch (e: Throwable) {
                setStatus("Engine start nahi hua: ${e.message}")
            }
        }.start()
    }

    private fun runJob(block: () -> Unit) {
        if (!engineReady) {
            setStatus("Engine abhi tayyar nahi hai, thora intezar karein.")
            return
        }
        setBusy(true)
        Thread {
            try {
                block()
            } catch (e: Throwable) {
                setStatus("Masla aaya: ${e.message}")
            }
            setBusy(false)
        }.start()
    }

    // Agar engine purana ho (yt-dlp ka error), to khud update karke ek baar dobara koshish karo
    private fun <T> withAutoUpdate(block: () -> T): T {
        return try {
            block()
        } catch (e: Throwable) {
            val msg = e.message ?: ""
            if (msg.contains("yt-dlp -U") || msg.contains("No video formats")) {
                setStatus("Engine purana lag raha hai, update karke dobara koshish ho rahi hai...")
                YoutubeDL.getInstance().updateYoutubeDL(application)
                block()
            } else {
                throw e
            }
        }
    }

    private fun currentUrl(): String? {
        val url = linkInput.text.toString().trim()
        if (url.isEmpty()) {
            setStatus("Pehle link paste karein.")
            return null
        }
        return url
    }

    // ---------- Actions ----------

    private fun onInfo() {
        val url = currentUrl() ?: return
        runJob {
            setStatus("Info nikali ja rahi hai...")
            val info = withAutoUpdate { YoutubeDL.getInstance().getInfo(url) }
            setStatus("Title: ${info.title}")
        }
    }

    private fun onDownload(audio: Boolean) {
        val url = currentUrl() ?: return
        runJob {
            runOnUiThread { progressBar.progress = 0 }
            setStatus("Download shuru ho raha hai...")

            val tmpDir = File(getExternalFilesDir(null), "tmp_${System.currentTimeMillis()}")
            tmpDir.mkdirs()

            val request = YoutubeDLRequest(url)
            request.addOption("--no-playlist")
            request.addOption("-o", "${tmpDir.absolutePath}/%(title).80s.%(ext)s")
            if (audio) {
                request.addOption("-x")
                request.addOption("--audio-format", "mp3")
            } else {
                // H.264 video + M4A audio ko tarjeeh do taake har phone par video chale
                request.addOption("-f", "bv*+ba/b")
                request.addOption("-S", "vcodec:h264,res,acodec:m4a")
                request.addOption("--merge-output-format", "mp4")
            }

            withAutoUpdate {
                YoutubeDL.getInstance().execute(request) { progress, _, _ ->
                    val p = progress.toInt()
                    if (p >= 0) {
                        runOnUiThread {
                            progressBar.progress = p
                            status.text = "Download ho raha hai: $p%"
                        }
                    }
                }
            }

            val files = tmpDir.listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
                ?: emptyList()

            if (files.isEmpty()) {
                setStatus("Download mukammal hua lekin koi file nahi bani.")
                tmpDir.deleteRecursively()
                return@runJob
            }

            files.forEach { saveToDownloads(it) }
            tmpDir.deleteRecursively()

            runOnUiThread { progressBar.progress = 100 }
            setStatus(
                "Mukammal! Phone ke Downloads/ARSmartDownloader folder mein save ho gaya:\n" +
                    files.joinToString("\n") { it.name }
            )
        }
    }

    private fun onUpdateEngine() {
        runJob {
            setStatus("Engine update ho raha hai...")
            val result = YoutubeDL.getInstance().updateYoutubeDL(application)
            setStatus("Update mukammal: $result")
        }
    }

    // ---------- Save to public Downloads ----------

    private fun saveToDownloads(file: File) {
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
    }
}
