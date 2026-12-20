package com.ar.smartdownloader

import android.content.ContentUris
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import android.content.ActivityNotFoundException
import android.content.Intent

private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

/** Statuses you saved to the phone: Images / Videos grid with Open and Delete. */
class LibraryActivity : AppCompatActivity() {

    private data class Item(val uri: Uri, val name: String, val mime: String, val size: Long) {
        val isVideo: Boolean get() = mime.startsWith("video/")
    }

    private val allItems = mutableListOf<Item>()
    private var showVideos = false

    private lateinit var p: Palette
    private lateinit var segmentHolder: LinearLayout
    private lateinit var gridHolder: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.applyTheme(this)
        super.onCreate(savedInstanceState)
        p = Palette(this)
        setContentView(Ui.frame(this, Ui.TAB_LIBRARY, buildScreen()))
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun dp(value: Int): Int = Ui.dp(this, value)

    private fun buildScreen(): View {
        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        screen.addView(Ui.header(this, p, "Library", "Statuses you saved to your phone."))

        segmentHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        screen.addView(segmentHolder, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })

        gridHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        screen.addView(gridHolder, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })

        return ScrollView(this).apply { addView(screen) }
    }

    private fun refresh() {
        allItems.clear()
        contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(
                MediaStore.Downloads._ID,
                MediaStore.Downloads.DISPLAY_NAME,
                MediaStore.Downloads.MIME_TYPE,
                MediaStore.Downloads.SIZE
            ),
            "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
            arrayOf(Ui.statusRelPath() + "%"),
            "${MediaStore.Downloads.DATE_ADDED} DESC"
        )?.use { c ->
            while (c.moveToNext()) {
                allItems.add(
                    Item(
                        ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0)),
                        c.getString(1) ?: "file",
                        c.getString(2) ?: "*/*",
                        c.getLong(3)
                    )
                )
            }
        }
        renderAll()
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
        val visible = allItems.filter { it.isVideo == showVideos }
        if (visible.isEmpty()) {
            gridHolder.addView(TextView(this).apply {
                text = if (allItems.isEmpty()) {
                    "Nothing saved yet. Save statuses from the WhatsApp Status tab."
                } else {
                    if (showVideos) "No saved videos." else "No saved photos."
                }
                textSize = 14f
                setTextColor(p.subText)
                setPadding(0, dp(16), 0, 0)
            })
            return
        }

        val cells = visible.map { item ->
            Ui.mediaCell(
                this, p, item.uri, item.isVideo,
                Formatter.formatShortFileSize(this, item.size),
                listOf(
                    "Open" to { _: Button -> openItem(item) },
                    "Delete" to { _: Button -> confirmDelete(item) }
                ),
                onThumbClick = { openItem(item) }
            )
        }
        gridHolder.addView(Ui.twoColumns(this, cells))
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

    private fun confirmDelete(item: Item) {
        AlertDialog.Builder(this)
            .setTitle("Delete this file?")
            .setMessage(item.name)
            .setPositiveButton("Delete") { _, _ -> deleteItem(item) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun deleteItem(item: Item) {
        try {
            val count = contentResolver.delete(item.uri, null, null)
            val message = if (count > 0) "File deleted." else "Could not delete the file."
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        } catch (e: SecurityException) {
            Toast.makeText(this, "This file cannot be deleted from the app.", Toast.LENGTH_LONG).show()
        }
        refresh()
    }
}
