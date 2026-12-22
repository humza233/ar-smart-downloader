package com.ar.smartdownloader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import android.widget.ImageView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Loads thumbnails (from the web, or from a video/image on the phone) without blocking the screen. */
object Thumbs {

    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val pool = Executors.newFixedThreadPool(3)

    fun loadUrl(url: String?, target: ImageView) {
        target.tag = url
        target.setImageDrawable(null)
        if (url.isNullOrEmpty()) return
        val hit = cache.get(url)
        if (hit != null) {
            target.setImageBitmap(hit)
            return
        }
        pool.execute {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                val bmp = conn.inputStream.use { BitmapFactory.decodeStream(it) }
                conn.disconnect()
                if (bmp != null) {
                    cache.put(url, bmp)
                    target.post { if (target.tag == url) target.setImageBitmap(bmp) }
                }
            } catch (e: Throwable) {
                // No picture is fine, the play icon stays visible
            }
        }
    }

    /** onDuration gets the length in milliseconds for videos and audio files. */
    fun loadMedia(
        ctx: Context,
        uri: Uri,
        mime: String,
        target: ImageView,
        onDuration: ((Long) -> Unit)? = null
    ) {
        val key = uri.toString()
        target.tag = key
        target.setImageDrawable(null)
        val hit = cache.get(key)
        if (hit != null && onDuration == null) {
            target.setImageBitmap(hit)
            return
        }
        val isVideo = mime.startsWith("video/")
        val isImage = mime.startsWith("image/")
        val isAudio = mime.startsWith("audio/")
        if (!isVideo && !isImage && !isAudio) return

        val app = ctx.applicationContext
        pool.execute {
            var bmp: Bitmap? = null
            var durationMs = -1L
            try {
                if (isImage) {
                    bmp = decodeImage(app, uri)
                } else {
                    val r = MediaMetadataRetriever()
                    try {
                        r.setDataSource(app, uri)
                        durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                            ?.toLongOrNull() ?: -1L
                        if (isVideo) {
                            bmp = r.getScaledFrameAtTime(
                                1_000_000L,
                                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                480,
                                360
                            )
                        }
                    } finally {
                        r.release()
                    }
                }
            } catch (e: Throwable) {
                // ignore, we simply show no picture
            }
            val finalBmp = bmp
            if (finalBmp != null) cache.put(key, finalBmp)
            target.post {
                if (finalBmp != null && target.tag == key) target.setImageBitmap(finalBmp)
                if (durationMs >= 0L) onDuration?.invoke(durationMs)
            }
        }
    }

    private fun decodeImage(ctx: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > 800 || bounds.outHeight / sample > 800) sample *= 2
        val opts = BitmapFactory.Options()
        opts.inSampleSize = sample
        return ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }
}
