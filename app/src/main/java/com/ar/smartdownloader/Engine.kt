package com.ar.smartdownloader

import android.app.Application
import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL

/** yt-dlp aur FFmpeg ko ek hi jagah se start aur update karne ke liye (activity aur service dono use karte hain). */
object Engine {

    private const val PREFS = "engine"
    private const val KEY_LAST_UPDATE = "last_update"
    private const val STALE_MS = 12L * 60 * 60 * 1000   // 12 ghante se purana to pehle hi update
    private const val RECENT_MS = 10L * 60 * 1000       // 10 minute ke andar update hua ho to dobara nahi

    @Volatile
    var ready = false

    /** Engine start karta hai aur zaroorat ho to pehle hi update kar leta hai. */
    @Synchronized
    fun init(app: Application, onStatus: (String) -> Unit = {}) {
        if (ready) return
        YoutubeDL.getInstance().init(app)
        FFmpeg.getInstance().init(app)
        updateIfStale(app, onStatus)
        ready = true
    }

    @Synchronized
    fun updateEngine(app: Application): Any? {
        val result = YoutubeDL.getInstance().updateYoutubeDL(app)
        prefs(app).edit().putLong(KEY_LAST_UPDATE, System.currentTimeMillis()).apply()
        return result
    }

    private fun updateIfStale(app: Application, onStatus: (String) -> Unit) {
        val last = prefs(app).getLong(KEY_LAST_UPDATE, 0L)
        if (System.currentTimeMillis() - last > STALE_MS) {
            onStatus("Engine update check ho raha hai...")
            try {
                updateEngine(app)
            } catch (e: Throwable) {
                // Internet na ho to purane engine se hi aage chalo
            }
        }
    }

    /**
     * Koi bhi error aaye to ek baar engine update karke dobara koshish karo.
     * canRetry false ho (jaise user ne cancel kiya ho) to dobara koshish nahi hoti.
     */
    fun <T> withAutoUpdate(
        app: Application,
        onStatus: (String) -> Unit,
        canRetry: () -> Boolean = { true },
        block: () -> T
    ): T {
        return try {
            block()
        } catch (e: Throwable) {
            val last = prefs(app).getLong(KEY_LAST_UPDATE, 0L)
            if (canRetry() && System.currentTimeMillis() - last > RECENT_MS) {
                onStatus("Masla aaya, engine update karke dobara koshish ho rahi hai...")
                updateEngine(app)
                block()
            } else {
                throw e
            }
        }
    }

    private fun prefs(app: Application) =
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
