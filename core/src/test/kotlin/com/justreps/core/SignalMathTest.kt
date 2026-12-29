package com.justreps.core

import com.justreps.core.model.ImuSample
import com.justreps.core.model.SensorType
import com.justreps.core.signal.SignalMath
import com.justreps.core.signal.UniformResampler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class SignalMathTest {

    @Test fun periodicityFindsFundamentalOfSine() {
        val fs = 25.0
        val x = DoubleArray(300) { sin(2 * PI * it / fs / 1.6) }
        val p = SignalMath.periodicity(x, 8, 120)
        assertEquals(1.6, p.lagSamples / fs, 0.08)
        assertTrue(p.score > 0.9)
    }

    @Test fun autocorrelationIsInvertedAfterHalfAPeriod() {
        val x = DoubleArray(400) { sin(2 * PI * it / 40.0) }
        assertEquals(-1.0, SignalMath.autocorrelation(x, 20), 0.02)
        assertEquals(1.0, SignalMath.autocorrelation(x, 40), 0.02)
        assertEquals(0.0, SignalMath.autocorrelation(x, 0), 1e-12)
    }

    @Test fun correlationSign() {
        val a = DoubleArray(100) { sin(it / 7.0) }
        val b = DoubleArray(100) { -3 * a[it] + 1 }
        assertEquals(-1.0, SignalMath.correlation(a, b), 1e-9)
        assertEquals(1.0, SignalMath.correlation(a, a), 1e-9)
    }

    @Test fun periodicityIsLowForNoise() {
        val r = kotlin.random.Random(3)
        val x = DoubleArray(300) { r.nextDouble(-1.0, 1.0) }
        assertTrue(SignalMath.periodicity(x, 8, 120).score < 0.35)
    }

    @Test fun principalAxisFollowsDominantDirection() {
        val n = 200
        val xs = DoubleArray(n) { 0.6 * sin(it / 10.0) }
        val ys = DoubleArray(n) { 0.8 * sin(it / 10.0) }
        val zs = DoubleArray(n) { 0.01 * sin(it / 3.0) }
        val axis = SignalMath.principalAxis(xs, ys, zs)
        assertNotNull(axis)
        assertEquals(0.6, abs(axis!![0]), 0.02)
        assertEquals(0.8, abs(axis[1]), 0.02)
        // Sign follows the previous axis.
        val flipped = SignalMath.principalAxis(xs, ys, zs, doubleArrayOf(-axis[0], -axis[1], -axis[2]))!!
        assertTrue(SignalMath.dot(flipped, axis) < 0)
    }

    @Test fun movingAverageAndPercentile() {
        val x = doubleArrayOf(0.0, 0.0, 3.0, 0.0, 0.0)
        assertEquals(1.0, SignalMath.movingAverage(x, 3)[2], 1e-9)
        assertEquals(2.0, SignalMath.percentile(doubleArrayOf(1.0, 2.0, 3.0), 0.5), 1e-9)
        assertEquals(2.5, SignalMath.median(listOf(4.0, 1.0, 2.0, 3.0)), 1e-9)
    }

    @Test fun resamplerProducesUniformFramesAndInterpolates() {
        val r = UniformResampler(50.0)
        val frames = ArrayList<com.justreps.core.signal.ImuFrame>()
        for (i in 0 until 200) {
            val t = i * 10_000_000L + (if (i % 2 == 0) 300_000L else -200_000L)
            frames += r.push(ImuSample(t, SensorType.ACCEL, i.toFloat(), 0f, 9.8f))
            frames += r.push(ImuSample(t + 3_000_000L, SensorType.GYRO, 1f, 0f, 0f))
        }
        assertTrue(frames.size in 95..100)
        frames.zipWithNext { a, b -> assertEquals(20_000_000L, b.tNanos - a.tNanos) }
        assertTrue(frames.drop(1).all { it.hasGyro })
        // ax grows by 1 per 10 ms → 2 per frame.
        assertEquals(2.0, frames[10].ax - frames[9].ax, 0.15)
    }

    @Test fun resamplerWorksWithoutGyro() {
        val r = UniformResampler(50.0)
        var n = 0
        for (i in 0 until 100) n += r.push(ImuSample(i * 10_000_000L, SensorType.ACCEL, 0f, 0f, 9.8f)).count { !it.hasGyro }
        assertTrue(n >= 48)
    }
}
