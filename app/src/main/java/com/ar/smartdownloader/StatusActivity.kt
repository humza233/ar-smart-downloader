package com.ar.smartdownloader

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.text.TextUtils
import android.text.format.Formatter
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Shows WhatsApp status photos and videos in two tabs, with thumbnails, Save and Open. */
class StatusActivity : AppCompatActivity() {

    companion object {
        private const val PREFS = "status"
        private const val KEY_TREE = "tree_uri"
        private const val REQ_PICK_FOLDER = 201
        private const val STATUSES_DIR = ".Statuses"
        private const val THUMB_PX = 360
        private const val NO_STATUS_MESSAGE =
            "Koi status nahi mila. Check karein ke sahi .Statuses folder select hua hai aur WhatsApp mein Media visibility ON hai."
    }

    private data class Child(val id: String, val name: String, val mime: String, val size: Long, val modified: Long)

    private data class Item(
        val uri: Uri,
        val name: String,
        val mime: String,
        val size: Long,
        val modified: Long
    ) {
        val isVideo: Boolean get() = mime.startsWith("video/")
    }

    private val allItems = mutableListOf<Item>()
    private var showVideos = false
    private val dateFormat = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
    private val thumbPool: ExecutorService = Executors.newFixedThreadPool(3)

    private lateinit var status: TextView
    private lateinit var photosTab: Button
    private lateinit var videosTab: Button
    private lateinit var cardList: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "WhatsApp Statuses"
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        loadStatuses()
    }

    override fun onDestroy() {
        thumbPool.shutdownNow()
        super.onDestroy()
    }

    // ---------- UI ----------

    private fun buildUi() {
        val pad = (16 * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val hint = TextView(this).apply {
            text = "Pehli dafa WhatsApp ka .Statuses folder select karein. Path: Android > media > com.whatsapp > WhatsApp > Media > .Statuses"
            textSize = 13f
            setPadding(0, 0, 0, pad / 2)
        }
        photosTab = button("Photos") { selectTab(videos = false) }
        videosTab = button("Videos") { selectTab(videos = true) }
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(photosTab, weighted())
            addView(videosTab, weighted())
        }
        status = TextView(this).apply {
            textSize = 14f
            setPadding(0, pad / 2, 0, pad / 2)
        }
        cardList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(cardList)
        }

        root.addView(hint)
        root.addView(button("Choose WhatsApp status folder") { pickFolder() })
        root.addView(button("Save all to phone") { saveAll() })
        root.addView(button("Refresh") { loadStatuses() })
        root.addView(tabRow)
        root.addView(status)
        root.addView(scroll)
        setContentView(root)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
    }

    private fun weighted() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

    private fun selectTab(videos: Boolean) {
        showVideos = videos
        renderCards()
    }

    private fun refreshTabs() {
        val photoCount = allItems.count { !it.isVideo }
        val videoCount = allItems.size - photoCount
        photosTab.text = "Photos ($photoCount)"
        videosTab.text = "Videos ($videoCount)"
        // The open tab is greyed out so it is clear which one is showing
        photosTab.isEnabled = showVideos
        videosTab.isEnabled = !showVideos
    }

    private fun renderCards() {
        refreshTabs()
        cardList.removeAllViews()
        val visible = allItems.filter { it.isVideo == showVideos }
        if (visible.isEmpty()) {
            cardList.addView(TextView(this).apply {
                text = if (showVideos) "Koi video nahi mili." else "Koi photo nahi mili."
                setPadding(0, 16, 0, 0)
            })
            return
        }
        visible.forEach { cardList.addView(buildCard(it)) }
    }

    private fun buildCard(item: Item): LinearLayout {
        val density = resources.displayMetrics.density
        val pad = (12 * density).toInt()
        val thumbSize = (110 * density).toInt()

        val thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(0xFFEEEEEE.toInt())
            layoutParams = LinearLayout.LayoutParams(thumbSize, thumbSize)
        }

        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@StatusActivity).apply {
                text = if (item.isVideo) "VIDEO" else "PHOTO"
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
            })
            addView(TextView(this@StatusActivity).apply {
                text = item.name
                textSize = 14f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
            val date = if (item.modified > 0) dateFormat.format(Date(item.modified)) else ""
            addView(TextView(this@StatusActivity).apply {
                text = "${Formatter.formatShortFileSize(this@StatusActivity, item.size)}  •  $date"
                textSize = 12f
            })
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(thumb)
            addView(info)
        }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, pad / 2, 0, 0)
            addView(button("Save") { saveItem(item) }, weighted())
            addView(button("Open") { openItem(item) }, weighted())
        }

        loadThumbnail(item, thumb)

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, pad)
            addView(top)
            addView(actions)
        }
    }

    // ---------- Thumbnails (loaded in the background) ----------

    private fun loadThumbnail(item: Item, view: ImageView) {
        thumbPool.execute {
            val bitmap = try {
                if (item.isVideo) videoThumbnail(item.uri) else photoThumbnail(item.uri)
            } catch (e: Throwable) {
                null
            }
            if (bitmap != null && !isDestroyed) {
                runOnUiThread { view.setImageBitmap(bitmap) }
            }
        }
    }

    private fun photoThumbnail(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > THUMB_PX * 2 || bounds.outHeight / sample > THUMB_PX * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        return bitmap?.let { scaleDown(it) }
    }

    private fun videoThumbnail(uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(this, uri)
            retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { scaleDown(it) }
        } finally {
            retriever.release()
        }
    }

    private fun scaleDown(bitmap: Bitmap): Bitmap {
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= THUMB_PX) return bitmap
        val factor = THUMB_PX.toFloat() / largest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * factor).toInt().coerceAtLeast(1),
            (bitmap.height * factor).toInt().coerceAtLeast(1),
            true
        )
    }

    // ---------- Folder picking ----------

    private fun pickFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        )
        startActivityForResult(intent, REQ_PICK_FOLDER)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK_FOLDER || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            // Some pickers do not allow saving the permission; the folder still works for this session
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_TREE, uri.toString()).apply()
        loadStatuses()
    }

    private fun savedTree(): Uri? =
        getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_TREE, null)?.let { Uri.parse(it) }

    // ---------- Reading the folder ----------

    private fun queryChildren(tree: Uri, parentId: String): List<Child> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        return contentResolver.query(uri, projection, null, null, null)?.use { c ->
            val list = mutableListOf<Child>()
            while (c.moveToNext()) {
                list.add(
                    Child(
                        id = c.getString(0),
                        name = c.getString(1) ?: "file",
                        mime = c.getString(2) ?: "",
                        size = c.getLong(3),
                        modified = c.getLong(4)
                    )
                )
            }
            list
        } ?: emptyList()
    }

    private fun isMedia(mime: String) = mime.startsWith("image/") || mime.startsWith("video/")

    private fun isFolder(child: Child) = child.mime == DocumentsContract.Document.MIME_TYPE_DIR

    /** Finds a ".Statuses" folder inside the chosen folder (checks up to 4 levels deep). */
    private fun findStatusesDir(tree: Uri, parentId: String, depth: Int): String? {
        if (depth > 4) return null
        val children = queryChildren(tree, parentId)
        children.firstOrNull { it.name == STATUSES_DIR }?.let { return it.id }
        for (child in children.filter { isFolder(it) }) {
            findStatusesDir(tree, child.id, depth + 1)?.let { return it }
        }
        return null
    }

    private fun loadStatuses() {
        val tree = savedTree()
        if (tree == null) {
            applyItems(emptyList(), "Abhi folder select nahi kiya. Upar 'Choose WhatsApp status folder' dabayein.")
            return
        }
        try {
            val rootId = DocumentsContract.getTreeDocumentId(tree)
            var media = queryChildren(tree, rootId).filter { isMedia(it.mime) }
            // If the user picked a parent folder, look for .Statuses inside it
            if (media.isEmpty()) {
                findStatusesDir(tree, rootId, 0)?.let { dirId ->
                    media = queryChildren(tree, dirId).filter { isMedia(it.mime) }
                }
            }
            val found = media.sortedByDescending { it.modified }.map {
                Item(
                    DocumentsContract.buildDocumentUriUsingTree(tree, it.id),
                    it.name,
                    it.mime,
                    it.size,
                    it.modified
                )
            }
            applyItems(
                found,
                if (found.isEmpty()) NO_STATUS_MESSAGE
                else "${found.size} statuses mile. Save ya Open ke liye neeche dabayein."
            )
        } catch (e: Exception) {
            applyItems(emptyList(), "Folder access nahi ho raha. 'Choose WhatsApp status folder' dabakar dobara select karein.")
        }
    }

    private fun applyItems(found: List<Item>, message: String) {
        allItems.clear()
        allItems.addAll(found)
        status.text = message
        renderCards()
    }

    // ---------- Actions ----------

    private fun openItem(item: Item) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(item.uri, item.mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "No app found that can open this file.", Toast.LENGTH_LONG).show()
        }
    }

    private fun saveItem(item: Item) {
        status.text = "Saving ${item.name}..."
        Thread {
            val message = try {
                copyToDownloads(item)
                "Saved: ${item.name}\nDownloads/ARSmartDownloader mein mil jayega."
            } catch (e: Throwable) {
                "Save nahi ho saka: ${e.message}"
            }
            runOnUiThread { status.text = message }
        }.start()
    }

    private fun saveAll() {
        if (allItems.isEmpty()) {
            Toast.makeText(this, "Save karne ke liye koi status nahi hai.", Toast.LENGTH_SHORT).show()
            return
        }
        val snapshot = allItems.toList()
        status.text = "Saving ${snapshot.size} statuses..."
        Thread {
            var saved = 0
            var skipped = 0
            var failed = 0
            for (item in snapshot) {
                if (alreadySaved(item.name)) {
                    skipped++
                    continue
                }
                try {
                    copyToDownloads(item)
                    saved++
                } catch (e: Throwable) {
                    failed++
                }
            }
            runOnUiThread {
                status.text = "Save all khatam: $saved saved, $skipped pehle se saved thi, $failed fail."
            }
        }.start()
    }

    private fun alreadySaved(name: String): Boolean =
        contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
            arrayOf(name, Environment.DIRECTORY_DOWNLOADS + "/ARSmartDownloader%"),
            null
        )?.use { it.count > 0 } ?: false

    private fun copyToDownloads(item: Item) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, item.name)
            put(MediaStore.Downloads.MIME_TYPE, item.mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/ARSmartDownloader")
        }
        val target = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not create the file in Downloads")
        val input = contentResolver.openInputStream(item.uri)
            ?: throw IllegalStateException("Could not read the status")
        val output = contentResolver.openOutputStream(target)
            ?: throw IllegalStateException("Could not write to Downloads")
        input.use { i -> output.use { o -> i.copyTo(o) } }
    }
}
