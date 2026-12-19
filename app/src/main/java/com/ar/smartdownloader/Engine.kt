package com.ar.smartdownloader

import android.app.Application
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL

/** yt-dlp aur FFmpeg ko ek hi jagah se start karne ke liye (activity aur service dono use karte hain). */
object Engine {

    @Volatile
    var ready = false

    @Synchronized
    fun init(app: Application) {
        if (ready) return
        YoutubeDL.getInstance().init(app)
        FFmpeg.getInstance().init(app)
        ready = true
    }

    /** Agar engine purana ho to khud update karke ek baar dobara koshish karo. */
    fun <T> withAutoUpdate(app: Application, onStatus: (String) -> Unit, block: () -> T): T {
        return try {
            block()
        } catch (e: Throwable) {
            val msg = e.message ?: ""
            if (msg.contains("yt-dlp -U") || msg.contains("No video formats")) {
                onStatus("Engine purana lag raha hai, update karke dobara koshish ho rahi hai...")
                YoutubeDL.getInstance().updateYoutubeDL(app)
                block()
            } else {
                throw e
            }
        }
    }
}
