package com.justreps.diagnostic

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import com.justreps.core.model.CountMode
import com.justreps.core.params.DetectorParams
import com.justreps.core.replay.SensorCsv
import com.justreps.core.replay.SessionReplayer
import com.justreps.dev.DiagStore
import com.justreps.dev.appendGroundTruth
import com.justreps.ui.theme.JrColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File

@Composable
fun DiagMenu(store: DiagStore, onLive: () -> Unit, onRecordings: () -> Unit, onParams: () -> Unit) {
    val list = rememberTransformingLazyColumnState()
    var record by remember { mutableStateOf(store.recordWorkouts) }
    ScreenScaffold(scrollState = list) { pad ->
        TransformingLazyColumn(state = list, contentPadding = pad) {
            item { ListHeader { Text("Diagnostics", color = JrColors.Ready) } }
            item { Button(onClick = onLive, modifier = Modifier.fillMaxWidth(), label = { Text("Live signals") }, secondaryLabel = { Text("Detectors, thresholds, record") }) }
            item { Button(onClick = onRecordings, modifier = Modifier.fillMaxWidth(), label = { Text("Recordings") }, secondaryLabel = { Text("Replay vs ground truth") }) }
            item { Button(onClick = onParams, modifier = Modifier.fillMaxWidth(), label = { Text("Parameters") }, secondaryLabel = { Text("Tune without rebuilding") }) }
            item {
                SwitchButton(
                    checked = record,
                    onCheckedChange = { record = it; store.recordWorkouts = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Record workouts") },
                    secondaryLabel = { Text("CSV of every real session") },
                )
            }
            item {
                Text(
                    store.baseDir.absolutePath,
                    fontSize = 10.sp, color = JrColors.Secondary, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                )
            }
        }
    }
}

/** Signal plot with an optional dashed threshold line. Scales to the visible range. */
@Composable
fun SignalPlot(values: DoubleArray, threshold: Double?, color: Color, modifier: Modifier = Modifier, symmetricThreshold: Boolean = false) {
    Canvas(modifier) {
        if (values.isEmpty()) return@Canvas
        var lo = values.min(); var hi = values.max()
        threshold?.let { lo = minOf(lo, if (symmetricThreshold) -it else 0.0); hi = maxOf(hi, it) }
        if (hi - lo < 1e-6) { hi += 1; lo -= 1 }
        fun y(v: Double) = (size.height * (1 - (v - lo) / (hi - lo))).toFloat()
        val step = size.width / (values.size - 1).coerceAtLeast(1)
        val path = Path()
        values.forEachIndexed { i, v -> if (i == 0) path.moveTo(0f, y(v)) else path.lineTo(i * step, y(v)) }
        drawPath(path, color, style = Stroke(width = 2f))
        threshold?.let {
            val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
            drawLine(JrColors.Ready, Offset(0f, y(it)), Offset(size.width, y(it)), strokeWidth = 1.5f, pathEffect = dash)
        }
    }
}

@Composable
fun RecordingsScreen(store: DiagStore, onOpen: (String) -> Unit) {
    val list = rememberTransformingLazyColumnState()
    val files = remember { store.recordings() }
    ScreenScaffold(scrollState = list) { pad ->
        TransformingLazyColumn(state = list, contentPadding = pad) {
            item { ListHeader { Text("Recordings (${files.size})") } }
            items(files) { f ->
                Button(
                    onClick = { onOpen(f.name) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(f.nameWithoutExtension, fontSize = 12.sp) },
                    secondaryLabel = { Text("%.1f MB".format(f.length() / 1e6)) },
                )
            }
        }
    }
}

/**
 * Replays a recording with the current parameters and compares detected reps with the ground truth,
 * which can be entered here (per set; rotary-free stepper with large buttons).
 */
@Composable
fun RecordingDetailScreen(store: DiagStore, name: String) {
    val file = remember(name) { File(store.recordingsDir, name) }
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf("Replaying…") }
    var truth by remember { mutableStateOf<List<Int>>(emptyList()) }
    var pending by remember { mutableIntStateOf(10) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(name, reload) {
        result = withContext(Dispatchers.Default) {
            runCatching {
                val rec = file.bufferedReader().use { SensorCsv.read(it) }
                truth = rec.groundTruthSets
                val r = SessionReplayer.replay(rec, store.loadParams())
                buildString {
                    append("Mode ${rec.meta["mode"] ?: "?"}, ${rec.samples.size} samples\n")
                    append("Detected: ${r.sets.map { it.reps }} = ${r.totalReps}\n")
                    if (rec.groundTruthSets.isNotEmpty()) {
                        append("Truth: ${rec.groundTruthSets} = ${rec.groundTruthSets.sum()}\n")
                        append("Accuracy %.1f%%".format(100 * (r.accuracyAgainst(rec.groundTruthSets) ?: 0.0)))
                    } else append("No ground truth yet")
                }
            }.getOrElse { "Error: ${it.message}" }
        }
    }

    val list = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = list) { pad ->
        TransformingLazyColumn(state = list, contentPadding = pad) {
            item { ListHeader { Text(file.nameWithoutExtension, fontSize = 12.sp) } }
            item { Text(result, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
            item { Text("Add set to ground truth: $pending reps", fontSize = 12.sp, color = JrColors.Secondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(onClick = { pending = (pending - 1).coerceAtLeast(1) }, modifier = Modifier.weight(1f), label = { Text("−") })
                    FilledTonalButton(onClick = { pending += 1 }, modifier = Modifier.weight(1f), label = { Text("+") })
                }
            }
            item {
                Button(onClick = {
                    scope.launch(Dispatchers.IO) {
                        // A later line wins when read, so append the full list each time.
                        appendGroundTruth(file, truth + pending)
                        reload++
                    }
                }, modifier = Modifier.fillMaxWidth(), label = { Text("Add set ($pending)") })
            }
            item {
                Button(onClick = {
                    scope.launch(Dispatchers.IO) { appendGroundTruth(file, emptyList()); reload++ }
                }, modifier = Modifier.fillMaxWidth(), label = { Text("Clear ground truth") })
            }
        }
    }
}

/** Every numeric/boolean parameter, generically, from the JSON form of [DetectorParams]. */
@Composable
fun ParamsScreen(store: DiagStore) {
    var params by remember { mutableStateOf(store.loadParams()) }
    val tree = remember(params) { DetectorParams.json.parseToJsonElement(params.toJson()).jsonObject }
    val leaves = remember(tree) { flatten(tree) }
    val list = rememberTransformingLazyColumnState()

    fun update(path: String, transform: (JsonPrimitive) -> JsonPrimitive) {
        val newTree = replaceLeaf(tree, path.split('.'), transform)
        params = DetectorParams.json.decodeFromJsonElement(DetectorParams.serializer(), newTree)
        store.saveParams(params)
    }

    ScreenScaffold(scrollState = list) { pad ->
        TransformingLazyColumn(state = list, contentPadding = pad) {
            item { ListHeader { Text("Parameters") } }
            item {
                Button(onClick = { store.resetParams(); params = DetectorParams() }, modifier = Modifier.fillMaxWidth(), label = { Text("Reset to defaults") })
            }
            items(leaves) { (path, value) ->
                val b = value.booleanOrNull
                val isInt = value.intOrNull != null && !value.content.contains('.')
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilledTonalButton(
                        onClick = {
                            update(path) { p ->
                                when {
                                    b != null -> JsonPrimitive(!b)
                                    isInt -> JsonPrimitive((p.intOrNull ?: 0) - 1)
                                    else -> JsonPrimitive((p.doubleOrNull ?: 0.0) / 1.1)
                                }
                            }
                        },
                        modifier = Modifier.weight(0.22f).height(40.dp),
                        label = { Text(if (b != null) "⇄" else "−") },
                    )
                    Text(
                        "${path.substringAfter('.')}\n${if (b != null) b else if (isInt) value.content else "%.4g".format(value.doubleOrNull ?: 0.0)}",
                        fontSize = 10.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(0.56f),
                    )
                    FilledTonalButton(
                        onClick = {
                            update(path) { p ->
                                when {
                                    b != null -> JsonPrimitive(!b)
                                    isInt -> JsonPrimitive((p.intOrNull ?: 0) + 1)
                                    else -> JsonPrimitive((p.doubleOrNull ?: 0.0) * 1.1)
                                }
                            }
                        },
                        modifier = Modifier.weight(0.22f).height(40.dp),
                        label = { Text(if (b != null) "⇄" else "+") },
                    )
                }
            }
        }
    }
}

private fun flatten(obj: JsonObject, prefix: String = ""): List<Pair<String, JsonPrimitive>> =
    obj.entries.flatMap { (k, v) ->
        val path = if (prefix.isEmpty()) k else "$prefix.$k"
        when (v) {
            is JsonObject -> flatten(v, path)
            is JsonPrimitive -> listOf(path to v)
            else -> emptyList()
        }
    }

private fun replaceLeaf(obj: JsonObject, path: List<String>, transform: (JsonPrimitive) -> JsonPrimitive): JsonObject {
    val head = path.first()
    val child: JsonElement = obj[head] ?: return obj
    val replaced: JsonElement = if (path.size == 1) transform(child as JsonPrimitive)
    else replaceLeaf(child.jsonObject, path.drop(1), transform)
    return JsonObject(obj + (head to replaced))
}

internal fun modeLabel(m: CountMode) = if (m == CountMode.MOTION) "Motion" else "Tap"
