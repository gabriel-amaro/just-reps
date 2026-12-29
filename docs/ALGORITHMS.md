# Algorithms

All detection logic is in `core/` (pure Kotlin, no Android), so it is unit-tested on the JVM and replayed from recordings with `:core:replay`. The watch app only feeds samples in and renders the resulting state.

```
SensorManager ─► SensorManagerAdapter ─► WorkoutSessionManager ─► WorkoutEngine
 (accel+gyro,      (Flow<ImuSample>,       (engine thread,            ├─ MotionRepDetector ┐
  event.timestamp)  monotonic ns)           ticker 250 ms)            ├─ TapRepDetector    ├─► RepEvent(times)
                                                                      └─ SetStateMachine ◄─┘
                                                                           │ effects
                                                                           ▼
                                                    HapticFeedbackManager, snapshot, UI state
```

## Time

- Sample timestamps are `SensorEvent.timestamp`. That is a monotonic clock in nanoseconds, and the adapter maps it onto the `elapsedRealtimeNanos` base. The session clock is `SystemClock.elapsedRealtimeNanos()`. Wall-clock time is never used, so changing the time zone or clock cannot shift a timer.
- A rep carries the timestamp of the movement itself, not the time it was detected. This matters for retroactive credit and for anchoring the rest timer to the last rep.

## Motion mode (`MotionRepDetector`)

Goal: count periodic movements of the arm wearing the watch, for any exercise, in any watch orientation, on either wrist.

1. **Resampling.** Accel and gyro arrive at about 50–100 Hz with jitter. They are resampled to a uniform 50 Hz frame (`UniformResampler`). If the gyro is stale or missing, the frame is marked `hasGyro=false`.
2. **Gravity / linear split.** A complementary filter (`GravityFilter`) rotates the gravity estimate with the gyro and corrects it slowly toward the accelerometer (τ = 1 s). Without a gyro it falls back to a plain low-pass (τ = 0.4 s). Linear acceleration is accel minus gravity.
3. **Three candidate channels** over a sliding 12 s window, re-analysed every 0.25 s:
   - **VELOCITY**: linear acceleration integrated over the window, then linearly detrended to remove integration drift. Suits translations such as presses and rows.
   - **GYRO**: angular velocity. Suits rotations such as curls and raises. Skipped when most frames have no gyro.
   - **TILT**: the gravity direction in the device frame. Suits slow rotations.

   Each 3-axis channel is reduced to 1-D by projecting onto its **principal axis** (PCA of the window). The axis sign is kept continuous between analyses, so the waveform doesn't flip. This step is what makes the detector independent of orientation and wrist. The projection is de-meaned and smoothed with a 0.16 s moving average.
4. **Periodicity.** Normalized autocorrelation at 25 Hz over lags of 0.6–5 s. Only a true local maximum counts as a period; without one the score is 0. The channel with the best score is chosen, with a 0.15 hysteresis margin so the choice doesn't flicker.
5. **Peaks.** One rep = one maximum of the chosen signal:
   - It must be the maximum within ±0.3·T.
   - Its prominence (the smaller drop on either side within 1.2·T) must reach `max(floor, fraction × reference amplitude)`. The reference amplitude is the window's 5–95 % range while looking for a set, or the set template amplitude while counting.
   - Peaks closer than 0.45·T are ignored, so one movement is never counted twice.
6. **Set confirmation.** A peak alone counts nothing. A set is confirmed when the last N candidates (N = 3, or 4 while resting unless the movement matches the previous set) pass all of these checks:
   - every interval lies within 0.6–5 s;
   - longest/shortest interval ≤ 1.7;
   - largest/smallest prominence ≤ 2.5;
   - periodicity score ≥ 0.45 (0.55 while resting);
   - no sharp impacts in the span (see walking veto).

   The N reps are then **credited retroactively** with their original timestamps. The display jumps from 0 to 3 at the third rep; it does not count up from 1.
7. **Counting.** Once confirmed, the channel and a template (period, amplitude) are locked.
   - Each new peak counts at once, unless its amplitude is more than 3× the template.
   - The template adapts by EMA (weight 0.25).
   - After a gap longer than 1.8·T (for example, re-gripping the bar), the next peak is held as *pending* and counts only if a consistent follower arrives within 0.5–1.6·T. This blocks the single "racking" movement after a set.
8. **Channel switch.** If a better channel appears before confirmation, the whole window is rescanned on that channel, so the first reps aren't lost. The rescan never goes back past the last peak of the previous set (the barrier), so reps are never counted twice across sets.
9. **Walking / impact veto.** Heel strikes show up as high-frequency energy in |a|.
   - A window counts as *impact-like* when both hold: hf std ≥ 0.3 m/s², and hf / (band std + 0.3) ≥ 0.5.
   - Walking means impact-like plus step periodicity of 0.3–0.8 s with score ≥ 0.4.
   - While walking, candidates are dropped. Impacts inside a candidate span also veto confirmation, which catches the first steps before walking periodicity is established.
