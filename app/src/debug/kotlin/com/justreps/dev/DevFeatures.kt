package com.justreps.dev

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import com.justreps.core.engine.EngineLogEntry
import com.justreps.core.model.ImuSample
import com.justreps.core.params.DetectorParams
import com.justreps.core.replay.RecordedEvent
import com.justreps.core.replay.SensorCsv
import com.justreps.core.session.SessionState
import com.justreps.session.SessionRecorder
import java.io.BufferedWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Debug build: parameters can be tuned without rebuilding (diagnostic screen, or
 * `adb push params.json /sdcard/Android/data/com.justreps/files/params.json`), and real workouts can
 * be recorded to CSV for replay on the desktop.
 */
object DevFeatures {
    const val ENABLED = true

    fun detectorParams(context: Context): DetectorParams = DiagStore(context).loadParams()

    fun createRecorder(context: Context, state: SessionState): SessionRecorder? {
        val store = DiagStore(context)
        if (!store.recordWorkouts) return null
        return CsvSessionRecorder.open(store.newRecordingFile("workout"), mapOf(
            "mode" to state.mode.name,
            "restMs" to state.restDurationMs.toString(),
            "device" to "${Build.MANUFACTURER} ${Build.MODEL}",
            "source" to "workout",
            "params" to "see params.json at time of recording",
        ))
    }
}

/** Where diagnostic data lives on the watch. */
class DiagStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("diag", Context.MODE_PRIVATE)

    /** External app files dir: reachable with `adb pull` without root. */
    val baseDir: File get() = context.getExternalFilesDir(null) ?: context.filesDir
    val paramsFile: File get() = File(baseDir, "params.json")
    val recordingsDir: File get() = File(baseDir, "recordings").apply { mkdirs() }

    var recordWorkouts: Boolean
        get() = prefs.getBoolean("record_workouts", false)
        set(v) { prefs.edit { putBoolean("record_workouts", v) } }

    fun loadParams(): DetectorParams = try {
        if (paramsFile.exists()) DetectorParams.fromJson(paramsFile.readText()) else DetectorParams()
    } catch (t: Throwable) {
        DetectorParams()
    }

    fun saveParams(p: DetectorParams) { paramsFile.writeText(p.toJson()) }

    fun resetParams() { paramsFile.delete() }

    fun newRecordingFile(prefix: String): File {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
        return File(recordingsDir, "$prefix-$stamp.csv")
    }

    fun recordings(): List<File> = recordingsDir.listFiles { f -> f.extension == "csv" }?.sortedByDescending { it.lastModified() } ?: emptyList()
}

/** Writes samples and engine events in the [SensorCsv] format. */
class CsvSessionRecorder private constructor(private val file: File, private val w: BufferedWriter) : SessionRecorder {
    private var closed = false

    companion object {
        fun open(file: File, meta: Map<String, String>): CsvSessionRecorder {
            file.parentFile?.mkdirs()
            val w = file.bufferedWriter(bufferSize = 64 * 1024)
            SensorCsv.writeHeader(w, meta)
            return CsvSessionRecorder(file, w)
        }
    }

    @Synchronized override fun onSample(sample: ImuSample) { if (!closed) SensorCsv.writeSample(w, sample) }

    @Synchronized override fun onLog(entry: EngineLogEntry) {
        if (!closed) SensorCsv.writeEvent(w, RecordedEvent(entry.tNanos, "${entry.kind}:${entry.detail}"))
    }

    @Synchronized fun mark(tNanos: Long, label: String) { if (!closed) SensorCsv.writeEvent(w, RecordedEvent(tNanos, label)) }

    @Synchronized override fun close(finalState: SessionState?) {
        if (closed) return
        closed = true
        finalState?.let { s ->
            SensorCsv.writeTrailingMeta(w, mapOf("detectedReps" to s.completedSets.joinToString(",") { it.reps.toString() }))
        }
        w.flush(); w.close()
    }

    /** Appends ground truth entered after recording ("12,10,8"). */
    fun path(): File = file
}

/** Appends ground truth to an existing recording (diagnostic screen, after the set). */
fun appendGroundTruth(file: File, sets: List<Int>) {
    file.appendText("# groundTruthReps=${sets.joinToString(",")}\n")
}
