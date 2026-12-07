package com.acgboost.app.monitor

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import com.acgboost.app.util.PermissionHelper
import java.io.File
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.roundToInt

data class SystemStats(
    val usedRamGb: Float,
    val totalRamGb: Float,
    val ramPercent: Int,
    val cpuLoadPercent: Int,
    val cpuFreqGhz: Float,
    val cpuCores: Int,
    val tempCelsius: Float,
    val batteryPercent: Int,
    val usedStorageGb: Float,
    val totalStorageGb: Float,
    val storagePercent: Int,
    val deviceModel: String,
    val androidVersion: String
)

class SystemMonitor(private val context: Context) {

    private var lastIdleTime = 0L
    private var lastTotalTime = 0L

    fun readStats(): SystemStats {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val totalBytes = memInfo.totalMem.toFloat().coerceAtLeast(1f)
        val availBytes = memInfo.availMem.toFloat()
        val usedBytes = (totalBytes - availBytes).coerceAtLeast(0f)

        val totalGb = totalBytes / (1024f * 1024f * 1024f)
        val usedGb = usedBytes / (1024f * 1024f * 1024f)
        val ramPct = ((usedBytes / totalBytes) * 100f).roundToInt().coerceIn(0, 100)

        val statFs = StatFs(Environment.getDataDirectory().path)
        val totalStorage = statFs.totalBytes.toFloat().coerceAtLeast(1f)
        val availStorage = statFs.availableBytes.toFloat()
        val usedStorage = (totalStorage - availStorage).coerceAtLeast(0f)
        val totalStorageGb = totalStorage / (1024f * 1024f * 1024f)
        val usedStorageGb = usedStorage / (1024f * 1024f * 1024f)
        val storagePct = ((usedStorage / totalStorage) * 100f).roundToInt().coerceIn(0, 100)

        val (temp, batteryPct) = readBatteryStats()

        return SystemStats(
            usedRamGb = usedGb,
            totalRamGb = totalGb,
            ramPercent = ramPct,
            cpuLoadPercent = readCpuLoadPercent(),
            cpuFreqGhz = readMaxCurrentCpuFreqGhz(),
            cpuCores = Runtime.getRuntime().availableProcessors(),
            tempCelsius = temp,
            batteryPercent = batteryPct,
            usedStorageGb = usedStorageGb,
            totalStorageGb = totalStorageGb,
            storagePercent = storagePct,
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        )
    }

    private fun readCpuLoadPercent(): Int {
        return try {
            RandomAccessFile("/proc/stat", "r").use { reader ->
                val line = reader.readLine() ?: return estimateLoadFromFreq()
                val toks = line.trim().split(Regex("\\s+"))
                if (toks.size < 5) return estimateLoadFromFreq()
                val user = toks[1].toLong()
                val nice = toks[2].toLong()
                val system = toks[3].toLong()
                val idle = toks[4].toLong()
                val iowait = if (toks.size > 5) toks[5].toLong() else 0L
                val total = user + nice + system + idle + iowait

                val diffTotal = total - lastTotalTime
                val diffIdle = idle - lastIdleTime
                lastTotalTime = total
                lastIdleTime = idle

                if (diffTotal > 0L) {
                    (((diffTotal - diffIdle).toFloat() / diffTotal.toFloat()) * 100f)
                        .roundToInt()
                        .coerceIn(1, 100)
                } else {
                    estimateLoadFromFreq()
                }
            }
        } catch (_: Exception) {
            estimateLoadFromFreq()
        }
    }

    private fun estimateLoadFromFreq(): Int {
        val cur = readMaxCurrentCpuFreqGhz()
        return ((cur / 3.0f) * 100f).roundToInt().coerceIn(12, 95)
    }

    private fun readMaxCurrentCpuFreqGhz(): Float {
        var maxKhz = 0L
        val cores = Runtime.getRuntime().availableProcessors()
        for (i in 0 until cores) {
            try {
                val f = File("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq")
                if (f.exists() && f.canRead()) {
                    val khz = f.readText().trim().toLongOrNull() ?: 0L
                    if (khz > maxKhz) maxKhz = khz
                }
            } catch (_: Exception) {
            }
        }
        return if (maxKhz > 0L) maxKhz / 1_000_000f else 1.85f
    }

    private fun readBatteryStats(): Pair<Float, Int> {
        return try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 350) ?: 350
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) ?: 100
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val pct = ((level * 100f) / scale.coerceAtLeast(1)).roundToInt()
            Pair(tempTenths / 10f, pct)
        } catch (_: Exception) {
            Pair(35.0f, 100)
        }
    }

    fun measurePingMs(): Int {
        return try {
            val start = System.currentTimeMillis()
            Socket().use { socket ->
                socket.connect(InetSocketAddress("1.1.1.1", 53), 800)
            }
            (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            -1
        }
    }

    fun applyDnd(enable: Boolean) {
        if (!PermissionHelper.hasDndPermission(context)) return
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val target = if (enable) {
                NotificationManager.INTERRUPTION_FILTER_PRIORITY
            } else {
                NotificationManager.INTERRUPTION_FILTER_ALL
            }
            if (nm.currentInterruptionFilter != target) {
                nm.setInterruptionFilter(target)
            }
        } catch (_: Exception) {
        }
    }

    fun clearJunkAndBoostRam(): Pair<Int, Float> {
        var clearedProcesses = 0
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val beforeMem = ActivityManager.MemoryInfo()
        am.getMemoryInfo(beforeMem)

        try {
            context.cacheDir.deleteRecursively()
            context.cacheDir.mkdirs()

            val pm = context.packageManager
            val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(android.content.pm.PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }
            for (app in packages) {
                if (app.packageName != context.packageName) {
                    am.killBackgroundProcesses(app.packageName)
                    clearedProcesses++
                }
            }
            System.gc()
        } catch (_: Exception) {
        }

        val afterMem = ActivityManager.MemoryInfo()
        am.getMemoryInfo(afterMem)
        val freedMb = ((afterMem.availMem - beforeMem.availMem).coerceAtLeast(0L)) / (1024f * 1024f)
        return Pair(clearedProcesses, freedMb)
    }
}
