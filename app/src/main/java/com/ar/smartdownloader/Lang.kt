package com.ar.smartdownloader

import android.content.Context

object Lang {
    @Volatile var urdu = false

    private fun sp(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun load(c: Context) { urdu = sp(c).getBoolean("urdu", false) }
    fun set(c: Context, v: Boolean) {
        sp(c).edit().putBoolean("urdu", v).apply()
        urdu = v
    }

    val words = mapOf(
    "Home" to "ہوم",
    "Downloads" to "ڈاؤن لوڈز",
    "Library" to "لائبریری",
    "WhatsApp\nStatus" to "واٹس ایپ\nاسٹیٹس",
    "Settings" to "سیٹنگز",
    "Paste a link, pick a quality, download." to "لنک پیسٹ کریں، کوالٹی چنیں، ڈاؤن لوڈ کریں۔",
    "Video link" to "ویڈیو لنک",
    "Paste video URL" to "ویڈیو کا لنک پیسٹ کریں",
    "Paste" to "پیسٹ",
    "Best" to "بہترین",
    "Download" to "ڈاؤن لوڈ",
    "No videos downloading right now" to "اس وقت کوئی ویڈیو ڈاؤن لوڈ نہیں ہو رہی",
    "Starting the download engine..." to "ڈاؤن لوڈ انجن شروع ہو رہا ہے...",
    "Updating the download engine..." to "ڈاؤن لوڈ انجن اپڈیٹ ہو رہا ہے...",
    "The clipboard is empty. Copy a link first." to "کلپ بورڈ خالی ہے۔ پہلے لنک کاپی کریں۔",
    "Paste a link first." to "پہلے لنک پیسٹ کریں۔",
    "Checking the link..." to "لنک چیک ہو رہا ہے...",
    "Click on Download button" to "ڈاؤن لوڈ بٹن دبائیں",
    "Tap Download to continue." to "آگے بڑھنے کے لیے ڈاؤن لوڈ دبائیں۔",
    "Could not read this link. " to "یہ لنک نہیں پڑھا جا سکا۔ ",
    "Added to Downloads" to "ڈاؤن لوڈز میں شامل ہو گیا",
    "Playlist link" to "پلے لسٹ کا لنک",
    "Whole playlist (max 50)" to "پوری پلے لسٹ (زیادہ سے زیادہ 50)",
    "Only this video" to "صرف یہ ویڈیو",
    "Reading the playlist..." to "پلے لسٹ پڑھی جا رہی ہے...",
    "Could not read this playlist." to "پلے لسٹ نہیں پڑھی جا سکی۔",
    "Active" to "جاری",
    "Completed" to "مکمل",
    "Cancel" to "منسوخ",
    "Gallery" to "گیلری",
    "Share" to "شیئر",
    "Delete" to "حذف کریں",
    "Clear list" to "لسٹ صاف کریں",
    "Remove" to "ہٹائیں",
    "Downloading" to "ڈاؤن لوڈ ہو رہا ہے",
    "Paused · Tap to resume" to "رکا ہوا · دوبارہ چلانے کے لیے دبائیں",
    "Waiting in queue" to "قطار میں ہے",
    "Failed · Tap to retry\n" to "ناکام · دوبارہ کوشش کے لیے دبائیں\n",
    "Nothing is downloading right now." to "اس وقت کچھ ڈاؤن لوڈ نہیں ہو رہا۔",
    "No completed downloads yet." to "ابھی کوئی ڈاؤن لوڈ مکمل نہیں ہوا۔",
    "Everything you've saved." to "آپ کی محفوظ کی ہوئی فائلیں۔",
    "Manage what's saving to your phone." to "فون میں محفوظ ہونے والی فائلیں۔",
    "Search downloads" to "ڈاؤن لوڈز تلاش کریں",
    "All" to "سب",
    "Video" to "ویڈیو",
    "Audio" to "آڈیو",
    "WhatsApp Status" to "واٹس ایپ اسٹیٹس",
    "Save statuses you have viewed." to "دیکھے ہوئے اسٹیٹس محفوظ کریں۔",
    "Images" to "تصاویر",
    "Videos" to "ویڈیوز",
    "Save All" to "سب محفوظ کریں",
    "Save" to "محفوظ کریں",
    "Saved" to "محفوظ ہو گیا",
    "Loading statuses..." to "اسٹیٹس لوڈ ہو رہے ہیں...",
    "Allow access to your WhatsApp statuses" to "واٹس ایپ اسٹیٹس تک رسائی دیں",
    "Choose a different folder" to "دوسرا فولڈر چنیں",
    "Make the app yours." to "ایپ کو اپنی مرضی کے مطابق بنائیں۔",
    "Appearance" to "انداز",
    "Light" to "لائٹ",
    "Dark" to "ڈارک",
    "System" to "سسٹم",
    "Default quality" to "طے شدہ کوالٹی",
    "Best available" to "بہترین دستیاب",
    "Download on Wi-Fi only" to "صرف وائی فائی پر ڈاؤن لوڈ",
    "Save location" to "محفوظ کرنے کی جگہ",
    "Download engine" to "ڈاؤن لوڈ انجن",
    "Tap to update" to "اپڈیٹ کے لیے دبائیں",
    "Updating..." to "اپڈیٹ ہو رہا ہے...",
    "Up to date" to "تازہ ترین ہے",
    "Update failed" to "اپڈیٹ ناکام",
    "About" to "ایپ کے بارے میں",
    "Download complete" to "ڈاؤن لوڈ مکمل",
    "Download failed" to "ڈاؤن لوڈ ناکام"
    )
}

fun tr(en: String): String = if (Lang.urdu) Lang.words[en] ?: en else en
