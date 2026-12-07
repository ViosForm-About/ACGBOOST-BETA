package com.acgboost.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.acgboost.app.R
import com.acgboost.app.data.BoostMode
import com.acgboost.app.data.BoostPreferences
import com.acgboost.app.monitor.NetworkMonitor
import com.acgboost.app.monitor.SystemMonitor
import com.acgboost.app.service.AcgOverlayService
import com.acgboost.app.util.PermissionHelper

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: BoostPreferences
    private lateinit var monitor: SystemMonitor
    private lateinit var netMonitor: NetworkMonitor
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var tvDeviceInfo: TextView
    private lateinit var tvRamInfo: TextView
    private lateinit var tvCpuInfo: TextView
    private lateinit var tvStorageInfo: TextView
    private lateinit var tvNetworkInfo: TextView
    private lateinit var tvModeStatus: TextView
    private lateinit var tvPermStatus: TextView
    private lateinit var layoutCustomToggles: LinearLayout
    private lateinit var layoutTabScreen: LinearLayout
    private lateinit var layoutTabApps: LinearLayout
    private lateinit var layoutAppList: LinearLayout

    private val multiPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshPermissionBanner() }

    private val statsUpdater = object : Runnable {
        override fun run() {
            val s = monitor.readStats()
            val n = netMonitor.readNetworkStats()
            tvDeviceInfo.text = "${s.deviceModel} • ${s.androidVersion}"
            tvRamInfo.text = "RAM: ${"%.2f".format(s.usedRamGb)} / ${"%.2f".format(s.totalRamGb)} GB (${s.ramPercent}%)"
            tvCpuInfo.text = "CPU: ${s.cpuLoadPercent}% • ${"%.2f".format(s.cpuFreqGhz)} GHz • ${s.tempCelsius.toInt()}°C"
            tvStorageInfo.text = "Storage: ${"%.1f".format(s.usedStorageGb)} / ${"%.1f".format(s.totalStorageGb)} GB (${s.storagePercent}%)"
            tvNetworkInfo.text = "${n.type}: ${n.name} (${n.statusDetail}) • ↓${"%.2f".format(n.downMbps)} ↑${"%.2f".format(n.upMbps)} Mbps"
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = BoostPreferences(this)
        monitor = SystemMonitor(this)
        netMonitor = NetworkMonitor(this)

        tvDeviceInfo = findViewById(R.id.tvDeviceInfo)
        tvRamInfo = findViewById(R.id.tvRamInfo)
        tvCpuInfo = findViewById(R.id.tvCpuInfo)
        tvStorageInfo = findViewById(R.id.tvStorageInfo)
        tvNetworkInfo = findViewById(R.id.tvNetworkInfo)
        tvModeStatus = findViewById(R.id.tvModeStatus)
        tvPermStatus = findViewById(R.id.tvPermStatus)
        layoutCustomToggles = findViewById(R.id.layoutCustomToggles)
        layoutTabScreen = findViewById(R.id.layoutTabScreen)
        layoutTabApps = findViewById(R.id.layoutTabApps)
        layoutAppList = findViewById(R.id.layoutAppList)

        setupPermissions()
        setupModeButtons()
        setupTabs()
        setupScreenShortcutSettings()
        populateInstalledApps()

        findViewById<Button>(R.id.btnToggleService).setOnClickListener {
            if (!PermissionHelper.hasOverlayPermission(this)) {
                PermissionHelper.openOverlaySettings(this)
                Toast.makeText(this, "Izinkan Tampil di Atas Aplikasi Lain dulu", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }

            val svcIntent = Intent(this, AcgOverlayService::class.java)
            if (!prefs.serviceEnabled) {
                try { ContextCompat.startForegroundService(this, svcIntent) } catch (e: Exception) { Toast.makeText(this, "Gagal memulai service: ${e.message}", Toast.LENGTH_LONG).show(); return@setOnClickListener }
                prefs.serviceEnabled = true
                Toast.makeText(this, "${getString(R.string.app_name)} Aktif! Geser dari tepi kiri.", Toast.LENGTH_SHORT).show()
            } else {
                stopService(svcIntent)
                prefs.serviceEnabled = false
                Toast.makeText(this, "${getString(R.string.app_name)} Dimatikan.", Toast.LENGTH_SHORT).show()
            }
            updateModeUi()
        }

        updateModeUi()
        refreshPermissionBanner()
        handler.post(statsUpdater)
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionBanner()
    }

    private fun setupPermissions() {
        findViewById<Button>(R.id.btnPermOverlay).setOnClickListener { PermissionHelper.openOverlaySettings(this) }
        findViewById<Button>(R.id.btnPermUsage).setOnClickListener { PermissionHelper.openUsageStatsSettings(this) }
        findViewById<Button>(R.id.btnPermDnd).setOnClickListener { PermissionHelper.openDndSettings(this) }
        findViewById<Button>(R.id.btnPermBattery).setOnClickListener { PermissionHelper.requestIgnoreBatteryOptimizations(this) }

        val toRequest = mutableListOf<String>()
        if (!PermissionHelper.hasLocationPermission(this)) toRequest.add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (!PermissionHelper.hasPhoneStatePermission(this)) toRequest.add(Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !PermissionHelper.hasNotificationPermission(this)) {
            toRequest.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (toRequest.isNotEmpty()) {
            multiPermLauncher.launch(toRequest.toTypedArray())
        }
    }

    private fun refreshPermissionBanner() {
        val ov = if (PermissionHelper.hasOverlayPermission(this)) "OK" else "Belum"
        val us = if (PermissionHelper.hasUsageStatsPermission(this)) "OK" else "Belum"
        val dn = if (PermissionHelper.hasDndPermission(this)) "OK" else "Belum"
        val loc = if (PermissionHelper.hasLocationPermission(this)) "OK" else "Belum"
        tvPermStatus.text = "Izin: Overlay [$ov] • Usage [$us] • DND [$dn] • WiFi/Net [$loc]"
    }

    private fun setupModeButtons() {
        findViewById<Button>(R.id.btnGamingMode).setOnClickListener {
            prefs.mode = BoostMode.GAMING
            updateModeUi()
            refreshServiceIfRunning()
        }
        findViewById<Button>(R.id.btnCustomMode).setOnClickListener {
            prefs.mode = BoostMode.CUSTOM
            updateModeUi()
            refreshServiceIfRunning()
        }

        val swAutoClear = findViewById<Switch>(R.id.swCustomAutoClear)
        val swFps = findViewById<Switch>(R.id.swCustomFps)
        val swCpuRam = findViewById<Switch>(R.id.swCustomCpuRam)
        val swNet = findViewById<Switch>(R.id.swCustomNet)
        val swDnd = findViewById<Switch>(R.id.swCustomDnd)

        swAutoClear.isChecked = prefs.customAutoClear7Min
        swFps.isChecked = prefs.customFpsMonitor
        swCpuRam.isChecked = prefs.customCpuRamHud
        swNet.isChecked = prefs.customNetworkHud
        swDnd.isChecked = prefs.customDndMode

        swAutoClear.setOnCheckedChangeListener { _, v -> prefs.customAutoClear7Min = v; refreshServiceIfRunning() }
        swFps.setOnCheckedChangeListener { _, v -> prefs.customFpsMonitor = v; refreshServiceIfRunning() }
        swCpuRam.setOnCheckedChangeListener { _, v -> prefs.customCpuRamHud = v; refreshServiceIfRunning() }
        swNet.setOnCheckedChangeListener { _, v -> prefs.customNetworkHud = v; refreshServiceIfRunning() }
        swDnd.setOnCheckedChangeListener { _, v -> prefs.customDndMode = v; refreshServiceIfRunning() }
    }

    private fun setupTabs() {
        findViewById<Button>(R.id.btnTabScreen).setOnClickListener {
            layoutTabScreen.visibility = View.VISIBLE
            layoutTabApps.visibility = View.GONE
        }
        findViewById<Button>(R.id.btnTabApps).setOnClickListener {
            layoutTabScreen.visibility = View.GONE
            layoutTabApps.visibility = View.VISIBLE
        }
    }

    private fun setupScreenShortcutSettings() {
        val swEdge = findViewById<Switch>(R.id.swEdgeShortcut)
        val swTopHud = findViewById<Switch>(R.id.swTopHud)
        val seekPosY = findViewById<SeekBar>(R.id.seekEdgePosY)
        val seekOpacity = findViewById<SeekBar>(R.id.seekEdgeOpacity)

        swEdge.isChecked = prefs.edgeShortcutEnabled
        swTopHud.isChecked = prefs.topHudEnabled
        seekPosY.progress = prefs.edgePositionYPercent
        seekOpacity.progress = prefs.edgeOpacityPercent

        swEdge.setOnCheckedChangeListener { _, v -> prefs.edgeShortcutEnabled = v; refreshServiceIfRunning() }
        swTopHud.setOnCheckedChangeListener { _, v -> prefs.topHudEnabled = v; refreshServiceIfRunning() }

        seekPosY.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                prefs.edgePositionYPercent = progress
                refreshServiceIfRunning()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        seekOpacity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                prefs.edgeOpacityPercent = progress
                refreshServiceIfRunning()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }

    private fun populateInstalledApps() {
        val swOnlyWhitelist = findViewById<Switch>(R.id.swOnlyWhitelisted)
        swOnlyWhitelist.isChecked = prefs.onlyShowInWhitelistedApps
        swOnlyWhitelist.setOnCheckedChangeListener { _, v ->
            prefs.onlyShowInWhitelistedApps = v
            refreshServiceIfRunning()
        }

        Thread {
            val pm = packageManager
            val apps = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getInstalledApplications(0)
                }.filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
                    .map { Pair(pm.getApplicationLabel(it).toString(), it.packageName) }
                    .sortedBy { it.first.lowercase() }
            } catch (_: Exception) {
                emptyList()
            }

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                layoutAppList.removeAllViews()
                val selected = prefs.whitelistedPackages.toMutableSet()
                for ((label, pkg) in apps) {
                    val sw = Switch(this).apply {
                        text = "$label ($pkg)"
                        setTextColor(0xFFE2E8F0.toInt())
                        textSize = 13f
                        isFocusable = false
                        isChecked = selected.contains(pkg)
                        setPadding(8, 16, 8, 16)
                        setOnCheckedChangeListener { _, isChecked ->
                            if (isChecked) selected.add(pkg) else selected.remove(pkg)
                            prefs.whitelistedPackages = selected
                            refreshServiceIfRunning()
                        }
                    }
                    layoutAppList.addView(sw)
                }
            }
        }.start()
    }

    private fun updateModeUi() {
        val isGaming = prefs.mode == BoostMode.GAMING
        tvModeStatus.text = if (isGaming) {
            "Mode: GAMING MODE (Semua Fitur ON • Auto Clear 7m)"
        } else {
            "Mode: CUSTOM (ON/OFF Manual)"
        }
        layoutCustomToggles.visibility = if (isGaming) View.GONE else View.VISIBLE
        val name = getString(R.string.app_name)
        findViewById<Button>(R.id.btnToggleService).text =
            if (prefs.serviceEnabled) "Matikan $name" else "Aktifkan $name"
    }

    private fun refreshServiceIfRunning() {
        if (prefs.serviceEnabled) {
            val intent = Intent(this, AcgOverlayService::class.java).apply {
                action = AcgOverlayService.ACTION_REFRESH
            }
            startService(intent)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
    }
}
