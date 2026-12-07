package com.acgboost.app.monitor

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.net.wifi.WifiManager
import android.os.Build
import android.telephony.TelephonyManager
import com.acgboost.app.util.PermissionHelper

data class NetworkStats(
    val type: String,
    val name: String,
    val statusDetail: String,
    val downMbps: Float,
    val upMbps: Float
)

class NetworkMonitor(private val context: Context) {

    private var lastRxBytes = TrafficStats.getTotalRxBytes()
    private var lastTxBytes = TrafficStats.getTotalTxBytes()
    private var lastSampleTimeMs = System.currentTimeMillis()

    fun readNetworkStats(): NetworkStats {
        val now = System.currentTimeMillis()
        val elapsedSec = ((now - lastSampleTimeMs).coerceAtLeast(250L)) / 1000f

        val curRx = TrafficStats.getTotalRxBytes()
        val curTx = TrafficStats.getTotalTxBytes()

        val downMbps = if (curRx >= lastRxBytes && lastRxBytes != TrafficStats.UNSUPPORTED.toLong()) {
            (((curRx - lastRxBytes) * 8f) / elapsedSec) / 1_000_000f
        } else 0f

        val upMbps = if (curTx >= lastTxBytes && lastTxBytes != TrafficStats.UNSUPPORTED.toLong()) {
            (((curTx - lastTxBytes) * 8f) / elapsedSec) / 1_000_000f
        } else 0f

        lastRxBytes = curRx
        lastTxBytes = curTx
        lastSampleTimeMs = now

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNet = cm.activeNetwork
        val caps = if (activeNet != null) cm.getNetworkCapabilities(activeNet) else null

        if (caps == null) {
            return NetworkStats(
                type = "OFFLINE",
                name = "Tidak Terhubung",
                statusDetail = "Offline",
                downMbps = 0f,
                upMbps = 0f
            )
        }

        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                val (ssid, linkMbps) = readWifiInfo()
                NetworkStats(
                    type = "WIFI",
                    name = ssid,
                    statusDetail = "Wi-Fi Aktif • ${linkMbps} Mbps Link",
                    downMbps = downMbps,
                    upMbps = upMbps
                )
            }
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> {
                val (carrier, gen) = readCellularInfo()
                NetworkStats(
                    type = "CELLULAR",
                    name = carrier,
                    statusDetail = "Paketan Aktif • $gen",
                    downMbps = downMbps,
                    upMbps = upMbps
                )
            }
            else -> NetworkStats(
                type = "OTHER",
                name = "Jaringan Aktif",
                statusDetail = "Terhubung",
                downMbps = downMbps,
                upMbps = upMbps
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun readWifiInfo(): Pair<String, Int> {
        return try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val info = wm.connectionInfo
            val rawSsid = info?.ssid?.replace(""", "") ?: "<unknown ssid>"
            val ssid = if (rawSsid == "<unknown ssid>" || rawSsid.isBlank()) {
                if (PermissionHelper.hasLocationPermission(context)) "Wi-Fi Terhubung" else "Wi-Fi (Izin Lokasi OFF)"
            } else {
                rawSsid
            }
            val linkSpeed = info?.linkSpeed ?: 0
            Pair(ssid, linkSpeed)
        } catch (_: Exception) {
            Pair("Wi-Fi Terhubung", 0)
        }
    }

    @Suppress("DEPRECATION")
    private fun readCellularInfo(): Pair<String, String> {
        return try {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            val carrier = tm.networkOperatorName?.takeIf { it.isNotBlank() } ?: "Data Seluler"
            val netType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                PermissionHelper.hasPhoneStatePermission(context)
            ) {
                when (tm.dataNetworkType) {
                    TelephonyManager.NETWORK_TYPE_NR -> "5G"
                    TelephonyManager.NETWORK_TYPE_LTE -> "4G LTE"
                    TelephonyManager.NETWORK_TYPE_HSPAP,
                    TelephonyManager.NETWORK_TYPE_HSPA -> "3G H+"
                    else -> "Seluler"
                }
            } else {
                "4G/5G"
            }
            Pair(carrier, netType)
        } catch (_: Exception) {
            Pair("Data Seluler", "Aktif")
        }
    }
}
