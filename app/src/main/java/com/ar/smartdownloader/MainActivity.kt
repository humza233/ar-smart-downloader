package com.ar.smartdownloader

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.yausername.youtubedl_android.YoutubeDL

class MainActivity : AppCompatActivity() {

    companion object {
        // Har nayi update par yahan version badal dein taake pata chale kaun sa APK install hai
        const val APP_VERSION = "v1.3 (auto engine update + notification %)"
    }

    private lateinit var linkInput: EditText
    private lateinit var status: TextView
    private lateinit var progressBar: ProgressBar
    private val buttons = mutableListOf<Button>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        askNotificationPermission()
        startEngine()
    }

    override fun onStart() {
        super.onStart()
        // Service se progress yahan aati rahegi
        DownloadService.listener = { message, progress ->
            runOnUiThread {
                status.text = message
                progressBar.progress = progress
            }
        }
        // App wapas khulne par aakhri halat dikhao
        if (DownloadService.lastMessage.isNotEmpty()) {
            status.text = DownloadService.lastMessage
            progressBar.progress = DownloadService.lastProgress
        }
    }

    override fun onStop() {
        super.onStop()
        DownloadService.listener = null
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

        val versionLabel = TextView(this).apply {
            text = "Version: $APP_VERSION"
            textSize = 13f
            setPadding(0, 0, 0, 24)
        }

        layout.addView(versionLabel)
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

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }
    }

    // ---------- Engine ----------

    private fun startEngine() {
        Thread {
            try {
                Engine.init(application) { setStatus(it) }
                if (!DownloadService.running && DownloadService.lastMessage.isEmpty()) {
                    setStatus("Engine tayyar hai. Link paste karein.")
                }
            } catch (e: Throwable) {
                setStatus("Engine start nahi hua: ${e.message}")
            }
        }.start()
    }

    private fun runJob(block: () -> Unit) {
        if (!Engine.ready) {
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
            val info = Engine.withAutoUpdate(application, { setStatus(it) }) {
                YoutubeDL.getInstance().getInfo(url)
            }
            setStatus("Title: ${info.title}")
        }
    }

    private fun onDownload(audio: Boolean) {
        val url = currentUrl() ?: return
        progressBar.progress = 0
        if (DownloadService.start(this, url, audio)) {
            status.text = "Download shuru. App minimize kar sakte hain, progress notification mein dikhegi."
        } else {
            status.text = "Ek download pehle se chal raha hai, uske khatam hone ka intezar karein."
        }
    }

    private fun onUpdateEngine() {
        runJob {
            setStatus("Engine update ho raha hai...")
            val result = Engine.updateEngine(application)
            setStatus("Update mukammal: $result")
        }
    }
}
