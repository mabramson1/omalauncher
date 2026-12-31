package dev.omalauncher.system

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.annotation.MainThread
import kotlin.math.sqrt

internal fun buzz(context: Context) {
    val vibrator = context.getSystemService(Vibrator::class.java) ?: return
    if (vibrator.hasVibrator()) runCatching { vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 60, 80, 60), -1)) }
}

class ShakeToStop(
    private val context: Context,
    private val shaken: () -> Unit,
) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private var on = false
    private val jolts = ArrayDeque<Long>()
    private var lastJolt = 0L
    private var lastShake = 0L

    @MainThread
    fun listen(want: Boolean) {
        if (want == on) return
        val accelerometer = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        on = want
        if (want) sensors.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME) else sensors.unregisterListener(this)
        jolts.clear()
    }

    override fun onSensorChanged(event: SensorEvent) {
        val (x, y, z) = event.values
        val force = sqrt(x * x + y * y + z * z) - SensorManager.GRAVITY_EARTH
        val now = SystemClock.uptimeMillis()
        if (force < JOLT || now - lastJolt < BETWEEN_MS) return
        lastJolt = now
        jolts.addLast(now)
        while (jolts.isNotEmpty() && now - jolts.first() > WITHIN_MS) jolts.removeFirst()
        if (jolts.size >= JOLTS && now - lastShake > AGAIN_MS) {
            lastShake = now
            jolts.clear()
            buzz(context)
            shaken()
        }
    }

    override fun onAccuracyChanged(
        sensor: Sensor?,
        accuracy: Int,
    ) = Unit

    private companion object {
        const val JOLT = 13f
        const val JOLTS = 3
        const val BETWEEN_MS = 120L
        const val WITHIN_MS = 1_000L
        const val AGAIN_MS = 1_500L
    }
}
