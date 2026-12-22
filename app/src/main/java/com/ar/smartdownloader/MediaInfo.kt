package com.ar.smartdownloader

import android.app.Application
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject

/** What we show on the Home page after a link is checked. */
data class MediaInfo(
    val title: String,
    val channel: String,
    val durationSec: Long,
    val thumbnail: String?,
    val heights: List<Int>,            // available video heights, highest first
    val sizeByHeight: Map<Int, Long>,  // estimated bytes per height (only when the site tells us)
    val audioSize: Long
)

object InfoFetcher {

    fun fetch(app: Application, url: String): MediaInfo {
        val request = YoutubeDLRequest(url)
        request.addOption("--dump-single-json")
        request.addOption("--no-playlist")
        val response = Engine.withAutoUpdate(app, { }) {
            YoutubeDL.getInstance().execute(request)
        }
        return parse(response.out)
    }

    private fun JSONObject.str(key: String): String {
        val v = optString(key, "")
        return if (v == "null") "" else v
    }

    fun parse(json: String): MediaInfo {
        val o = JSONObject(json)

        var audioBest = 0L
        val videos = ArrayList<Triple<Int, Long, Boolean>>()   // height, size, has audio
        val formats = o.optJSONArray("formats")
        if (formats != null) {
            for (i in 0 until formats.length()) {
                val f = formats.optJSONObject(i) ?: continue
                val vcodec = f.str("vcodec")
                val acodec = f.str("acodec")
                val height = f.optInt("height", 0)
                val size = maxOf(f.optLong("filesize", 0L), f.optLong("filesize_approx", 0L))
                val hasVideo = height > 0 && vcodec != "none"
                val hasAudio = acodec.isNotEmpty() && acodec != "none"
                if (hasVideo) {
                    videos.add(Triple(height, size, hasAudio))
                } else if (hasAudio && height == 0) {
                    audioBest = maxOf(audioBest, size)
                }
            }
        }

        val sizes = HashMap<Int, Long>()
        for (v in videos) {
            if (v.second <= 0L) continue
            val estimate = v.second + (if (v.third) 0L else audioBest)
            val old = sizes[v.first] ?: 0L
            if (estimate > old) sizes[v.first] = estimate
        }

        val channel = o.str("uploader").ifEmpty { o.str("channel") }
        val thumb = o.str("thumbnail")

        return MediaInfo(
            title = o.str("title").ifEmpty { "Untitled" },
            channel = channel,
            durationSec = o.optDouble("duration", 0.0).toLong(),
            thumbnail = if (thumb.isEmpty()) null else thumb,
            heights = videos.map { it.first }.distinct().sortedDescending(),
            sizeByHeight = sizes,
            audioSize = audioBest
        )
    }
}
