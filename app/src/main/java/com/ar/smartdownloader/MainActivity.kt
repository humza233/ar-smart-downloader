package com.ar.smartdownloader

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.net.URL

class MainActivity : AppCompatActivity() {

    companion object {
        // Change this on every update so you can tell which APK is installed
        const val APP_VERSION = "v1.8 (status photos & videos, link preview)"
        private const val DEFAULT_QUALITY_LABEL = "Best available (auto)"
    }

    // Filled in by "Check link & qualities"; height 0 means best available
    private var qualityLabels: List<String> = listOf(DEFAULT_QUALITY_LABEL)
    private var qualityHeights: List<Int> = listOf(0)

    private lateinit var linkInput: EditText
    private lateinit var qualitySpinner: Spinner
    private lateinit var toggleButton: Button
    private lateinit var status: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var previewCard: LinearLayout
    private lateinit var previewImage: ImageView
    private lateinit var previewTitle: TextView
    private lateinit var previewDetails: TextView
    private val buttons = mutableListOf<Button>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        askNotificationPermission()
        startEngine()
        handleShareIntent(intent)
    }

    // The app is already open and a link arrives through Share
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        // Progress from the service arrives here
        DownloadService.listener = { message, progress ->
            runOnUiThread {
                status.text = message
                progressBar.progress = progress
                updateToggleButton()
            }
        }
        // Show the latest state when the app comes back to the screen
        if (DownloadService.lastMessage.isNotEmpty()) {
            status.text = DownloadService.lastMessage
            progressBar.progress = DownloadService.lastProgress
        }
        updateToggleButton()
    }

    override fun onStop() {
        super.onStop()
        DownloadService.listener = null
    }

    // ---------- Receiving a link through Share ----------

    private fun handleShareIntent(source: Intent?) {
        val shared = source ?: return
        if (shared.action != Intent.ACTION_SEND) return
        val text = shared.getStringExtra(Intent.EXTRA_TEXT) ?: return

        val link = Regex("""https?://\S+""").find(text)?.value ?: text.trim()
        linkInput.setText(link)
        status.text = "Link received. Tap \"Check link & qualities\" or just download."

        // Do not handle the same share again (for example after rotating the screen)
        setIntent(Intent())
    }

    // ---------- UI ----------

    private fun buildUi() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }

        val density = resources.displayMetrics.density
        val logoView = ImageView(this).apply {
            setImageResource(R.drawable.app_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            val size = (150 * density).toInt()
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = (16 * density).toInt()
            }
        }

        val versionLabel = TextView(this).apply {
            text = "Version: $APP_VERSION"
            textSize = 13f
            setPadding(0, 0, 0, 24)
        }

        linkInput = EditText(this).apply {
            hint = "Paste or type a video/audio link"
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            // A new link means the old quality list no longer applies
            doAfterTextChanged { resetQualities(); hidePreview() }
        }

        buildPreviewCard(density)
        val qualityLabel = TextView(this).apply {
            text = "Video quality:"
            textSize = 14f
            setPadding(0, 16, 0, 0)
        }

        qualitySpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                qualityLabels
            )
        }

        toggleButton = Button(this).apply {
            text = "Pause"
            isEnabled = false
            setOnClickListener { onTogglePause() }
        }

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
        }

        status = TextView(this).apply {
            text = "Starting the engine, please wait..."
            textSize = 16f
            setPadding(0, 32, 0, 0)
        }

        layout.addView(logoView)
        layout.addView(versionLabel)
        layout.addView(linkInput)
        layout.addView(makeButton("Paste link") { onPaste() })
        layout.addView(makeButton("Check link & qualities") { onCheckLink() })
        layout.addView(previewCard)
        layout.addView(qualityLabel)
        layout.addView(qualitySpinner)
        layout.addView(makeButton("Download video (MP4)") { onDownload(audio = false) })
        layout.addView(makeButton("Download audio (MP3)") { onDownload(audio = true) })
        layout.addView(toggleButton)
        layout.addView(makeButton("My downloads") { onOpenDownloads() })
        layout.addView(makeButton("WhatsApp Statuses") { onOpenStatuses() })
        layout.addView(makeButton("Update engine") { onUpdateEngine() })
        layout.addView(progressBar)
        layout.addView(status)

        val scroll = ScrollView(this)
        scroll.addView(layout)
        setContentView(scroll)
    }

    // ---------- Link preview (thumbnail, title, details) ----------

    private data class Meta(
        val title: String?,
        val uploader: String?,
        val durationSec: Long,
        val thumbnail: String?
    )

    private fun buildPreviewCard(density: Float) {
        previewImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(0xFFEEEEEE.toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (200 * density).toInt()
            )
        }
        previewTitle = TextView(this).apply {
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, (8 * density).toInt(), 0, 0)
        }
        previewDetails = TextView(this).apply {
            textSize = 13f
        }
        previewCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, (16 * density).toInt(), 0, 0)
            addView(previewImage)
            addView(previewTitle)
            addView(previewDetails)
        }
    }

    private fun showPreview(infoTitle: String, meta: Meta?) {
        previewTitle.text = meta?.title ?: infoTitle
        val details = mutableListOf<String>()
        meta?.uploader?.let { details.add("By $it") }
        meta?.durationSec?.takeIf { it > 0 }?.let { details.add("Length ${formatDuration(it)}") }
        previewDetails.text = details.joinToString("   ·   ")
        previewImage.setImageResource(R.drawable.app_logo)
        previewCard.visibility = View.VISIBLE
        meta?.thumbnail?.let { loadThumbnailInto(it) }
    }

    private fun hidePreview() {
        previewCard.visibility = View.GONE
    }

    private fun loadThumbnailInto(thumbUrl: String) {
        Thread {
            val bitmap = try {
                URL(thumbUrl).openStream().use { BitmapFactory.decodeStream(it) }
            } catch (e: Throwable) {
                null
            }
            if (bitmap != null) runOnUiThread { previewImage.setImageBitmap(bitmap) }
        }.start()
    }

    private fun formatDuration(totalSeconds: Long): String {
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%d:%02d", m, s)
    }

    /** Reads title, uploader, length and thumbnail for the link. Returns null if it fails. */
    private fun fetchMeta(url: String): Meta? = try {
        val request = YoutubeDLRequest(url).apply {
            addOption("--dump-single-json")
            addOption("--skip-download")
            addOption("--no-playlist")
        }
        val json = JSONObject(YoutubeDL.getInstance().execute(request).out)
        Meta(
            title = json.optString("title").ifBlank { null },
            uploader = json.optString("uploader").ifBlank { null },
            durationSec = json.optLong("duration", 0L),
            thumbnail = json.optString("thumbnail").ifBlank { null }
        )
    } catch (e: Throwable) {
        null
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

    /** One button: "Pause" while downloading, "Resume" after pausing. */
    private fun updateToggleButton() {
        runOnUiThread {
            when {
                DownloadService.running -> {
                    toggleButton.text = "Pause"
                    toggleButton.isEnabled = true
                }
                DownloadService.paused -> {
                    toggleButton.text = "Resume"
                    toggleButton.isEnabled = true
                }
                else -> {
                    toggleButton.text = "Pause"
                    toggleButton.isEnabled = false
                }
            }
        }
    }

    private fun setQualities(heights: List<Int>) {
        qualityLabels = listOf(DEFAULT_QUALITY_LABEL) + heights.map { "${it}p" }
        qualityHeights = listOf(0) + heights
        qualitySpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            qualityLabels
        )
    }

    private fun resetQualities() {
        if (qualityHeights.size > 1) setQualities(emptyList())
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
                    runOnUiThread {
                        status.text = if (linkInput.text.isNullOrBlank()) {
                            "Engine is ready. Paste a link to begin."
                        } else {
                            "Engine is ready. Choose a quality and tap Download."
                        }
                    }
                }
            } catch (e: Throwable) {
                setStatus("Engine failed to start: ${e.message}")
            }
        }.start()
    }

    private fun runJob(block: () -> Unit) {
        if (!Engine.ready) {
            setStatus("The engine is not ready yet, please wait a moment.")
            return
        }
        setBusy(true)
        Thread {
            try {
                block()
            } catch (e: Throwable) {
                setStatus("Error: ${e.message}")
            }
            setBusy(false)
        }.start()
    }

    private fun currentUrl(): String? {
        val url = linkInput.text.toString().trim()
        if (url.isEmpty()) {
            setStatus("Paste a link first.")
            return null
        }
        return url
    }

    // ---------- Actions ----------

    private fun onPaste() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(this)
            ?.toString()
            ?.trim()

        if (text.isNullOrEmpty()) {
            status.text = "The clipboard is empty. Copy a link first."
            return
        }

        val link = Regex("""https?://\S+""").find(text)?.value ?: text
        linkInput.setText(link)
        linkInput.setSelection(linkInput.text.length)
        status.text = "Link pasted. Tap \"Check link & qualities\" or just download."
    }

    /** Looks at the link and lists the video qualities that are actually available. */
    private fun onCheckLink() {
        val url = currentUrl() ?: return
        runJob {
            setStatus("Checking the link...")
            val info = Engine.withAutoUpdate(application, { setStatus(it) }) {
                YoutubeDL.getInstance().getInfo(url)
            }

            val formats = info.formats ?: emptyList()
            val heights = formats
                .filter { f -> (f.vcodec ?: "none") != "none" }
                .map { f -> (f.height as Int?) ?: 0 }
                .filter { it > 0 }
                .distinct()
                .sortedDescending()

            val title = info.title ?: "(no title)"
            val meta = fetchMeta(url)
            runOnUiThread {
                setQualities(heights)
                showPreview(title, meta)
            }
            if (heights.isEmpty()) {
                setStatus("Title: $title\n\nNo separate video qualities were found. \"Best available\" will be used.")
            } else {
                setStatus(
                    "Title: $title\n\nAvailable qualities: " +
                        heights.joinToString(", ") { "${it}p" } +
                        "\n\nChoose a quality, then tap Download."
                )
            }
        }
    }

    private fun onDownload(audio: Boolean) {
        val url = currentUrl() ?: return
        val maxHeight = qualityHeights.getOrElse(qualitySpinner.selectedItemPosition) { 0 }
        progressBar.progress = 0
        if (DownloadService.start(this, url, audio, maxHeight)) {
            status.text = "Download started. You can minimise the app; progress shows in the notification."
            updateToggleButton()
        } else {
            status.text = "A download is already running. Wait for it to finish or pause it."
        }
    }

    private fun onTogglePause() {
        if (DownloadService.running) {
            DownloadService.requestPause()
            status.text = "Pausing..."
        } else if (DownloadService.paused) {
            if (DownloadService.resume(this)) {
                status.text = "Resuming..."
                updateToggleButton()
            } else {
                status.text = "Nothing to resume."
            }
        } else {
            status.text = "There is no download to pause or resume."
        }
    }

    private fun onOpenDownloads() {
        startActivity(Intent(this, DownloadsActivity::class.java))
    }

    private fun onOpenStatuses() {
        startActivity(Intent(this, StatusActivity::class.java))
    }

    private fun onUpdateEngine() {
        runJob {
            setStatus("Updating the engine...")
            val result = Engine.updateEngine(application)
            setStatus("Engine update finished: $result")
        }
    }
}
