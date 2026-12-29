# UI spec: Bold Stripes, "glance-first" (direction 2)

The visual reference is [counterproposal-2.png](counterproposal-2.png). [counterproposal-3.png](counterproposal-3.png) shows the components and the plan of the three phases. This spec wins wherever the mock and the spec disagree; the mock is an illustration, not pixel geometry.

## Principles

1. **Readable at a glance, at arm's length, mid-set.** A large area in the colour of the current state says *which* state the workout is in. A huge white number says *how much*. Everything else is secondary.
2. **One accent per workout state:**
   - Active (ACTIVE, END_CANDIDATE): green.
   - Rest: blue.
   - Ready (REST_COMPLETE, and READY before the first set): amber.
   - Paused: grey.

   Green and blue never appear together on one workout screen.
3. **Flat AMOLED.** Pure black background; no gradients, shadows, glow, glass or 3D.
4. **Native controls stay native.** Button, FilledTonalButton, CompactButton, EdgeButton, Picker, TimePicker, ScreenScaffold and TimeText remain the interactive foundation. Decoration is drawn with Canvas, never intercepts input, and is marked decorative for accessibility.
5. **Logic is untouched.** No changes to core/, detectors, haptics or the state machine. Reaching the target still ends the set after the grace period, with its own haptic pattern (commit 563a773). The UI change adds no new vibration and no new required interaction.

## Tokens

| Token | Value |
|---|---|
| Background | #000000 |
| Surface (cards, tonal buttons) | #191919 |
| Track / border | #303030 |
| Primary text | #F5F5F5 |
| Secondary text | #A7A7A7 |
| Active | #3DE07A |
| Rest | #3D9BFF |
| Ready | #FFB340 |
| Paused | #9CA3AF |
| Ambient text | #B8B8B8 |
| Danger | #FF6B6B (unchanged) |
| Band: filled part | state colour at 42 % alpha |
| Band: unfilled part | state colour at 13 % alpha |
| Band: static (no progress to show) | state colour at 24 % alpha |
| Spacing | 4 / 8 / 12 / 16 dp |
| Minimum touch target | 48 × 48 dp |
| Stripe angle | 20° forward slant (top leans right), the same for band, motif and banner |

## Typography

- **Display face: Teko** (Google Fonts, SIL OFL 1.1). Bundle it locally from <https://github.com/google/fonts/tree/main/ofl/teko>; no network font loading. The variable font `Teko[wght].ttf` is fine (minSdk 30). Select weights with `FontVariation.Settings(FontVariation.weight(...))`, and check in screenshots that the weight actually changes.
  - Ship `OFL.txt` in the repo next to the font source (e.g. `app/src/main/assets/licenses/teko-OFL.txt`, or under `docs/`), and add a "Fonts" line to the README.
- **Teko is used only for:**
  - hero numbers (rep count, rest timer, READY);
  - short uppercase state labels (MOTION, TAP, REST, READY, PAUSED);
  - the JUST REPS wordmark and START;
  - card values on Home (2:00, 10, Off);
  - Summary figures.
- **Everything else uses the native Wear Material 3 typography:**
  - supporting lines ("SET 3 · TARGET 10");
  - button labels other than START;
  - settings, dialogs, captions.

  Teko is condensed, and small condensed type is hard to read on a wrist.
- **Forward slant:** `TextGeometricTransform(skewX = …)` around −0.15. Verify the direction in a screenshot: the tops of the glyphs must lean right, like italics. Slant only hero numbers, READY, the wordmark and START. Never slant labels longer than one word, small text, or anything in ambient.
- **Hero size is in dp, not sp.** Convert with the density so the system font scale does not change it (`dp.toSp()` divided by `fontScale`, or equivalent).
  - Essential numbers must never clip at any font scale. Supporting text may follow the font scale, and settings/summary may scroll.
  - Fit with a `TextMeasurer`: start from the maximum size and shrink until the string fits the available chord width. The fit must include the **slant overhang**, about |skew| × glyph height, which the measured layout does not include.
- **Stable numbers:** the number must not shift sideways or vertically as digits change (10 → 11, 9 → 10).
  - Check whether Teko honours `tnum`. If its digits are not equal width, lay out each digit in a fixed-width cell sized to the widest digit.
  - Keep a fixed baseline and center.
- **Zero padding:** pad the active rep count to two digits (00–09) **in the display only**. Never pad set numbers ("SET 3", not "SET 03"). Accessibility text uses the real number.

## Components (phase 1, `ui/components/`)

