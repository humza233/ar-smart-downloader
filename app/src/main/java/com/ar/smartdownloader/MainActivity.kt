package com.ar.smartdownloader

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.WindowCompat

class MainActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_OPEN_DOWNLOADS = "open_downloads"
        const val TAB_HOME = 0
        const val TAB_DOWNLOADS = 1
        const val TAB_LIBRARY = 2
        const val TAB_WHATSAPP = 3
        const val TAB_SETTINGS = 4
    }

    lateinit var palette: Palette
    lateinit var ui: Ui
    var trialStatus: TrialStatus = TrialStatus(
        ok = true,
        isActive = true,
        isPro = false,
        trialStarted = false,
        daysLeft = 30,
        deviceId = "",
        refCode = "",
        usedRef = false
    )
        private set

    private class NavItem(val icon: ImageView, val label: TextView, val fixedIconColor: Int?)

    private lateinit var content: FrameLayout
    private lateinit var screens: List<Screen>
    private val nav = ArrayList<NavItem>()
    private var tab = TAB_HOME
    private var subScreenOpen = false

    private val treePicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) onTreePicked(uri)
    }

    override fun attachBaseContext(base: Context) {
        val mode = when (Prefs.themeMode(base)) {
            1 -> AppCompatDelegate.MODE_NIGHT_NO
            2 -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(mode)
        super.attachBaseContext(base)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        Lang.load(this)
        palette = Palette(night)
        ui = Ui(this, palette)
        trialStatus = TrialManager.getCachedStatus(this)

        window.statusBarColor = palette.bg
        window.navigationBarColor = palette.bg
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !night
        controller.isAppearanceLightNavigationBars = !night

        DownloadQueue.restore(this)

        screens = listOf(
            HomeScreen(this),
            DownloadsScreen(this),
            LibraryScreen(this),
            WhatsAppScreen(this),
            SettingsScreen(this)
        )

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(palette.bg)
        content = FrameLayout(this)
        root.addView(content, ui.lp(Ui.MATCH, 0, weight = 1f))
        root.addView(buildNav(), ui.lp(Ui.MATCH, Ui.WRAP))
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (subScreenOpen) {
                    closeSub()
                } else if (tab != TAB_HOME) {
                    selectTab(TAB_HOME)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        askNotificationPermission()
        startEngine()
        selectTab(TAB_HOME)
        handleShare(intent)
        handleOpenDownloads(intent)

        // First-time install referral popup (with close/skip option) + live trial & update check
        TrialUi.showFirstLaunchReferralDialog(this)
        UpdateManager.checkAndPrompt(this, trialStatus.update)
        verifyTrialStatus()
    }

    fun verifyTrialStatus() {
        TrialManager.checkTrial(this) { status ->
            runOnUiThread {
                if (status != null) {
                    onTrialStatusUpdated(status)
                }
            }
        }
    }

    fun onTrialStatusUpdated(status: TrialStatus) {
        trialStatus = status
        val home = screens.getOrNull(TAB_HOME) as? HomeScreen
        if (home != null && home.isBuilt) {
            try {
                val method = HomeScreen::class.java.getDeclaredMethod("refreshTrialBanner")
                method.invoke(home)
            } catch (_: Throwable) {
                // Add refreshTrialBanner() in HomeScreen.kt as shown below
            }
        }
        UpdateManager.checkAndPrompt(this, status.update)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
        handleOpenDownloads(intent)
    }

    override fun onResume() {
        super.onResume()
        UpdateManager.resumePendingInstallIfAny(this)
    }

    override fun onStart() {
        super.onStart()
        DownloadQueue.listener = { runOnUiThread { notifyDownloadsChanged() } }
        notifyDownloadsChanged()
    }

    override fun onStop() {
        super.onStop()
        DownloadQueue.listener = null
    }

    private fun notifyDownloadsChanged() {
        for (s in screens) if (s.isBuilt) s.onDownloadsChanged()
    }

    private fun buildNav(): View {
        val wrap = ui.vbox()
        wrap.setBackgroundColor(palette.bg)

        val line = View(this)
        line.setBackgroundColor(palette.navBorder)
        wrap.addView(line, ui.lp(Ui.MATCH, 1))

        val row = ui.hbox()
        row.setPadding(ui.dp(4), ui.dp(6), ui.dp(4), ui.dp(8))

        val names = listOf(tr("Home"), tr("Downloads"), tr("Library"), tr("WhatsApp\nStatus"), tr("Settings"))
        val icons = listOf(
            R.drawable.ic_home, R.drawable.ic_download, R.drawable.ic_library,
            R.drawable.ic_whatsapp, R.drawable.ic_settings
        )
        for (i in names.indices) {
            val item = ui.vbox(4)
            item.gravity = Gravity.CENTER_HORIZONTAL
            item.minimumHeight = ui.dp(48)
            val fixed: Int? = if (i == TAB_WHATSAPP) palette.green else null
            val icon = ui.icon(icons[i], 22, fixed ?: palette.muted)
            val label = ui.tv(names[i], 12f, palette.muted, 1)
            label.gravity = Gravity.CENTER
            item.addView(icon, LinearLayout.LayoutParams(ui.dp(22), ui.dp(22)))
            item.addView(label, ui.lp(Ui.WRAP, Ui.WRAP))
            item.setOnClickListener { selectTab(i) }
            row.addView(item, ui.lp(0, Ui.WRAP, weight = 1f))
            nav.add(NavItem(icon, label, fixed))
        }
        wrap.addView(row, ui.lp(Ui.MATCH, Ui.WRAP))
        return wrap
    }

    private fun paintNav() {
        for (i in nav.indices) {
            val n = nav[i]
            val selected = i == tab
            n.label.setTextColor(if (selected) palette.link else palette.muted)
            n.icon.setColorFilter(n.fixedIconColor ?: (if (selected) palette.link else palette.muted))
        }
    }

    fun selectTab(index: Int) {
        subScreenOpen = false
        tab = index
        content.removeAllViews()
        content.addView(screens[index].view)
        screens[index].onShow()
        paintNav()
    }

    fun openSub(view: View) {
        subScreenOpen = true
        content.removeAllViews()
        content.addView(view)
    }

    fun closeSub() {
        selectTab(TAB_SETTINGS)
    }

    fun openActiveDownloads() {
        (screens[TAB_DOWNLOADS] as DownloadsScreen).showActive()
        selectTab(TAB_DOWNLOADS)
    }

    private fun handleShare(source: Intent?) {
        val shared = source ?: return
        if (shared.action != Intent.ACTION_SEND) return
        val text = shared.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val link = Regex("""https?://\S+""").find(text)?.value ?: text.trim()

        selectTab(TAB_HOME)
        (screens[TAB_HOME] as HomeScreen).setLink(link, true)
        setIntent(Intent())
    }

    private fun handleOpenDownloads(source: Intent?) {
        val i = source ?: return
        if (i.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false)) {
            i.removeExtra(EXTRA_OPEN_DOWNLOADS)
            openActiveDownloads()
        }
    }

    private fun startEngine() {
        Thread {
            try {
                Engine.init(application) { msg ->
                    runOnUiThread { (screens[TAB_HOME] as HomeScreen).setEngineBanner(msg) }
                }
                runOnUiThread { (screens[TAB_HOME] as HomeScreen).onEngineReady() }
            } catch (e: Throwable) {
                runOnUiThread { toast("Engine failed to start: ${e.message}") }
            }
        }.start()
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }
    }

    fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun canDownloadNow(): Boolean {
        if (!Prefs.wifiOnly(this)) return true
        val cm = getSystemService(ConnectivityManager::class.java)
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    fun enqueue(url: String, audio: Boolean, maxHeight: Int, title: String, thumb: String?): Boolean {
        if (!trialStatus.isActive) {
            toast("Free trial khatam ho gaya hai. Download locked — Buy Full Version ya referral use karein.")
            return false
        }
        if (!Links.isValid(url)) {
            toast("This is not a valid video link.")
            return false
        }
        if (!canDownloadNow()) {
            toast("\"Download on Wi-Fi only\" is on. Connect to Wi-Fi or turn it off in Settings.")
            return false
        }
        val task = DownloadQueue.add(this, url, audio, maxHeight, title, thumb)
        if (task == null) {
            toast("This download is already in your list.")
            return false
        }
        DownloadService.ensureRunning(this)
        return true
    }

    fun resumeTask(task: DownloadTask) {
        if (!trialStatus.isActive) {
            toast("Free trial khatam ho gaya hai. Download locked — Buy Full Version ya referral use karein.")
            return
        }
        if (!canDownloadNow()) {
            toast("\"Download on Wi-Fi only\" is on. Connect to Wi-Fi or turn it off in Settings.")
            return
        }
        DownloadQueue.resume(task)
        DownloadService.ensureRunning(this)
    }

    fun openFile(uri: Uri, mime: String) {
        if (mime.startsWith("video/") || mime.startsWith("audio/")) {
            startActivity(Intent(this, PlayerActivity::class.java).setData(uri))
            return
        }
        val intent = Intent(Intent.ACTION_VIEW)
        intent.setDataAndType(uri, mime)
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            toast("No app found that can open this file.")
        }
    }

    fun openInGallery(uri: Uri, mime: String) {
        val view = Intent(Intent.ACTION_VIEW)
        view.setDataAndType(uri, mime)
        view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(view, "Open in Gallery")
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(chooser)
        } catch (e: ActivityNotFoundException) {
            toast("No app found that can open this file.")
        }
    }

    fun shareFile(uri: Uri, mime: String) {
        val send = Intent(Intent.ACTION_SEND)
        send.type = mime
        send.putExtra(Intent.EXTRA_STREAM, uri)
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(send, tr("Share"))
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(chooser)
        } catch (e: ActivityNotFoundException) {
            toast("No app found to share with.")
        }
    }

    fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            toast("No app found to open this link.")
        }
    }

    fun pickWhatsAppFolder() {
        val initial = android.provider.DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            if (Prefs.waBusiness(this)) "primary:Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses"
            else "primary:Android/media/com.whatsapp/WhatsApp/Media/.Statuses"
        )
        treePicker.launch(initial)
    }

    private fun onTreePicked(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            toast("Could not keep access to that folder.")
            return
        }
        Prefs.setWhatsappTree(this, uri.toString())
        toast("Folder connected.")
        (screens[TAB_WHATSAPP] as WhatsAppScreen).reload()
    }
}
