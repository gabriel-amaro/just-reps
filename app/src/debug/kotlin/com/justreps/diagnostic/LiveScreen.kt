package com.justreps.diagnostic

import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.justreps.JustRepsApplication
import com.justreps.core.engine.EngineLogEntry
import com.justreps.core.engine.WorkoutEngine
import com.justreps.core.model.CountMode
import com.justreps.core.model.SensorType
import com.justreps.core.session.SessionInput
import com.justreps.core.session.SessionState
import com.justreps.dev.CsvSessionRecorder
import com.justreps.dev.DiagStore
import com.justreps.session.SensorConfig
import com.justreps.ui.theme.JrColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/** What the live screen shows, refreshed ~8×/s from the sensor coroutine. */
private data class LiveView(
    val signal: DoubleArray = DoubleArray(0),
    val threshold: Double? = null,
    val accelMag: DoubleArray = DoubleArray(0),
    val gyroMag: DoubleArray = DoubleArray(0),
    val debug: Map<String, String> = emptyMap(),
    val phase: String = "-",
    val reps: Int = 0,
    val sets: List<Int> = emptyList(),
    val log: List<String> = emptyList(),
    val rateHz: Double = 0.0,
    val lastLatencyMs: Long? = null,
)

/**
 * Runs its own engine on live sensors (independent from any workout) so detectors can be watched
 * and tuned. Recording writes raw samples plus every detector/state event to CSV.
 */
@Composable
fun LiveScreen(app: JustRepsApplication, store: DiagStore) {
    var mode by remember { mutableStateOf(CountMode.MOTION) }
    var recording by remember { mutableStateOf<CsvSessionRecorder?>(null) }
    var view by remember { mutableStateOf(LiveView()) }
    var running by remember { mutableStateOf(true) }

    LaunchedEffect(mode, running) {
        if (!running) return@LaunchedEffect
        val params = store.loadParams()
        val start = SystemClock.elapsedRealtimeNanos()
        val engine = WorkoutEngine(params, SessionState(mode, 60_000, start))
        val log = ArrayDeque<String>()
        var latency: Long? = null
        engine.log = { e: EngineLogEntry ->
            val line = "%.1f %s %s".format((e.tNanos - start) / 1e9, e.kind, e.detail)
            log.addFirst(line); while (log.size > 30) log.removeLast()
            recording?.onLog(e)
        }
        engine.onDetectorReps = { ev ->
            // Detection latency: from the moment the rep happened to the moment it was recognised.
            latency = (ev.detectedAtNanos - ev.repTimesNanos.last()) / 1_000_000
        }
        val accelRing = ArrayDeque<Double>(); val gyroRing = ArrayDeque<Double>(); val tapRing = ArrayDeque<Double>()
        var count = 0; var windowStart = SystemClock.elapsedRealtime(); var rate = 0.0
        var lastPublish = 0L
        // Detectors run off the main thread; Compose state writes are thread-safe snapshots.
        withContext(Dispatchers.Default) { app.sensors.samples(SensorConfig.forMode(mode)).collect { s ->
            recording?.onSample(s)
            val effects = engine.onSample(s)
            if (effects.isNotEmpty()) app.haptics.rep().also { engine.suppressDetection(s.tNanos + (it + 120) * 1_000_000) }
            val mag = sqrt(s.x.toDouble() * s.x + s.y.toDouble() * s.y + s.z.toDouble() * s.z)
            if (s.type == SensorType.ACCEL) {
                accelRing.addLast(mag); if (accelRing.size > 300) accelRing.removeFirst()
                tapRing.addLast(engine.tap.currentMagnitude()); if (tapRing.size > 300) tapRing.removeFirst()
                count++
            } else {
                gyroRing.addLast(mag); if (gyroRing.size > 300) gyroRing.removeFirst()
            }
            val nowMs = SystemClock.elapsedRealtime()
            if (nowMs - windowStart >= 2000) { rate = count * 1000.0 / (nowMs - windowStart); count = 0; windowStart = nowMs }
            engine.tick(s.tNanos)
            if (nowMs - lastPublish >= 120) {
                lastPublish = nowMs
                val (sig, thr) = if (mode == CountMode.MOTION) {
                    engine.motion.debugSignal()?.let { (x, t) -> x.takeLast(250).toDoubleArray() to t } ?: (DoubleArray(0) to null)
                } else tapRing.toDoubleArray() to engine.tap.peakThreshold
                val st = engine.state
                view = LiveView(
                    signal = sig, threshold = thr,
                    accelMag = accelRing.toDoubleArray(), gyroMag = gyroRing.toDoubleArray(),
                    debug = engine.debugInfo(), phase = st.phase.name, reps = st.currentReps,
                    sets = st.completedSets.map { it.reps }, log = log.toList(), rateHz = rate,
                    lastLatencyMs = latency,
                )
            }
        } }
    }
    DisposableEffect(Unit) { onDispose { recording?.close(null) } }

    val list = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = list) { pad ->
        TransformingLazyColumn(state = list, contentPadding = pad) {
            item { ListHeader { Text("${modeLabel(mode)} · ${view.phase}", color = JrColors.accentFor(null)) } }
            item {
                Text(
                    "reps ${view.reps}   sets ${view.sets}\naccel %.0f Hz   latency %s".format(view.rateHz, view.lastLatencyMs?.let { "$it ms" } ?: "-"),
                    fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                Text(if (mode == CountMode.MOTION) "projected signal / prominence thr" else "high-pass |a| / peak thr", fontSize = 10.sp, color = JrColors.Secondary)
            }
            item { SignalPlot(view.signal, view.threshold, JrColors.Active, Modifier.fillMaxWidth().height(70.dp).padding(horizontal = 6.dp)) }
            item { Text("|accel|  (m/s²)", fontSize = 10.sp, color = JrColors.Secondary) }
            item { SignalPlot(view.accelMag, null, JrColors.Rest, Modifier.fillMaxWidth().height(45.dp).padding(horizontal = 6.dp)) }
            item { Text("|gyro|  (rad/s)", fontSize = 10.sp, color = JrColors.Secondary) }
            item { SignalPlot(view.gyroMag, null, JrColors.Ready, Modifier.fillMaxWidth().height(45.dp).padding(horizontal = 6.dp)) }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(
                        onClick = {
                            recording?.close(null); recording = null
                            mode = if (mode == CountMode.MOTION) CountMode.TAP else CountMode.MOTION
                        },
                        modifier = Modifier.weight(1f),
                        label = { Text(if (mode == CountMode.MOTION) "→ Tap" else "→ Motion", fontSize = 12.sp) },
                    )
                    FilledTonalButton(
                        onClick = { running = false; running = true },
                        modifier = Modifier.weight(1f),
                        label = { Text("Reset", fontSize = 12.sp) },
                    )
                }
            }
            item {
                Button(
                    onClick = {
                        val r = recording
                        if (r == null) {
                            recording = CsvSessionRecorder.open(store.newRecordingFile("live-${mode.name.lowercase()}"), mapOf(
                                "mode" to mode.name,
                                "device" to "${Build.MANUFACTURER} ${Build.MODEL}",
                                "source" to "diagnostic-live",
                            ))
                        } else {
                            r.close(null); recording = null
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (recording == null) "● Record CSV" else "■ Stop recording") },
                )
            }
            item {
                Text(view.debug.entries.joinToString("\n") { "${it.key}: ${it.value}" }, fontSize = 10.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp))
            }
            item { Text("Events", fontSize = 11.sp, color = JrColors.Secondary) }
            items(view.log) { line -> Text(line, fontSize = 10.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) }
        }
    }
}
