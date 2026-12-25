package com.phosh.launcher

import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var tvTopNetwork: TextView
    private lateinit var tvTopClock: TextView
    private lateinit var tvTopBattery: TextView
    private lateinit var tvDrawerDate: TextView
    private lateinit var tvLockClock: TextView
    private lateinit var tvLockDate: TextView
    private lateinit var tvGrantUsageHint: TextView

    private lateinit var rvRecents: RecyclerView
    private lateinit var rvApps: RecyclerView
    private lateinit var etSearch: EditText
    private lateinit var btnClearSearch: TextView

    private lateinit var pillAll: TextView
    private lateinit var pillFav: TextView
    private lateinit var pillPersonal: TextView
    private lateinit var pillWork: TextView

    private lateinit var quickSettingsScrim: View
    private lateinit var phoshLockScreen: View

    private lateinit var toggleWifi: TextView
    private lateinit var toggleBt: TextView
    private lateinit var toggleTorch: TextView
    private lateinit var toggleRotate: TextView
    private lateinit var toggleMute: TextView
    private lateinit var toggleGridCols: TextView
    private lateinit var seekBrightness: SeekBar
    private lateinit var seekVolume: SeekBar

    private lateinit var recentAdapter: RecentCardAdapter
    private lateinit var appAdapter: AppGridAdapter
    private lateinit var gridLayoutManager: GridLayoutManager

    private var allApps: List<AppItem> = emptyList()
    private val dismissedRecentKeys = mutableSetOf<String>()
    private var activeFilter = 0 // 0=All, 1=Fav, 2=Personal, 3=Work
    private var torchEnabled = false
    private var torchCameraId: String? = null

    private val clockHandler = Handler(Looper.getMainLooper())
    private val clockRunnable = object : Runnable {
        override fun run() {
            updateClockAndStatus()
            clockHandler.postDelayed(this, 15000)
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val pct = if (scale > 0) (level * 100) / scale else 100
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            tvTopBattery.text = if (charging) "⚡$pct% ▾" else "$pct% ▾"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Phosh a sa propre barre supérieure : masquer celle d'Android
        // pour éviter la double barre d'état.
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
            systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        // Mise en page Phosh : grille 4 colonnes (une fois).
        val uiPrefs = getSharedPreferences("phosh_ui", MODE_PRIVATE)
        if (!uiPrefs.getBoolean("phosh_layout_v2", false)) {
            PrefsManager.setGridColumns(this, 4)
            uiPrefs.edit().putBoolean("phosh_layout_v2", true).apply()
        }
        setContentView(R.layout.activity_main)

        bindViews()
        initTorchCamera()
        setupLists()
        setupSearchAndFilters()
        setupTopBarAndDrawer()
        setupLockScreen()

        loadApps()
    }

    private fun bindViews() {
        tvTopNetwork = findViewById(R.id.tvTopNetwork)
        tvTopClock = findViewById(R.id.tvTopClock)
        tvTopBattery = findViewById(R.id.tvTopBattery)
        tvDrawerDate = findViewById(R.id.tvDrawerDate)
        tvLockClock = findViewById(R.id.tvLockClock)
        tvLockDate = findViewById(R.id.tvLockDate)
        tvGrantUsageHint = findViewById(R.id.tvGrantUsageHint)

        rvRecents = findViewById(R.id.rvRecents)
        rvApps = findViewById(R.id.rvApps)
        etSearch = findViewById(R.id.etSearch)
        btnClearSearch = findViewById(R.id.btnClearSearch)

        pillAll = findViewById(R.id.pillAll)
        pillFav = findViewById(R.id.pillFav)
        pillPersonal = findViewById(R.id.pillPersonal)
        pillWork = findViewById(R.id.pillWork)

        quickSettingsScrim = findViewById(R.id.quickSettingsScrim)
        phoshLockScreen = findViewById(R.id.phoshLockScreen)

        toggleWifi = findViewById(R.id.toggleWifi)
        toggleBt = findViewById(R.id.toggleBt)
        toggleTorch = findViewById(R.id.toggleTorch)
        toggleRotate = findViewById(R.id.toggleRotate)
        toggleMute = findViewById(R.id.toggleMute)
        toggleGridCols = findViewById(R.id.toggleGridCols)
        seekBrightness = findViewById(R.id.seekBrightness)
        seekVolume = findViewById(R.id.seekVolume)
    }

    private fun setupLists() {
        rvRecents.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        recentAdapter = RecentCardAdapter(
            items = emptyList(),
            onOpen = { app -> AppRepository.launchApp(this, app) },
            onDismiss = { app ->
                dismissedRecentKeys.add(app.uniqueKey())
                refreshRecents()
            }
        )
        rvRecents.adapter = recentAdapter

        val cols = PrefsManager.getGridColumns(this)
        gridLayoutManager = GridLayoutManager(this, cols)
        rvApps.layoutManager = gridLayoutManager
        appAdapter = AppGridAdapter(
            items = emptyList(),
            onClick = { app -> AppRepository.launchApp(this, app) },
            onLongClick = { app -> showAppActionsDialog(app) }
        )
        rvApps.adapter = appAdapter

        tvGrantUsageHint.setOnClickListener {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
    }

    private fun setupSearchAndFilters() {
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                btnClearSearch.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                applyFilters()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        etSearch.setOnEditorActionListener { _, _, _ ->
            val raw = etSearch.text.toString().trim()
            if (raw.startsWith(">")) {
                runTerminalCommand(raw.drop(1).trim().lowercase())
                etSearch.setText("")
                true
            } else false
        }
        btnClearSearch.setOnClickListener {
            etSearch.setText("")
        }

        val pills = listOf(pillAll, pillFav, pillPersonal, pillWork)
        pills.forEachIndexed { idx, tv ->
            tv.setOnClickListener {
                activeFilter = idx
                updateFilterPills()
                applyFilters()
            }
        }

        findViewById<View>(R.id.phoshHomeBar).setOnClickListener {
            if (quickSettingsScrim.visibility == View.VISIBLE) {
                quickSettingsScrim.visibility = View.GONE
            } else {
                etSearch.setText("")
                etSearch.clearFocus()
                rvApps.smoothScrollToPosition(0)
                rvRecents.smoothScrollToPosition(0)
            }
        }
    }

    // Recherche terminal geek : >wifi, >torche, >batterie, >parametres...
    private fun runTerminalCommand(cmd: String) {
        fun open(action: String) {
            try { startActivity(Intent(action)) } catch (_: Exception) {}
        }
        when {
            cmd.startsWith("wifi") -> open(Settings.ACTION_WIFI_SETTINGS)
            cmd.startsWith("bluetooth") || cmd.startsWith("bt") ->
                open(Settings.ACTION_BLUETOOTH_SETTINGS)
            cmd.startsWith("batterie") -> open(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            cmd.startsWith("param") -> open(Settings.ACTION_SETTINGS)
            cmd.startsWith("aide") || cmd.startsWith("help") ->
                android.widget.Toast.makeText(this,
                    ">wifi >bluetooth >batterie >parametres", android.widget.Toast.LENGTH_LONG).show()
            else -> android.widget.Toast.makeText(this,
                "Commande inconnue : >$cmd (essaie >aide)", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupTopBarAndDrawer() {
        findViewById<View>(R.id.phoshTopBar).setOnClickListener {
            refreshQuickSettingsState()
            quickSettingsScrim.visibility = View.VISIBLE
        }

        quickSettingsScrim.setOnClickListener {
            quickSettingsScrim.visibility = View.GONE
        }

        findViewById<View>(R.id.quickSettingsPanel).setOnClickListener {
            // Consume clicks inside panel
        }

        findViewById<View>(R.id.btnDrawerClose).setOnClickListener {
            quickSettingsScrim.visibility = View.GONE
        }

        findViewById<View>(R.id.btnDrawerSettings).setOnClickListener {
            quickSettingsScrim.visibility = View.GONE
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }

        findViewById<View>(R.id.btnDrawerLock).setOnClickListener {
            quickSettingsScrim.visibility = View.GONE
            updateClockAndStatus()
            phoshLockScreen.visibility = View.VISIBLE
        }

        toggleWifi.setOnClickListener {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent(Settings.Panel.ACTION_WIFI)
            } else {
                Intent(Settings.ACTION_WIFI_SETTINGS)
            }
            try { startActivity(intent) } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            }
        }

        toggleBt.setOnClickListener {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }

        toggleTorch.setOnClickListener {
            toggleFlashlight()
        }

        toggleRotate.setOnClickListener {
            if (Settings.System.canWrite(this)) {
                val cur = Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0)
                val next = if (cur == 1) 0 else 1
                Settings.System.putInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, next)
                refreshQuickSettingsState()
            } else {
                Toast.makeText(this, "Autorisez la modification des paramètres système", Toast.LENGTH_SHORT).show()
                startActivity(
                    Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))
                )
            }
        }

        toggleMute.setOnClickListener {
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (cur > 0) {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            } else {
                val mid = (am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / 2).coerceAtLeast(1)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, mid, 0)
            }
            refreshQuickSettingsState()
        }

        toggleGridCols.setOnClickListener {
            val nextCols = if (PrefsManager.getGridColumns(this) == 4) 3 else 4
            PrefsManager.setGridColumns(this, nextCols)
            gridLayoutManager.spanCount = nextCols
            refreshQuickSettingsState()
        }

        seekBrightness.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val level = progress.coerceIn(10, 255)
                val lp = window.attributes
                lp.screenBrightness = level / 255f
                window.attributes = lp
                if (Settings.System.canWrite(this@MainActivity)) {
                    try {
                        Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, level)
                    } catch (_: Exception) {}
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        seekVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val am = getSystemService(AUDIO_SERVICE) as AudioManager
                am.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0)
                updateMuteTile(progress)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        findViewById<View>(R.id.btnSetupUsage).setOnClickListener {
            quickSettingsScrim.visibility = View.GONE
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }

        findViewById<View>(R.id.btnSetDefaultHome).setOnClickListener {
            quickSettingsScrim.visibility = View.GONE
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        }
    }

    private fun setupLockScreen() {
        phoshLockScreen.setOnClickListener {
            phoshLockScreen.visibility = View.GONE
        }
    }

    override fun onResume() {
        super.onResume()
        updateClockAndStatus()
        clockHandler.post(clockRunnable)
        ContextCompat.registerReceiver(this, batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        loadApps()
        refreshQuickSettingsState()
    }

    override fun onPause() {
        super.onPause()
        clockHandler.removeCallbacks(clockRunnable)
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}
    }

    private fun loadApps() {
        allApps = AppRepository.loadAllApps(this)
        refreshRecents()
        applyFilters()
    }

    private fun refreshRecents() {
        val hasPerm = AppRepository.hasUsageStatsPermission(this)
        tvGrantUsageHint.visibility = if (hasPerm) View.GONE else View.VISIBLE
        val recents = AppRepository.getRecentApps(this, allApps, dismissedRecentKeys, 10)
        recentAdapter.update(recents)
    }

    private fun updateFilterPills() {
        val pills = listOf(pillAll, pillFav, pillPersonal, pillWork)
        pills.forEachIndexed { idx, tv ->
            val selected = idx == activeFilter
            tv.setBackgroundResource(if (selected) R.drawable.bg_phosh_pill_on else R.drawable.bg_phosh_pill_off)
            tv.setTextColor(if (selected) 0xFFFFFFFF.toInt() else 0xFFB5B5B5.toInt())
        }
    }

    // Bulles favorites en haut de l'overview : icônes rondes, tap = lancer.
    private fun renderBubbles() {
        val row = findViewById<LinearLayout>(R.id.bubblesRow) ?: return
        row.removeAllViews()
        val favs = PrefsManager.getFavorites(this)
        val apps = allApps.filter { favs.contains(it.uniqueKey()) }.take(8)
        val d = resources.displayMetrics.density
        for (app in apps) {
            val bubble = android.widget.ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams((62 * d).toInt(), (62 * d).toInt())
                    .apply { marginEnd = (12 * d).toInt() }
                setPadding((8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(0xFF303030.toInt())
                    setStroke((1 * d).toInt(), 0xFF3584E4.toInt())
                }
                setImageDrawable(app.icon)
                contentDescription = app.label
                setOnClickListener { AppRepository.launchApp(this@MainActivity, app) }
                setOnLongClickListener { showAppActionsDialog(app); true }
            }
            row.addView(bubble)
        }
        (row.parent as? View)?.visibility = if (apps.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun applyFilters() {
        val query = etSearch.text?.toString()?.trim() ?: ""
        val favs = PrefsManager.getFavorites(this)

        val filtered = allApps.filter { app ->
            val matchTab = when (activeFilter) {
                1 -> favs.contains(app.uniqueKey())
                2 -> !app.isWorkProfile
                3 -> app.isWorkProfile
                else -> true
            }
            val matchQuery = query.isEmpty() || app.label.contains(query, ignoreCase = true)
            matchTab && matchQuery
        }.sortedWith(
            compareByDescending<AppItem> { activeFilter == 0 && favs.contains(it.uniqueKey()) }
                .thenBy { it.label.lowercase() }
        )

        appAdapter.update(filtered)
        renderBubbles()
    }

    private fun showAppActionsDialog(app: AppItem) {
        val isFav = PrefsManager.isFavorite(this, app.uniqueKey())
        val favLabel = if (isFav) "Retirer des favoris ★" else "Épingler aux favoris ★"
        val options = arrayOf(favLabel, "Informations de l'application")

        AlertDialog.Builder(this)
            .setTitle(if (app.isWorkProfile) "${app.label} [PRO]" else app.label)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val added = PrefsManager.toggleFavorite(this, app.uniqueKey())
                        Toast.makeText(
                            this,
                            if (added) "Ajouté aux favoris" else "Retiré des favoris",
                            Toast.LENGTH_SHORT
                        ).show()
                        applyFilters()
                    }
                    1 -> {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${app.packageName}")
                        )
                        startActivity(intent)
                    }
                }
            }
            .show()
    }

    private fun updateClockAndStatus() {
        val now = Date()
        val timeStr = SimpleDateFormat("HH:mm", Locale.FRANCE).format(now)
        val dateStr = SimpleDateFormat("EEEE d MMMM", Locale.FRANCE)
            .format(now)
            .replaceFirstChar { it.uppercase() }

        tvTopClock.text = timeStr
        tvLockClock.text = timeStr
        tvDrawerDate.text = dateStr
        tvLockDate.text = dateStr
        tvTopNetwork.text = getNetworkLabel()
    }

    private fun getNetworkLabel(): String {
        return try {
            val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return "Hors ligne"
            val caps = cm.getNetworkCapabilities(net) ?: return "Hors ligne"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "4G / 5G"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "Connecté"
            }
        } catch (_: Exception) {
            "Réseau"
        }
    }

    private fun refreshQuickSettingsState() {
        // Wi-Fi tile
        val wifiOn = getNetworkLabel() == "Wi-Fi"
        toggleWifi.setBackgroundResource(if (wifiOn) R.drawable.bg_phosh_toggle_on else R.drawable.bg_phosh_toggle_off)

        // Bluetooth tile
        val btOn = try {
            val bm = getSystemService(BLUETOOTH_SERVICE) as? BluetoothManager
            bm?.adapter?.isEnabled == true
        } catch (_: Exception) {
            false
        }
        toggleBt.setBackgroundResource(if (btOn) R.drawable.bg_phosh_toggle_on else R.drawable.bg_phosh_toggle_off)

        // Torch tile
        toggleTorch.setBackgroundResource(if (torchEnabled) R.drawable.bg_phosh_toggle_on else R.drawable.bg_phosh_toggle_off)

        // Auto-rotate tile
        val rotOn = try {
            Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
        } catch (_: Exception) {
            false
        }
        toggleRotate.setBackgroundResource(if (rotOn) R.drawable.bg_phosh_toggle_on else R.drawable.bg_phosh_toggle_off)

        // Grid columns tile
        val cols = PrefsManager.getGridColumns(this)
        toggleGridCols.text = "⊞\nGrille ${cols}×"
        toggleGridCols.setBackgroundResource(if (cols == 3) R.drawable.bg_phosh_toggle_on else R.drawable.bg_phosh_toggle_off)

        // Brightness slider
        val curBright = try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        } catch (_: Exception) {
            128
        }
        seekBrightness.progress = curBright.coerceIn(0, 255)

        // Volume slider & mute tile
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        seekVolume.max = maxVol
        seekVolume.progress = curVol
        updateMuteTile(curVol)
    }

    private fun updateMuteTile(curVol: Int) {
        val isMuted = curVol == 0
        toggleMute.text = if (isMuted) "🔇\nMuet" else "🔊\nAudio"
        toggleMute.setBackgroundResource(if (!isMuted) R.drawable.bg_phosh_toggle_on else R.drawable.bg_phosh_toggle_off)
    }

    private fun initTorchCamera() {
        try {
            val cm = getSystemService(CAMERA_SERVICE) as CameraManager
            for (id in cm.cameraIdList) {
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                if (hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    torchCameraId = id
                    break
                }
            }
        } catch (_: Exception) {}
    }

    private fun toggleFlashlight() {
        val camId = torchCameraId
        if (camId == null) {
            Toast.makeText(this, "Flash indisponible", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val cm = getSystemService(CAMERA_SERVICE) as CameraManager
            torchEnabled = !torchEnabled
            cm.setTorchMode(camId, torchEnabled)
            refreshQuickSettingsState()
        } catch (_: Exception) {
            torchEnabled = false
            Toast.makeText(this, "Impossible d'activer la torche", Toast.LENGTH_SHORT).show()
        }
    }
}
