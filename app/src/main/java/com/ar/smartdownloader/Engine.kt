package com.ar.smartdownloader

import android.app.Application
import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL

/** Starts and updates yt-dlp and FFmpeg in one place (used by the screens and the service). */
object Engine {

    private const val PREFS = "engine"
    private const val KEY_LAST_UPDATE = "last_update"
    private const val RECENT_MS = 10L * 60 * 1000       // do not update again within 10 minutes

    @Volatile
    var ready = false

    /** true if the update at start-up did not work (for example no internet). */
    @Volatile
    var lastUpdateFailed = false

    /** Starts the engine and always updates it first, every time the app is opened. */
    @Synchronized
    fun init(app: Application, onStatus: (String) -> Unit = {}) {
        if (ready) return
        onStatus(tr("Starting the download engine..."))
        YoutubeDL.getInstance().init(app)
        FFmpeg.getInstance().init(app)
        onStatus(tr("Updating the download engine..."))
        try {
            updateEngine(app)
            lastUpdateFailed = false
        } catch (e: Throwable) {
            lastUpdateFailed = true   // carry on with the engine that is already installed
        }
        ready = true
    }

    @Synchronized
    fun updateEngine(app: Application): Any? {
        val result = YoutubeDL.getInstance().updateYoutubeDL(app)
        prefs(app).edit().putLong(KEY_LAST_UPDATE, System.currentTimeMillis()).apply()
        return result
    }

    /**
     * On any error, update the engine once and try again.
     * No retry happens if canRetry returns false (for example when the user paused).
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
                onStatus("Something went wrong. Updating the engine and trying again...")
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
