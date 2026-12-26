package com.ar.smartdownloader

import android.content.Context
import android.provider.Settings
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class TrialStatus(
    val isActive: Boolean,
    val daysLeft: Int,
    val refCode: String,
    val usedRef: Boolean,
    val trialStarted: Boolean
)

object TrialManager {
    private const val SCRIPT_URL = "https://script.google.com/macros/s/AKfycbyceO-qrm2J-DVHoBF_0eiArxNQ90aqevxSfWpYZMZmZ9eYbrpcTCP0D_h2t8NV6ew3sQ/exec"
    private const val PREF_NAME = "trial_prefs"
    const val BUY_PHONE = "03057095870"

    fun getDeviceId(context: Context): String {
        return Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID
        ) ?: "unknown-device"
    }

    fun shouldShowFirstLaunchPopup(context: Context): Boolean {
        val p = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        if (p.getBoolean("first_popup_done", false)) return false

        // App update par popup dubara na aaye (sirf fresh install par)
        return try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val isFreshInstall = info.firstInstallTime == info.lastUpdateTime
            if (!isFreshInstall) {
                markFirstLaunchPopupShown(context)
            }
            isFreshInstall
        } catch (_: Throwable) {
            false
        }
    }

    fun markFirstLaunchPopupShown(context: Context) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean("first_popup_done", true).apply()
    }

    fun getCachedStatus(context: Context): TrialStatus {
        val p = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return TrialStatus(
            isActive = p.getBoolean("is_active", true),
            daysLeft = p.getInt("days_left", 30),
            refCode = p.getString("ref_code", "") ?: "",
            usedRef = p.getBoolean("used_ref", false),
            trialStarted = p.getBoolean("trial_started", false)
        )
    }

    private fun saveStatus(context: Context, status: TrialStatus) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("is_active", status.isActive)
            .putInt("days_left", status.daysLeft)
            .putString("ref_code", status.refCode)
            .putBoolean("used_ref", status.usedRef)
            .putBoolean("trial_started", status.trialStarted)
            .apply()
    }

    fun checkTrial(context: Context, onResult: (TrialStatus?) -> Unit) {
        request(context, "check", null) { ok, json, _ ->
            if (!ok || json == null) {
                onResult(null)
                return@request
            }
            val status = parseStatus(json, fallbackActive = true)
            saveStatus(context, status)
            onResult(status)
        }
    }

    fun startTrialWithReferral(
        context: Context,
        friendCode: String?,
        onResult: (Boolean, String, TrialStatus?) -> Unit
    ) {
        request(context, "start_trial", friendCode) { ok, json, err ->
            if (!ok || json == null) {
                onResult(false, err ?: "Network error", null)
                return@request
            }
            val status = parseStatus(json, fallbackActive = true)
            saveStatus(context, status)
            val msg = json.optString("message", if (ok) "Trial started!" else "Failed")
            onResult(json.optBoolean("ok", ok), msg, status)
        }
    }

    fun redeemReferral(
        context: Context,
        code: String,
        onResult: (Boolean, String, TrialStatus?) -> Unit
    ) {
        request(context, "redeem", code) { ok, json, err ->
            if (!ok || json == null) {
                onResult(false, err ?: "Network error", null)
                return@request
            }
            val status = parseStatus(json, fallbackActive = getCachedStatus(context).isActive)
            saveStatus(context, status)
            val msg = json.optString("message", "Updated")
            onResult(json.optBoolean("ok", false), msg, status)
        }
    }

    private fun parseStatus(json: JSONObject, fallbackActive: Boolean): TrialStatus {
        val statusStr = json.optString("status", if (fallbackActive) "active" else "expired")
        return TrialStatus(
            isActive = statusStr == "active",
            daysLeft = json.optInt("days_left", 30),
            refCode = json.optString("ref_code", ""),
            usedRef = json.optBoolean("used_ref", false),
            trialStarted = json.optBoolean("trial_started", true)
        )
    }

    private fun request(
        context: Context,
        action: String,
        code: String?,
        cb: (Boolean, JSONObject?, String?) -> Unit
    ) {
        Thread {
            try {
                val payload = JSONObject().apply {
                    put("action", action)
                    put("device_id", getDeviceId(context))
                    if (!code.isNullOrBlank()) put("code", code.trim().uppercase())
                }
                val conn = (URL(SCRIPT_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                    instanceFollowRedirects = true
                    connectTimeout = 10000
                    readTimeout = 10000
                }
                conn.outputStream.use { it.write(payload.toString().toByteArray()) }
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                cb(true, JSONObject(text), null)
            } catch (e: Throwable) {
                cb(false, null, e.message ?: "Connection failed")
            }
        }.start()
    }
}
