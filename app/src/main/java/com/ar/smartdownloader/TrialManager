package com.ar.smartdownloader

import android.content.Context
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class TrialStatus(
    val isActive: Boolean,
    val daysLeft: Int,
    val refCode: String,
    val usedRef: Boolean
)

object TrialManager {
    private const val SCRIPT_URL = "YAHAN_APNA_WEB_APP_URL_DALEN"

    fun getDeviceId(context: Context): String {
        return Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID
        ) ?: "unknown-device"
    }

    suspend fun checkTrial(context: Context): TrialStatus = withContext(Dispatchers.IO) {
        val deviceId = getDeviceId(context)
        val payload = JSONObject().apply {
            put("action", "check")
            put("device_id", deviceId)
        }
        val response = postJson(payload)
        val json = JSONObject(response)
        val status = TrialStatus(
            isActive = json.optString("status") == "active",
            daysLeft = json.optInt("days_left", 0),
            refCode = json.optString("ref_code", ""),
            usedRef = json.optBoolean("used_ref", false)
        )
        // Offline backup ke liye SharedPreferences mein save karein
        val prefs = context.getSharedPreferences("trial_prefs", Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean("is_active", status.isActive)
            .putInt("days_left", status.daysLeft)
            .putString("ref_code", status.refCode)
            .putBoolean("used_ref", status.usedRef)
            .apply()
        status
    }

    suspend fun redeemReferral(context: Context, code: String): Pair<Boolean, String> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().apply {
                put("action", "redeem")
                put("device_id", getDeviceId(context))
                put("code", code.trim().uppercase())
            }
            val json = JSONObject(postJson(payload))
            Pair(json.optBoolean("ok", false), json.optString("message", "Error"))
        }

    private fun postJson(body: JSONObject): String {
        val conn = (URL(SCRIPT_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json")
            doOutput = true
            connectTimeout = 10000
            readTimeout = 10000
        }
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        return conn.inputStream.bufferedReader().use { it.readText() }
    }
}
