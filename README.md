# Mirage on Android: on-device scene description & walking-path check

An Android test app for [Cactus Mirage](https://huggingface.co/Cactus-Compute/mirage). Mirage is a 51M-parameter vision model (21.6 MB, 2-bit). It returns objects, boxes, masks, OCR text, relations and short reasoning as JSON in a single pass. Everything runs on the phone CPU through the [Cactus runtime](https://huggingface.co/Cactus-Compute/cactus) (`libcactus.a`, called over JNI).

The app has two modes:

1. **Viewfinder ("What is this?")**: tap to describe the current camera frame.
2. **Live path check**: frames are analysed back to back and give a **GO / STOP** decision. This is a prototype for camera glasses for blind users.

A RAM meter is always at the top: system RAM used / total, and the app's PSS. A **Recorded sessions** button on the main screen lists every live-check recording and can delete them.

## 1. Viewfinder: describe the scene

![Viewfinder describe](docs/viewfinder_describe.jpg)

- The camera fills 2/3 of the screen. "What is this?" sends the visible frame, scaled to at most 1024 px, to `cactus_describe`. The request includes every section: scene, objects, text, relations and reasoning.
- Mirage doesn't write prose. The app formats the JSON into Description (Mirage's reasoning trace), Objects, Relations, Text and Scene.
- The app shows generation time and model load time. Raw JSON is logged to Logcat under the tag `Mirage`.

## 2. Live path check (GO / STOP)

### What Mirage sees vs. what decides STOP

![Model input vs decision](reports/session_2026-12-19_17-21-23/frames/frame_042.jpg)

*Left: the exact image sent to Mirage. It's the **whole** screen, never cropped. Right: what the decision uses. Only objects whose floor contact lands in the **shaded cyan zone** count. The zone is the 0.8 m-wide corridor from the bottom of the screen up to the red stop line (2 m here). Red = caused STOP (here a test water bottle at 1.2 m and the wall behind it), amber = in the corridor but beyond the stop line, grey = ignored (`(low score)`, `(edge)`, `[floor]`). Dots are the floor contacts. The header shows the height, tilt and Near the maths used.*

### A whole session, frame by frame

![Session overview](reports/session_2026-12-19_17-21-23/overview.jpg)

*15 of 154 frames from a 2-minute walk through the house on the current build (2026-12-19 17:21), annotated from the phone's recording. The stop distance was 2 m, then 1 m from frame 53. The test bottle gives STOP inside the stop distance (41, 42) and GO beyond it (141, 149). #135 is a false STOP: Mirage called the floor "bed". The [full analysis](reports/session_2026-12-19_17-21-23/README.md) covers all 154 frames ([contact sheets](reports/session_2026-12-19_17-21-23/sheets/)), every STOP, and the raw recording.*

How it decides:

- **Mirage detects objects.** Each call requests objects with boxes and mask outlines on a 512 px frame.
- **Geometry gives distance.** The phone's tilt (gravity sensor), the camera's focal length and sensor size (Camera2), and the camera height together form a flat-ground pinhole model. Where an object's outline meets the floor gives its distance and sideways offset.
- **STOP** if an object touches the floor inside the stop zone (corridor × closer than the stop distance). The corridor, distance lines and stop line move live with your head tilt, like ADAS guide lines.
- **Ignored** (drawn but never STOP):
  - **Safe words**, about 45 floor-type things judged by the last word of the name: floor, mat, doormat, rug, carpet, blanket, tile, road, grass, shadow, reflection and so on. "woven mat" is safe; "floor lamp" is not.
  - Detections scoring **below 0.45**.
  - **Grazes**: fewer than 3 of the object's 48 floor points inside the zone.
- **Dark frames** (brightness < 15/255, e.g. the camera still starting) are skipped as UNSURE. Mirage invents objects in black frames.
- **Mirage vote:** a separate `form` call asks for `path_ahead` as clear or blocked. If `blocked` is at least 0.77 for 3 frames in a row, the app also forces STOP.
- **Fail-safe:** STOP takes effect after one frame, GO needs 2 clear frames. The app shows UNSURE (never GO) when the tilt is out of range, the phone leans sideways, the engine errors, or the stop line is out of view.
- A short beep plays on STOP. Height, stop distance and path width can be adjusted on screen.
- **What the geometry assumes** is shown in bold under the camera: **Height** (set by hand, default 1.5 m) and **Tilt** (measured), plus Roll and **Near**. Near is where the bottom edge of the screen meets the floor. If Near doesn't match reality, the height setting is off.
- **Session recordings:** every live run gets its own folder `Android/data/com.example.mirage_app/files/sessions/<start time>/`. Each frame is saved as the exact model input `.jpg` plus a `.json` with tilt, settings, timings, assessments (with `zone_points` and why an object was `ignored`), brightness, the vote and the raw output. Sessions are kept until deleted from **Recorded sessions**.

## Findings so far

- The phone (Nothing AIN065) takes about 200 ms per objects-only call on CPU. A full describe takes under 700 ms end to end.
- If `form` is in the options, the engine returns **only** the form and no objects. The vote therefore runs as a second call.
- The engine sometimes writes scores as bare `nan` / `-nan(ind)`, which is invalid JSON. These are sanitised before parsing.
- On a plain wall, Mirage mostly abstains on the vote and often doesn't detect the wall as an object. Walls, glass, drop-offs and overhangs need real depth, such as the planned stereo camera stage.
- **Why the filters exist:** an earlier 15-frame session had 6 false STOPs. They came from a black first frame, a flat floor mat, a 0.30-score junk "wall", and a door frame grazing the corridor edge.
- **Walk-through on the current build** ([analysis](reports/session_2026-12-19_17-21-23/README.md)), 154 frames at 1.3 frames/s (median latency 736 ms with the vote on):
  - The dark start was skipped.
  - The test bottle was caught every time it was inside the stop distance.
  - With the old rules, 24 more frames would have been STOP.
  - Of 62 STOP frames: 46 real, 8 from the Mirage vote, 4 borderline, and **4 false**.
  - All 4 false ones are **Mirage labelling the floor itself** as "bed", "table" or "wall". That's the next thing to fix.

> ⚠️ This is a research prototype and not a mobility aid. Don't rely on it for safety.

## Build

- Android Studio with AGP 8.12, NDK `27.0.12077973` and CMake 3.22.1.
- **arm64 devices only.** The Cactus runtime is linked for `arm64-v8a`, so it won't run on x86 emulators.
- `./gradlew assembleDebug`

## Layout

```
app/src/main/assets/mirage/        mirage.cact (2-bit weights) + config.json
third_party/cactus/android-arm64/  libcactus.a + cactus.h (Cactus runtime 4.1.1)
app/src/main/cpp/                  JNI bridge (mirage_jni.cpp) + CMake
app/src/main/java/.../
  CactusNative.kt, MirageEngine.kt  native calls, frame preparation
  MirageFormatter.kt                JSON -> readable description
  PathCheck.kt                      ground model, GO/STOP rule, vote trigger
  CameraOptics.kt, DeviceTilt.kt    focal length / sensor size, phone pitch
  SessionRecorder.kt                per-session folders: frame dump, list, delete
  ui/                               Compose screens (incl. SessionsScreen) + path overlay
reports/session_2026-12-19_17-21-23/
                                   walk-through analysis: README, overview, contact sheets of
                                   all frames, key frames, raw phone recording, render_session.py
```

## Credits

Mirage weights and the Cactus runtime are by [Cactus Compute](https://cactuscompute.com/blog/mirage), Apache-2.0 (see `third_party/cactus/LICENSE`).
