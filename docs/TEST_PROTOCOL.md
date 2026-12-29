# Physical test protocol (Phase 7)

The automated tests use synthetic signals. Only tests on a real watch show whether Just Reps is accurate. Until this protocol has been run and the results recorded at the end of this file, **no accuracy figure should be claimed**.

## Targets

| Metric | Target | How it is measured |
|---|---|---|
| Rep accuracy, Motion | > 95 % | Σ min(detected, true) / Σ max(detected, true), over all sets |
| Rep accuracy, Tap | > 98 % | same, over all Tap sets |
| Set detection | 100 % of sets detected, 0 false sets | count of sets vs. sets performed |
| False reps during rest | 0 per rest | reps counted while resting (walking, drinking, adjusting equipment) |
| Feedback latency | < 250 ms (Tap); < 250 ms after confirmation (Motion) | high-speed video, or `detectedAt − repTime` in the diagnostic log |
| Battery | to be measured, see B1 | % drop over 60 min |

The accuracy formula penalizes over- and under-counting the same way. Also report the **off-by-one rate**: the share of sets that are exactly ±1, which is the most common failure.

## Setup

- Galaxy Watch 8 with the **debug** APK installed (see README). In JR Diag → Parameters, check that `params.json` is the version under test, and write down its hash or date.
- JR Diag → *record workouts* ON, so every session is saved with its raw sensor data.
- Wear the watch on the usual wrist, snug, as you would in the gym. Repeat the key tests on the other wrist (W2).
- A phone filming the watch and the movement at 60 fps or more, for latency and for disputed counts.
- A sheet, or JR Diag ground-truth entry, for the true reps of every set. Count the reps yourself; don't read them from the watch.

## Procedure per session

1. Start the workout on the watch. Note the start time.
2. Do the planned sets. Don't look at the watch during a set unless the test says to.
3. After each set, note: true reps, what the watch showed, and whether the set ended and rest started by itself.
4. At the end, open JR Diag → Recordings, select the recording, and enter the ground truth.
5. `adb pull` the recordings and run `:core:replay` on them. The replay must reproduce what the watch showed. If it doesn't, that is a bug: report it with the file.

## Motion mode tests

Each row is at least **3 sets of 8–15 reps**, unless the row says otherwise. Record every set.

| ID | Exercise | Variation | What it checks |
|---|---|---|---|
| M1 | Dumbbell biceps curl (watch arm) | normal tempo, about 2 s/rep | rotation (gyro channel) |
| M2 | Dumbbell biceps curl | slow, 4 s/rep | slow tempo near the limit |
| M3 | Dumbbell biceps curl | fast, about 1 s/rep | fast tempo, double counts |
| M4 | Dumbbell shoulder press | normal | translation (velocity channel) |
| M5 | Barbell bench press | normal; also partial reps | both hands on the bar, small amplitude |
| M6 | Seated cable row | normal | horizontal translation |
| M7 | Lateral raise | normal | slow rotation (tilt channel) |
| M8 | Triceps pushdown | normal | short range of motion |
| M9 | Squat with barbell (hands on bar) | normal | whole-body movement, watch moves little |
| M10 | Any exercise | mid-set pause of 2–3 s, then continue | the set must continue, not end |
| M11 | Any exercise | mid-set pause of 8 s | the set ends; the reps after it start a new set |
| M12 | Any exercise | amplitude decreasing toward failure | last, smaller reps still counted |
| M13 | Any exercise | first 3 reps | retroactive credit: the count jumps to 3, then counts every rep |
| M14 | Any exercise | racking or putting the weight down after the set | no extra rep |
| M15 | Any exercise | watch on the other wrist (W2) | wrist independence |
| M16 | Exercise where the watch arm does not move (e.g. one-arm row with the other arm) | — | expected: no count (documented limitation) |

## Tap mode tests

