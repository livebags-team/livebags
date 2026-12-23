package com.castlemints.livebags.diag

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import com.castlemints.livebags.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A small on-device flight recorder: tracker starts/stops, notification taps, drawing errors and
 * crashes, plus Android's own record of why the app last died (crash, killed by the system, …).
 * Shown and shared from Home → Diagnostics, so problems on a real phone can be read without a cable.
 * Holds no keys, tokens, wallet addresses or balances.
 */
object Diag {
    private const val MAX_LINES = 300
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    private fun file(context: Context) = File(context.filesDir, "diag.log")

    @Synchronized
    fun record(context: Context, line: String) {
        runCatching {
            val f = file(context)
            val lines = (if (f.exists()) f.readLines() else emptyList()) + "${fmt.format(Date())}  $line"
            f.writeText(lines.takeLast(MAX_LINES).joinToString("\n") + "\n")
        }
    }

    /** Write crashes to the log before Android takes the app down. */
    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            record(app, "CRASH on ${t.name}: ${e.javaClass.name}: ${e.message}\n" +
                e.stackTrace.take(12).joinToString("\n") { "    at $it" })
            previous?.uncaughtException(t, e)
        }
        record(app, "app start, build ${BuildConfig.GIT_SHA.take(7)}")
    }

    fun report(context: Context): String = buildString {
        appendLine("LiveBags diagnostics")
        appendLine("build ${BuildConfig.GIT_SHA.take(7)} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
        val pm = context.getSystemService(PowerManager::class.java)
        appendLine("notifications allowed: ${NotificationManagerCompat.from(context).areNotificationsEnabled()}")
        appendLine("battery unrestricted: ${pm?.isIgnoringBatteryOptimizations(context.packageName)}")
        if (Build.VERSION.SDK_INT >= 30) {
            val am = context.getSystemService(ActivityManager::class.java)
            val exits = runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 6) }.getOrDefault(emptyList())
            appendLine()
            appendLine("Why the app last stopped (newest first):")
            exits.forEach {
                appendLine("  ${fmt.format(Date(it.timestamp))}  ${reason(it.reason)}  importance=${it.importance}  ${it.description.orEmpty()}")
            }
        }
        appendLine()
        appendLine("Recent events:")
        val f = file(context)
        if (f.exists()) f.readLines().takeLast(80).forEach { appendLine(it) }
    }

    private fun reason(r: Int): String = when (r) {
        ApplicationExitInfo.REASON_CRASH -> "CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        ApplicationExitInfo.REASON_SIGNALED -> "KILLED_BY_SIGNAL"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_STOPPED"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCES"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_FREEZER -> "FROZEN"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "APP_UPDATED"
        ApplicationExitInfo.REASON_OTHER -> "OTHER (often the phone's battery manager)"
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        else -> "reason $r"
    }
}
