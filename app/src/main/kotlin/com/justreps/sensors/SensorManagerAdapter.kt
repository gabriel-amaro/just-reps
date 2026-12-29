package com.justreps.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import com.justreps.core.model.ImuSample
import com.justreps.core.model.SensorType
import com.justreps.session.SampleSource
import com.justreps.session.SensorConfig
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlin.math.abs

/**
 * Accelerometer + gyroscope as a cold Flow. Sensors are registered only while the flow is collected,
 * so nothing runs outside a workout. Callbacks arrive on a dedicated high-priority thread.
 *
 * Timestamps: `SensorEvent.timestamp` is expected in the `elapsedRealtimeNanos` base. If a device
 * reports another base, a constant offset measured on the first event maps it back, so the timer and
 * the detectors share one monotonic clock.
 */
class SensorManagerAdapter(context: Context) : SampleSource {
    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accel: Sensor? = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyro: Sensor? = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    override val hasAccelerometer: Boolean get() = accel != null
    override val hasGyroscope: Boolean get() = gyro != null

    override fun samples(config: SensorConfig): Flow<ImuSample> = callbackFlow {
        val thread = HandlerThread("justreps-imu", Process.THREAD_PRIORITY_MORE_FAVORABLE).apply { start() }
        val handler = Handler(thread.looper)
        var offset: Long? = null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val off = offset ?: run {
                    val d = SystemClock.elapsedRealtimeNanos() - event.timestamp
                    (if (abs(d) < 1_000_000_000L) 0L else d).also { offset = it }
                }
                val type = if (event.sensor.type == Sensor.TYPE_GYROSCOPE) SensorType.GYRO else SensorType.ACCEL
                trySend(ImuSample(event.timestamp + off, type, event.values[0], event.values[1], event.values[2]))
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        accel?.let { sm.registerListener(listener, it, config.samplingPeriodUs, config.maxReportLatencyUs, handler) }
        gyro?.let { sm.registerListener(listener, it, config.samplingPeriodUs, config.maxReportLatencyUs, handler) }
        awaitClose {
            sm.unregisterListener(listener)
            thread.quitSafely()
        }
    }.buffer(4096)
}

/** Monotonic clock in the sensor timestamp base. */
object AndroidClock : com.justreps.session.MonotonicClock {
    override fun nowNanos(): Long = SystemClock.elapsedRealtimeNanos()
}
