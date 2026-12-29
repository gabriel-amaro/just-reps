package com.justreps.core.model

import kotlinx.serialization.Serializable

/** Inertial sensor kinds the detectors consume. */
enum class SensorType { ACCEL, GYRO }

/**
 * One raw IMU reading.
 *
 * @param tNanos monotonic timestamp in nanoseconds (Android `elapsedRealtimeNanos` base).
 * @param x,y,z  device-frame values: m/s² (accelerometer, gravity included) or rad/s (gyroscope).
 */
data class ImuSample(
    val tNanos: Long,
    val type: SensorType,
    val x: Float,
    val y: Float,
    val z: Float,
)

/** How reps are counted. */
@Serializable
enum class CountMode { MOTION, TAP }

/** User-facing Tap sensitivity; scales the impact thresholds. */
@Serializable
enum class TapSensitivity(val thresholdScale: Double) {
    LOW(1.3),
    MEDIUM(1.0),
    HIGH(0.75),
}

const val NANOS_PER_MS = 1_000_000L
const val NANOS_PER_SECOND = 1_000_000_000L

fun Double.secondsToNanos(): Long = (this * NANOS_PER_SECOND).toLong()
fun Long.nanosToSeconds(): Double = this / NANOS_PER_SECOND.toDouble()
