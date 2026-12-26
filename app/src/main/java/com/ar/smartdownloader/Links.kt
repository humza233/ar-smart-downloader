package com.ar.smartdownloader

import java.io.File

/** Checks links and decides which files yt-dlp produced are the finished downloads. */
object Links {

    private const val MAX_LENGTH = 2048
    private val HTTP_LINK = Regex("""^https?://[^\s<>"']+$""", RegexOption.IGNORE_CASE)

    /** Only real web addresses. Blocks file://, app links and text that could be read as yt-dlp options. */
    fun isValid(url: String): Boolean =
        url.length in 11..MAX_LENGTH && HTTP_LINK.matches(url)

    // Files that are never the finished video or audio
    private val SIDE_EXTENSIONS = setOf(
        "part", "ytdl", "temp", "tmp", "json", "txt", "description", "vtt", "srt", "ass", "lrc",
        "xml", "html", "htm", "url", "nfo", "db", "sqlite", "log"
    )

    // yt-dlp names downloaded parts "name.f137.mp4" before merging them
    private val FORMAT_FRAGMENT = Regex("""\.f\d+\.[A-Za-z0-9]+$""")

    /** A non-empty file that is not a leftover. Any media type is accepted (video, audio, image...). */
    fun isFinishedMedia(file: File): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        val name = file.name
        if (name.startsWith(".")) return false
        if (FORMAT_FRAGMENT.containsMatchIn(name)) return false
        return file.extension.lowercase() !in SIDE_EXTENSIONS
    }
}
