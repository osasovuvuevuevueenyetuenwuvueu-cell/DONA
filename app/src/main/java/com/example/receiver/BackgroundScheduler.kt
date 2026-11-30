package com.example.receiver

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log

/**
 * Helper to manage background scheduling and system power/battery optimization
 * status for Dona, ensuring scheduled recurring expenses, meals, and widget pacing
 * calculations operate reliably in the background.
 */
object BackgroundScheduler {
    private const val TAG = "BackgroundScheduler"
    const val ACTION_PROCESS_RECURRING = "com.example.ACTION_PROCESS_RECURRING"
    private const val REQUEST_CODE_RECURRING = 1001
    // Run background check every 30 minutes
    const val INTERVAL_MILLIS = 30 * 60 * 1000L

    /**
     * Schedules periodic background check for recurring templates and widget updates.
     */
    fun scheduleRecurringChecks(context: Context) {
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, BackgroundRecurringReceiver::class.java).apply {
                action = ACTION_PROCESS_RECURRING
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                REQUEST_CODE_RECURRING,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val triggerAtMillis = System.currentTimeMillis() + INTERVAL_MILLIS

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                // Inexact repeating alarm or exact while idle to preserve battery while maintaining timely checks
                alarmManager.setInexactRepeating(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    INTERVAL_MILLIS,
                    pendingIntent
                )
            } else {
                alarmManager.setInexactRepeating(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    INTERVAL_MILLIS,
                    pendingIntent
                )
            }
            Log.d(TAG, "Background recurring checks scheduled with interval: ${INTERVAL_MILLIS / 60000} mins")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule background recurring checks: ${e.message}", e)
        }
    }

    /**
     * Checks if the app is currently whitelisted from battery optimizations.
     */
    fun isBatteryOptimizationIgnored(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            return powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: true
        }
        return true
    }

    /**
     * Launches user intent to disable battery optimizations for this app,
     * allowing unthrottled background execution.
     */
    fun openBatteryOptimizationSettings(context: Context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(intent)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open battery optimization settings: ${e.message}", e)
            try {
                // Fallback to app details settings
                val appIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = android.net.Uri.parse("package:${context.packageName}")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(appIntent)
            } catch (_: Exception) {}
        }
    }
}
