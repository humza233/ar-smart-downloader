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
    val usedRef: Boolean
)

object TrialManager {
    private const val SCRIPT_URL = "https://script.google.com/macros/s/AKfycbyceO-qrm2J-DVHoBF_0eiArxNQ90aqevxSfWpYZMZmZ9eYbrpcTCP0D_h2t8NV6ew3sQ/exec"
    private const val PREF_NAME = "trial_prefs"

    fun getDeviceId(context: Context): String {
        return Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID
        ) ?: "unknown-device"
    }

    fun getCachedStatus(context: Context): TrialStatus {
        val p = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return TrialStatus(
            isActive = p.getBoolean("is_active", true),
            daysLeft = p.getInt("days_left", 30),
            refCode = p.getString("ref_code", "") ?: "",
            usedRef = p.getBoolean("used_ref", false)
        )
    }

    fun checkTrial(context: Context, onResult: (TrialStatus?) -> Unit) {
        Thread {
            try {
                val payload = JSONObject().apply {
                    put("action", "check")
                    put("device_id", getDeviceId(context))
                }
                val json = JSONObject(postJson(payload))
                val status = TrialStatus(
                    isActive = json.optString("status") == "active",
                    daysLeft = json.optInt("days_left", 0),
                    refCode = json.optString("ref_code", ""),
                    usedRef = json.optBoolean("used_ref", false)
                )
                context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
                    .putBoolean("is_active", status.isActive)
                    .putInt("days_left", status.daysLeft)
                    .putString("ref_code", status.refCode)
                    .putBoolean("used_ref", status.usedRef)
                    .apply()
                onResult(status)
            } catch (e: Throwable) {
                onResult(null)
            }
        }.start()
    }

    fun redeemReferral(context: Context, code: String, onResult: (Boolean, String) -> Unit) {
        Thread {
            try {
                val payload = JSONObject().apply {
                    put("action", "redeem")
                    put("device_id", getDeviceId(context))
                    put("code", code.trim().uppercase())
                }
                val json = JSONObject(postJson(payload))
                onResult(json.optBoolean("ok", false), json.optString("message", "Error"))
            } catch (e: Throwable) {
                onResult(false, "Network error: ${e.message}")
            }
        }.start()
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
