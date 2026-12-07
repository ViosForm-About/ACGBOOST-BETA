package com.acgboost.app.monitor

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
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
    val gpuLoadPercent: Int,
    val tempCelsius: Float,
    val thermalStatusLabel: String,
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

        val (batTemp, batteryPct) = readBatteryStats()
        val socTemp = readThermalZoneTemp() ?: batTemp
        val (cpuPct, maxCurGhz, cores) = readRealCpuUsageAndFreq()
        val gpuPct = readGpuBusyPercent()
        val thermalLabel = readThermalStatusLabel()

        return SystemStats(
            usedRamGb = usedGb,
            totalRamGb = totalGb,
            ramPercent = ramPct,
            cpuLoadPercent = cpuPct,
            cpuFreqGhz = maxCurGhz,
            cpuCores = cores,
            gpuLoadPercent = gpuPct,
            tempCelsius = socTemp,
            thermalStatusLabel = thermalLabel,
            batteryPercent = batteryPct,
            usedStorageGb = usedStorageGb,
            totalStorageGb = totalStorageGb,
            storagePercent = storagePct,
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        )
    }

    private fun readRealCpuUsageAndFreq(): Triple<Int, Float, Int> {
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        var maxCurKhz = 0L
        var sumRatio = 0f
        var measuredCores = 0

        for (i in 0 until cores) {
            try {
                val curFile = File("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq")
                val minFile = File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_min_freq")
                val maxFile = File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq")

                if (curFile.exists() && curFile.canRead()) {
                    val cur = curFile.readText().trim().toLongOrNull() ?: 0L
                    if (cur > maxCurKhz) maxCurKhz = cur
                    val min = if (minFile.canRead()) minFile.readText().trim().toLongOrNull() ?: 300_000L else 300_000L
                    val max = if (maxFile.canRead()) maxFile.readText().trim().toLongOrNull() ?: 2_400_000L else 2_400_000L
                    val span = (max - min).coerceAtLeast(1L)
                    val ratio = ((cur - min).toFloat() / span.toFloat()).coerceIn(0f, 1f)
                    sumRatio += ratio
                    measuredCores++
                }
            } catch (_: Exception) {
            }
        }

        val procStatPct = readProcStatPercent()
        val freqPct = if (measuredCores > 0) ((sumRatio / measuredCores) * 100f).roundToInt() else -1
        val loadAvgPct = readLoadAvgPercent(cores)

        val finalPct = when {
            procStatPct != null -> procStatPct
            freqPct >= 0 && loadAvgPct >= 0 -> ((freqPct * 0.65f) + (loadAvgPct * 0.35f)).roundToInt()
            freqPct >= 0 -> freqPct
            loadAvgPct >= 0 -> loadAvgPct
            else -> 25
        }.coerceIn(1, 100)

        val ghz = if (maxCurKhz > 0L) maxCurKhz / 1_000_000f else 1.80f
        return Triple(finalPct, ghz, cores)
    }

    private fun readProcStatPercent(): Int? {
        return try {
            RandomAccessFile("/proc/stat", "r").use { reader ->
                val line = reader.readLine() ?: return null
                val toks = line.trim().split(Regex("\\s+"))
                if (toks.size < 5) return null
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
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readLoadAvgPercent(cores: Int): Int {
        return try {
            val txt = File("/proc/loadavg").readText().trim()
            val load1m = txt.split(Regex("\\s+")).firstOrNull()?.toFloatOrNull() ?: return -1
            ((load1m / cores.toFloat()) * 100f).roundToInt().coerceIn(1, 100)
        } catch (_: Exception) {
            -1
        }
    }

    private fun readGpuBusyPercent(): Int {
        return try {
            val f = File("/sys/class/kgsl/kgsl-3d0/gpubusy")
            if (!f.exists() || !f.canRead()) return -1
            val parts = f.readText().trim().split(Regex("\\s+"))
            if (parts.size >= 2) {
                val busy = parts[0].toFloatOrNull() ?: return -1
                val total = parts[1].toFloatOrNull() ?: return -1
                if (total > 0f) ((busy / total) * 100f).roundToInt().coerceIn(0, 100) else -1
            } else -1
        } catch (_: Exception) {
            -1
        }
    }

    private fun readThermalZoneTemp(): Float? {
        for (i in 0..8) {
            try {
                val f = File("/sys/class/thermal/thermal_zone$i/temp")
                if (f.exists() && f.canRead()) {
                    val raw = f.readText().trim().toFloatOrNull() ?: continue
                    val c = if (raw > 1000f) raw / 1000f else if (raw > 150f) raw / 10f else raw
                    if (c in 20f..105f) return c
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun readThermalStatusLabel(): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return try {
                val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                when (pm.currentThermalStatus) {
                    PowerManager.THERMAL_STATUS_NONE -> "Normal"
                    PowerManager.THERMAL_STATUS_LIGHT -> "Hangat"
                    PowerManager.THERMAL_STATUS_MODERATE -> "Panas"
                    PowerManager.THERMAL_STATUS_SEVERE,
                    PowerManager.THERMAL_STATUS_CRITICAL,
                    PowerManager.THERMAL_STATUS_EMERGENCY -> "Throttle!"
                    else -> "Normal"
                }
            } catch (_: Exception) {
                "Normal"
            }
        }
        return "Normal"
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
