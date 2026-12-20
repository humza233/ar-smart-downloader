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
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.net.URL

private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

class MainActivity : AppCompatActivity() {

    companion object {
        // Change this on every update so you can tell which APK is installed
        const val APP_VERSION = "v2.0 (new design, light/dark theme)"
    }

    /** Video details shown in the preview card. */
    private data class Meta(
        val title: String?,
        val uploader: String?,
        val durationSec: Long,
        val thumbnail: String?
    )

    // Quality chips. Value > 0 is a max height, 0 is best available, -1 is MP3 (audio)
    private var chipLabels: List<String> = listOf("Best", "MP3")
    private var chipValues: List<Int> = listOf(0, -1)
    private var selectedChip = 0

    private lateinit var p: Palette
    private lateinit var linkInput: EditText
    private lateinit var chipRow: LinearLayout
    private lateinit var previewImage: ImageView
    private lateinit var previewTitle: TextView
    private lateinit var previewDetails: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var status: TextView
    private lateinit var toggleButton: Button

    // Buttons that are disabled while a check is running
    private val actionViews = mutableListOf<View>()

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.applyTheme(this)
        super.onCreate(savedInstanceState)
        p = Palette(this)
        setContentView(Ui.frame(this, Ui.TAB_HOME, buildScreen()))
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

    private fun dp(value: Int): Int = Ui.dp(this, value)