| Component | Behaviour |
|---|---|
| `JrType` / theme | Teko `FontFamily` plus display styles. `JrColors` updated to the tokens. Optionally set MaterialTheme numeral styles to Teko so the native pickers pick it up (phase 3 decides). |
| `HeroNumber` (rework) | String in, fitted Teko display text out, as specified above. Parameters: max height in dp, available width or chord, slant on/off, colour. Ambient mode: Teko Light (≈300), no slant, #B8B8B8. |
| `StateBand` | Full-width parallelogram band behind the hero, drawn with Canvas, edges slanted at 20°. `fill: Float?`: null = static (24 % alpha), otherwise filled part 42 % + unfilled part 13 %. The boundary between them is also slanted. Vertical position and height are parameters (default: centered on the hero, about 40 % of the screen height). Decorative only. Not drawn in ambient. |
| `StripeMotif` | Three equal slanted bars (about 9 × 14 dp at 227 dp, 3 dp gap). Colour parameter. Optional `progress` (0–1, partial bar allowed) for future use. Decorative. |
| `StateLabel` | Uppercase Teko label in the state colour, letter spacing about 0.1 em. Variant `Banner`: a slanted filled parallelogram with black text, used for REST. |

Phase 1 also adds component screenshot tests (Robolectric, like ScreenshotTest) at 227 and 192 dp:
- hero fits for "00", "07", "105", "999", "1000" and "59:59";
- a test that "10" and "11" render at the same x-center and baseline (measured from layout, not pixels, if that is easier);
- StateBand at fill null / 0 / 0.33 / 0.7 / 1 in each colour;
- StripeMotif and StateLabel variants.

## Screens

### Workout (phase 2)

Every workout screen has the same skeleton, laid out with constraints (no hard-coded absolute coordinates):

- native TimeText at the top;
- the state label under it;
- the StateBand behind a centered hero;
- one supporting line under the band;
- the page indicator at the bottom (only where real pages exist).

| State | Label | Hero | Band | Supporting line |
|---|---|---|---|---|
| READY, before set 1 | READY (amber) | none, no zero | amber, static | "SET 1" + instruction: "Start moving" (Motion) or "Light tap on your thigh" (Tap) |
| ACTIVE / END_CANDIDATE, target set | MOTION / TAP (green) | reps, white, slanted, 2-digit padded | green, fill = min(reps/target, 1) | "SET 3 · TARGET 10" |
| ACTIVE, no target (Off) | same | same | green, static (no fake progress) | "SET 3 · TOTAL 34" |
| Target exceeded | same | e.g. 12 | full | "SET 3 · TARGET 10" (count keeps going) |
| REST | REST banner (blue) | m:ss white, slanted | blue, fill = remaining / configured, shrinking | "LAST 9 REPS · NEXT SET 4" |
| REST_COMPLETE | (none, hero is the label) | READY, white, slanted | amber, full | "SET 4 · LAST 9 REPS" |
| PAUSED | PAUSED (grey) | current set reps, or the remaining rest if paused from rest | grey, static | native Resume button |
| Ambient (any state) | small label, no slant | Teko Light, no slant, #B8B8B8 | none | minimal, no motif |

- Summary uses Teko for Sets / Reps / Duration and native text for reps per set, plus a native Done button. It may scroll.
- The controls page stays functionally identical (+1, −1, end set, mode switch, end workout with confirmation) and only gets the tokens.

### Home, pickers, settings (phase 3)

- **Home:** fixed, never scrolls.
  - Wordmark "JUST REPS" (Teko, slanted) with a StripeMotif to its left. Drop the wordmark on small screens (< 210 dp tall).
  - Rest and Target cards side by side: Teko value, native small label (REST, TARGET).
  - Mode as a filled green CompactButton or tonal button, and Settings outlined, in one row.
  - Native EdgeButton START in green with black content: a StripeMotif plus "START" in slanted Teko inside the button. The button's native shape is kept.
  - At 192 dp no control may overlap the EdgeButton, and touch targets stay at least 48 dp. Remove decoration before shrinking controls.
- **Pickers:** keep the native TimePicker and Picker. Apply the tokens. Use Teko for the selected value only if the API allows it cleanly (e.g. through MaterialTheme typography); otherwise keep the native type. No wraparound on the target picker; Off stays a valid option.
- **Settings and calibration:** native controls, tokens only, selected state green.

## Verification (every phase)

- `:app:testDebugUnitTest`, `:app:lintDebug` (no issues) and `:app:assembleDebug` pass. `:core:test` stays green (core is not touched).
- Robolectric screenshots at 227 and 192 dp for every state touched, opened and actually looked at. Check:
  - circle clipping;
  - collision with the system clock;
  - slant overhang;
  - EdgeButton overlap;
  - text fit at font scale 1.0 and 1.3 (add a font-scale variant for the hero screens).
- A contact sheet PNG of the phase's screenshots (generated by the test or a small script) in `app/build/screenshots/`.
- Nothing is claimed about the physical watch.
