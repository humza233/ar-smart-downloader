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
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** Shows WhatsApp status photos and videos. The user picks the .Statuses folder once. */
class StatusActivity : AppCompatActivity() {

    companion object {
        private const val PREFS = "status"
        private const val KEY_TREE = "tree_uri"
        private const val REQ_PICK_FOLDER = 201
        private const val STATUSES_DIR = ".Statuses"
        private const val NO_STATUS_MESSAGE =
            "Koi status nahi mila. Check karein ke sahi .Statuses folder select hua hai aur WhatsApp mein Media visibility ON hai."
    }

    private data class Child(val id: String, val name: String, val mime: String, val size: Long, val modified: Long)
    private data class Item(val uri: Uri, val name: String, val mime: String, val size: Long)

    private val items = mutableListOf<Item>()
    private lateinit var listAdapter: ArrayAdapter<String>
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "WhatsApp Statuses"
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        loadStatuses()
    }

    private fun buildUi() {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val hint = TextView(this).apply {
            text = "Pehli dafa WhatsApp ka .Statuses folder select karein. Path: Android > media > com.whatsapp > WhatsApp > Media > .Statuses"
            textSize = 13f
            setPadding(0, 0, 0, pad / 2)
        }
        status = TextView(this).apply {
            textSize = 14f
            setPadding(0, pad / 2, 0, pad / 2)
        }
        listAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf<String>())
        val listView = ListView(this).apply {
            adapter = listAdapter
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setOnItemClickListener { _, _, position, _ -> showItemMenu(items[position]) }
        }
        layout.addView(hint)
        layout.addView(button("Choose WhatsApp status folder") { pickFolder() })
        layout.addView(button("Save all to phone") { saveAll() })
        layout.addView(button("Refresh") { loadStatuses() })
        layout.addView(status)
        layout.addView(listView)
        setContentView(layout)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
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
            showList(emptyList(), "Abhi folder select nahi kiya. Upar 'Choose WhatsApp status folder' dabayein.")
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
                Item(DocumentsContract.buildDocumentUriUsingTree(tree, it.id), it.name, it.mime, it.size)
            }
            showList(
                found,
                if (found.isEmpty()) NO_STATUS_MESSAGE else "${found.size} statuses mile. Kisi par tap karein."
            )
        } catch (e: Exception) {
            showList(emptyList(), "Folder access nahi ho raha. 'Choose WhatsApp status folder' dabakar dobara select karein.")
        }
    }

    private fun showList(found: List<Item>, message: String) {
        items.clear()
        items.addAll(found)
        listAdapter.clear()
        listAdapter.addAll(found.map {
            "${it.name}\n${Formatter.formatShortFileSize(this, it.size)} • ${if (it.mime.startsWith("video/")) "Video" else "Photo"}"
        })
        listAdapter.notifyDataSetChanged()
        status.text = message
    }

    // ---------- Actions ----------

    private fun showItemMenu(item: Item) {
        AlertDialog.Builder(this)
            .setTitle(item.name)
            .setItems(arrayOf("Save to phone", "Open")) { _, which ->
                if (which == 0) saveItem(item) else openItem(item)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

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
        if (items.isEmpty()) {
            Toast.makeText(this, "Save karne ke liye koi status nahi hai.", Toast.LENGTH_SHORT).show()
            return
        }
        val snapshot = items.toList()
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
