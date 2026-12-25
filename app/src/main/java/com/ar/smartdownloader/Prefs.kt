package com.ar.smartdownloader

import android.content.Context

/** Small settings store (theme, default quality, Wi-Fi only, WhatsApp folder). */
object Prefs {
    private const val NAME = "settings"

    private fun sp(c: Context) = c.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    /** 0 = follow system, 1 = light, 2 = dark */
    fun themeMode(c: Context): Int = sp(c).getInt("theme", 0)
    fun setThemeMode(c: Context, v: Int) = sp(c).edit().putInt("theme", v).apply()

    /** 0 = best available */
    fun defaultHeight(c: Context): Int = sp(c).getInt("default_height", 0)
    fun setDefaultHeight(c: Context, v: Int) = sp(c).edit().putInt("default_height", v).apply()

    fun wifiOnly(c: Context): Boolean = sp(c).getBoolean("wifi_only", false)
    fun setWifiOnly(c: Context, v: Boolean) = sp(c).edit().putBoolean("wifi_only", v).apply()

    @Volatile var waBusiness = false
    private fun waKey() = if (waBusiness) "wa_tree_b" else "wa_tree"

    fun whatsappTree(c: Context): String? = sp(c).getString(waKey(), null)
    fun setWhatsappTree(c: Context, v: String?) = sp(c).edit().putString(waKey(), v).apply()
}
