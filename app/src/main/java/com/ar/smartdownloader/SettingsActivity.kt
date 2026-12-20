package com.ar.smartdownloader

import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

/** Theme (Light / Dark / System), engine update and app info. */
class SettingsActivity : AppCompatActivity() {

    private lateinit var p: Palette
    private lateinit var engineStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.applyTheme(this)
        super.onCreate(savedInstanceState)
        p = Palette(this)
        setContentView(Ui.frame(this, Ui.TAB_SETTINGS, buildScreen()))
    }

    private fun dp(value: Int): Int = Ui.dp(this, value)

    private fun addTo(parent: LinearLayout, view: View, topDp: Int) {
        parent.addView(view, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(topDp) })
    }

    private fun buildScreen(): View {
        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        screen.addView(Ui.header(this, p, "Settings", "Theme, engine and app info."))

        // Theme card: Light / Dark / System
        val themeCard = Ui.card(this, p)
        themeCard.addView(sectionTitle("Appearance"))
        val options = listOf("System", "Light", "Dark")
        val current = Ui.savedTheme(this)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        options.forEachIndexed { index, name ->
            row.addView(
                Ui.chip(this, p, name, index == current) { Ui.saveTheme(this, index) },
                LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(8) }
            )
        }
        addTo(themeCard, row, 12)
        addTo(screen, themeCard, 0)

        // Engine card
        val engineCard = Ui.card(this, p)
        engineCard.addView(sectionTitle("Download engine"))
        engineCard.addView(Ui.label(this, p, "yt-dlp and FFmpeg update themselves every 12 hours. You can also update them now.").apply {
            setPadding(0, dp(6), 0, 0)
        })
        addTo(engineCard, Ui.outlineButton(this, p, "Update engine") { onUpdateEngine() }, 12)
        engineStatus = TextView(this).apply {
            textSize = 13f
            setTextColor(p.subText)
            setPadding(0, dp(8), 0, 0)
        }
        engineCard.addView(engineStatus)
        addTo(screen, engineCard, 16)

        // About card
        val aboutCard = Ui.card(this, p)
        aboutCard.addView(sectionTitle("AR Smart Downloader"))
        aboutCard.addView(Ui.label(this, p, "Version: ${MainActivity.APP_VERSION}").apply {
            setPadding(0, dp(6), 0, 0)
        })
        addTo(screen, aboutCard, 16)

        return ScrollView(this).apply { addView(screen) }
    }

    private fun sectionTitle(value: String): TextView = TextView(this).apply {
        text = value
        textSize = 16f
        setTextColor(p.text)
        setTypeface(null, Typeface.BOLD)
    }

    private fun onUpdateEngine() {
        if (!Engine.ready) {
            engineStatus.text = "The engine is still starting. Try again in a moment."
            return
        }
        engineStatus.text = "Updating the engine..."
        Thread {
            val result = try {
                "Engine update finished: ${Engine.updateEngine(application)}"
            } catch (e: Throwable) {
                "Update failed: ${e.message}"
            }
            runOnUiThread { engineStatus.text = result }
        }.start()
    }
}
