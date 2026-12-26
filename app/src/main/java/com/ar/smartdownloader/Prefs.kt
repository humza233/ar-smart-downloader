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

    /** true = WhatsApp Business is selected on the WhatsApp Status page (remembered after restart). */
    fun waBusiness(c: Context): Boolean = sp(c).getBoolean("wa_business", false)
    fun setWaBusiness(c: Context, v: Boolean) = sp(c).edit().putBoolean("wa_business", v).apply()

    private fun waKey(c: Context) = if (waBusiness(c)) "wa_tree_b" else "wa_tree"

    fun whatsappTree(c: Context): String? = sp(c).getString(waKey(c), null)
    fun setWhatsappTree(c: Context, v: String?) = sp(c).edit().putString(waKey(c), v).apply()
}