    private fun addTo(parent: LinearLayout, view: View, topDp: Int) {
        parent.addView(view, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(topDp) })
    }

    // ---------- Screen ----------

    private fun buildScreen(): View {
        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        screen.addView(Ui.header(this, p, "Video Saver", "Paste a link, pick a quality, download."))

        // Link input card
        val inputCard = Ui.card(this, p)
        inputCard.addView(Ui.label(this, p, "Video link"))

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        linkInput = EditText(this).apply {
            hint = "Paste video URL"
            setHintTextColor(p.subText)
            setTextColor(p.text)
            textSize = 15f
            isSingleLine = true
            background = Ui.rounded(this@MainActivity, p.field, 12)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            doAfterTextChanged { onLinkChanged() }
        }
        inputRow.addView(linkInput, LinearLayout.LayoutParams(0, WRAP, 1f))
        val pasteButton = Ui.textButton(this, p, "Paste") { onPaste() }
        actionViews.add(pasteButton)
        inputRow.addView(pasteButton, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(8) })
        inputCard.addView(inputRow)

        val checkButton = Ui.textButton(this, p, "Check link & qualities") { onCheckLink() }
        actionViews.add(checkButton)
        inputCard.addView(checkButton, LinearLayout.LayoutParams(WRAP, WRAP).apply {
            gravity = Gravity.END
            topMargin = dp(4)
        })
        addTo(screen, inputCard, 16)

        // Quality chips (filled in after "Check link")
        chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipRow)
        }
        addTo(screen, chipScroll, 16)
        renderChips()

        // Main action
        val downloadButton = Ui.filledButton(this, p, "Download") { onDownload() }
        actionViews.add(downloadButton)
        addTo(screen, downloadButton, 16)

        // Preview card: thumbnail, title and details of the link
        val previewCard = Ui.card(this, p)
        previewImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(android.R.drawable.ic_media_play)
            setColorFilter(p.subText)
            background = Ui.rounded(this@MainActivity, p.thumb, 12)
            clipToOutline = true
        }
        previewCard.addView(previewImage, LinearLayout.LayoutParams(MATCH, dp(190)))
        previewTitle = TextView(this).apply {
            textSize = 16f
            setTextColor(p.text)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(12), 0, 0)
        }
        previewDetails = TextView(this).apply {
            textSize = 13f
            setTextColor(p.subText)
            setPadding(0, dp(4), 0, 0)
        }
        previewCard.addView(previewTitle)
        previewCard.addView(previewDetails)
        addTo(screen, previewCard, 16)
        resetPreview()

        // Progress, status and pause/resume
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
        }
        addTo(screen, progressBar, 16)

        status = TextView(this).apply {
            text = "Starting the engine, please wait..."
            textSize = 14f
            setTextColor(p.subText)
            setPadding(0, dp(8), 0, 0)
        }
        addTo(screen, status, 0)

        toggleButton = Ui.outlineButton(this, p, "Pause") { onTogglePause() }
        toggleButton.isEnabled = false
        addTo(screen, toggleButton, 12)

        return ScrollView(this).apply { addView(screen) }
    }

    // ---------- Quality chips ----------

    private fun renderChips() {
        chipRow.removeAllViews()
        chipLabels.forEachIndexed { index, label ->
            chipRow.addView(
                Ui.chip(this, p, label, index == selectedChip) { selectChip(index) },
                LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) }
            )
        }
    }

    private fun selectChip(index: Int) {
        selectedChip = index
        renderChips()
    }

    /** Shows the top three qualities the link really has, plus MP3. */
    private fun setQualities(heights: List<Int>) {
        val top = heights.take(3)
        if (top.isEmpty()) {
            chipLabels = listOf("Best", "MP3")
            chipValues = listOf(0, -1)
        } else {
            chipLabels = top.map { "${it}p" } + "MP3"
            chipValues = top + -1
        }
        selectedChip = 0
        renderChips()
    }

    private fun resetQualities() {
        chipLabels = listOf("Best", "MP3")
        chipValues = listOf(0, -1)
        selectedChip = 0
        renderChips()
    }

    // ---------- Preview card ----------

    private fun onLinkChanged() {
        resetQualities()
        resetPreview()
    }

    private fun resetPreview() {
        previewImage.scaleType = ImageView.ScaleType.CENTER
        previewImage.setImageResource(android.R.drawable.ic_media_play)
        previewImage.setColorFilter(p.subText)
        previewTitle.text = "No video yet"
        previewDetails.text = "Paste a link and tap Check link & qualities."
    }

    private fun showPreview(infoTitle: String, meta: Meta?) {
        previewTitle.text = meta?.title ?: infoTitle
        val details = mutableListOf<String>()
        meta?.uploader?.let { details.add("By $it") }
        meta?.durationSec?.takeIf { it > 0 }?.let { details.add(formatDuration(it)) }
        previewDetails.text = if (details.isEmpty()) "No extra details for this link." else details.joinToString("   ·   ")
        meta?.thumbnail?.let { loadThumbnailInto(it) }
    }

    private fun loadThumbnailInto(thumbUrl: String) {
        Thread {
            val bitmap = try {
                URL(thumbUrl).openStream().use { BitmapFactory.decodeStream(it) }
            } catch (e: Throwable) {
                null
            }
            if (bitmap != null) {
                previewImage.post {
                    previewImage.scaleType = ImageView.ScaleType.CENTER_CROP
                    previewImage.clearColorFilter()
                    previewImage.setImageBitmap(bitmap)
                }
            }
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

    private fun setStatus(message: String) {
        runOnUiThread { status.text = message }
    }

    private fun setBusy(busy: Boolean) {
        runOnUiThread { actionViews.forEach { it.isEnabled = !busy } }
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

    /** Looks at the link, lists its real qualities and shows the preview card. */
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

            setStatus(
                if (heights.isEmpty()) {
                    "No separate video qualities were found. \"Best\" will be used."
                } else {
                    "Choose a quality, then tap Download."
                }
            )
        }
    }

    private fun onDownload() {
        val url = currentUrl() ?: return
        val value = chipValues.getOrElse(selectedChip) { 0 }
        val audio = value == -1
        val maxHeight = if (value > 0) value else 0
        progressBar.progress = 0
        if (DownloadService.start(this, url, audio, maxHeight)) {
            status.text = "Download started. You can minimise the app; progress shows in the notification."
            updateToggleButton()
        } else {
            status.text = "A download is already running. Wait for it to finish or pause it."
        }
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

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }
    }
}
