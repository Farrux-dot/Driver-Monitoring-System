package com.example.dms.alerts

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.example.dms.core.alerts.AlertLevel

internal data class AlertSignalResult(
    val audioStarted: Boolean,
    val vibrationStarted: Boolean,
)

/** Android-only output adapter; risk and alert timing remain in pure Kotlin. */
internal class AndroidAlertSignalEmitter(
    context: Context,
) : AutoCloseable {
    private val toneGenerator = runCatching {
        ToneGenerator(AudioManager.STREAM_ALARM, TONE_VOLUME_PERCENT)
    }.getOrNull()
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        context.getSystemService(Vibrator::class.java)
    }

    fun emit(level: AlertLevel): AlertSignalResult {
        require(level >= AlertLevel.AUDIO) { "Device output requires alert level 2 or 3." }
        val durationMs = if (level == AlertLevel.PERSISTENT) {
            LEVEL_3_TONE_DURATION_MS
        } else {
            LEVEL_2_TONE_DURATION_MS
        }
        val audioStarted = runCatching {
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, durationMs) == true
        }.getOrDefault(false)
        val vibrationStarted = runCatching {
            val output = vibrator
            if (output?.hasVibrator() != true) return@runCatching false
            val pattern = if (level == AlertLevel.PERSISTENT) {
                longArrayOf(0L, 250L, 120L, 250L)
            } else {
                longArrayOf(0L, 250L)
            }
            output.vibrate(VibrationEffect.createWaveform(pattern, NO_REPEAT))
            true
        }.getOrDefault(false)
        return AlertSignalResult(audioStarted, vibrationStarted)
    }

    fun cancel() {
        runCatching { toneGenerator?.stopTone() }
        runCatching { vibrator?.cancel() }
    }

    override fun close() {
        cancel()
        runCatching { toneGenerator?.release() }
    }

    private companion object {
        const val TONE_VOLUME_PERCENT = 85
        const val LEVEL_2_TONE_DURATION_MS = 350
        const val LEVEL_3_TONE_DURATION_MS = 700
        const val NO_REPEAT = -1
    }
}
