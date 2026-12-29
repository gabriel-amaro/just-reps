# Just Reps

A Wear OS app that counts reps, detects sets and runs the rest timer on its own.
Open it, pick the rest time and target reps, pick **Motion** or **Tap**, press **Start**, and forget the watch until it vibrates.

- **Motion mode**: counts periodic movements of the arm wearing the watch (curls, presses, rows, raises…), with no exercise selection.
- **Tap mode**: for exercises where the wrist stays still (leg press, extensions, calf raises…). Give a light tap with the watch hand on your thigh for each rep. You never touch the screen.
- **Sets and rest**: a set ends when reps stop. Rest is counted **from the last rep**, the watch vibrates when rest is over, and it shows **Ready** until the next set starts.
- **Rest time**: tap the **Rest** card on the home screen and set minutes:seconds with the crown/bezel or by swiping, then confirm. 2:00 by default, 0:10 at least (shorter picks, including 0:00, become 0:10). The choice is remembered.
- **Target reps**: tap the **Target** card on the home screen and pick 1–50 or **Off** with the crown/bezel or by swiping, then confirm. 10 by default. When a set reaches the target the watch gives a distinct vibration and ends the set a couple of seconds after the last rep (instead of waiting for the usual pause); extra reps in that window still count. The progress shows as a green band that fills behind the rep count, and as "SET 3 · TARGET 10" during the set. The choice is remembered.

No account, no phone, no internet, no exercise picker, no plans, no social features.

> Status: Phases 1–6 are implemented and pass the automated tests. Accuracy targets are **not yet validated on a real watch**. See [docs/TEST_PROTOCOL.md](docs/TEST_PROTOCOL.md) and [docs/LIMITATIONS.md](docs/LIMITATIONS.md).

## Project layout

```
core/   Pure Kotlin/JVM, no Android. All decisions live here, testable and replayable.
  signal/   resampling, gravity filter, PCA axis, autocorrelation
  motion/   MotionRepDetector (adaptive, exercise-agnostic)
  tap/      TapRepDetector, TapCalibrator
  session/  SetStateMachine, RestTimer, WorkoutSummary
  engine/   WorkoutEngine (detector + state machine)
  replay/   CSV format, SessionReplayer, ReplayCli (desktop)
app/    Wear OS app (Kotlin, Compose for Wear OS Material 3)
  sensors/  SensorManagerAdapter (accelerometer + gyroscope, monotonic timestamps)
  session/  WorkoutSessionManager (sensors → engine → haptics, snapshots)
  service/  WorkoutService (foreground service, type "health", wake lock, Ongoing Activity)
  haptics/  HapticFeedbackManager
  data/     SettingsRepository (DataStore), FileSnapshotStore (crash recovery)
  ui/       WorkoutViewModel, screens, theme
  src/debug/   diagnostic mode (not compiled into release)
docs/   algorithms, test protocol, limitations
dist/   prebuilt development APK
```

## Build

Requirements: JDK 17+ (21 recommended) as `JAVA_HOME`, and an Android SDK with platform 37.2 and build-tools 36+.
Android Studio works too: open the folder.

```powershell
.\gradlew.bat :core:test :app:testDebugUnitTest   # unit + integration tests
.\gradlew.bat :app:assembleDebug                   # app/build/outputs/apk/debug/app-debug.apk
.\gradlew.bat :app:assembleRelease                 # minified, no diagnostics (debug-signed for side-loading)
.\gradlew.bat :app:lintDebug
```

A ready-made development build is at `dist/just-reps-debug.apk`.

`ScreenshotTest` (part of `:app:testDebugUnitTest`) renders every main screen on the JVM with Robolectric at round 227 dp and 192 dp sizes and writes PNGs to `app/build/screenshots/`. Use it to check the layout without a watch or emulator.
`ComponentScreenshotTest` does the same for the design-system components (hero numbers, state band, stripe motif, state labels) at 227 dp and 192 dp and at font scale 1.3, and writes a contact sheet to `app/build/screenshots/contact-phase1.png`. The UI spec is [docs/design/UI_SPEC.md](docs/design/UI_SPEC.md).

## Fonts

