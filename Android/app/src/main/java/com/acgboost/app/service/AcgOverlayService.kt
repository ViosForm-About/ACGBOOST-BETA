package com.acgboost.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.view.Display
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.acgboost.app.R
import com.acgboost.app.data.BoostMode
import com.acgboost.app.data.BoostPreferences
import com.acgboost.app.monitor.NetworkMonitor
import com.acgboost.app.monitor.SystemMonitor
import com.acgboost.app.ui.MainActivity
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

class AcgOverlayService : Service() {

    companion object {
        const val CHANNEL_ID = "acgboost_overlay_channel"
        const val NOTIF_ID = 8001
        const val AUTO_CLEAR_INTERVAL_SEC = 420
        const val ACTION_REFRESH = "com.acgboost.app.REFRESH_OVERLAY"
    }

    private lateinit var windowManager: WindowManager
    private lateinit var prefs: BoostPreferences
    private lateinit var monitor: SystemMonitor
    private lateinit var netMonitor: NetworkMonitor
    private val handler = Handler(Looper.getMainLooper())
    private val pingExecutor = Executors.newSingleThreadExecutor()

    private var edgeHandleView: View? = null
    private var topHudView: LinearLayout? = null
    private var sidebarPanelView: LinearLayout? = null

    private var hudTextView: TextView? = null
    private var sidebarStatsText: TextView? = null
    private var countdownText: TextView? = null

    private var currentFps = 60
    private var jankCountSec = 0
    private var currentPingMs = 24
    private var frameCount = 0
    private var lastFrameNs = 0L
    private var lastFpsWindowNs = 0L
    private var autoClearRemainingSec = AUTO_CLEAR_INTERVAL_SEC
    private var tickCounter = 0

    // Real frame-time & jank measurement (detects actual UI/system stutter & frame drops)
    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (lastFpsWindowNs == 0L) {
                lastFpsWindowNs = frameTimeNanos
                lastFrameNs = frameTimeNanos
            }

            val dm = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val refreshRate = (dm?.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate ?: 60f).coerceAtLeast(30f)

            val expectedFrameNs = (1_000_000_000.0 / refreshRate).toLong()
            val frameDeltaNs = frameTimeNanos - lastFrameNs
            if (lastFrameNs > 0L && frameDeltaNs > (expectedFrameNs * 1.65).toLong()) {
                val missed = ((frameDeltaNs / expectedFrameNs) - 1).toInt().coerceAtLeast(1)
                jankCountSec += missed
            }
            lastFrameNs = frameTimeNanos
            frameCount++

            val windowElapsed = frameTimeNanos - lastFpsWindowNs
            if (windowElapsed >= 1_000_000_000L) {
                val rawFps = ((frameCount * 1_000_000_000.0) / windowElapsed).roundToInt()
                val effectiveFps = (rawFps - (jankCountSec * 2)).coerceIn(1, refreshRate.toInt())
                currentFps = effectiveFps
                frameCount = 0
                jankCountSec = 0
                lastFpsWindowNs = frameTimeNanos
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private val statsRunnable = object : Runnable {
        override fun run() {
            tickCounter++
            if (tickCounter % 5 == 1) {
                pingExecutor.execute {
                    val p = monitor.measurePingMs()
                    if (p > 0) currentPingMs = p
                }
            }
            updateLiveTelemetry()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = BoostPreferences(this)
        monitor = SystemMonitor(this)
        netMonitor = NetworkMonitor(this)

        createNotificationChannel()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, buildNotification())
            }
        } catch (_: Exception) {
            try { startForeground(NOTIF_ID, buildNotification()) } catch (_: Exception) {}
        }

