package com.ar.smartdownloader

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

object TrialUi {

    fun openWhatsAppPurchase(activity: MainActivity) {
        val phone = TrialManager.BUY_WHATSAPP
        val msg = Uri.encode("Hello, I want to buy AR Smart Downloader Full Version (250/- Only Once). My referral code: ${activity.trialStatus.refCode}")
        val url = "https://wa.me/92${phone.removePrefix("0")}?text=$msg"
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Throwable) {
            activity.openUrl(url)
        }
    }

    fun showFirstLaunchReferralDialog(activity: MainActivity) {
        if (!TrialManager.shouldShowFirstLaunchPopup(activity)) return

        val ui = activity.ui
        val p = activity.palette
        val pad = ui.dp(18)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = ui.shape(p.cardBg, 18)
            setPadding(pad, pad, pad, pad)
        }

        val title = TextView(activity).apply {
            text = "Welcome to AR Smart Downloader"
            textSize = 18f
            setTextColor(p.text)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        root.addView(title)

        val subtitle = TextView(activity).apply {
            text = "Enter a friend's referral code to give them +7 bonus days, or skip to start your 30-day free trial. Each referral code is bound to one device."
            textSize = 13f
            setTextColor(p.muted)
            setPadding(0, ui.dp(6), 0, ui.dp(14))
        }
        root.addView(subtitle)

        val inputBox = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ui.shape(p.inputBg, 12)
            setPadding(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(4))
        }

        val input = EditText(activity).apply {
            background = null
            hint = "Referral code (optional)"
            setHintTextColor(p.muted)
            setTextColor(p.text)
            textSize = 15f
            isSingleLine = true
        }
        inputBox.addView(input, ui.lp(0, ui.dp(44), weight = 1f))
        root.addView(inputBox)

        val actions = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, ui.dp(16), 0, 0)
        }

        val dialog = AlertDialog.Builder(activity)
            .setView(root)
            .setCancelable(true)
            .create()

        val skipBtn = ui.outlineButton("Skip") {
            TrialManager.markFirstLaunchPopupShown(activity)
            TrialManager.startTrialWithReferral(activity, null) { _, _, status ->
                activity.runOnUiThread {
                    if (status != null) activity.onTrialStatusUpdated(status)
                }
            }
            dialog.dismiss()
        }
        actions.addView(skipBtn, ui.lp(0, ui.dp(46), weight = 1f))

        val spacer = LinearLayout(activity)
        actions.addView(spacer, ui.lp(ui.dp(10), 1))

        val applyBtn = ui.primaryButton("Start Trial") {
            val code = input.text.toString().trim()
            TrialManager.markFirstLaunchPopupShown(activity)
            TrialManager.startTrialWithReferral(activity, code) { _, msg, status ->
                activity.runOnUiThread {
                    activity.toast(msg)
                    if (status != null) activity.onTrialStatusUpdated(status)
                }
            }
            dialog.dismiss()
        }
        actions.addView(applyBtn, ui.lp(0, ui.dp(46), weight = 1f))

        root.addView(actions)

        dialog.setOnCancelListener {
            TrialManager.markFirstLaunchPopupShown(activity)
        }
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
    }
}
