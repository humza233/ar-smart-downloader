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
    val trialStarted: Boolean,
    val isPro: Boolean = false
)

object TrialManager {
    private const val SCRIPT_URL = "https://script.google.com/macros/s/AKfycbyceO-qrm2J-DVHoBF_0eiArxNQ90aqevxSfWpYZMZmZ9eYbrpcTCP0D_h2t8NV6ew3sQ/exec"
    private const val PREF_NAME = "trial_prefs"
    const val BUY_WHATSAPP = "03057095870"
    const val BUY_PRICE_LABEL = "Buy Full Version in Just 250/-Only Once"

    fun getDeviceId(context: Context): String {
        return Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID
        ) ?: "unknown-device"
    }

    fun shouldShowFirstLaunchPopup(context: Context): Boolean {
        val p = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        if (p.getBoolean("first_popup_done", false)) return false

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
        val isPro = p.getBoolean("is_pro", false)
        return TrialStatus(
            isActive = isPro || p.getBoolean("is_active", true),
            daysLeft = if (isPro) 9999 else p.getInt("days_left", 30),
            refCode = p.getString("ref_code", "") ?: "",
            usedRef = p.getBoolean("used_ref", false),
            trialStarted = p.getBoolean("trial_started", false),
            isPro = isPro
        )
    }

    private fun saveStatus(context: Context, status: TrialStatus) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("is_active", status.isPro || status.isActive)
            .putInt("days_left", status.daysLeft)
            .putString("ref_code", status.refCode)
            .putBoolean("used_ref", status.usedRef)
            .putBoolean("trial_started", status.trialStarted)
            .putBoolean("is_pro", status.isPro)
            .apply()
    }

    fun checkTrial(context: Context, onResult: (TrialStatus?) -> Unit) {
        request(context, "check", null) { ok, json, err ->
            if (!ok || json == null) {
                android.util.Log.e("TrialManager", "checkTrial failed: $err")
                onResult(null)
                return@request
            }
            val cached = getCachedStatus(context)
            val status = parseStatus(json, fallbackActive = cached.isActive, fallbackPro = cached.isPro)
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
            val cached = getCachedStatus(context)
            val status = parseStatus(json, fallbackActive = true, fallbackPro = cached.isPro)
            saveStatus(context, status)
            val msg = json.optString("message", if (ok) "Trial started." else "Failed")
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
            val cached = getCachedStatus(context)
            val status = parseStatus(json, fallbackActive = cached.isActive, fallbackPro = cached.isPro)
            saveStatus(context, status)
            val msg = json.optString("message", "Updated")
            onResult(json.optBoolean("ok", false), msg, status)
        }
    }

    fun restoreReferral(
        context: Context,
        code: String,
        onResult: (Boolean, String, TrialStatus?) -> Unit
    ) {
        request(context, "restore", code) { ok, json, err ->
            if (!ok || json == null) {
                onResult(false, err ?: "Network error", null)
                return@request
            }
            val cached = getCachedStatus(context)
            val status = parseStatus(json, fallbackActive = cached.isActive, fallbackPro = cached.isPro)
            saveStatus(context, status)
            val msg = json.optString("message", "Restored")
            onResult(json.optBoolean("ok", false), msg, status)
        }
    }

    private fun parseStatus(
        json: JSONObject,
        fallbackActive: Boolean,
        fallbackPro: Boolean
    ): TrialStatus {
        val isPro = json.optBoolean("is_pro", fallbackPro)
        val ok = json.optBoolean("ok", json.has("status") || json.has("days_left"))
        val rawStatus = json.optString("status", "").lowercase()
        val daysLeft = if (isPro) {
            9999
        } else {
            json.optInt("days_left", if (ok && rawStatus.isEmpty()) 30 else 0)
        }

        val isActive = isPro || when {
            rawStatus == "active" -> true
            rawStatus == "expired" -> false
            ok && daysLeft > 0 -> true
            else -> fallbackActive
        }

        return TrialStatus(
            isActive = isActive,
            daysLeft = if (isActive && daysLeft <= 0) 30 else daysLeft.coerceAtLeast(0),
            refCode = json.optString("ref_code", ""),
            usedRef = json.optBoolean("used_ref", false),
            trialStarted = json.optBoolean("trial_started", true),
            isPro = isPro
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
                val cachedRef = getCachedStatus(context).refCode
                val payload = JSONObject().apply {
                    put("action", action)
                    put("device_id", getDeviceId(context))
                    if (cachedRef.isNotBlank()) put("ref_code", cachedRef.trim().uppercase())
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
