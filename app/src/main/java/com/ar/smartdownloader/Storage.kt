package com.ar.smartdownloader

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File

/** Saving to and listing the public Downloads/ARSmartDownloader folder. */
object Storage {

    const val FOLDER = "ARSmartDownloader"

    class Item(val uri: Uri, val name: String, val size: Long, val mime: String)

    fun mimeFor(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    private fun relPath(sub: String?): String =
        Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER + (if (sub.isNullOrEmpty()) "" else "/$sub")

    private fun create(ctx: Context, name: String, mime: String, sub: String?): Uri {
        val values = ContentValues()
        values.put(MediaStore.Downloads.DISPLAY_NAME, name)
        values.put(MediaStore.Downloads.MIME_TYPE, mime)
        values.put(MediaStore.Downloads.RELATIVE_PATH, relPath(sub))
        return ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not create the file in Downloads")
    }

    fun saveFile(ctx: Context, file: File, sub: String? = null): Pair<Uri, String> {
        val mime = mimeFor(file.name)
        val uri = create(ctx, file.name, mime, sub)
        ctx.contentResolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { input -> input.copyTo(out) }
        }
        return Pair(uri, mime)
    }

    fun copyUri(ctx: Context, source: Uri, name: String, mime: String, sub: String?): Uri {
        val uri = create(ctx, name, mime, sub)
        ctx.contentResolver.openOutputStream(uri)?.use { out ->
            ctx.contentResolver.openInputStream(source)?.use { input -> input.copyTo(out) }
        }
        return uri
    }

    /** Everything this install saved in Downloads/ARSmartDownloader (newest first). */
    fun list(ctx: Context): List<Item> {
        val result = ArrayList<Item>()
        val projection = arrayOf(
            MediaStore.Downloads._ID,
            MediaStore.Downloads.DISPLAY_NAME,
            MediaStore.Downloads.SIZE,
            MediaStore.Downloads.MIME_TYPE
        )
        val selection = MediaStore.Downloads.RELATIVE_PATH + " LIKE ?"
        val args = arrayOf(Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER + "%")
        val cursor = ctx.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            args,
            MediaStore.Downloads.DATE_ADDED + " DESC"
        ) ?: return result
        cursor.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Downloads._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.Downloads.SIZE)
            val mimeCol = c.getColumnIndexOrThrow(MediaStore.Downloads.MIME_TYPE)
            while (c.moveToNext()) {
                val uri = android.content.ContentUris.withAppendedId(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    c.getLong(idCol)
                )
                result.add(
                    Item(
                        uri,
                        c.getString(nameCol) ?: "file",
                        c.getLong(sizeCol),
                        c.getString(mimeCol) ?: "application/octet-stream"
                    )
                )
            }
        }
        return result.sortedByDescending { it.uri.lastPathSegment?.toLongOrNull() ?: 0L }
    }

    /** File names already saved in Downloads/ARSmartDownloader/<sub>. */
    fun namesIn(ctx: Context, sub: String): Set<String> {
        val names = HashSet<String>()
        ctx.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Downloads.DISPLAY_NAME),
            MediaStore.Downloads.RELATIVE_PATH + " LIKE ?",
            arrayOf(relPath(sub) + "%"),
            null
        )?.use { c ->
            while (c.moveToNext()) c.getString(0)?.let { names.add(it) }
        }
        return names
    }

    fun exists(ctx: Context, uri: Uri): Boolean {
        return try {
            ctx.contentResolver.query(uri, arrayOf(MediaStore.Downloads._ID), null, null, null)
                ?.use { it.count > 0 } ?: false
        } catch (e: Throwable) {
            false
        }
    }

    /** false if the file belongs to an earlier install and cannot be deleted from here. */
    fun delete(ctx: Context, uri: Uri): Boolean {
        return try {
            ctx.contentResolver.delete(uri, null, null) > 0
        } catch (e: SecurityException) {
            false
        }
    }
}
