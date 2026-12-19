package com.ar.smartdownloader

import android.app.Application
import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL

/** Starts and updates yt-dlp and FFmpeg in one place (used by both the activity and the service). */
object Engine {

    private const val PREFS = "engine"
    private const val KEY_LAST_UPDATE = "last_update"
    private const val STALE_MS = 12L * 60 * 60 * 1000   // update up front if older than 12 hours
    private const val RECENT_MS = 10L * 60 * 1000       // do not update again within 10 minutes

    @Volatile
    var ready = false

    /** Starts the engine and updates it first if it is stale. */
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
            onStatus("Checking for engine update...")
            try {
                updateEngine(app)
            } catch (e: Throwable) {
                // No internet? Carry on with the current engine.
            }
        }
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
