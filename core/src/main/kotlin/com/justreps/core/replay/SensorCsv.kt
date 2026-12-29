package com.justreps.core.replay

import com.justreps.core.model.ImuSample
import com.justreps.core.model.SensorType
import java.io.BufferedReader
import java.io.Writer

/** A diagnostic event row in a recording (rep detected, state change, user marker). */
data class RecordedEvent(val tNanos: Long, val label: String)

/**
 * A sensor recording as written by the diagnostic mode.
 *
 * Format (UTF-8 CSV):
 * ```
 * # just-reps recording v1
 * # mode=MOTION
 * # groundTruthReps=12,10,8
 * t_ns,type,x,y,z,label
 * 81234567890,A,0.12,9.79,0.31,
 * 81234570000,G,0.01,-0.02,0.00,
 * 81235000000,E,0,0,0,REP:3
 * ```
 * type: A = accelerometer (m/s²), G = gyroscope (rad/s), E = event (label column used).
 */
data class Recording(
    val meta: Map<String, String>,
    val samples: List<ImuSample>,
    val events: List<RecordedEvent>,
) {
    /** Ground truth per set, if the user entered it ("12,10,8"). */
    val groundTruthSets: List<Int>
        get() = meta["groundTruthReps"]?.split(',')?.mapNotNull { it.trim().toIntOrNull() } ?: emptyList()
}

object SensorCsv {
    const val HEADER = "t_ns,type,x,y,z,label"

    fun writeHeader(w: Writer, meta: Map<String, String>) {
        w.write("# just-reps recording v1\n")
        for ((k, v) in meta) w.write("# $k=$v\n")
        w.write(HEADER); w.write("\n")
    }

    fun writeSample(w: Writer, s: ImuSample) {
        val type = if (s.type == SensorType.ACCEL) 'A' else 'G'
        w.write("${s.tNanos},$type,${fmt(s.x)},${fmt(s.y)},${fmt(s.z)},\n")
    }

    fun writeEvent(w: Writer, e: RecordedEvent) {
        w.write("${e.tNanos},E,0,0,0,${e.label.replace(',', ';').replace('\n', ' ')}\n")
    }

    /** Writes meta as trailing comment lines (used for ground truth entered after recording). */
    fun writeTrailingMeta(w: Writer, meta: Map<String, String>) {
        for ((k, v) in meta) w.write("# $k=$v\n")
    }

    private fun fmt(v: Float): String = "%.5f".format(java.util.Locale.ROOT, v)

    fun read(reader: BufferedReader): Recording {
        val meta = LinkedHashMap<String, String>()
        val samples = ArrayList<ImuSample>()
        val events = ArrayList<RecordedEvent>()
        reader.forEachLine { raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEachLine
            if (line.startsWith("#")) {
                val body = line.removePrefix("#").trim()
                val eq = body.indexOf('=')
                if (eq > 0) meta[body.substring(0, eq).trim()] = body.substring(eq + 1).trim()
                return@forEachLine
            }
            if (line.startsWith("t_ns")) return@forEachLine
            val parts = line.split(',')
            if (parts.size < 5) return@forEachLine
            val t = parts[0].toLongOrNull() ?: return@forEachLine
            when (parts[1]) {
                "A", "G" -> samples += ImuSample(
                    t,
                    if (parts[1] == "A") SensorType.ACCEL else SensorType.GYRO,
                    parts[2].toFloat(), parts[3].toFloat(), parts[4].toFloat(),
                )
                "E" -> events += RecordedEvent(t, parts.getOrElse(5) { "" })
            }
        }
        // Accel and gyro arrive on separate callbacks; a stable sort keeps per-sensor order.
        samples.sortBy { it.tNanos }
        return Recording(meta, samples, events)
    }
}
