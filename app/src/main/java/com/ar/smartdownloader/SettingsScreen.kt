package com.ar.smartdownloader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.SwitchCompat

class SettingsScreen(act: MainActivity) : Screen(act) {

    private val qualityNames = listOf(tr("Best available"), "1080p", "720p", "480p", "360p")
    private val qualityHeights = listOf(0, 1080, 720, 480, 360)

    // Segmented buttons are Light, Dark, System; the saved values are 1, 2, 0
    private val themeValues = listOf(1, 2, 0)

    private lateinit var qualityValue: TextView
    private lateinit var engineValue: TextView
    private lateinit var trialValue: TextView
    private lateinit var referralValue: TextView
    private lateinit var buyValue: TextView

    override fun build(): View {
        val (scroll, body) = ui.page()
        body.addView(ui.header(tr("Settings"), tr("Make the app yours.")))

        val trialCard = ui.card(4)
        val s = act.trialStatus
        trialValue = ui.tv(trialText(s), 14f, trialColor(s))
        trialCard.addView(ui.settingRow(tr("Free trial"), trialValue))

        val codeText = if (s.refCode.isNotEmpty()) s.refCode else "Tap to refresh"
        referralValue = ui.tv(codeText, 14f, p.link)
        val refRow = ui.settingRow(tr("Referral code"), referralValue)
        refRow.setOnClickListener { showReferralActions() }
        trialCard.addView(refRow)

        val restoreRow = ui.settingRow(tr("Restore referral code"), ui.tv(tr("New device"), 14f, p.muted))
        restoreRow.setOnClickListener { showRestoreDialog() }
        trialCard.addView(restoreRow)

        buyValue = ui.tv(if (s.isPro) tr("Activated") else tr("WhatsApp"), 14f, if (s.isPro) p.green else p.link)
        val buyRow = ui.settingRow(tr(TrialManager.BUY_PRICE_LABEL), buyValue)
        buyRow.setOnClickListener {
            if (act.trialStatus.isPro) {
                act.toast("Full Version is already active.")
            } else {
                TrialUi.openWhatsAppPurchase(act)
            }
        }
        trialCard.addView(buyRow)
        body.addView(trialCard)

        val appearance = ui.card()
        appearance.addView(ui.tv(tr("Appearance"), 15f, p.text, 1))
        val current = themeValues.indexOf(Prefs.themeMode(act)).coerceAtLeast(0)
        appearance.addView(ui.segmented(listOf(tr("Light"), tr("Dark"), tr("System")), current) { index ->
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

        val language = ui.card()
        language.addView(ui.tv("Language / زبان", 15f, p.text, 1))
        language.addView(ui.segmented(listOf("English", "اردو"), if (Lang.urdu) 1 else 0) { index ->
            if ((index == 1) != Lang.urdu) {
                Lang.set(act, index == 1)
                act.recreate()
            }
        })
        body.addView(language)

        val options = ui.card(4)

        qualityValue = ui.tv(qualityName(Prefs.defaultHeight(act)), 15f, p.link, 2)
        val qualityRow = ui.settingRow(tr("Default quality"), qualityValue)
        qualityRow.setOnClickListener { chooseQuality() }
        options.addView(qualityRow)

        val wifi = SwitchCompat(act)
        wifi.isChecked = Prefs.wifiOnly(act)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        wifi.trackTintList = ColorStateList(states, intArrayOf(p.green, p.tile))
        wifi.thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, Color.WHITE))
        wifi.setOnCheckedChangeListener { _, checked -> Prefs.setWifiOnly(act, checked) }
        options.addView(ui.settingRow(tr("Download on Wi-Fi only"), wifi))

        options.addView(ui.settingRow(tr("Save location"), ui.tv("Downloads/${Storage.FOLDER}", 14f, p.muted)))

        engineValue = ui.tv(tr("Tap to update"), 14f, p.muted)
        val engineRow = ui.settingRow(tr("Download engine"), engineValue)
        engineRow.setOnClickListener { updateEngine() }
        options.addView(engineRow)
        body.addView(options)

        val links = ui.card(4)
        links.addView(linkRow(tr("About")) { act.openSub(InfoScreens.about(act)) })
        links.addView(linkRow("Terms & Usage Policy") { act.openSub(InfoScreens.terms(act)) })
        links.addView(linkRow("Open-source licenses") { act.openSub(InfoScreens.licenses(act)) })
        body.addView(links)

        return scroll
    }

    override fun onShow() {
        if (!isBuilt) return
        val s = act.trialStatus
        trialValue.text = trialText(s)
        trialValue.setTextColor(trialColor(s))
        referralValue.text = if (s.refCode.isNotEmpty()) s.refCode else "Tap to refresh"
        buyValue.text = if (s.isPro) tr("Activated") else tr("WhatsApp")
        buyValue.setTextColor(if (s.isPro) p.green else p.link)
    }

    private fun trialText(s: TrialStatus): String = when {
        s.isPro -> "Full Version (Pro)"
        s.isActive -> "${s.daysLeft} days left"
        else -> "Expired (Locked)"
    }

    private fun trialColor(s: TrialStatus): Int = when {
        s.isPro || s.isActive -> p.green
        else -> p.muted
    }

    private fun showReferralActions() {
        val code = act.trialStatus.refCode
        if (code.isEmpty()) {
            act.toast("Refreshing trial status...")
            act.verifyTrialStatus()
            return
        }

        AlertDialog.Builder(act)
            .setTitle("Referral Code: $code")
            .setMessage("Save your referral code to restore access on a new phone (one device per code).")
            .setPositiveButton("Copy") { _, _ ->
                val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Referral Code", code))
                act.toast("Copied: $code")
            }
            .setNeutralButton("Share") { _, _ ->
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(
                        Intent.EXTRA_TEXT,
                        "Install AR Smart Downloader and use my referral code: $code"
                    )
                }
                act.startActivity(Intent.createChooser(send, "Share Referral Code"))
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showRestoreDialog() {
        val input = EditText(act).apply {
            hint = "Enter your referral code"
            isSingleLine = true
        }
        AlertDialog.Builder(act)
            .setTitle("Restore Referral Code")
            .setMessage("Each referral code is allowed on one device only.")
            .setView(input)
            .setPositiveButton("Restore") { _, _ ->
                val code = input.text.toString().trim()
                if (code.isEmpty()) {
                    act.toast("Please enter a referral code.")
                    return@setPositiveButton
                }
                TrialManager.restoreReferral(act, code) { ok, msg, status ->
                    act.runOnUiThread {
                        act.toast(msg)
                        if (ok && status != null) act.onTrialStatusUpdated(status)
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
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
            .setTitle(tr("Default quality"))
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
        engineValue.text = tr("Updating...")
        Thread {
            val message = try {
                Engine.updateEngine(act.application)
                tr("Up to date")
            } catch (e: Throwable) {
                tr("Update failed")
            }
            act.runOnUiThread { engineValue.text = message }
        }.start()
    }
}
