package com.acgboost.app.data

import android.content.Context
import android.content.SharedPreferences

enum class BoostMode {
    GAMING, CUSTOM
}

class BoostPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("acgboost_prefs", Context.MODE_PRIVATE)

    var serviceEnabled: Boolean
        get() = prefs.getBoolean("service_enabled", false)
        set(value) = prefs.edit().putBoolean("service_enabled", value).apply()

    var mode: BoostMode
        get() = if (prefs.getString("boost_mode", "GAMING") == "CUSTOM") BoostMode.CUSTOM else BoostMode.GAMING
        set(value) = prefs.edit().putString("boost_mode", value.name).apply()

    var edgeShortcutEnabled: Boolean
        get() = prefs.getBoolean("edge_shortcut_enabled", true)
        set(value) = prefs.edit().putBoolean("edge_shortcut_enabled", value).apply()

    var edgePositionYPercent: Int
        get() = prefs.getInt("edge_pos_y", 42)
        set(value) = prefs.edit().putInt("edge_pos_y", value.coerceIn(10, 85)).apply()

    var edgeOpacityPercent: Int
        get() = prefs.getInt("edge_opacity", 85)
        set(value) = prefs.edit().putInt("edge_opacity", value.coerceIn(20, 100)).apply()

    var topHudEnabled: Boolean
        get() = prefs.getBoolean("top_hud_enabled", true)
        set(value) = prefs.edit().putBoolean("top_hud_enabled", value).apply()

    var customAutoClear7Min: Boolean
        get() = prefs.getBoolean("custom_auto_clear_7m", true)
        set(value) = prefs.edit().putBoolean("custom_auto_clear_7m", value).apply()

    var customFpsMonitor: Boolean
        get() = prefs.getBoolean("custom_fps", true)
        set(value) = prefs.edit().putBoolean("custom_fps", value).apply()

    var customCpuRamHud: Boolean
        get() = prefs.getBoolean("custom_cpu_ram", true)
        set(value) = prefs.edit().putBoolean("custom_cpu_ram", value).apply()

    var customNetworkHud: Boolean
        get() = prefs.getBoolean("custom_net_hud", true)
        set(value) = prefs.edit().putBoolean("custom_net_hud", value).apply()

    var customDndMode: Boolean
        get() = prefs.getBoolean("custom_dnd", false)
        set(value) = prefs.edit().putBoolean("custom_dnd", value).apply()

    var whitelistedPackages: Set<String>
        get() = prefs.getStringSet("whitelisted_packages", emptySet()) ?: emptySet()
        set(value) = prefs.edit().putStringSet("whitelisted_packages", value).apply()

    var onlyShowInWhitelistedApps: Boolean
        get() = prefs.getBoolean("only_whitelisted", false)
        set(value) = prefs.edit().putBoolean("only_whitelisted", value).apply()

    fun isAutoClearActive(): Boolean = mode == BoostMode.GAMING || customAutoClear7Min
    fun isFpsActive(): Boolean = mode == BoostMode.GAMING || customFpsMonitor
    fun isCpuRamActive(): Boolean = mode == BoostMode.GAMING || customCpuRamHud
    fun isNetworkActive(): Boolean = mode == BoostMode.GAMING || customNetworkHud
    fun isDndActive(): Boolean = mode == BoostMode.GAMING || customDndMode
}
