package com.ar.smartdownloader

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout

/** About, Terms & Usage Policy and Open-source licenses. */
object InfoScreens {

    private fun backRow(act: MainActivity): View {
        val ui = act.ui
        val p = act.palette
        val row = ui.hbox(4)
        row.minimumHeight = ui.dp(44)
        row.addView(ui.icon(R.drawable.ic_chevron_left, 20, p.link))
        row.addView(ui.tv(tr("Settings"), 15f, p.link, 2))
        row.setOnClickListener { act.closeSub() }
        return row
    }

    private fun linkRow(act: MainActivity, label: String, onClick: () -> Unit): View {
        val row = act.ui.settingRow(label, act.ui.icon(R.drawable.ic_chevron_right, 20, act.palette.muted))
        row.setOnClickListener { onClick() }
        return row
    }

    fun about(act: MainActivity): View {
        val ui = act.ui
        val p = act.palette
        val (scroll, body) = ui.page()
        body.addView(backRow(act), ui.lp(Ui.WRAP, Ui.WRAP))
        body.addView(ui.header(tr("About"), "AR Smart Downloader"))

        val card = ui.card(8)
        card.gravity = Gravity.CENTER_HORIZONTAL
        card.setPadding(ui.dp(14), ui.dp(24), ui.dp(14), ui.dp(24))
        val logo = ui.logo(84)
        card.addView(logo, LinearLayout.LayoutParams(ui.dp(84), ui.dp(84)))
        val name = ui.tv("AR Smart Downloader", 18f, p.text, 2)
        name.gravity = Gravity.CENTER
        card.addView(name)
        val versionName = try {
            act.packageManager.getPackageInfo(act.packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }
        val version = ui.tv("Version $versionName", 13f, p.muted)
        version.gravity = Gravity.CENTER
        card.addView(version)
        val about = ui.tv("Save videos you have the right to download and watch them offline.", 14f, p.muted)
        about.gravity = Gravity.CENTER
        card.addView(about)

        val credits = ui.vbox(2)
        credits.setPadding(0, ui.dp(12), 0, 0)
        for (line in listOf(
            "Developed by AR Soft Lab",
            "Made by ASIF RAZA",
            "© 2026 AR Soft Lab. All rights reserved."
        )) {
            val t = ui.tv(line, 13f, p.text, 1)
            t.gravity = Gravity.CENTER
            credits.addView(t, ui.lp(Ui.MATCH, Ui.WRAP))
        }
        card.addView(credits, ui.lp(Ui.MATCH, Ui.WRAP))
        body.addView(card)

        val links = ui.card(4)
        links.addView(linkRow(act, "Terms & Usage Policy") { act.openSub(terms(act)) })
        links.addView(linkRow(act, "Open-source licenses") { act.openSub(licenses(act)) })
        body.addView(links)
        return scroll
    }

    fun terms(act: MainActivity): View {
        val ui = act.ui
        val p = act.palette
        val (scroll, body) = ui.page()
        body.addView(backRow(act), ui.lp(Ui.WRAP, Ui.WRAP))
        body.addView(ui.header("Terms & Usage Policy", "Last updated: December 2026"))

        val sections = listOf(
            "1. Download only what you may" to
                "Save videos you own, that are public domain, or that you have permission to download.",
            "2. Respect copyright" to
                "Follow copyright laws and each website's terms. This app gives you no rights to any content.",
            "3. Personal use only" to
                "Downloads are for offline viewing. Do not redistribute, sell or re-upload them.",
            "4. No bypassing protection" to
                "Do not use the app to get around DRM, paywalls or other access controls.",
            "5. Privacy and liability" to
                "AR Smart Downloader does not collect your personal data. The links you enter and the files you save stay on your phone. " +
                "The app contacts the websites you ask it to download from, and GitHub to update its download engine. " +
                "The app is provided as it is, without any warranty. You are responsible for how you use it and for following the laws of your country."
        )
        val card = ui.card(14)
        for (i in sections.indices) {
            val block = ui.vbox(4)
            block.addView(ui.tv(sections[i].first, 15f, p.text, 1))
            block.addView(ui.tv(sections[i].second, 13f, p.muted))
            card.addView(block)
            if (i < sections.size - 1) {
                val line = View(act)
                line.setBackgroundColor(p.chipBorder)
                card.addView(line, ui.lp(Ui.MATCH, 1))
            }
        }
        body.addView(card)
        return scroll
    }

    fun licenses(act: MainActivity): View {
        val ui = act.ui
        val p = act.palette
        val (scroll, body) = ui.page()
        body.addView(backRow(act), ui.lp(Ui.WRAP, Ui.WRAP))
        body.addView(ui.header("Open-source licenses", "AR Smart Downloader is built with these tools, each used under its own license."))

        class Lib(val name: String, val license: String, val what: String, val url: String)

        val libs = listOf(
            Lib("yt-dlp", "Unlicense", "Finds and fetches media from supported sites.", "https://github.com/yt-dlp/yt-dlp"),
            Lib("FFmpeg", "LGPL 2.1+", "Converts and merges audio and video. Some builds use GPL.", "https://ffmpeg.org/legal.html"),
            Lib("youtubedl-android", "GPL-3.0", "Runs yt-dlp and FFmpeg inside an Android app.", "https://github.com/JunkFood02/youtubedl-android"),
            Lib("AndroidX and Kotlin", "Apache 2.0", "The Android building blocks and language the app is written in.", "https://developer.android.com/jetpack/androidx")
        )
        for (lib in libs) {
            val card = ui.card(0)
            val row = ui.hbox(12)
            val col = ui.vbox(6)
            val top = ui.hbox(8)
            top.addView(ui.tv(lib.name, 15f, p.text, 2))
            val pill = ui.tv(lib.license, 12f, p.green, 2)
            pill.setPadding(ui.dp(10), ui.dp(2), ui.dp(10), ui.dp(2))
            pill.background = ui.shape(Color.TRANSPARENT, 12, p.chipBorder, 1)
            top.addView(pill)
            col.addView(top)
            col.addView(ui.tv(lib.what, 13f, p.muted))
            row.addView(col, ui.lp(0, Ui.WRAP, weight = 1f))
            row.addView(ui.icon(R.drawable.ic_chevron_right, 20, p.muted))
            card.addView(row)
            card.setOnClickListener { act.openUrl(lib.url) }
            body.addView(card)
        }
        return scroll
    }
}
