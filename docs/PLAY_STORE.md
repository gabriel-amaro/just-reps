# Installing through Google Play (internal testing)

This guide gets the app from the PC onto the Galaxy Watch 8 through the Play Store, with no ADB. An upload to the internal testing track is available to your testers within minutes and skips the full review. Labels in Play Console change over time, so search for the closest one if a name below doesn't match.

## One-time setup

### 1. The upload key (already created on this PC)

| File | Purpose |
|---|---|
| `C:\dev\just-reps-keys\upload.jks` | upload key (RSA 4096, alias `upload`, valid for about 27 years) |
| `C:\dev\just-reps-keys\keystore.properties` | its path and password |
| `keystore.properties` (repo root) | a copy that Gradle reads; git-ignored |

**Back up both files in `C:\dev\just-reps-keys\`** to a password manager or other private storage. They must never go into git or a public place. You will use Play App Signing: Google keeps the real app signing key, and this file is only the *upload* key. If the upload key is ever lost, Play Console → Setup → App signing → *Request upload key reset* replaces it. Without a backup, though, you can't publish updates until that reset goes through.

On another PC, copy both files and put a `keystore.properties` in the repo root that points at `upload.jks`. Without that file, `bundleRelease` falls back to the debug key, which Play rejects.

### 2. Developer account

Create one at <https://play.google.com/console/signup>: a one-time US$25 fee plus identity verification, which can take a few days. Use the same Google account as the phone and the watch, or add that account as a tester later.

### 3. Create the app

Play Console → **Create app**: name *Just Reps*, type *App*, *Free*, then accept the declarations.

The package name `com.justreps` is fixed by the first upload. If Play says the name is already taken, change `applicationId` in `app/build.gradle.kts`, for example to `io.github.<you>.justreps`, and rebuild.

### 4. Enable Wear OS

**Test and release → Advanced settings → Form factors → Add form factor → Wear OS**. Accept the Wear OS guidelines. This creates the dedicated Wear OS tracks; a Wear-only app is released on those, not on the phone tracks.

### 5. Testers

**Test and release → Testing → Internal testing**. Pick the **Wear OS only** track, open **Testers**, and create an email list containing your own Google account. Copy the **opt-in link** shown there.

## Each release

1. Build the bundle. Raise `versionCode` on every upload; Play rejects a number it has already seen.
   ```powershell
   .\gradlew.bat :app:bundleRelease -PversionCode=2 -PversionName=0.1.1
   ```
   The output is `app\build\outputs\bundle\release\app-release.aab`. The first bundle, versionCode 1, has already been built and copied to `dist\just-reps-0.1.0-vc1.aab`.
2. On the Wear OS only internal testing track, choose **Create new release**. The first time, accept **Play App Signing** (key managed by Google).
3. Upload the `.aab`, write a line of release notes, then **Next → Save → Roll out to internal testing**.

### Declarations Play Console may ask for

Some of these block the first rollout and some are only needed before closed testing or production. Fill in whatever the Console flags.

- **App content → Privacy policy**: a public URL. A short page saying the app collects no data and that sensor data stays on the watch is enough. A GitHub Pages page works.
- **Data safety**: no data collected or shared. Sensor data is processed on the device and nothing leaves the watch.
- **Ads**: no ads. **Content rating**: fill in the questionnaire (fitness tool, no user content). **Target audience**: 18+ or 13+.
- **Foreground service permissions**: the app declares the `health` type. Description: *"Counts exercise repetitions from the accelerometer and runs the rest timer during a workout the user started, including while the screen is off. Stops when the workout ends."* Play asks for a link to a short video, for example an unlisted YouTube video of starting a workout, the screen turning off, and the haptic at the end of rest.
- **Health apps declaration**: category *Fitness*. The app reads no health data and has no Health Connect access.

## Installing on the watch

1. On the phone (or a computer), signed in with the tester account, open the **opt-in link** and accept.
2. Open the app's Play Store page from that link. If it shows "not available for this device", that's because it is a watch-only app: choose to install it on the Galaxy Watch. Alternatively, open the **Play Store on the watch** and look under *Apps on your phone* or in *My apps*. Internal test apps don't appear in search.
3. Updates arrive like any Play app, a few minutes after each rollout.

## What the Play build does not have

The Play build is a **release** build, so it has **no diagnostic mode**: no JR Diag, no recordings, no `params.json` overrides. Play doesn't accept debug builds. To record sessions for parameter tuning, install the debug APK over ADB (README) or add a non-debuggable build type that includes the diagnostics. Note that Play and debug builds use different signing keys, so switching between them means uninstalling first.

## Sources

- [Manage different form factor releases on dedicated tracks](https://support.google.com/googleplay/android-developer/answer/13295490)
- [Distribute to Wear OS](https://developer.android.com/distribute/googleplay/wear)
- [Package and distribute Wear OS apps](https://developer.android.com/training/wearables/apps/packaging)
- [Foreground service and full-screen intent requirements](https://support.google.com/googleplay/android-developer/answer/13392821)
- [Health apps declaration](https://support.google.com/googleplay/android-developer/answer/14738291)
