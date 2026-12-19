package com.ar.smartdownloader

import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** Is app se download hui files ki list: dabane par khulti hain, der tak dabane par delete hoti hain. */
class DownloadsActivity : AppCompatActivity() {

    private data class Item(val uri: Uri, val name: String, val size: Long, val mime: String)

    private val items = mutableListOf<Item>()
    private lateinit var listAdapter: ArrayAdapter<String>
    private lateinit var emptyText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Meri downloads"

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        val hint = TextView(this).apply {
            text = "Kholne ke liye dabayein, delete karne ke liye der tak dabayein."
            textSize = 13f
            setPadding(0, 0, 0, 16)
        }

        listAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf<String>())

        val listView = ListView(this).apply {
            adapter = listAdapter
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            setOnItemClickListener { _, _, position, _ -> openItem(items[position]) }
            setOnItemLongClickListener { _, _, position, _ ->
                confirmDelete(items[position])
                true
            }
        }

        emptyText = TextView(this).apply {
            text = "Abhi koi download nahi."
            textSize = 16f
            visibility = View.GONE
        }

        layout.addView(hint)
        layout.addView(emptyText)
        layout.addView(listView)
        setContentView(layout)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        items.clear()

        val projection = arrayOf(
            MediaStore.Downloads._ID,
            MediaStore.Downloads.DISPLAY_NAME,
            MediaStore.Downloads.SIZE,
            MediaStore.Downloads.MIME_TYPE
        )
        val selection = "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
        val args = arrayOf(Environment.DIRECTORY_DOWNLOADS + "/ARSmartDownloader%")

        contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            args,
            "${MediaStore.Downloads.DATE_ADDED} DESC"
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Downloads._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.Downloads.SIZE)
            val mimeCol = c.getColumnIndexOrThrow(MediaStore.Downloads.MIME_TYPE)
            while (c.moveToNext()) {
                val uri = ContentUris.withAppendedId(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    c.getLong(idCol)
                )
                items.add(
                    Item(
                        uri,
                        c.getString(nameCol) ?: "file",
                        c.getLong(sizeCol),
                        c.getString(mimeCol) ?: "*/*"
                    )
                )
            }
        }

        listAdapter.clear()
        listAdapter.addAll(
            items.map { "${it.name}\n${Formatter.formatShortFileSize(this, it.size)}" }
        )
        listAdapter.notifyDataSetChanged()
        emptyText.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun openItem(item: Item) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(item.uri, item.mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "Is file ko kholne wali koi app nahi mili.", Toast.LENGTH_LONG).show()
        }
    }

    private fun confirmDelete(item: Item) {
        AlertDialog.Builder(this)
            .setTitle("Delete karein?")
            .setMessage(item.name)
            .setPositiveButton("Delete") { _, _ -> deleteItem(item) }
            .setNegativeButton("Nahi", null)
            .show()
    }

    private fun deleteItem(item: Item) {
        try {
            val count = contentResolver.delete(item.uri, null, null)
            val message = if (count > 0) "Delete ho gayi." else "Delete nahi ho saki."
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        } catch (e: SecurityException) {
            Toast.makeText(
                this,
                "Ye file kisi purani install ne banayi thi. Files app se delete karein.",
                Toast.LENGTH_LONG
            ).show()
        }
        refresh()
    }
}
