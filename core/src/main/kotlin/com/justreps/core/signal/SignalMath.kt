package com.justreps.core.signal

import kotlin.math.abs
import kotlin.math.sqrt

/** Small numeric helpers shared by the detectors. All allocation-light and Android-free. */
object SignalMath {

    fun mean(x: DoubleArray, from: Int = 0, to: Int = x.size): Double {
        if (to <= from) return 0.0
        var s = 0.0
        for (i in from until to) s += x[i]
        return s / (to - from)
    }

    fun std(x: DoubleArray, from: Int = 0, to: Int = x.size): Double {
        if (to - from < 2) return 0.0
        val m = mean(x, from, to)
        var s = 0.0
        for (i in from until to) {
            val d = x[i] - m
            s += d * d
        }
        return sqrt(s / (to - from))
    }

    fun rms(x: DoubleArray, from: Int = 0, to: Int = x.size): Double {
        if (to <= from) return 0.0
        var s = 0.0
        for (i in from until to) s += x[i] * x[i]
        return sqrt(s / (to - from))
    }

    fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val s = values.sorted()
        val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2.0
    }

    fun medianLong(values: List<Long>): Long {
        if (values.isEmpty()) return 0
        val s = values.sorted()
        val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2
    }

    /** Percentile (0..1) by sorting a copy; fine for window-sized arrays. */
    fun percentile(x: DoubleArray, p: Double): Double {
        if (x.isEmpty()) return 0.0
        val s = x.copyOf()
        s.sort()
        val idx = (p * (s.size - 1)).coerceIn(0.0, (s.size - 1).toDouble())
        val lo = idx.toInt()
        val hi = minOf(lo + 1, s.size - 1)
        val f = idx - lo
        return s[lo] * (1 - f) + s[hi] * f
    }

    /** Centered moving average with the given odd/even width (edges use the available samples). */
    fun movingAverage(x: DoubleArray, width: Int): DoubleArray {
        if (width <= 1 || x.isEmpty()) return x.copyOf()
        val out = DoubleArray(x.size)
        val half = width / 2
        val prefix = DoubleArray(x.size + 1)
        for (i in x.indices) prefix[i + 1] = prefix[i] + x[i]
        for (i in x.indices) {
            val a = maxOf(0, i - half)
            val b = minOf(x.size, i + half + 1)
            out[i] = (prefix[b] - prefix[a]) / (b - a)
        }
        return out
    }

    fun demean(x: DoubleArray): DoubleArray {
        val m = mean(x)
        return DoubleArray(x.size) { x[it] - m }
    }

    /**
     * Principal axis (unit vector) of a 3D point cloud, via power iteration on its covariance.
     * Returns null when the cloud has (almost) no variance.
     */
    fun principalAxis(xs: DoubleArray, ys: DoubleArray, zs: DoubleArray, previous: DoubleArray? = null): DoubleArray? {
        val n = xs.size
        if (n < 3) return null
        val mx = mean(xs); val my = mean(ys); val mz = mean(zs)
        var cxx = 0.0; var cxy = 0.0; var cxz = 0.0; var cyy = 0.0; var cyz = 0.0; var czz = 0.0
        for (i in 0 until n) {
            val dx = xs[i] - mx; val dy = ys[i] - my; val dz = zs[i] - mz
            cxx += dx * dx; cxy += dx * dy; cxz += dx * dz
            cyy += dy * dy; cyz += dy * dz; czz += dz * dz
        }
        val trace = cxx + cyy + czz
        if (trace < 1e-12) return null
        // Start from the previous axis when available: faster and keeps continuity.
        var v = previous?.copyOf() ?: doubleArrayOf(1.0, 1.0, 1.0)
        repeat(30) {
            val nx = cxx * v[0] + cxy * v[1] + cxz * v[2]
            val ny = cxy * v[0] + cyy * v[1] + cyz * v[2]
            val nz = cxz * v[0] + cyz * v[1] + czz * v[2]
            val norm = sqrt(nx * nx + ny * ny + nz * nz)
            if (norm < 1e-18) return null
            v = doubleArrayOf(nx / norm, ny / norm, nz / norm)
        }
        // Keep the sign stable between windows so peaks keep their polarity.
        if (previous != null && dot(v, previous) < 0) {
            v = doubleArrayOf(-v[0], -v[1], -v[2])
        }
        return v
    }

    fun dot(a: DoubleArray, b: DoubleArray): Double = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    data class Periodicity(val score: Double, val lagSamples: Int)

    /**
     * Normalised autocorrelation of [x] at one [lag]: Σ x[i]·x[i+lag] / √(Σ x[i]² · Σ x[i+lag]²) over the
     * overlapping part. 1 = the signal repeats after [lag] samples, −1 = it is inverted after [lag].
     */
    fun autocorrelation(x: DoubleArray, lag: Int): Double {
        val n = x.size
        if (lag <= 0 || lag >= n) return 0.0
        var num = 0.0; var ea = 0.0; var eb = 0.0
        for (i in 0 until n - lag) {
            val a = x[i]; val b = x[i + lag]
            num += a * b; ea += a * a; eb += b * b
        }
        val den = sqrt(ea * eb)
        return if (den > 1e-12) num / den else 0.0
    }

    /** Pearson correlation of two equally long series (0 when either is flat). */
    fun correlation(a: DoubleArray, b: DoubleArray): Double {
        val n = minOf(a.size, b.size)
        if (n < 3) return 0.0
        val ma = mean(a, 0, n); val mb = mean(b, 0, n)
        var num = 0.0; var ea = 0.0; var eb = 0.0
        for (i in 0 until n) {
            val da = a[i] - ma; val db = b[i] - mb
            num += da * db; ea += da * da; eb += db * db
        }
        val den = sqrt(ea * eb)
        return if (den > 1e-12) num / den else 0.0
    }

    /**
     * Normalised autocorrelation peak within [minLag, maxLag]. Prefers the shortest lag whose score is
     * within 85 % of the best, so the fundamental period wins over its multiples.
     */
    fun periodicity(x: DoubleArray, minLag: Int, maxLag: Int): Periodicity {
        val n = x.size
        val hi = minOf(maxLag, n - 2)
        if (hi <= minLag || minLag < 1) return Periodicity(0.0, 0)
        val r = DoubleArray(hi + 2)
        for (lag in (minLag - 1)..(hi + 1)) r[lag] = autocorrelation(x, lag)
        // Only true local maxima count; the boundary lags are excluded.
        var best = 0.0
        for (lag in minLag..hi) {
            if (lag - 1 < 1) continue
            val isLocalMax = r[lag] > r[lag - 1] && r[lag] >= r[lag + 1]
            if (isLocalMax && r[lag] > best) best = r[lag]
        }
        if (best <= 0.0) return Periodicity(0.0, 0)
        for (lag in minLag..hi) {
            if (lag - 1 < 1) continue
            val isLocalMax = r[lag] > r[lag - 1] && r[lag] >= r[lag + 1]
            if (isLocalMax && r[lag] >= 0.85 * best) return Periodicity(r[lag], lag)
        }
        // No genuine peak (monotonic decay = slow drift, not repetition).
        return Periodicity(0.0, 0)
    }
}
