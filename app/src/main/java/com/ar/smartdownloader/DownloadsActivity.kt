package com.ar.smartdownloader

import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.text.TextUtils
import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

/** Videos and audio downloaded from links: tap Open, or Delete to remove. */
class DownloadsActivity : AppCompatActivity() {

    private data class Item(val uri: Uri, val name: String, val size: Long, val mime: String)

    private lateinit var p: Palette
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.applyTheme(this)
        super.onCreate(savedInstanceState)
        p = Palette(this)

        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        screen.addView(Ui.header(this, p, "Downloads", "Videos and audio you downloaded."))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        screen.addView(list, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })

        setContentView(Ui.frame(this, Ui.TAB_DOWNLOADS, ScrollView(this).apply { addView(screen) }))
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun dp(value: Int): Int = Ui.dp(this, value)

    private fun refresh() {
        val items = mutableListOf<Item>()
        contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(
                MediaStore.Downloads._ID,
                MediaStore.Downloads.DISPLAY_NAME,
                MediaStore.Downloads.SIZE,
                MediaStore.Downloads.MIME_TYPE
            ),
            // Only link downloads: the Statuses sub-folder belongs to the Library tab
            "${MediaStore.Downloads.RELATIVE_PATH} LIKE ? AND ${MediaStore.Downloads.RELATIVE_PATH} NOT LIKE ?",
            arrayOf(Ui.downloadsRelPath() + "%", Ui.statusRelPath() + "%"),
            "${MediaStore.Downloads.DATE_ADDED} DESC"
        )?.use { c ->
            while (c.moveToNext()) {
                items.add(
                    Item(
                        ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0)),
                        c.getString(1) ?: "file",
                        c.getLong(2),
                        c.getString(3) ?: "*/*"
                    )
                )
            }
        }

        list.removeAllViews()
        if (items.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "No downloads yet."
                textSize = 14f
                setTextColor(p.subText)
            })
            return
        }
        items.forEach { item ->
            list.addView(
                buildCard(item),
                LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(12) }
            )
        }
    }

    private fun buildCard(item: Item): View {
        val card = Ui.card(this, p)
        card.addView(TextView(this).apply {
            text = item.name
            textSize = 15f
            setTextColor(p.text)
            setTypeface(null, Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        val kind = if (item.mime.startsWith("audio/")) "Audio" else "Video"
        card.addView(TextView(this).apply {
            text = "$kind  •  ${Formatter.formatShortFileSize(this@DownloadsActivity, item.size)}"
            textSize = 12f
            setTextColor(p.subText)
            setPadding(0, dp(4), 0, 0)
        })

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }
        actions.addView(
            Ui.outlineButton(this, p, "Open") { openItem(item) },
            LinearLayout.LayoutParams(0, WRAP, 1f)
        )
        actions.addView(
            Ui.outlineButton(this, p, "Delete") { confirmDelete(item) },
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(8) }
        )
        card.addView(actions)
        return card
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
            Toast.makeText(
                this,
                "This file was created by an earlier install. Delete it from the Files app.",
                Toast.LENGTH_LONG
            ).show()
        }
        refresh()
    }
}
