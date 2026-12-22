package com.ar.smartdownloader

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.SwitchCompat

class SettingsScreen(act: MainActivity) : Screen(act) {

    private val qualityNames = listOf("Best available", "1080p", "720p", "480p", "360p")
    private val qualityHeights = listOf(0, 1080, 720, 480, 360)

    // Segmented buttons are Light, Dark, System; the saved values are 1, 2, 0
    private val themeValues = listOf(1, 2, 0)

    private lateinit var qualityValue: TextView
    private lateinit var engineValue: TextView

    override fun build(): View {
        val (scroll, body) = ui.page()
        body.addView(ui.header("Settings", "Make the app yours."))

        // Appearance
        val appearance = ui.card()
        appearance.addView(ui.tv("Appearance", 15f, p.text, 1))
        val current = themeValues.indexOf(Prefs.themeMode(act)).coerceAtLeast(0)
        appearance.addView(ui.segmented(listOf("Light", "Dark", "System"), current) { index ->
            val mode = themeValues[index]
            if (mode != Prefs.themeMode(act)) {
                Prefs.setThemeMode(act, mode)
                AppCompatDelegate.setDefaultNightMode(
                    when (mode) {
                        1 -> AppCompatDelegate.MODE_NIGHT_NO
                        2 -> AppCompatDelegate.MODE_NIGHT_YES
                        else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                    }
                )
            }
        })
        body.addView(appearance)

        // Download options
        val options = ui.card(4)

        qualityValue = ui.tv(qualityName(Prefs.defaultHeight(act)), 15f, p.link, 2)
        val qualityRow = ui.settingRow("Default quality", qualityValue)
        qualityRow.setOnClickListener { chooseQuality() }
        options.addView(qualityRow)

        val wifi = SwitchCompat(act)
        wifi.isChecked = Prefs.wifiOnly(act)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        wifi.trackTintList = ColorStateList(states, intArrayOf(p.green, p.tile))
        wifi.thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, Color.WHITE))
        wifi.setOnCheckedChangeListener { _, checked -> Prefs.setWifiOnly(act, checked) }
        options.addView(ui.settingRow("Download on Wi-Fi only", wifi))

        options.addView(ui.settingRow("Save location", ui.tv("Downloads/${Storage.FOLDER}", 14f, p.muted)))

        engineValue = ui.tv("Tap to update", 14f, p.muted)
        val engineRow = ui.settingRow("Download engine", engineValue)
        engineRow.setOnClickListener { updateEngine() }
        options.addView(engineRow)
        body.addView(options)

        // About, Terms, Licenses
        val links = ui.card(4)
        links.addView(linkRow("About") { act.openSub(InfoScreens.about(act)) })
        links.addView(linkRow("Terms & Usage Policy") { act.openSub(InfoScreens.terms(act)) })
        links.addView(linkRow("Open-source licenses") { act.openSub(InfoScreens.licenses(act)) })
        body.addView(links)

        return scroll
    }

    private fun linkRow(label: String, onClick: () -> Unit): View {
        val row = ui.settingRow(label, ui.icon(R.drawable.ic_chevron_right, 20, p.muted))
        row.setOnClickListener { onClick() }
        return row
    }

    private fun qualityName(height: Int): String {
        val i = qualityHeights.indexOf(height)
        return if (i >= 0) qualityNames[i] else qualityNames[0]
    }

    private fun chooseQuality() {
        AlertDialog.Builder(act)
            .setTitle("Default quality")
            .setItems(qualityNames.toTypedArray()) { _, which ->
                Prefs.setDefaultHeight(act, qualityHeights[which])
                qualityValue.text = qualityNames[which]
            }
            .show()
    }

    private fun updateEngine() {
        if (!Engine.ready) {
            act.toast("The engine is still starting. Try again in a moment.")
            return
        }
        engineValue.text = "Updating..."
        Thread {
            val message = try {
                Engine.updateEngine(act.application)
                "Up to date"
            } catch (e: Throwable) {
                "Update failed"
            }
            act.runOnUiThread { engineValue.text = message }
        }.start()
    }
}
