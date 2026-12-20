package com.ar.smartdownloader

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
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
        const val APP_VERSION = "v2.2 (multi downloads, auto check)"
        private val LINK_REGEX = Regex("^https?://\\S+$")
    }

    /** Video details shown in the preview card. */
    private data class Meta(
        val title: String?,
        val uploader: String?,
        val durationSec: Long,
        val thumbnail: String?
    )

    /** One row of the "Downloading now" list. */
    private class JobRow(val card: LinearLayout, val bar: ProgressBar, val message: TextView)

    // Quality chips. Value > 0 is a max height, 0 is best available, -1 is MP3 (audio)
    private var chipLabels: List<String> = listOf("Best", "MP3")
    private var chipValues: List<Int> = listOf(0, -1)
    private var selectedChip = 0

    // The link that was last checked, and what was found for it
    private var checkedUrl: String? = null
    private var checkedTitle: String? = null
    private var checkedMeta: Meta? = null

    private lateinit var p: Palette
    private lateinit var linkInput: EditText
    private lateinit var chipRow: LinearLayout
    private lateinit var previewImage: ImageView
    private lateinit var previewTitle: TextView
    private lateinit var previewDetails: TextView
    private lateinit var focusBar: ProgressBar
    private lateinit var downloadButton: Button
    private lateinit var status: TextView
    private lateinit var jobsTitle: TextView
    private lateinit var jobsHolder: LinearLayout

    private val rows = mutableMapOf<String, JobRow>()

    // Buttons that are disabled while a check is running
    private val actionViews = mutableListOf<View>()

    // Checks the link automatically a moment after it is pasted or shared
    private val handler = Handler(Looper.getMainLooper())
    private val autoCheck = Runnable {
        val url = currentLink()
        if (Engine.ready && isLink(url) && url != checkedUrl) onCheckLink()
    }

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
        // Download changes arrive here (any thread) and are shown on the UI thread
        Jobs.listener = { structural ->
            runOnUiThread {
                if (structural) renderJobs() else updateJobProgress()
                updateDownloadUi()
            }
        }
        renderJobs()
        updateDownloadUi()
    }

    override fun onStop() {
        super.onStop()
        Jobs.listener = null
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

        // Quality chips (filled in after the link is checked)
        chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        addTo(screen, HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipRow)
        }, 16)
        renderChips()

        // Progress bar sits just above the Download button
        focusBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
        }
        addTo(screen, focusBar, 16)

        downloadButton = Ui.filledButton(this, p, "Download") { onDownload() }
        addTo(screen, downloadButton, 8)

        status = TextView(this).apply {
            text = "Starting the engine, please wait..."
            textSize = 14f
            setTextColor(p.subText)
            setPadding(0, dp(8), 0, 0)
        }
        addTo(screen, status, 0)

        // Preview card: thumbnail, title and details of the checked link
        val previewCard = Ui.card(this, p)
        previewImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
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

        // Downloads that are running or finished in this session (bottom of the screen)
        jobsTitle = TextView(this).apply {
            text = "Downloading now"
            textSize = 18f
            setTextColor(p.text)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(24), 0, 0)
            visibility = View.GONE
        }
        addTo(screen, jobsTitle, 0)
        jobsHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addTo(screen, jobsHolder, 0)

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

    // ---------- Link handling ----------

    private fun currentLink(): String = linkInput.text.toString().trim()

    private fun isLink(url: String): Boolean = LINK_REGEX.matches(url)

    private fun onLinkChanged() {
        val url = currentLink()
        if (url != checkedUrl) {
            resetQualities()
            resetPreview()
        }
        handler.removeCallbacks(autoCheck)
        if (isLink(url) && url != checkedUrl) handler.postDelayed(autoCheck, 800)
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
                // Only show the result if the link is still the same one
                if (currentLink() == url) {
                    setQualities(heights)
                    checkedUrl = url
                    checkedTitle = title
                    checkedMeta = meta
                    showPreview(title, meta)
                }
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
        status.text = "Link pasted. Checking it now..."
    }

    // ---------- Preview card ----------

    private fun resetPreview() {
        previewImage.scaleType = ImageView.ScaleType.CENTER
        previewImage.setImageResource(R.drawable.ic_play_placeholder)
        previewImage.setColorFilter(p.subText)
        previewTitle.text = "No video yet"
        previewDetails.text = "Paste a link and it will be checked automatically."
    }

    private fun showPreview(infoTitle: String, meta: Meta?) {
        previewTitle.text = meta?.title ?: infoTitle
        val details = mutableListOf<String>()
        meta?.uploader?.let { details.add("By $it") }
        meta?.durationSec?.takeIf { it > 0 }?.let { details.add(formatDuration(it)) }
        previewDetails.text = if (details.isEmpty()) "No extra details for this link." else details.joinToString("   ·   ")
        meta?.thumbnail?.let { loadImageUrl(it, previewImage) }
    }

    private fun loadImageUrl(url: String, view: ImageView) {
        Thread {
            val bitmap = try {
                URL(url).openStream().use { BitmapFactory.decodeStream(it) }
            } catch (e: Throwable) {
                null
            }
            if (bitmap != null) {
                view.post {
                    view.scaleType = ImageView.ScaleType.CENTER_CROP
                    view.clearColorFilter()
                    view.setImageBitmap(bitmap)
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

    // ---------- Downloads ----------

    private fun onDownload() {
        val url = currentUrl() ?: return
        val value = chipValues.getOrElse(selectedChip) { 0 }
        val audio = value == -1
        val maxHeight = if (value > 0) value else 0

        // Use the title and thumbnail from the check, if they belong to this link
        val sameLink = checkedUrl == url
        val title = if (sameLink) checkedTitle ?: url else url
        val thumbnail = if (sameLink) checkedMeta?.thumbnail else null

        if (DownloadService.start(this, url, audio, maxHeight, title, thumbnail)) {
            status.text = "Download started. You can start another video too."
        } else {
            status.text = "This link and quality is already downloading."
        }
        updateDownloadUi()
    }

    /** The Download button and progress bar follow the latest running download. */
    private fun updateDownloadUi() {
        val focus = Jobs.all().lastOrNull { it.state == JobState.RUNNING }
        if (focus == null) {
            focusBar.visibility = View.GONE
            downloadButton.text = "Download"
        } else {
            focusBar.visibility = View.VISIBLE
            focusBar.progress = focus.progress
            downloadButton.text = "Downloading video: ${focus.progress}%"
        }
    }

    private fun renderJobs() {
        jobsHolder.removeAllViews()
        rows.clear()
        val jobs = Jobs.all()
        jobsTitle.visibility = if (jobs.isEmpty()) View.GONE else View.VISIBLE
        jobs.forEach { job ->
            val row = buildJobRow(job)
            rows[job.id] = row
            jobsHolder.addView(row.card, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
        }
    }

    /** Only the progress and message change; the rows are not rebuilt. */
    private fun updateJobProgress() {
        Jobs.all().forEach { job ->
            rows[job.id]?.let { row ->
                row.bar.progress = job.progress
                row.message.text = job.message
            }
        }
    }

    private fun buildJobRow(job: Job): JobRow {
        val card = Ui.card(this, p)
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        val thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(R.drawable.ic_play_placeholder)
            setColorFilter(p.subText)
            background = Ui.rounded(this@MainActivity, p.thumb, 10)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(120), dp(68))
        }
        job.thumbnail?.let { loadImageUrl(it, thumb) }
        top.addView(thumb)

        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
        }
        info.addView(TextView(this).apply {
            text = job.title
            textSize = 14f
            setTextColor(p.text)
            setTypeface(null, Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        val messageText = TextView(this).apply {
            text = job.message
            textSize = 12f
            setTextColor(p.subText)
            setPadding(0, dp(4), 0, 0)
        }
        info.addView(messageText)
        top.addView(info)
        card.addView(top)

        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = job.progress
        }
        card.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })

        // Buttons depend on the state of this download
        val buttons = mutableListOf<Button>()
        when (job.state) {
            JobState.RUNNING -> buttons.add(
                Ui.outlineButton(this, p, if (job.cancelRequested) "Pausing..." else "Pause") {
                    DownloadService.pause(job)
                }.apply { isEnabled = !job.cancelRequested }
            )
            JobState.PAUSED, JobState.FAILED -> buttons.add(
                Ui.outlineButton(this, p, "Resume") { DownloadService.resume(this, job) }
            )
            JobState.DONE -> buttons.add(
                Ui.outlineButton(this, p, "Open") { openJob(job) }
            )
        }
        buttons.add(
            Ui.outlineButton(this, p, "Remove") { Jobs.remove(job) }
                .apply { isEnabled = job.state != JobState.RUNNING }
        )

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }
        buttons.forEachIndexed { index, button ->
            actions.addView(
                button,
                LinearLayout.LayoutParams(0, WRAP, 1f).apply { if (index > 0) marginStart = dp(6) }
            )
        }
        card.addView(actions)

        return JobRow(card, bar, messageText)
    }

    private fun openJob(job: Job) {
        val uri = job.openUri ?: return
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, job.openMime ?: "*/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            status.text = "No app found that can open this file."
        }
    }

    // ---------- Share, engine and helpers ----------

    private fun handleShareIntent(source: Intent?) {
        val shared = source ?: return
        if (shared.action != Intent.ACTION_SEND) return
        val text = shared.getStringExtra(Intent.EXTRA_TEXT) ?: return

        val link = Regex("""https?://\S+""").find(text)?.value ?: text.trim()
        linkInput.setText(link)
        status.text = "Link received. Checking it now..."

        // Do not handle the same share again (for example after rotating the screen)
        setIntent(Intent())
    }

    private fun startEngine() {
        Thread {
            try {
                Engine.init(application) { setStatus(it) }
                runOnUiThread {
                    status.text = if (currentLink().isBlank()) {
                        "Engine is ready. Paste a link to begin."
                    } else {
                        "Engine is ready. Checking your link..."
                    }
                }
                // A link that was pasted or shared before the engine was ready is checked now
                handler.post(autoCheck)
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
        val url = currentLink()
        if (url.isEmpty()) {
            setStatus("Paste a link first.")
            return null
        }
        return url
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
