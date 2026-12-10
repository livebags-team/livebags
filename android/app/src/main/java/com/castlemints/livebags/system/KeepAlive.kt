package com.castlemints.livebags.system

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * Some Android skins (Xiaomi HyperOS/MIUI, Oppo, Vivo...) kill background services aggressively,
 * which freezes Live Updates. These helpers ask the system to let LiveBags keep running while bags are pinned.
 */
object KeepAlive {
    fun isUnrestricted(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    @SuppressLint("BatteryLife")
    fun batteryIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))

    val isXiaomi: Boolean
        get() = Build.MANUFACTURER.equals("xiaomi", true) || Build.BRAND.equals("redmi", true) || Build.BRAND.equals("poco", true)

    /** Xiaomi's "Autostart" screen; falls back to the app's settings page. */
    fun autostartIntent(context: Context): Intent {
        val miui = Intent().setComponent(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        )
        return if (miui.resolveActivity(context.packageManager) != null) miui
        else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
    }
}
