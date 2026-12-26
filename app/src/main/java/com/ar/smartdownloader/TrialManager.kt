package com.ar.smartdownloader

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val notes: String,
    val force: Boolean
)

data class TrialStatus(
    val ok: Boolean = true,
    val isActive: Boolean = true,
    val isPro: Boolean = false,
    val trialStarted: Boolean = false,
    val daysLeft: Int = 30,
    val deviceId: String = "",
    val refCode: String = "",
    val usedRef: Boolean = false,
    val message: String = "",
    val update: UpdateInfo? = null
)

object TrialManager {

    // Apne live Apps Script Web App (/exec) URL se replace karein
    const val SCRIPT_URL = "https://script.google.com/macros/s/YOUR_DEPLOYMENT_ID/exec"

    const val WHATSAPP_NUMBER = "03057095870"
    const val PRO_PRICE_LABEL = "250/- Only Once"

    // Purani screens/dialogs ke sath compatibility aliases
    const val BUY_WHATSAPP = WHATSAPP_NUMBER
    const val BUY_PRICE_LABEL = PRO_PRICE_LABEL

    private const val PREFS_NAME = "trial_prefs"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_IS_ACTIVE = "is_active"
    private const val KEY_IS_PRO = "is_pro"
    private const val KEY_TRIAL_STARTED = "trial_started"
    private const val KEY_POPUP_SHOWN = "first_launch_popup_shown"
    private const val KEY_DAYS_LEFT = "days_left"
    private const val KEY_REF_CODE = "ref_code"
    private const val KEY_USED_REF = "used_ref"
    private const val KEY_UPDATE_CODE = "update_version_code"
    private const val KEY_UPDATE_NAME = "update_version_name"
    private const val KEY_UPDATE_URL = "update_apk_url"
    private const val KEY_UPDATE_NOTES = "update_notes"
    private const val KEY_UPDATE_FORCE = "update_force"

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun getDeviceId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_DEVICE_ID, null)
        if (!saved.isNullOrBlank()) return saved

        val androidId = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        } catch (_: Throwable) {
            null
        }
        val finalId = if (!androidId.isNullOrBlank()) androidId else "dev_${System.currentTimeMillis()}"
        prefs.edit().putString(KEY_DEVICE_ID, finalId).apply()
        return finalId
    }

    fun shouldShowFirstLaunchPopup(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val status = getCachedStatus(context)
        return !prefs.getBoolean(KEY_POPUP_SHOWN, false) && !status.trialStarted && !status.isPro
    }

    fun markFirstLaunchPopupShown(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_POPUP_SHOWN, true).apply()
    }

    fun getCachedStatus(context: Context): TrialStatus {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val deviceId = getDeviceId(context)
        val isPro = prefs.getBoolean(KEY_IS_PRO, false)
        val isActive = isPro || prefs.getBoolean(KEY_IS_ACTIVE, true)
        val trialStarted = prefs.getBoolean(KEY_TRIAL_STARTED, false)
        val daysLeft = if (isPro) 9999 else prefs.getInt(KEY_DAYS_LEFT, 30)
        val refCode = prefs.getString(KEY_REF_CODE, "") ?: ""
        val usedRef = prefs.getBoolean(KEY_USED_REF, false)

        val updCode = prefs.getInt(KEY_UPDATE_CODE, 0)
        val updUrl = prefs.getString(KEY_UPDATE_URL, "") ?: ""
        val cachedUpdate = if (updCode > 0 && updUrl.isNotBlank()) {
            UpdateInfo(
                versionCode = updCode,
                versionName = prefs.getString(KEY_UPDATE_NAME, "") ?: "",
                apkUrl = updUrl,
                notes = prefs.getString(KEY_UPDATE_NOTES, "") ?: "",
                force = prefs.getBoolean(KEY_UPDATE_FORCE, false)
            )
        } else {
            null
        }

        return TrialStatus(
            ok = true,
            isActive = isActive,
            isPro = isPro,
            trialStarted = trialStarted,
            daysLeft = daysLeft,
            deviceId = deviceId,
            refCode = refCode,
            usedRef = usedRef,
            update = cachedUpdate
        )
    }

    fun saveCachedStatus(context: Context, status: TrialStatus) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
            .putString(KEY_DEVICE_ID, status.deviceId)
            .putBoolean(KEY_IS_ACTIVE, status.isActive || status.isPro)
            .putBoolean(KEY_IS_PRO, status.isPro)
            .putBoolean(KEY_TRIAL_STARTED, status.trialStarted)
            .putInt(KEY_DAYS_LEFT, if (status.isPro) 9999 else status.daysLeft)
            .putString(KEY_REF_CODE, status.refCode)
            .putBoolean(KEY_USED_REF, status.usedRef)

        val upd = status.update
        if (upd != null && upd.versionCode > 0 && upd.apkUrl.isNotBlank()) {
            editor
                .putInt(KEY_UPDATE_CODE, upd.versionCode)
                .putString(KEY_UPDATE_NAME, upd.versionName)
                .putString(KEY_UPDATE_URL, upd.apkUrl)
                .putString(KEY_UPDATE_NOTES, upd.notes)
                .putBoolean(KEY_UPDATE_FORCE, upd.force)
        }
        editor.apply()
    }

    fun parseUpdateInfo(json: JSONObject): UpdateInfo? {
        val obj = json.optJSONObject("update") ?: return null
        val code = obj.optInt("version_code", 0)
        val url = obj.optString("apk_url", "").trim()
        if (code <= 0 || url.isEmpty()) return null
        return UpdateInfo(
            versionCode = code,
            versionName = obj.optString("version_name", "").trim(),
            apkUrl = url,
            notes = obj.optString("notes", "").trim(),
            force = obj.optBoolean("force", false)
        )
    }

    fun checkTrial(context: Context, onResult: (TrialStatus?) -> Unit) {
        val deviceId = getDeviceId(context)
        sendRequest(context, "check", deviceId, "", "", onResult)
    }

    fun startTrial(context: Context, friendCode: String, onResult: (TrialStatus?) -> Unit) {
        val deviceId = getDeviceId(context)
        sendRequest(context, "start_trial", deviceId, friendCode.trim().uppercase(), "", onResult)
    }

    fun startTrialWithReferral(context: Context, friendCode: String, onResult: (TrialStatus?) -> Unit) {
        startTrial(context, friendCode, onResult)
    }

    fun startTrialWithReferral(
        context: Context,
        friendCode: String?,
        onResult: (Boolean, String, TrialStatus?) -> Unit
    ) {
        startTrial(context, friendCode.orEmpty()) { status ->
            if (status == null) {
                onResult(false, "Network error. Please try again.", null)
            } else {
                onResult(status.ok, status.message, status)
            }
        }
    }

    fun redeemReferral(context: Context, code: String, onResult: (TrialStatus?) -> Unit) {
        val deviceId = getDeviceId(context)
        sendRequest(context, "redeem", deviceId, code.trim().uppercase(), "", onResult)
    }

    fun redeemReferral(
        context: Context,
        code: String?,
        onResult: (Boolean, String, TrialStatus?) -> Unit
    ) {
        redeemReferral(context, code.orEmpty()) { status ->
            if (status == null) {
                onResult(false, "Network error. Please try again.", null)
            } else {
                onResult(status.ok, status.message, status)
            }
        }
    }

    fun restoreReferral(context: Context, refCode: String, onResult: (TrialStatus?) -> Unit) {
        val deviceId = getDeviceId(context)
        val normalized = refCode.trim().uppercase()
        sendRequest(context, "restore", deviceId, normalized, normalized, onResult)
    }

    fun restoreReferral(
        context: Context,
        refCode: String?,
        onResult: (Boolean, String, TrialStatus?) -> Unit
    ) {
        restoreReferral(context, refCode.orEmpty()) { status ->
            if (status == null) {
                onResult(false, "Network error. Please try again.", null)
            } else {
                onResult(status.ok, status.message, status)
            }
        }
    }

    fun openWhatsAppPurchase(activity: Activity, status: TrialStatus) {
        val digits = WHATSAPP_NUMBER.replace(Regex("[^0-9]"), "")
        val intlNumber = if (digits.startsWith("0")) "92${digits.drop(1)}" else digits
        val text = "Hello, I want to upgrade to AR Smart Downloader Pro ($PRO_PRICE_LABEL).\n" +
            "Device ID: ${status.deviceId}\n" +
            "Referral Code: ${status.refCode.ifBlank { "N/A" }}"
        val encoded = URLEncoder.encode(text, "UTF-8")
        val uri = Uri.parse("https://wa.me/$intlNumber?text=$encoded")
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: Throwable) {
        }
    }

    private fun sendRequest(
        context: Context,
        action: String,
        deviceId: String,
        code: String,
        refCode: String,
        onResult: (TrialStatus?) -> Unit
    ) {
        val appContext = context.applicationContext
        executor.execute {
            val result = try {
                val payload = JSONObject().apply {
                    put("action", action)
                    put("device_id", deviceId)
                    put("code", code)
                    put("ref_code", refCode)
                }.toString()

                val responseText = postJson(SCRIPT_URL, payload)
                val json = JSONObject(responseText)
                val ok = json.optBoolean("ok", false)
                val isPro = json.optBoolean("is_pro", false)
                val statusStr = json.optString("status", "expired")
                val trialStarted = json.optBoolean("trial_started", false)
                val daysLeft = json.optInt("days_left", 0)
                val respDeviceId = json.optString("device_id", deviceId).ifBlank { deviceId }
                val respRefCode = json.optString("ref_code", "").trim().uppercase()
                val usedRef = json.optBoolean("used_ref", false)
                val message = json.optString("message", "")
                val updateInfo = parseUpdateInfo(json)

                val isActive = isPro || statusStr.equals("active", ignoreCase = true) || daysLeft > 0
                val parsed = TrialStatus(
                    ok = ok,
                    isActive = isActive,
                    isPro = isPro,
                    trialStarted = trialStarted,
                    daysLeft = if (isPro) 9999 else daysLeft,
                    deviceId = respDeviceId,
                    refCode = respRefCode,
                    usedRef = usedRef,
                    message = message,
                    update = updateInfo
                )

                if (ok || isPro) {
                    saveCachedStatus(appContext, parsed)
                }
                parsed
            } catch (_: Throwable) {
                null
            }

            mainHandler.post { onResult(result) }
        }
    }

    private fun postJson(urlStr: String, body: String): String {
        var currentUrl = urlStr
        var redirects = 0
        while (redirects < 5) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 15000
                doOutput = true
                instanceFollowRedirects = false
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }

            try {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(body)
                    writer.flush()
                }

                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location") ?: break
                    currentUrl = location
                    redirects++
                    continue
                }

                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val reader = BufferedReader(InputStreamReader(stream, Charsets.UTF_8))
                return reader.use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects")
    }
}
