package com.justreps.core.signal

import com.justreps.core.model.ImuSample
import com.justreps.core.model.SensorType

/** One resampled IMU frame on a uniform time grid. Gyro values are zero when no gyroscope exists. */
data class ImuFrame(
    val tNanos: Long,
    val ax: Double, val ay: Double, val az: Double,
    val gx: Double, val gy: Double, val gz: Double,
    /** True when the gyro values are real (gyroscope present and fresh). */
    val hasGyro: Boolean,
)

/**
 * Turns two irregular streams (accelerometer, gyroscope) into frames at a fixed rate by linear
 * interpolation. Sensor rates differ between watches, so every detector downstream sees the same grid.
 *
 * If the gyroscope is missing, or stops delivering for longer than [gyroStaleNanos], frames are emitted
 * from the accelerometer alone with zero angular velocity.
 */
class UniformResampler(
    rateHz: Double,
    private val gyroStaleNanos: Long = 250_000_000L,
) {
    private val stepNanos: Long = (1e9 / rateHz).toLong()
    private var nextT: Long = Long.MIN_VALUE

    private var aPrev: ImuSample? = null
    private var aLast: ImuSample? = null
    private var gPrev: ImuSample? = null
    private var gLast: ImuSample? = null

    fun reset() {
        nextT = Long.MIN_VALUE
        aPrev = null; aLast = null; gPrev = null; gLast = null
    }

    /** Feeds one sample and returns any frames that became computable. */
    fun push(s: ImuSample): List<ImuFrame> {
        when (s.type) {
            SensorType.ACCEL -> {
                if (aLast != null && s.tNanos <= aLast!!.tNanos) return emptyList()
                aPrev = aLast; aLast = s
            }
            SensorType.GYRO -> {
                if (gLast != null && s.tNanos <= gLast!!.tNanos) return emptyList()
                gPrev = gLast; gLast = s
            }
        }
        val a1 = aLast ?: return emptyList()
        if (nextT == Long.MIN_VALUE) {
            nextT = a1.tNanos
        }
        val out = ArrayList<ImuFrame>(2)
        while (true) {
            val a0 = aPrev
            // Need accelerometer data that brackets nextT (or exactly at it for the first frame).
            if (nextT > a1.tNanos) break
            if (a0 == null && nextT != a1.tNanos) break
            val gyroUsable = gLast != null && (a1.tNanos - gLast!!.tNanos) < gyroStaleNanos
            if (gyroUsable && nextT > gLast!!.tNanos) {
                // Wait for gyro to catch up unless it is stale.
                break
            }
            val (ax, ay, az) = interp(a0, a1, nextT)
            val (gx, gy, gz) = if (gyroUsable) interp(gPrev, gLast!!, nextT) else Triple(0.0, 0.0, 0.0)
            out += ImuFrame(nextT, ax, ay, az, gx, gy, gz, gyroUsable)
            nextT += stepNanos
        }
        return out
    }

    private fun interp(p: ImuSample?, q: ImuSample, t: Long): Triple<Double, Double, Double> {
        if (p == null || q.tNanos == p.tNanos || t >= q.tNanos) {
            return Triple(q.x.toDouble(), q.y.toDouble(), q.z.toDouble())
        }
        if (t <= p.tNanos) return Triple(p.x.toDouble(), p.y.toDouble(), p.z.toDouble())
        val f = (t - p.tNanos).toDouble() / (q.tNanos - p.tNanos).toDouble()
        return Triple(
            p.x + (q.x - p.x) * f,
            p.y + (q.y - p.y) * f,
            p.z + (q.z - p.z) * f,
        )
    }
}
