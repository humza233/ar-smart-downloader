package com.ar.smartdownloader

import android.content.Intent
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

object TrialLockView {
    fun build(activity: MainActivity, status: TrialStatus): View {
        val ui = activity.ui
        val p = activity.palette

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(p.bg)
            setPadding(ui.dp(24), ui.dp(24), ui.dp(24), ui.dp(24))
        }

        val title = TextView(activity).apply {
            text = "30-Day Free Trial Khatam"
            textSize = 22f
            setTextColor(p.text)
            gravity = Gravity.CENTER
        }
        root.addView(title, ui.lp(Ui.MATCH, Ui.WRAP))

        val desc = TextView(activity).apply {
            text = "\nApp jari rakhne ke liye apna referral code dost ke saath share karein. Jab woh naye device pe install karke aapka code dalega, aapko 7 din ka free access mil jayega!"
            textSize = 14f
            setTextColor(p.muted)
            gravity = Gravity.CENTER
        }
        root.addView(desc, ui.lp(Ui.MATCH, Ui.WRAP))

        val codeLabel = TextView(activity).apply {
            text = "\nAapka Code: ${status.refCode}\n"
            textSize = 18f
            setTextColor(p.link)
            gravity = Gravity.CENTER
        }
        root.addView(codeLabel, ui.lp(Ui.MATCH, Ui.WRAP))

        val shareBtn = Button(activity).apply {
            text = "Share to Friend"
            setOnClickListener {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(
                        Intent.EXTRA_TEXT,
                        "AR Smart Downloader install karo aur mera referral code use karo: ${status.refCode}"
                    )
                }
                activity.startActivity(Intent.createChooser(send, "Share with Friend"))
            }
        }
        root.addView(shareBtn, ui.lp(Ui.MATCH, Ui.WRAP))

        if (!status.usedRef) {
            val space = View(activity)
            root.addView(space, ui.lp(Ui.MATCH, ui.dp(24)))

            val input = EditText(activity).apply {
                hint = "Dost ka referral code yahan likhein"
                setTextColor(p.text)
                setHintTextColor(p.muted)
                isSingleLine = true
            }
            root.addView(input, ui.lp(Ui.MATCH, Ui.WRAP))

            val applyBtn = Button(activity).apply {
                text = "Apply Referral Code"
                setOnClickListener {
                    val code = input.text.toString().trim()
                    if (code.isEmpty()) {
                        activity.toast("Pehle code likhein.")
                        return@setOnClickListener
                    }
                    TrialManager.redeemReferral(activity, code) { _, msg ->
                        activity.runOnUiThread {
                            activity.toast(msg)
                            activity.verifyTrialStatus()
                        }
                    }
                }
            }
            root.addView(applyBtn, ui.lp(Ui.MATCH, Ui.WRAP))
        }

        val refreshBtn = Button(activity).apply {
            text = "Status Refresh Karein"
            setOnClickListener {
                activity.toast("Checking status...")
                activity.verifyTrialStatus()
            }
        }
        root.addView(refreshBtn, ui.lp(Ui.MATCH, Ui.WRAP))

        return root
    }
}
