package com.justreps.core.signal

/**
 * Estimates the gravity vector in the device frame.
 *
 * With a gyroscope, the previous estimate is rotated by the measured angular velocity
 * (dg/dt = g × ω) and then pulled slowly toward the accelerometer reading (complementary filter).
 * This follows fast wrist rotations without mistaking them for linear acceleration.
 * Without a gyroscope it falls back to a first-order low-pass.
 */
class GravityFilter(private val tauSeconds: Double, private val tauNoGyroSeconds: Double) {
    var gx = 0.0; private set
    var gy = 0.0; private set
    var gz = 0.0; private set
    private var initialised = false

    fun reset() { initialised = false }

    fun update(ax: Double, ay: Double, az: Double, wx: Double, wy: Double, wz: Double, dt: Double, hasGyro: Boolean) {
        if (!initialised) {
            gx = ax; gy = ay; gz = az
            initialised = true
            return
        }
        if (hasGyro) {
            // Rotate the gravity estimate: g' = g + (g × ω) dt
            val cx = gy * wz - gz * wy
            val cy = gz * wx - gx * wz
            val cz = gx * wy - gy * wx
            gx += cx * dt; gy += cy * dt; gz += cz * dt
            val k = (dt / tauSeconds).coerceAtMost(1.0)
            gx += (ax - gx) * k; gy += (ay - gy) * k; gz += (az - gz) * k
        } else {
            val k = (dt / (tauNoGyroSeconds + dt))
            gx += (ax - gx) * k; gy += (ay - gy) * k; gz += (az - gz) * k
        }
    }
}
