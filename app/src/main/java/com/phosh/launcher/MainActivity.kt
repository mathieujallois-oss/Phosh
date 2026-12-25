package com.phosh.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Maemo 5 Fremantle (Nokia N900) : bureau panoramique 4 écrans, barre de
 * statut Hildon, lanceur plein écran, widgets déplaçables, multitâche.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var tvClock: TextView
    private lateinit var tvBattery: TextView
    private lateinit var tvNetwork: TextView
    private lateinit var tvTitle: TextView
    private lateinit var banner: TextView
    private lateinit var desktopScroll: HorizontalScrollView
    private lateinit var desktopPages: LinearLayout
    private lateinit var pageDots: LinearLayout
    private lateinit var launcherOverlay: View
    private lateinit var taskOverlay: View
    private lateinit var statusMenuScrim: View
    private lateinit var etSearch: EditText
    private lateinit var appAdapter: AppGridAdapter
    private lateinit var taskAdapter: RecentCardAdapter

    private var allApps: List<AppItem> = emptyList()
    private val dismissedKeys = mutableSetOf<String>()
    private var currentPage = 0
    private var torchEnabled = false
    private var torchCameraId: String? = null
    private val widgetClockViews = mutableListOf<TextView>()
    private val widgetDateViews = mutableListOf<TextView>()

    private val handler = Handler(Looper.getMainLooper())
    private val clockRunnable = object : Runnable {
        override fun run() { updateStatus(); handler.postDelayed(this, 15000) }
    }
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val pct = if (scale > 0) level * 100 / scale else 100
            val bars = when {
                pct >= 75 -> "▰▰▰▰"; pct >= 50 -> "▰▰▰▱"; pct >= 25 -> "▰▰▱▱"
                pct >= 10 -> "▰▱▱▱"; else -> "▱▱▱▱"
            }
            tvBattery.text = bars
            if (pct in 1..15) showBanner("Batterie faible : $pct %")
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
            systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        setContentView(R.layout.activity_main)
        bindViews()
        setupWallpaper()
        setupDesktop()
        setupOverlays()
        setupStatusMenu()
        initTorch()
        loadApps()
    }

    private fun bindViews() {
        tvClock = findViewById(R.id.tvClock)
        tvBattery = findViewById(R.id.tvBattery)
        tvNetwork = findViewById(R.id.tvNetwork)
        tvTitle = findViewById(R.id.tvTitle)
        banner = findViewById(R.id.banner)
        desktopScroll = findViewById(R.id.desktopScroll)
        desktopPages = findViewById(R.id.desktopPages)
        pageDots = findViewById(R.id.pageDots)
        launcherOverlay = findViewById(R.id.launcherOverlay)
        taskOverlay = findViewById(R.id.taskOverlay)
        statusMenuScrim = findViewById(R.id.statusMenuScrim)
        etSearch = findViewById(R.id.etSearch)
    }

    private fun setupWallpaper() {
        // Fond panoramique continu façon N900 : dégradé profond + lueur orange.
        findViewById<View>(R.id.wallpaper).background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                Color.parseColor("#0A1420"), Color.parseColor("#12314A"),
                Color.parseColor("#3A2410"), Color.parseColor("#0A0A0A")
            )
        )
    }

    private fun setupDesktop() {
        val width = resources.displayMetrics.widthPixels
        repeat(4) { page ->
            val frame = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            desktopPages.addView(frame)
            buildWidgetsForPage(frame, page)
        }
        repeat(4) {
            pageDots.addView(TextView(this).apply {
                text = "●"; textSize = 10f; setPadding(dp(4), 0, dp(4), 0)
                setTextColor(Color.parseColor("#66FFFFFF"))
            })
        }
        updateDots()
        desktopScroll.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP || event.action == MotionEvent.ACTION_CANCEL) {
                val page = (desktopScroll.scrollX.toFloat() / width).let {
                    if (it - it.toInt() > 0.5f) it.toInt() + 1 else it.toInt()
                }.coerceIn(0, 3)
                desktopScroll.post { goToPage(page) }
            }
            false
        }
        desktopScroll.viewTreeObserver.addOnScrollChangedListener {
            val ratio = desktopScroll.scrollX.toFloat() / width
            findViewById<View>(R.id.wallpaper).translationX = -desktopScroll.scrollX * 0.25f
            val nearest = ratio.toInt().coerceIn(0, 3)
            if (nearest != currentPage && abs(ratio - nearest) < 0.1f) {
                currentPage = nearest; updateDots()
            }
        }
    }

    private fun goToPage(page: Int) {
        currentPage = page
        desktopScroll.smoothScrollTo(page * resources.displayMetrics.widthPixels, 0)
        updateDots()
    }

    private fun updateDots() {
        for (i in 0 until pageDots.childCount) {
            (pageDots.getChildAt(i) as TextView).setTextColor(
                if (i == currentPage) Color.parseColor("#FF7A00") else Color.parseColor("#66FFFFFF")
            )
        }
    }

    // ---- Widgets déplaçables (appui long puis glisser) ----
    private fun widgetBox(title: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(10), dp(14), dp(10))
        background = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setColor(Color.parseColor("#CC1C1C1C"))
            setStroke(dp(1), Color.parseColor("#4A4A4A"))
        }
        if (title.isNotEmpty()) addView(TextView(this@MainActivity).apply {
            text = title; textSize = 13f; setTextColor(Color.parseColor("#FF7A00"))
        })
    }

    private fun makeDraggable(view: View, key: String) {
        var downX = 0f; var downY = 0f; var startX = 0f; var startY = 0f; var dragging = false
        view.setOnLongClickListener { dragging = true; view.alpha = 0.85f; true }
        view.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = v.x; startY = v.y }
                MotionEvent.ACTION_MOVE -> if (dragging) {
                    v.x = startX + (e.rawX - downX); v.y = startY + (e.rawY - downY)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                    dragging = false; v.alpha = 1f
                    getSharedPreferences("maemo_widgets", MODE_PRIVATE).edit()
                        .putFloat(key + "_x", v.x).putFloat(key + "_y", v.y).apply()
                }
            }
            dragging
        }
    }

    private fun placeWidget(frame: FrameLayout, view: View, key: String,
                            defX: Int, defY: Int, w: Int, h: Int) {
        val prefs = getSharedPreferences("maemo_widgets", MODE_PRIVATE)
        view.layoutParams = FrameLayout.LayoutParams(dp(w), dp(h))
        frame.addView(view)
        view.post {
            view.x = prefs.getFloat(key + "_x", dp(defX).toFloat())
            view.y = prefs.getFloat(key + "_y", dp(defY).toFloat())
        }
        makeDraggable(view, key)
    }

    private fun buildWidgetsForPage(frame: FrameLayout, page: Int) {
        when (page) {
            0 -> {
                val clock = widgetBox("")
                val tvTime = TextView(this).apply {
                    textSize = 44f; setTextColor(Color.WHITE)
                }
                val tvDate = TextView(this).apply {
                    textSize = 15f; setTextColor(Color.parseColor("#C8C8C8"))
                }
                clock.addView(tvTime); clock.addView(tvDate)
                widgetClockViews.add(tvTime); widgetDateViews.add(tvDate)
                placeWidget(frame, clock, "clock", 16, 24, 220, 110)
                val cal = widgetBox("Calendrier")
                cal.addView(TextView(this).apply {
                    text = SimpleDateFormat("EEEE d MMMM yyyy", Locale.FRANCE).format(Date())
                        .replaceFirstChar { it.uppercase() }
                    textSize = 16f; setTextColor(Color.WHITE); setPadding(0, dp(6), 0, 0)
                })
                cal.setOnClickListener {
                    try {
                        startActivity(Intent(Intent.ACTION_MAIN)
                            .addCategory(Intent.CATEGORY_APP_CALENDAR))
                    } catch (_: Exception) {}
                }
                placeWidget(frame, cal, "calendar", 16, 150, 280, 84)
            }
            1 -> {
                val contacts = widgetBox("Contacts favoris")
                contacts.addView(TextView(this).apply {
                    text = "Appui long sur une application du lanceur pour l'épingler ici."
                    textSize = 14f; setTextColor(Color.parseColor("#C8C8C8"))
                    setPadding(0, dp(6), 0, 0)
                })
                placeWidget(frame, contacts, "contacts", 16, 24, 300, 96)
            }
            2 -> {
                val shortcuts = widgetBox("Raccourcis")
                shortcuts.tag = "shortcutsBox"
                placeWidget(frame, shortcuts, "shortcuts", 16, 24, 320, 180)
            }
            else -> {
                val note = widgetBox("Maemo 5")
                note.addView(TextView(this).apply {
                    text = "Bureau 4 écrans. Appui long sur un widget pour le déplacer."
                    textSize = 14f; setTextColor(Color.parseColor("#C8C8C8"))
                    setPadding(0, dp(6), 0, 0)
                })
                placeWidget(frame, note, "note", 16, 24, 300, 96)
            }
        }
    }

    private fun renderShortcuts() {
        val frame = desktopPages.getChildAt(2) as? FrameLayout ?: return
        val box = frame.findViewWithTag<LinearLayout>("shortcutsBox") ?: return
        while (box.childCount > 1) box.removeViewAt(1)
        val favs = PrefsManager.getFavorites(this)
        val apps = allApps.filter { favs.contains(it.uniqueKey()) }.take(8)
        if (apps.isEmpty()) {
            box.addView(TextView(this).apply {
                text = "Aucun favori. Épinglez depuis le lanceur (appui long)."
                textSize = 14f; setTextColor(Color.parseColor("#C8C8C8"))
                setPadding(0, dp(6), 0, 0)
            })
            return
        }
        var row: LinearLayout? = null
        apps.forEachIndexed { i, app ->
            if (i % 4 == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                box.addView(row)
            }
            row?.addView(ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
                    .apply { setMargins(dp(6), dp(8), dp(6), dp(4)) }
                setImageDrawable(MaemoIcon.apply(this@MainActivity, app.icon))
                contentDescription = app.label
                setOnClickListener { AppRepository.launchApp(this@MainActivity, app) }
            })
        }
    }

    // ---- Lanceur + multitâche ----
    private fun setupOverlays() {
        val rvApps = findViewById<RecyclerView>(R.id.rvApps)
        rvApps.layoutManager = GridLayoutManager(this, 4)
        appAdapter = AppGridAdapter(emptyList(),
            onClick = { app -> launcherOverlay.visibility = View.GONE; AppRepository.launchApp(this, app) },
            onLongClick = { app -> showAppActions(app) })
        rvApps.adapter = appAdapter

        val rvTasks = findViewById<RecyclerView>(R.id.rvTasks)
        rvTasks.layoutManager = GridLayoutManager(this, 2)
        taskAdapter = RecentCardAdapter(emptyList(),
            onOpen = { app -> taskOverlay.visibility = View.GONE; AppRepository.launchApp(this, app) },
            onDismiss = { app -> dismissedKeys.add(app.uniqueKey()); refreshTasks() })
        rvTasks.adapter = taskAdapter

        findViewById<View>(R.id.btnLauncher).setOnClickListener {
            tvTitle.text = "Applications"
            launcherOverlay.visibility = View.VISIBLE
            applySearch()
        }
        findViewById<View>(R.id.btnLauncherBack).setOnClickListener { closeOverlays() }
        findViewById<View>(R.id.btnTask).setOnClickListener {
            tvTitle.text = "Fenêtres ouvertes"
            refreshTasks()
            taskOverlay.visibility = View.VISIBLE
        }
        findViewById<View>(R.id.btnTaskBack).setOnClickListener { closeOverlays() }
        findViewById<View>(R.id.statusZone).setOnClickListener {
            statusMenuScrim.visibility =
                if (statusMenuScrim.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        statusMenuScrim.setOnClickListener { statusMenuScrim.visibility = View.GONE }
        findViewById<View>(R.id.statusMenu).setOnClickListener { }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { applySearch() }
            override fun afterTextChanged(s: Editable?) {}
        })
        etSearch.setOnEditorActionListener { _, _, _ ->
            val raw = etSearch.text.toString().trim()
            if (raw.startsWith(">")) { runTerminal(raw.drop(1).trim().lowercase()); etSearch.setText(""); true }
            else false
        }
    }

    private fun closeOverlays() {
        launcherOverlay.visibility = View.GONE
        taskOverlay.visibility = View.GONE
        statusMenuScrim.visibility = View.GONE
        tvTitle.text = "Bureau"
    }

    override fun onBackPressed() {
        if (launcherOverlay.visibility == View.VISIBLE ||
            taskOverlay.visibility == View.VISIBLE ||
            statusMenuScrim.visibility == View.VISIBLE) closeOverlays()
        else goToPage(0)
    }

    private fun applySearch() {
        val q = etSearch.text?.toString()?.trim() ?: ""
        appAdapter.update(allApps.filter { q.isEmpty() || it.label.contains(q, true) })
    }

    private fun refreshTasks() {
        taskAdapter.update(AppRepository.getRecentApps(this, allApps, dismissedKeys, 12))
    }

    private fun showAppActions(app: AppItem) {
        val isFav = PrefsManager.isFavorite(this, app.uniqueKey())
        AlertDialog.Builder(this)
            .setTitle(app.label)
            .setItems(arrayOf(
                if (isFav) "Retirer des raccourcis" else "Ajouter aux raccourcis du bureau",
                "Informations de l'application"
            )) { _, which ->
                when (which) {
                    0 -> { PrefsManager.toggleFavorite(this, app.uniqueKey()); renderShortcuts() }
                    1 -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:${app.packageName}")))
                }
            }.show()
    }

    private fun runTerminal(cmd: String) {
        fun open(action: String) { try { startActivity(Intent(action)) } catch (_: Exception) {} }
        when {
            cmd.startsWith("wifi") -> open(Settings.ACTION_WIFI_SETTINGS)
            cmd.startsWith("bluetooth") || cmd.startsWith("bt") -> open(Settings.ACTION_BLUETOOTH_SETTINGS)
            cmd.startsWith("batterie") -> open(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            cmd.startsWith("param") -> open(Settings.ACTION_SETTINGS)
            else -> Toast.makeText(this, ">wifi >bluetooth >batterie >parametres", Toast.LENGTH_LONG).show()
        }
    }

    // ---- Menu statut ----
    private fun setupStatusMenu() {
        findViewById<View>(R.id.menuWifi).setOnClickListener {
            statusMenuScrim.visibility = View.GONE
            try {
                startActivity(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                    Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS))
            } catch (_: Exception) { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
        }
        findViewById<View>(R.id.menuBt).setOnClickListener {
            statusMenuScrim.visibility = View.GONE
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }
        findViewById<View>(R.id.menuTorch).setOnClickListener { toggleTorch() }
        findViewById<View>(R.id.menuSettings).setOnClickListener {
            statusMenuScrim.visibility = View.GONE
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
        findViewById<View>(R.id.profileGeneral).setOnClickListener { setProfile(false) }
        findViewById<View>(R.id.profileSilent).setOnClickListener { setProfile(true) }
        val seek = findViewById<SeekBar>(R.id.seekBrightness)
        seek.progress = try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        } catch (_: Exception) { 128 }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val level = progress.coerceIn(10, 255)
                val lp = window.attributes; lp.screenBrightness = level / 255f; window.attributes = lp
                if (Settings.System.canWrite(this@MainActivity)) {
                    try { Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, level) }
                    catch (_: Exception) {}
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }

    private fun setProfile(silent: Boolean) {
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        try {
            am.ringerMode = if (silent) AudioManager.RINGER_MODE_SILENT else AudioManager.RINGER_MODE_NORMAL
            showBanner(if (silent) "Profil Silencieux" else "Profil Général")
        } catch (_: Exception) {
            Toast.makeText(this, "Profil non modifiable sans autorisation", Toast.LENGTH_SHORT).show()
        }
        statusMenuScrim.visibility = View.GONE
    }

    fun showBanner(text: String) {
        banner.text = text
        banner.visibility = View.VISIBLE
        banner.setOnClickListener { banner.visibility = View.GONE }
        handler.postDelayed({ banner.visibility = View.GONE }, 4000)
    }

    private fun initTorch() {
        try {
            val cm = getSystemService(CAMERA_SERVICE) as CameraManager
            for (id in cm.cameraIdList) {
                val chars = cm.getCameraCharacteristics(id)
                if (chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK) {
                    torchCameraId = id; break
                }
            }
        } catch (_: Exception) {}
    }

    private fun toggleTorch() {
        val id = torchCameraId ?: return
        try {
            torchEnabled = !torchEnabled
            (getSystemService(CAMERA_SERVICE) as CameraManager).setTorchMode(id, torchEnabled)
        } catch (_: Exception) { torchEnabled = false }
    }

    private fun loadApps() {
        allApps = AppRepository.loadAllApps(this)
        applySearch(); refreshTasks(); renderShortcuts()
    }

    private fun updateStatus() {
        val now = Date()
        val time = SimpleDateFormat("HH:mm", Locale.FRANCE).format(now)
        val date = SimpleDateFormat("EEEE d MMMM", Locale.FRANCE).format(now)
            .replaceFirstChar { it.uppercase() }
        tvClock.text = time
        widgetClockViews.forEach { it.text = time }
        widgetDateViews.forEach { it.text = date }
        tvNetwork.text = networkLabel()
    }

    private fun networkLabel(): String = try {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork
        val caps = net?.let { cm.getNetworkCapabilities(it) }
        when {
            caps == null -> "Hors ligne"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "▂▄▆ 4G"
            else -> "Connecté"
        }
    } catch (_: Exception) { "Réseau" }

    override fun onResume() {
        super.onResume()
        updateStatus()
        handler.post(clockRunnable)
        ContextCompat.registerReceiver(this, batteryReceiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        loadApps()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(clockRunnable)
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}
    }
}