- **Teko** (variable, weight 300–700), by the Teko Project Authors, licensed under the SIL Open Font License 1.1. Bundled as `app/src/main/res/font/teko_variable.ttf` (from [google/fonts `ofl/teko`](https://github.com/google/fonts/tree/main/ofl/teko), file `Teko[wght].ttf`, unmodified); the licence ships with the app at `app/src/main/assets/licenses/teko-OFL.txt`. Used only for display text (hero numbers, state labels, the wordmark and START, the home screen's card values, summary figures); everything else, including the pickers, uses the system font.

## Install on the Galaxy Watch 8 (ADB over Wi-Fi)

To install through the Play Store instead, see [docs/PLAY_STORE.md](docs/PLAY_STORE.md).

1. **Developer options on the watch**: Settings → About watch → Software information → tap **Software version** 5 times.
2. Settings → Developer options → turn on **ADB debugging** and **Wireless debugging**. Watch and PC must be on the same Wi-Fi network.
3. In **Wireless debugging**, tap **Pair new device**. The watch shows an IP:port and a 6-digit code.
4. On the PC (`platform-tools` folder of the Android SDK, or `adb` on your PATH):

```powershell
adb pair 192.168.0.42:41234
```

Enter the code. Then connect to the IP:port listed on the main **Wireless debugging** screen (a different port from the pairing one):

```powershell
adb connect 192.168.0.42:39999
```

```powershell
adb devices
```

5. Install:

```powershell
adb -s 192.168.0.42:39999 install -r dist\just-reps-debug.apk
```

If a phone is also connected over USB, always pass `-s <watch address>` so the APK goes to the watch.
To uninstall: `adb -s <watch> uninstall com.justreps`.

First start: the app asks once for notification permission. It shows the ongoing workout on the watch face. Counting works without it.

### Debugging

```powershell
adb -s 192.168.0.42:39999 logcat --pid=$(adb -s 192.168.0.42:39999 shell pidof com.justreps)
```

Wireless debugging drains the watch battery. Turn it off after testing.

## Diagnostic mode (debug builds only)

Debug builds add a second launcher icon, **JR Diag**:

- **Live signals**: the projected motion signal or the tap high-pass magnitude, with the threshold line. Also accelerometer and gyroscope magnitudes, sample rate, detection latency, detector internals (chosen channel, periodicity scores, template, walking flag, tap rejection reasons) and the event log (reps, taps, state transitions).
- **Record CSV**: raw accelerometer and gyroscope samples, plus every detector and state event, with timestamps.
- **Recordings**: replay any recording with the current parameters, enter the real rep count per set (ground truth), and see the accuracy.
- **Parameters**: every detector and set parameter, adjustable on the watch (±10 %, or ±1 for integers). Saved to `params.json`. Debug builds of the normal app use the same file, so no rebuild is needed.
- **Record workouts**: when on, every real workout in the normal app is also recorded to CSV.

Files live in the app's external files folder:

```powershell
adb -s <watch> pull /sdcard/Android/data/com.justreps/files/recordings .
```

```powershell
adb -s <watch> push params.json /sdcard/Android/data/com.justreps/files/params.json
```

### Replay on the PC

```powershell
.\gradlew.bat :core:replay --args="recordings\workout-20270105-181500.csv"
```

```powershell
.\gradlew.bat :core:replay --args="recordings\live-motion-20270105-181500.csv my-params.json MOTION"
```

```powershell
.\gradlew.bat :core:replay --args="--dump-params"
```

This runs the exact engine the watch runs. It prints detected sets and reps, the event log, and the accuracy against the ground truth stored in the file.
Use it to tune parameters against a library of real recordings.

## Documentation

- [docs/ALGORITHMS.md](docs/ALGORITHMS.md): how Motion, Tap and set detection work, with every tunable parameter.
- [docs/TEST_PROTOCOL.md](docs/TEST_PROTOCOL.md): physical validation protocol for the Galaxy Watch 8 (Phase 7).
- [docs/LIMITATIONS.md](docs/LIMITATIONS.md): known technical limitations.
- [docs/PLAY_STORE.md](docs/PLAY_STORE.md): installing through Google Play internal testing (no ADB).