10. **Between sets.** When the state machine leaves the set, the template is kept as a *prior*. A next set that matches it (period 0.6–1.6×, amplitude 0.5–2×) needs only 3 cycles even during rest.

## Tap mode (`TapRepDetector`)

Goal: one light tap of the watch hand on the thigh = one rep, with no false taps from arm movement.

1. **Signal.** The gravity estimate is a 0.3 s low-pass of the accelerometer; the high-passed magnitude is `|a − g|`. Jerk is d|a|/dt.
2. **Trigger.** The high-passed magnitude exceeds `peakThreshold × sensitivity` AND the jerk exceeds `jerkThreshold × sensitivity`.
3. **Shape checks** at the local peak:
   - **width**: stays above 50 % of the peak for ≤ 80 ms;
   - **settle**: below 35 % of the peak within 150 ms;
   - **pre-quiet**: the RMS over the previous 300 ms is ≤ 30 % of the peak (ordinary arm movement is never quiet before its peak);
   - **gyro**: ≤ 6 rad/s around the impact (a tap barely rotates the wrist).
4. **Refractory.** No new tap within 300 ms; this absorbs bounces.
5. **Own vibration.** The detector is masked while the app's own haptic plays, plus 120 ms.
6. **Sensitivity.** Low / Medium / High scale both thresholds by ×1.3 / ×1.0 / ×0.75.
7. **Calibration (optional).** The user gives 3–5 light taps. The new peak threshold is 0.55 × the median peak, clamped to [3.5, 12] m/s², so calibration can never demand hard hits. The jerk threshold becomes 0.5 × the median calibration jerk, clamped to [100, 600] m/s³. During calibration the detector runs with relaxed thresholds (jerk × 0.4) so it can hear light taps.

The tap's rep timestamp is the impact peak, so feedback latency is only the settle time (about 150 ms) plus scheduling.

## Sets and rest (`SetStateMachine`)

A pure reducer: `(state, input, now) → (state, effects)`. Inputs: `Reps(times)`, `Tick`, `ManualEndSet`, `Pause`, `Resume`, `Adjust(±1)`, `SwitchMode`, `EndWorkout`.

```
READY ──rep──► ACTIVE ──gap ≥ endCandidate──► END_CANDIDATE ──gap ≥ endTimeout──► REST ──timer──► REST_COMPLETE
                 ▲                                │ rep                            │ rep               │ rep
                 └────────────────────────────────┘ (same set)                     └──► ACTIVE (next set) ◄┘
any ──Pause──► PAUSED ──Resume──► previous phase (rest timer frozen while paused)
```

- `endCandidate = max(3 s, 2 × median rep interval)`.
- `endTimeout = clamp(2.5 × median rep interval, 5 s, 12 s)`; it is 6 s before there are two reps.
- **Rest is anchored to the last rep**: `restEnd = lastRep + rest`. The seconds spent waiting for the timeout count as rest.
- A rep in END_CANDIDATE resumes the same set. A rep in REST or REST_COMPLETE starts the next set. Motion uses the stricter confirmation while resting.
- REST_COMPLETE shows **Ready**, plays a haptic, and waits. It never starts a set on its own.
- **End set** (manual) starts the rest from now. The ±1 corrections apply to the current set, or to the last completed set while resting.
- A Tap set that ends with exactly 1 rep is discarded as accidental, and the rest that was running before it is restored (`discardSingleTapSet`).
- **Switch mode** resets the detectors but keeps the set and the state.

## Parameters

Every parameter lives in `core/.../params/DetectorParams.kt`. A debug build reads overrides from `files/params.json`, edited on the watch in JR Diag or pushed with adb. `:core:replay --args="--dump-params"` prints the defaults. The defaults below come from synthetic tests and **are not yet tuned on real recordings**.

### Motion (`motion`)

