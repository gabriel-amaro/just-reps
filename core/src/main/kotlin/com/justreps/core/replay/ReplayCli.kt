package com.justreps.core.replay

import com.justreps.core.model.CountMode
import com.justreps.core.params.DetectorParams
import java.io.File

/**
 * Desktop replay of a diagnostic recording:
 *
 *   gradlew :core:replay --args="path/to/rec.csv [params.json] [MOTION|TAP]"
 *
 * Prints detected sets and reps, the event log and accuracy against the ground truth stored in the file.
 * Pass "--dump-params" alone to print the default parameter JSON.
 */
fun main(args: Array<String>) {
    if (args.isEmpty()) {
        println("usage: replay <recording.csv> [params.json] [MOTION|TAP] | --dump-params")
        return
    }
    if (args[0] == "--dump-params") {
        println(DetectorParams().toJson())
        return
    }
    val rec = File(args[0]).bufferedReader().use { SensorCsv.read(it) }
    val params = args.getOrNull(1)?.takeIf { it.endsWith(".json") }?.let { DetectorParams.fromJson(File(it).readText()) }
        ?: DetectorParams()
    val mode = args.lastOrNull()?.let { a -> CountMode.entries.firstOrNull { it.name == a.uppercase() } }
    val result = SessionReplayer.replay(rec, params, mode)

    val t0 = rec.samples.firstOrNull()?.tNanos ?: 0L
    fun rel(t: Long) = "%8.2fs".format((t - t0) / 1e9)
    println("Recording: ${args[0]}")
    println("Meta: ${rec.meta}")
    println("Samples: ${rec.samples.size}  duration: ${rel(rec.samples.lastOrNull()?.tNanos ?: t0).trim()}")
    println()
    println("Event log:")
    result.log.forEach { println("  ${rel(it.tNanos)}  ${it.kind.padEnd(6)} ${it.detail}") }
    println()
    println("Sets detected: ${result.sets.size}")
    result.sets.forEach { println("  set ${it.number}: ${it.reps} reps  (${rel(it.startNanos).trim()} → ${rel(it.endNanos).trim()})") }
    println("Total reps: ${result.totalReps}")
    val truth = rec.groundTruthSets
    if (truth.isNotEmpty()) {
        println("Ground truth: $truth (total ${truth.sum()})")
        println("Accuracy: %.1f%%".format(100 * (result.accuracyAgainst(truth) ?: 0.0)))
    }
}
