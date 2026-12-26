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
    val ok: Boolean,
    val isActive: Boolean,
    val isPro: Boolean,
    val trialStarted: Boolean,
    val daysLeft: Int,
    val deviceId: String,
    val refCode: String,
    val usedRef: Boolean,
    val message: String = "",
    val update: UpdateInfo? = null
)

object TrialManager {

    // Apne live Apps Script Web App (/exec) URL se replace karein
    const val SCRIPT_URL = "https://script.google.com/macros/s/AKfycbyceO-qrm2J-DVHoBF_0eiArxNQ90aqevxSfWpYZMZmZ9eYbrpcTCP0D_h2t8NV6ew3sQ/exec"

    const val WHATSAPP_NUMBER = "03057095870"
    const val PRO_PRICE_LABEL = "250/- Only Once"

    private const val PREFS_NAME = "trial_prefs"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_IS_ACTIVE = "is_active"
    private const val KEY_IS_PRO = "is_pro"
    private const val KEY_TRIAL_STARTED = "trial_started"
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

    fun getCachedStatus(context: Context): TrialStatus {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val deviceId = getDeviceId(context)
        val isPro = prefs.getBoolean(KEY_IS_PRO, false)
        val isActive = isPro || prefs.getBoolean(KEY_IS_ACTIVE, false)
        val trialStarted = prefs.getBoolean(KEY_TRIAL_STARTED, false)
        val daysLeft = if (isPro) 9999 else prefs.getInt(KEY_DAYS_LEFT, 0)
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
