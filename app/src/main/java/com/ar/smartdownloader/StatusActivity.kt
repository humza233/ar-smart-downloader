package com.ar.smartdownloader

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

/** WhatsApp statuses: Images / Videos grid with Save buttons. */
class StatusActivity : AppCompatActivity() {

    companion object {
        private const val PREFS = "status"
        private const val KEY_TREE = "tree_uri"
        private const val REQ_PICK_FOLDER = 201
        private const val STATUSES_DIR = ".Statuses"
        private const val NO_STATUS_MESSAGE =
            "No statuses found. Make sure the .Statuses folder is selected and WhatsApp Media visibility is ON."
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

    private lateinit var p: Palette
    private lateinit var message: TextView
    private lateinit var segmentHolder: LinearLayout
    private lateinit var gridHolder: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.applyTheme(this)
        super.onCreate(savedInstanceState)
        p = Palette(this)
        setContentView(Ui.frame(this, Ui.TAB_STATUS, buildScreen()))
    }

    override fun onResume() {
        super.onResume()
        loadStatuses()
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
        screen.addView(Ui.header(this, p, "WhatsApp Status", "Save statuses you have viewed."))

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        actionRow.addView(Ui.textButton(this, p, "Change folder") { pickFolder() })
        actionRow.addView(Ui.textButton(this, p, "Refresh") { loadStatuses() })
        addTo(screen, actionRow, 0)

        message = TextView(this).apply {
            textSize = 13f
            setTextColor(p.subText)
            setPadding(0, dp(4), 0, 0)
        }
        addTo(screen, message, 0)

        segmentHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addTo(screen, segmentHolder, 12)

        gridHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addTo(screen, gridHolder, 12)

        val saveAllButton = Ui.outlineButton(this, p, "Save all to phone") { saveAll() }
        addTo(screen, saveAllButton, 12)

        val note = Ui.card(this, p)
        note.addView(TextView(this).apply {
            text = "Statuses disappear after 24 hours. Save only with the sender's permission."
            textSize = 13f
            setTextColor(p.subText)
        })
        addTo(screen, note, 16)

        return ScrollView(this).apply { addView(screen) }
    }

    private fun renderAll() {
        segmentHolder.removeAllViews()
        segmentHolder.addView(
            Ui.segmented(
                this, p, "Images", "Videos", showVideos,
                onLeft = { showVideos = false; renderAll() },
                onRight = { showVideos = true; renderAll() }
            )
        )

        gridHolder.removeAllViews()
        if (savedTree() == null) {
            gridHolder.addView(chooserCard())
            return
        }

        val visible = allItems.filter { it.isVideo == showVideos }
        if (visible.isEmpty()) {
            gridHolder.addView(Ui.label(this, p, if (showVideos) "No videos found." else "No photos found.").apply {
                setPadding(0, dp(16), 0, 0)
            })
            return
        }

        val savedNames = savedStatusNames()
        val cells = visible.map { item ->
            val saved = savedNames.contains(item.name)
            val action: Pair<String, (Button) -> Unit> = if (saved) {
                "Saved" to { _: Button -> }
            } else {
                "Save" to { button: Button -> saveItem(item, button) }
            }
            Ui.mediaCell(
                this, p, item.uri, item.isVideo,
                Formatter.formatShortFileSize(this, item.size),
                listOf(action),
                onThumbClick = { openItem(item) }
            )
        }
        gridHolder.addView(Ui.twoColumns(this, cells))
    }

    private fun chooserCard(): View {
        val card = Ui.card(this, p)
        card.addView(TextView(this).apply {
            text = "Choose the WhatsApp .Statuses folder once. Path: Android > media > com.whatsapp > WhatsApp > Media > .Statuses"
            textSize = 14f
            setTextColor(p.text)
        })
        addTo(card, Ui.filledButton(this, p, "Choose WhatsApp status folder") { pickFolder() }, 12)
        return card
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
            applyItems(emptyList(), "Choose the WhatsApp status folder to see statuses.")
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
                else "${found.size} statuses found (${found.count { it.isVideo }} videos)."
            )
        } catch (e: Exception) {
            applyItems(emptyList(), "Folder access failed. Tap \"Change folder\" and select it again.")
        }
    }

    private fun applyItems(found: List<Item>, text: String) {
        allItems.clear()
        allItems.addAll(found)
        message.text = text
        renderAll()
    }

    // ---------- Actions ----------

    /** Saves quietly: the Save button changes to "Saved", no popup. */
    private fun saveItem(item: Item, button: Button) {
        Thread {
            try {
                copyToStatuses(item)
                runOnUiThread {
                    button.text = "Saved"
                    button.isEnabled = false
                }
            } catch (e: Throwable) {
                runOnUiThread { message.text = "Could not save ${item.name}: ${e.message}" }
            }
        }.start()
    }

    private fun openItem(item: Item) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(item.uri, item.mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            message.text = "No app found that can open this file."
        }
    }

    private fun savedStatusNames(): Set<String> {
        val names = mutableSetOf<String>()
        contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Downloads.DISPLAY_NAME),
            "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
            arrayOf(Ui.statusRelPath() + "%"),
            null
        )?.use { c ->
            while (c.moveToNext()) c.getString(0)?.let { names.add(it) }
        }
        return names
    }

    private fun saveAll() {
        if (allItems.isEmpty()) {
            Toast.makeText(this, "No statuses to save.", Toast.LENGTH_SHORT).show()
            return
        }
        val snapshot = allItems.toList()
        message.text = "Saving ${snapshot.size} statuses..."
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
                    copyToStatuses(item)
                    saved++
                } catch (e: Throwable) {
                    failed++
                }
            }
            runOnUiThread {
                message.text = "Save all finished: $saved saved, $skipped already saved, $failed failed."
                renderAll()
            }
        }.start()
    }

    private fun alreadySaved(name: String): Boolean =
        contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
            arrayOf(name, Ui.statusRelPath() + "%"),
            null
        )?.use { it.count > 0 } ?: false

    private fun copyToStatuses(item: Item) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, item.name)
            put(MediaStore.Downloads.MIME_TYPE, item.mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Ui.statusRelPath())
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
