package com.ar.smartdownloader

import android.app.AlertDialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

object UpdateManager {

    private var shownVersionCode: Int = -1
    private var activeDownloadId: Long = -1L
    private var pendingUpdate: UpdateInfo? = null
    private var registeredReceiver: BroadcastReceiver? = null

    fun checkAndPrompt(activity: MainActivity, update: UpdateInfo?) {
        if (update == null) return
        if (update.versionCode <= BuildConfig.VERSION_CODE) return
        if (!update.force && shownVersionCode == update.versionCode) return
        if (activity.isFinishing || activity.isDestroyed) return

        shownVersionCode = update.versionCode

        val ui = activity.ui
        val p = activity.palette
        val pad = ui.dp(18)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = ui.shape(p.segBg, 18)
            setPadding(pad, pad, pad, pad)
        }

        root.addView(TextView(activity).apply {
            text = if (update.versionName.isNotEmpty()) {
                "Update Available (${update.versionName})"
            } else {
                "Update Available"
            }
            textSize = 18f
            setTextColor(p.text)
            setTypeface(typeface, Typeface.BOLD)
        })

        root.addView(TextView(activity).apply {
            text = if (update.notes.isNotEmpty()) {
                update.notes
            } else {
                "A new version of AR Smart Downloader is ready to install."
            }
            textSize = 13f
            setTextColor(p.muted)
            setPadding(0, ui.dp(6), 0, ui.dp(16))
        })

        val dialog = AlertDialog.Builder(activity)
            .setView(root)
            .setCancelable(!update.force)
            .create()

        val actions = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        if (!update.force) {
            actions.addView(
                ui.outlineButton("Later") { dialog.dismiss() },
                ui.lp(0, ui.dp(46), weight = 1f)
            )
            actions.addView(
                View(activity),
                ui.lp(ui.dp(10), 1)
            )
        }

        actions.addView(
            ui.primaryButton("Update") {
                dialog.dismiss()
                startDownload(activity, update)
            },
            ui.lp(0, ui.dp(46), weight = 1f)
        )

        root.addView(actions)

        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            decorView.setPadding(0, 0, 0, 0)
            attributes = attributes?.apply {
                width = (activity.resources.displayMetrics.widthPixels * 0.90f).toInt()
            }
        }
        dialog.show()
    }

    fun resumePendingInstallIfAny(activity: MainActivity) {
        val update = pendingUpdate ?: return
        val file = getApkFile(activity, update.versionCode)
        if (!file.exists() || file.length() <= 0L) return

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            activity.packageManager.canRequestPackageInstalls()
        ) {
            pendingUpdate = null
            launchInstaller(activity, file)
        }
    }

    fun startDownload(activity: MainActivity, update: UpdateInfo) {
        val appContext = activity.applicationContext
        val outFile = getApkFile(appContext, update.versionCode)
        outFile.parentFile?.mkdirs()
        if (outFile.exists()) {
            outFile.delete()
        }

        cleanupReceiver(appContext)
        pendingUpdate = update

        val request = DownloadManager.Request(Uri.parse(update.apkUrl)).apply {
            setTitle("AR Smart Downloader Update")
            setDescription("Downloading ${update.versionName.ifEmpty { "latest version" }}")
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setDestinationInExternalFilesDir(
                appContext,
                Environment.DIRECTORY_DOWNLOADS,
                outFile.name
            )
            setAllowedOverMetered(true)
            setAllowedOverRoaming(true)
        }

        val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val downloadId = try {
            dm.enqueue(request)
        } catch (_: Throwable) {
            openBrowserFallback(activity, update.apkUrl)
            return
        }

        activeDownloadId = downloadId
        activity.toast("Downloading update...")

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                if (id != downloadId) return

                cleanupReceiver(ctx.applicationContext)

                val query = DownloadManager.Query().setFilterById(downloadId)
                var status = -1
                dm.query(query)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                        if (idx >= 0) {
                            status = cursor.getInt(idx)
                        }
                    }
                }

                if (status == DownloadManager.STATUS_SUCCESSFUL && outFile.exists() && outFile.length() > 0L) {
                    installApk(activity, outFile)
                } else {
                    openBrowserFallback(activity, update.apkUrl)
                }
            }
        }

        registeredReceiver = receiver
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        ContextCompat.registerReceiver(
            appContext,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    private fun installApk(activity: MainActivity, file: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            activity.toast("Allow 'Install unknown apps' to finish the update.")
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activity.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            try {
                activity.startActivity(settingsIntent)
            } catch (_: Throwable) {
                pendingUpdate?.let { openBrowserFallback(activity, it.apkUrl) }
            }
            return
        }

        pendingUpdate = null
        launchInstaller(activity, file)
    }

    private fun launchInstaller(activity: MainActivity, file: File) {
        try {
            val authority = "${activity.packageName}.fileprovider"
            val apkUri = FileProvider.getUriForFile(activity, authority, file)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(installIntent)
        } catch (_: Throwable) {
            pendingUpdate?.let { openBrowserFallback(activity, it.apkUrl) }
        }
    }

    private fun openBrowserFallback(activity: MainActivity, url: String) {
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Throwable) {
            activity.openUrl(url)
        }
    }

    private fun getApkFile(context: Context, versionCode: Int): File {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        return File(dir, "ARSmartDownloader-$versionCode.apk")
    }

    private fun cleanupReceiver(context: Context) {
        val receiver = registeredReceiver ?: return
        registeredReceiver = null
        activeDownloadId = -1L
        try {
            context.unregisterReceiver(receiver)
        } catch (_: Throwable) {
        }
    }
}
