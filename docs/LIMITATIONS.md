# Known limitations

## Not yet validated

- **Accuracy has not been measured on a real watch.** The detectors were developed and tested against a physical synthetic-IMU generator (`core/src/test/.../Synth.kt`): rotations, translations, random orientations, noise, walking, taps. On those signals the Motion sweep reaches 0.986 rep accuracy, with off-by-one errors as the remaining failures. Real sensors, real exercises and real people are different. The targets (> 95 % Motion, > 98 % Tap, < 250 ms) remain targets until [TEST_PROTOCOL.md](TEST_PROTOCOL.md) has been run.
- **The app was never run on a device or emulator during development.** The development PC didn't have the free disk space a Wear OS emulator needs, and the watch wasn't connected. Here is what was verified:
  - unit tests (core and app, including a full session with a fake sensor stream in virtual time);
  - lint;
  - debug and release builds;
  - screens rendered on the JVM with Robolectric at 227 dp and 192 dp round sizes;
  - an APK inspection showing the release build has no diagnostic code.

  The instrumented Compose test (`app/src/androidTest/.../WorkoutFlowTest.kt`) is written but has not been run. Run it with `.\gradlew.bat connectedDebugAndroidTest` with the watch connected.
- **Samsung-specific behavior is unknown.** One UI Watch may restrict background work or sensors more than stock Wear OS. The app uses only public Android/Wear OS APIs: a foreground service of type `health`, a partial wake lock, `SensorManager` and an Ongoing Activity. No Samsung API is assumed. If the watch kills or throttles the session, check Settings → Battery for app restrictions.
- **Default parameters are tuned on synthetic data only.** Expect to retune with recordings; see the workflow in [ALGORITHMS.md](ALGORITHMS.md).

## Motion mode

- **Only movements of the watch arm can be counted.** If the arm wearing the watch is still (one-arm exercises with the other arm, leg machines with the hands resting), nothing is counted. Use Tap mode for those.
- **The first reps of a set are shown late.** A set is confirmed after 3 consistent cycles (4 while resting, unless the movement matches the previous set). The count jumps from 0 to 3; it does not count up from 1. A set of 1–2 reps is never detected automatically; use +1 or Tap mode.
- **Very slow reps (> 5 s per rep) are not supported**, nor isometric holds. Very fast reps (< 0.6 s) are rejected.
- **Irregular movements may be missed**, for example sets with very variable tempo or range, or exercises where each rep differs (complexes, mixed circuits).
- **Possible extra or missing rep at the edges of a set.** Racking the weight with a motion like a rep, or a partial last rep, can add or drop one rep. A guard against isolated movements after a gap exists, but it can't catch everything. Use ±1.
- **A rep's timestamp is one turning point of the movement**, not necessarily the end of the concentric phase. Depending on the exercise and the channel chosen, it can sit in the middle of the lowering phase. Rest is anchored to that time, so it can be off by up to about half a rep.
- **Walking rejection is heuristic.** It relies on sharp heel-strike impacts. Very soft walking, a treadmill held by the handrail, or an exercise with impacts (jumping, kettlebell swings that hit the hand) can confuse it either way.
- **No gyroscope:** Motion works with the accelerometer only, but only translation and tilt are available, so rotations of the forearm around its own axis are weaker.

## Tap mode

- A tap must be a **short, sharp impact** of the watch hand or wrist. Pushing, rubbing or tapping with the other hand on the watch face is not a tap.
- **Taps during fast arm movement are rejected** on purpose (pre-quiet check). If you tap while still moving, it may be missed.
- **The fastest tap rate is about 3 per second** (300 ms refractory period).
- A **single tap during rest that is not followed by another within the end timeout is discarded** as accidental (it restores the rest). A genuine 1-rep set therefore needs +1.

## Sets and rest

- **The end of a set is detected by inactivity**: 5–12 s, adaptive, 6 s by default. The rest timer is back-dated to the last rep, but the "Resting" screen appears only once the timeout passes. Use *End set* to start the rest at once.
- **A pause longer than the end timeout in the middle of a set splits it into two sets.**
- **The next set never starts automatically.** "Ready" waits for the first detected rep (by design).
- **Session recovery** works after the app or its service is killed, but not after a reboot or after more than 3 hours. A reboot resets the monotonic clock the timer depends on.

## Battery and system

- **Battery cost is not yet measured.** During a workout the app holds a partial wake lock and keeps the accelerometer (and gyroscope) running at 50–100 Hz so counting continues with the screen off. That costs noticeably more than an idle watch. Sensors are batched in Motion mode (up to 100 ms), sensors keep running during rest so a new set can be detected, and the wake lock is released while paused. Everything stops when the workout ends.
- **Possible optimization (not done):** wake-up sensors and longer batching during rest could let the CPU sleep between batches. That needs measurements on the watch to justify the added complexity.
- **Notifications:** the app asks once for the notification permission, used only for the ongoing workout notification. If it is denied, counting still works, but the Ongoing Activity shortcut on the watch face may not show.
- **No health data is stored or shared.** Workouts aren't saved after the summary is dismissed, and there is no history, Health Connect or Samsung Health integration.

## Diagnostics

- The diagnostic mode (JR Diag, recordings, the parameter editor, `params.json` overrides) exists **only in debug builds**. A release build can't record or change parameters.
- Recordings are raw IMU CSV files of about 5–6 MB per 10 minutes. They are kept in the app's external files directory until deleted (uninstalling the app also deletes them).
