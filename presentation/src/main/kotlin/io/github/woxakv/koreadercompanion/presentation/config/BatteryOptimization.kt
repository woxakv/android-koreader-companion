package io.github.woxakv.koreadercompanion.presentation.config

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

/**
 * Whether the OS currently exempts this app from battery-optimization/Doze
 * throttling. When false, the periodic widget-refresh job (see
 * WidgetUpdateScheduler, scheduled at Android's 15-minute floor) can be
 * delayed well past that interval - this is the signal ConfigScreen uses to
 * show/hide its "Allow background refresh" row.
 */
fun isIgnoringBatteryOptimizations(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java)
        ?.isIgnoringBatteryOptimizations(context.packageName)
        ?: true

/**
 * Builds the system's own "exempt this app from battery optimization"
 * confirmation-dialog intent. Mirrors util/KoreaderLauncher.kt's shape: a
 * plain Intent builder, started by the caller via context.startActivity(...).
 */
fun requestIgnoreBatteryOptimizationsIntent(context: Context): Intent =
    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
        data = Uri.parse("package:${context.packageName}")
    }
