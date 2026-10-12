package com.example.dms.performance

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.SystemClock

internal data class DevicePerformanceSnapshot(
    val sequence: Long = 0,
    val sampledAtElapsedMs: Long = 0,
    val totalPssMb: Double? = null,
    val nativeHeapMb: Double? = null,
    val processCpuPercent: Double? = null,
    val batteryPercent: Int? = null,
    val batteryCurrentMa: Double? = null,
    val charging: Boolean? = null,
    val thermalStatus: String = "UNAVAILABLE",
)

/** Samples relatively expensive process/device diagnostics at a low frequency. */
internal class DevicePerformanceSampler(
    context: Context,
    private val sampleIntervalMs: Long = 5_000L,
) {
    private val appContext = context.applicationContext
    private val batteryManager = appContext.getSystemService(BatteryManager::class.java)
    private val powerManager = appContext.getSystemService(PowerManager::class.java)
    private val cpuUsageEstimator = ProcessCpuUsageEstimator()
    private var lastSampleAtMs = Long.MIN_VALUE

    var latest: DevicePerformanceSnapshot = DevicePerformanceSnapshot()
        private set

    init {
        require(sampleIntervalMs > 0) { "sampleIntervalMs must be positive" }
    }

    fun sampleIfDue(nowElapsedMs: Long = SystemClock.elapsedRealtime()): DevicePerformanceSnapshot {
        if (lastSampleAtMs != Long.MIN_VALUE && nowElapsedMs - lastSampleAtMs < sampleIntervalMs) {
            return latest
        }
        lastSampleAtMs = nowElapsedMs

        val memoryInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(memoryInfo)
        val batteryIntent = appContext.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
        )
        val batteryStatus = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val currentMicroamps = batteryManager
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            ?.takeUnless { it == Int.MIN_VALUE }

        latest = DevicePerformanceSnapshot(
            sequence = latest.sequence + 1,
            sampledAtElapsedMs = nowElapsedMs,
            totalPssMb = memoryInfo.totalPss / KILOBYTES_PER_MEGABYTE,
            nativeHeapMb = Debug.getNativeHeapAllocatedSize() / BYTES_PER_MEGABYTE,
            processCpuPercent = cpuUsageEstimator.update(
                wallTimeMs = nowElapsedMs,
                processCpuTimeMs = android.os.Process.getElapsedCpuTime(),
            ),
            batteryPercent = batteryManager
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                ?.takeIf { it in 0..100 },
            // Android documents microamps, but sign direction is vendor-specific.
            batteryCurrentMa = currentMicroamps?.div(1_000.0),
            charging = batteryStatus == BatteryManager.BATTERY_STATUS_CHARGING ||
                batteryStatus == BatteryManager.BATTERY_STATUS_FULL,
            thermalStatus = thermalStatusLabel(),
        )
        return latest
    }

    private fun thermalStatusLabel(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "UNAVAILABLE"
        return when (powerManager?.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "NONE"
            PowerManager.THERMAL_STATUS_LIGHT -> "LIGHT"
            PowerManager.THERMAL_STATUS_MODERATE -> "MODERATE"
            PowerManager.THERMAL_STATUS_SEVERE -> "SEVERE"
            PowerManager.THERMAL_STATUS_CRITICAL -> "CRITICAL"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "EMERGENCY"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "SHUTDOWN"
            else -> "UNAVAILABLE"
        }
    }

    private companion object {
        const val KILOBYTES_PER_MEGABYTE = 1024.0
        const val BYTES_PER_MEGABYTE = 1024.0 * 1024.0
    }
}
