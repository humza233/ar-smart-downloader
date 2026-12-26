package com.ar.smartdownloader

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

object TrialUi {

    fun showFirstLaunchReferralDialog(activity: MainActivity) {
        if (!TrialManager.shouldShowFirstLaunchPopup(activity)) return

        val pad = activity.ui.dp(16)
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        val info = TextView(activity).apply {
            text = "Dost ka referral code ho to enter karein (uske trial days start/extend honge). Agar nahi hai to Band Karein dabayein."
            textSize = 14f
            setTextColor(activity.palette.muted)
        }
        box.addView(info)

        val input = EditText(activity).apply {
            hint = "Friend Referral Code (optional)"
            isSingleLine = true
        }
        box.addView(input)

        val dialog = AlertDialog.Builder(activity)
            .setTitle("Welcome — Referral Code")
            .setView(box)
            .setCancelable(true)
            .setPositiveButton("Apply & Start Trial") { _, _ ->
                val code = input.text.toString().trim()
                TrialManager.markFirstLaunchPopupShown(activity)
                TrialManager.startTrialWithReferral(activity, code) { _, msg, status ->
                    activity.runOnUiThread {
                        activity.toast(msg)
                        if (status != null) activity.onTrialStatusUpdated(status)
                    }
                }
            }
            .setNegativeButton("Band Karein") { d, _ ->
                TrialManager.markFirstLaunchPopupShown(activity)
                TrialManager.startTrialWithReferral(activity, null) { _, _, status ->
                    activity.runOnUiThread {
                        if (status != null) activity.onTrialStatusUpdated(status)
                    }
                }
                d.dismiss()
            }
            .create()

        dialog.setOnCancelListener {
            TrialManager.markFirstLaunchPopupShown(activity)
        }
        dialog.show()
    }

    fun showBuyFullVersionDialog(activity: MainActivity) {
        val phone = TrialManager.BUY_PHONE
        AlertDialog.Builder(activity)
            .setTitle("Buy Full Version")
            .setMessage("Full version ke liye contact karein:\n$phone")
            .setPositiveButton("WhatsApp") { _, _ ->
                activity.openUrl("https://wa.me/92${phone.removePrefix("0")}")
            }
            .setNeutralButton("Call") { _, _ ->
                activity.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
            }
            .setNegativeButton("Copy Number") { _, _ ->
                val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Phone", phone))
                activity.toast("Number copied: $phone")
            }
            .show()
    }
}