        try {
            setupEdgeHandle()
            setupTopHud()
        } catch (e: Exception) {
            Toast.makeText(this, "Izin Overlay belum aktif: ${e.message}", Toast.LENGTH_SHORT).show()
            stopSelf()
            return
        }
        monitor.applyDnd(prefs.isDndActive())
        Choreographer.getInstance().postFrameCallback(frameCallback)
        handler.post(statsRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_REFRESH) {
            monitor.applyDnd(prefs.isDndActive())
            refreshOverlayVisibilityAndStyle()
        }
        return START_STICKY
    }

    private fun overlayLayoutType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun setupEdgeHandle() {
        val handle = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0B0D13"))
                cornerRadii = floatArrayOf(0f, 0f, 18f, 18f, 18f, 18f, 0f, 0f)
                setStroke(3, Color.parseColor("#00E5FF"))
            }
            alpha = prefs.edgeOpacityPercent / 100f
        }

        val density = resources.displayMetrics.density
        val screenHeight = resources.displayMetrics.heightPixels
        val yOffset = (screenHeight * (prefs.edgePositionYPercent / 100f)).toInt()

        val params = WindowManager.LayoutParams(
            (11 * density).toInt(),
            (78 * density).toInt(),
            overlayLayoutType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = yOffset
        }

        var startX = 0f
        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val deltaX = event.rawX - startX
                    if (deltaX > 28 || abs(deltaX) < 12) {
                        toggleSidebarPanel()
                    }
                    true
                }
                else -> false
            }
        }

        edgeHandleView = handle
        windowManager.addView(handle, params)
    }

    private fun setupTopHud() {
        val hud = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(26, 11, 26, 11)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EC050507"))
                cornerRadius = 32f
                setStroke(2, Color.parseColor("#1E293B"))
            }
        }

        val tv = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 10.5f
            text = "${getString(R.string.app_name)} • FPS --"
        }
        hud.addView(tv)
        hudTextView = tv

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayLayoutType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = 18
        }

        topHudView = hud
        windowManager.addView(hud, params)
        refreshOverlayVisibilityAndStyle()
    }

    private fun makeBorderedBox(): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor("#0D1017"))
            cornerRadius = 22f
            setStroke(2, Color.parseColor("#1E293B"))
        }
    }

    private fun makeActionBtn(label: String, strokeHex: String, fillHex: String, textHex: String): Button {
        return Button(this).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            setTextColor(Color.parseColor(textHex))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(fillHex))
                cornerRadius = 20f
                setStroke(2, Color.parseColor(strokeHex))
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = 14
            layoutParams = lp
        }
    }

    private fun toggleSidebarPanel() {
        if (sidebarPanelView != null) {
            windowManager.removeView(sidebarPanelView)
            sidebarPanelView = null
            return
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(34, 34, 34, 34)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F5050507"))
                cornerRadii = floatArrayOf(0f, 0f, 36f, 36f, 36f, 36f, 0f, 0f)
                setStroke(2, Color.parseColor("#00E5FF"))
            }
        }

        val title = TextView(this).apply {
            text = "⚡ ${getString(R.string.app_name)}"
            setTextColor(Color.parseColor("#00E5FF"))
            textSize = 17f
            gravity = Gravity.END
        }
        panel.addView(title)

        val credit = TextView(this).apply {
            text = getString(R.string.developer_credit)
            setTextColor(Color.parseColor("#64748B"))
            textSize = 11f
            gravity = Gravity.END
            setPadding(0, 2, 0, 14)
        }
        panel.addView(credit)

        val statsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 18, 24, 18)
            background = makeBorderedBox()
        }

        val statsTv = TextView(this).apply {
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 11.5f
            gravity = Gravity.END
        }
        statsBox.addView(statsTv)
        sidebarStatsText = statsTv

        val timerTv = TextView(this).apply {
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 11.5f
            gravity = Gravity.END
            setPadding(0, 10, 0, 0)
        }
        statsBox.addView(timerTv)
        countdownText = timerTv
        panel.addView(statsBox)

        val gamingSwitch = Switch(this).apply {
            text = "Gaming Mode (All ON)"
            setTextColor(Color.WHITE)
            isChecked = prefs.mode == BoostMode.GAMING
            setPadding(20, 20, 20, 20)
            background = makeBorderedBox()
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = 16
            layoutParams = lp
            setOnCheckedChangeListener { _, isChecked ->
                prefs.mode = if (isChecked) BoostMode.GAMING else BoostMode.CUSTOM
                monitor.applyDnd(prefs.isDndActive())
                refreshOverlayVisibilityAndStyle()
            }
        }
        panel.addView(gamingSwitch)

        val boostBtn = makeActionBtn("🧹 Bersihkan Sampah & Boost", "#00E5FF", "#0A2229", "#00E5FF").apply {
            setOnClickListener {
                val (procs, freed) = monitor.clearJunkAndBoostRam()
                autoClearRemainingSec = AUTO_CLEAR_INTERVAL_SEC
                Toast.makeText(
                    this@AcgOverlayService,
                    "Cleared! $procs proses dirapikan (+${"%.1f".format(freed)} MB)",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        panel.addView(boostBtn)

        val closeBtn = makeActionBtn("Tutup Panel", "#334155", "#0D1017", "#CBD5E1").apply {
            setOnClickListener { toggleSidebarPanel() }
        }
        panel.addView(closeBtn)

        val params = WindowManager.LayoutParams(
            (295 * resources.displayMetrics.density).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayLayoutType(),
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            x = 0
        }

        sidebarPanelView = panel
        windowManager.addView(panel, params)
        updateLiveTelemetry()
    }

    private fun updateLiveTelemetry() {
        val stats = monitor.readStats()
        val net = netMonitor.readNetworkStats()

        if (prefs.isAutoClearActive()) {
            autoClearRemainingSec--
            if (autoClearRemainingSec <= 0) {
                monitor.clearJunkAndBoostRam()
                autoClearRemainingSec = AUTO_CLEAR_INTERVAL_SEC
            }
        }

        val showAppAllowed = if (prefs.onlyShowInWhitelistedApps) {
            val fgPkg = getForegroundPackageName()
            fgPkg == null || prefs.whitelistedPackages.contains(fgPkg) || fgPkg == packageName
        } else {
            true
        }

        edgeHandleView?.visibility =
            if (prefs.edgeShortcutEnabled && showAppAllowed) View.VISIBLE else View.GONE

        val showHud = prefs.topHudEnabled && showAppAllowed &&
            (prefs.isFpsActive() || prefs.isCpuRamActive() || prefs.isNetworkActive())
        topHudView?.visibility = if (showHud) View.VISIBLE else View.GONE

        val hudParts = mutableListOf<String>()
        if (prefs.isFpsActive()) hudParts.add("$currentFps FPS")
        if (prefs.isCpuRamActive()) {
            hudParts.add("CPU ${stats.cpuLoadPercent}%")
            hudParts.add("RAM ${"%.1f".format(stats.usedRamGb)}/${"%.1f".format(stats.totalRamGb)}GB")
            hudParts.add("${stats.tempCelsius.toInt()}°C")
        }
        if (prefs.isNetworkActive()) {
            hudParts.add("${net.name} • ${currentPingMs}ms")
            hudParts.add("↓${"%.1f".format(net.downMbps)} ↑${"%.1f".format(net.upMbps)} Mbps")
        }
        hudTextView?.text = hudParts.joinToString("  •  ")

        sidebarStatsText?.text = buildString {
            appendLine("Mode: ${if (prefs.mode == BoostMode.GAMING) "GAMING MODE" else "CUSTOM"}")
            appendLine("FPS: $currentFps FPS • Suhu: ${stats.tempCelsius.toInt()}°C (${stats.thermalStatusLabel})")
            appendLine("Internet: ${net.name} (${net.statusDetail})")
            appendLine("Speed: ↓ ${"%.2f".format(net.downMbps)} Mbps • ↑ ${"%.2f".format(net.upMbps)} Mbps")
            appendLine("CPU: ${stats.cpuLoadPercent}% @ ${"%.2f".format(stats.cpuFreqGhz)} GHz (${stats.cpuCores} Core)")
            if (stats.gpuLoadPercent >= 0) appendLine("GPU Busy: ${stats.gpuLoadPercent}%")
            appendLine("RAM: ${"%.2f".format(stats.usedRamGb)} / ${"%.2f".format(stats.totalRamGb)} GB (${stats.ramPercent}%)")
            append("Storage: ${"%.1f".format(stats.usedStorageGb)} / ${"%.1f".format(stats.totalStorageGb)} GB")
        }

        val min = autoClearRemainingSec / 60
        val sec = autoClearRemainingSec % 60
        countdownText?.text = if (prefs.isAutoClearActive()) {
            "Auto Clear Sampah (7m): %02d:%02d".format(min, sec)
        } else {
            "Auto Clear Sampah: OFF"
        }
    }

    private fun refreshOverlayVisibilityAndStyle() {
        edgeHandleView?.alpha = prefs.edgeOpacityPercent / 100f
        edgeHandleView?.let { view ->
            val lp = view.layoutParams as? WindowManager.LayoutParams ?: return@let
            val screenHeight = resources.displayMetrics.heightPixels
            lp.y = (screenHeight * (prefs.edgePositionYPercent / 100f)).toInt()
            windowManager.updateViewLayout(view, lp)
        }
        updateLiveTelemetry()
    }

    private fun getForegroundPackageName(): String? {
        return try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 60_000L, now)
            stats?.maxByOrNull { it.lastTimeUsed }?.packageName
        } catch (_: Exception) {
            null
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "${getString(R.string.app_name)} Overlay",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("${getString(R.string.app_name)} Aktif")
            .setContentText("Geser dari tepi kiri layar untuk membuka Game Turbo")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(pending)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        monitor.applyDnd(false)
        handler.removeCallbacksAndMessages(null)
        pingExecutor.shutdownNow()
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        edgeHandleView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        topHudView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        sidebarPanelView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