| ID | Action | What it checks |
|---|---|---|
| T1 | 10 sets × 10 light taps of the watch hand on the thigh, 1 tap per rep | basic accuracy; aim for light, not hard |
| T2 | Same with moderate taps | robustness to force |
| T3 | Very light taps at sensitivity High; firm taps at Low | sensitivity range |
| T4 | Taps spaced 0.4 s apart (fast) | refractory period does not drop real taps |
| T5 | After calibration with 5 light taps, repeat T1 | calibration helps |
| T6 | Arm swings, walking, clapping, picking up a dumbbell, without tapping (2 min) | no false taps |
| T7 | Tap while the watch is vibrating (rep haptic on) | own vibration is not counted |
| T8 | A single accidental tap during rest | 1-rep set discarded, rest restored |

## Set and rest tests

| ID | Scenario | Expected |
|---|---|---|
| S1 | Finish a set, stand still | rest starts within the end timeout; the rest end counts from the **last rep** |
| S2 | Walk to the water fountain and back during rest (Motion) | no new set |
| S3 | Adjust the bench, change plates, wipe the face during rest | no new set |
| S4 | Start the next set before the rest ends | the timer stops, set number +1 |
| S5 | Wait until the rest ends | "Ready", strong haptic, **no** automatic set start |
| S6 | Pause during rest, wait 30 s, resume | the remaining time is the same as at pause |
| S7 | ±1 correction during a set and during rest | the count is fixed; total consistent |
| S8 | Manual "End set" | rest from now |
| S9 | Switch Motion → Tap mid-workout | set number and state kept |
| S10 | End workout | summary with sets, total, duration, reps per set |
| S11 | Target 10, do exactly 10 reps and stop | distinct target haptic on rep 10, rest starts ~2–3 s later, rest end counts from rep 10 |
| S12 | Target 8, do 10 reps without pausing | target haptic once on rep 8, all 10 reps in one set |
| S13 | Target Off | sets end on the normal inactivity timeout (as S1) |

## Robustness tests

| ID | Scenario | Expected |
|---|---|---|
| R1 | Screen off (wrist down) for an entire set + rest | reps counted, haptics on time |
| R2 | Ambient mode during rest | low-power display, timer correct when woken |
| R3 | Navigate to the watch face mid-set, come back via the Ongoing Activity icon | session intact |
| R4 | `adb shell am kill com.justreps` (or force stop) mid-workout, then reopen | session restored with sets and timer |
| R5 | Reboot mid-workout | no restore (by design: different boot); app starts clean |
| R6 | Notification permission denied | counting and haptics still work |

## Battery test (B1)

1. Charge to 100 %, Wi-Fi/LTE as normally used, watch face default, AOD as normally used.
2. Run a simulated 60-minute workout: alternate 45 s of movement (or taps) with 90 s of rest. The screen stays off except to check.
3. Write down the battery % at 0, 30 and 60 min. Repeat once in Tap mode.
4. For reference, repeat the same 60 minutes **without** the app (idle watch).
5. Report the app's extra drain per hour. The wake lock and continuous sensors are the expected cost.

## Latency (L1)

- Film the watch and the hand at ≥ 60 fps with the rep haptic on. Latency = frame of the impact (Tap) or of the turning point (Motion) → frame where the number changes. Take 20 samples per mode.
- Cross-check with the diagnostic log: `detectedAt − repTime` for each event.
- Motion reports reps after confirmation; the first 3 are credited at the third, by design. Measure the latency from the 4th rep on.

## Analysis

- Use `:core:replay` to compute accuracy per recording. Paste the totals into the results table below.
- For every miss, open the recording in JR Diag (or plot it on the PC) and classify it: missed small rep, double count, false set at the start, extra rep from racking, set split by a pause, or other. The classification decides which parameter to tune (see ALGORITHMS.md → Tuning workflow).
- Never tune on the same recordings you report accuracy on. Keep a held-out set of sessions.

## Results

| Date | Build / params | Tests | Motion acc. | Tap acc. | False sets | Latency p50/p95 | Battery/h | Notes |
|---|---|---|---|---|---|---|---|---|
| — | — | — | not measured | not measured | — | — | — | not run yet |