| Parameter | Default | Range to try | Effect |
|---|---|---|---|
| sampleRateHz | 50 | 25–100 | Processing rate after resampling. |
| windowSeconds | 12 | 8–16 | Analysis window; must hold about 2 cycles of the slowest rep. Longer = steadier but slower to adapt. |
| analysisIntervalSeconds | 0.25 | 0.1–0.5 | How often the window is analysed; bounds the Motion feedback latency. |
| minPeriodSeconds / maxPeriodSeconds | 0.6 / 5.0 | 0.4–1 / 4–8 | Fastest and slowest rep accepted. |
| defaultPeriodSeconds | 2.0 | 1.5–3 | Period assumed while periodicity is unknown. |
| smoothingSeconds | 0.16 | 0.08–0.3 | Moving-average smoothing; higher removes tremor but blunts fast reps. |
| gravityTauSeconds / gravityTauNoGyroSeconds | 1.0 / 0.4 | 0.5–2 / 0.2–0.8 | Gravity estimator time constants. |
| minProminenceVelocity / Gyro / Tilt | 0.15 / 0.6 / 0.12 | ±50 % | Absolute floor on peak size per channel (m/s, rad/s, unit vector). Raise to ignore small fidgets. |
| prominenceFractionIdle / Counting | 0.35 / 0.4 | 0.25–0.6 | Peak threshold as a fraction of the reference amplitude. |
| confirmCycles / confirmCyclesStrict | 3 / 4 | 2–4 / 3–5 | Cycles needed to confirm a set (normal / while resting). More = fewer false sets, later start. |
| minPeriodicityScore / Strict | 0.45 / 0.55 | 0.3–0.7 | Required autocorrelation score. |
| maxIntervalRatio | 1.7 | 1.3–2.5 | Allowed tempo variation among the confirming cycles. |
| maxAmplitudeRatio | 2.5 | 1.8–4 | Allowed amplitude variation among the confirming cycles. |
| minSpacingFraction | 0.45 | 0.3–0.6 | Minimum distance between reps as a fraction of the period (anti double-count). |
| maxAmplitudeFactorCounting | 3.0 | 2–5 | Peaks larger than this × template are rejected while counting. |
| resumeGapFactor | 1.8 | 1.4–3 | Gap (× period) after which a rep needs a consistent follower. |
| templateAdaptation | 0.25 | 0.1–0.5 | EMA weight of period/amplitude adaptation. |
| channelSwitchMargin | 0.15 | 0.05–0.3 | Score margin before switching channel. |
| walkStepMinSeconds / walkStepMaxSeconds | 0.3 / 0.8 | — | Step period range for walking detection. |
| walkMinStepScore | 0.4 | 0.3–0.6 | Step periodicity needed to call it walking. |
| walkMinImpactStd | 0.3 | 0.2–0.6 | Absolute high-frequency energy (m/s²) of an impact. |
| walkMinImpactRatio | 0.5 | 0.3–0.8 | High-frequency energy relative to the movement band; reps stay well below it. |

### Tap (`tap`)

| Parameter | Default | Range to try | Effect |
|---|---|---|---|
| peakThreshold | 7.0 m/s² | 3.5–12 | Minimum high-passed impact (before sensitivity scaling). |
| jerkThreshold | 250 m/s³ | 120–500 | Minimum jerk (before sensitivity scaling). |
| gravityTauSeconds | 0.3 | 0.15–0.6 | Low-pass used for the high-pass. |
| maxImpulseWidthMs | 80 | 50–120 | Longest impulse accepted; rejects pushes and swings. |
| settleMs / settleFraction | 150 / 0.35 | 100–250 / 0.25–0.5 | How fast the signal must return to baseline. |
| preQuietMs / preQuietFraction | 300 / 0.3 | 200–500 / 0.2–0.5 | Quiet required before the impact; rejects impacts during arm movement. |
| maxGyroAtImpact | 6.0 rad/s | 3–10 | Rejects impacts with wrist rotation. |
| refractoryMs | 300 | 200–500 | Dead time after a tap; also limits the fastest tap rate. |
| calibrationFraction | 0.55 | 0.4–0.7 | Threshold as a fraction of the median calibration tap. |
| calibrationMinThreshold / Max | 3.5 / 12 | — | Safety clamp for calibration. |

### Sets (`set`)

| Parameter | Default | Effect |
|---|---|---|
| endCandidateMinMs / endCandidateFactor | 3000 / 2.0 | When a pause becomes an end-of-set candidate. |
| endTimeoutDefaultMs | 6000 | Inactivity that ends a set before the rhythm is known. |
| endTimeoutMinMs / endTimeoutMaxMs / endTimeoutFactor | 5000 / 12000 / 2.5 | Adaptive end timeout = clamp(factor × median interval, min, max). |
| discardSingleTapSet | true | A 1-rep Tap set is treated as an accidental tap. |

## Tuning workflow

1. Record real workouts in a debug build: JR Diag → Live, or turn on *record workouts* so normal sessions are saved.
2. Enter the true reps per set (ground truth) in JR Diag → Recordings, or add a `# groundTruthReps=12,10,8` line to the CSV.
3. `adb pull` the recordings, then run `.\gradlew.bat :core:replay --args="rec.csv my-params.json"` while changing one parameter at a time. Keep a parameter change only if it improves the whole library, not just one recording.
4. Push the winning `params.json` back to the watch, or change the defaults in `DetectorParams.kt` and add the recordings as regression tests.
