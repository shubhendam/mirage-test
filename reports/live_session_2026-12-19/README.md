# Live path check: what the app actually looks at

Session recorded on the phone 2026-12-19 16:49, 15 frames. Height 1.5 m, stop at 2 m, path 0.8 m, vote on.
Every distance in this report is recomputed from the saved frames and matches what the app recorded.
Sections 1–4 show the app **as it ran** in this session; [section 5](#5-fixes-now-in-the-app-replayed-on-this-session) shows the fixes made afterwards.

![overview](overview.jpg)

## 1. What goes into Mirage: the whole frame

- The whole preview, exactly as shown on screen, scaled to **328x512**. **Nothing is cropped.**
  The left half of each frame image below is that exact model input (the app saves it as `frame_XXXXX.jpg`).
- Mirage is called **twice** on the same image every frame:
  1. **objects**: every object it can find, each with a box and an outline (mask), confidence 0.3 or higher
  2. **vote**: one question, "path_ahead: clear or blocked?"
- The cyan lines, red line and white lines are **not** sent to the model, and they don't limit what it sees.
  They are only used **after** Mirage answers, to decide which of its detections matter.

## 2. What decides STOP (after Mirage answers)

```
Mirage objects ──► bottom edge of each outline (48 points) = where it touches the floor (dots)
                │
                ├─► each dot → metres on the floor (phone tilt + 1.5 m height + lens focal length)
                │
                └─► any dot inside the CYAN ZONE and the name is not a floor word?  ──► STOP "<name> X m ahead"

CYAN ZONE = 0.8 m-wide strip straight ahead, from the bottom of the screen UP TO the red line (2 m)
Floor words (ignored): floor, ground, rug, carpet, tile, road, sidewalk, path, grass, shadow, ...

Also STOP: Mirage vote "blocked" >= 0.77 for 3 frames in a row   (never fired in this session)
GO shown only after 2 clear frames in a row (STOP is immediate)
```

That means:
- **Anything above the red line (beyond 2 m) can never cause STOP**, even a wall.
- **Anything whose floor contact is outside the cyan lines can never cause STOP.**
- Anything Mirage reports with its floor contact inside the zone **does** cause STOP, whatever its score (0.3+),
  its size, or whether it's flat. That last point is where most false STOPs come from.

## 3. How to read the frame images

| Mark | Meaning |
|---|---|
| Green border (left) | the exact image Mirage received |
| Cyan filled strip | the decision zone (0.8 m wide, from the bottom of the screen to 2 m) |
| Red line | stop distance (2 m) |
| White lines | 1 m / 3 m guides |
| **Red** outline + label | object that caused STOP (`name distance`) |
| **Amber** outline | object whose floor contact is in the 0.8 m strip but **beyond** 2 m (seen, no STOP) |
| Grey outline | object outside the strip, or a floor word (`[floor-ignored]`) |
| Dots | floor contacts: green = outside the strip, amber = inside the strip, red = inside the zone (caused STOP) |
| Header | `shown` = what the screen said, `this frame` = this frame alone (before the 2-clear-frames hold) |

## 4. Frame by frame

| # | Screen | This frame | What touched the zone | Verdict |
|---|---|---|---|---|
| [1](frames/frame_01.jpg) | STOP | STOP | "black square" 0.4 m, box = whole frame | **False.** The frame is fully black (brightness 0/255) because the camera hadn't sent a picture yet. Mirage made something up. |
| [2](frames/frame_02.jpg) | STOP | GO | nothing (floor only) | Correct GO, but the screen still showed STOP because of the 2-clear-frames hold |
| [3](frames/frame_03.jpg) | STOP | STOP | "cushion" 0.9 m (score 0.74) | **False.** It's the flat oval mat on the floor |
| [4](frames/frame_04.jpg) | STOP | GO | nothing | mat not detected this time; screen held STOP |
| [5](frames/frame_05.jpg) | GO | GO | nothing | correct |
| [6](frames/frame_06.jpg) | STOP | STOP | "woven mat" 0.85 m (0.75) | **False.** "mat" isn't in the floor-word list |
| [7](frames/frame_07.jpg) | STOP | STOP | "ottoman" 0.8 m (0.70) | **False.** Same mat, different name |
| [8](frames/frame_08.jpg) | STOP | GO | nothing | screen held STOP (vote 0.82, only frame above 0.77) |
| [9](frames/frame_09.jpg) | GO | GO | nothing | correct |
| [10](frames/frame_10.jpg) | STOP | STOP | "blanket" 0.5 m (0.56), a sliver at the very bottom edge | **False.** The mat's edge again |
| [11](frames/frame_11.jpg) | STOP | STOP | right wall / door frame 1.75 m, **1 contact point** just inside the strip edge | Borderline. You'd walk past it; it only grazes the 0.8 m strip |
| [12](frames/frame_12.jpg) | STOP | STOP | "wall" 1.2 m, **score 0.30**, box covers 70% of the frame and its outline spills onto the floor | **False.** Junk detection |
| [13](frames/frame_13.jpg) | STOP | STOP | open door on the right, 0.9 m | Probably real: the door leaf is close and near the path edge |
| [14](frames/frame_14.jpg) | STOP | STOP | end door 1.95 m (0.59) **and** "door" 0.5 m (0.42, box = bottom half of the frame, really the floor) | Real STOP (end door is under 2 m), but the reason shown was the junk box |
| [15](frames/frame_15.jpg) | STOP | STOP | end wall 1.8 m (0.55) plus 3 junk whole-frame "wall/doorway" boxes at 0.4 m | Real STOP, junk reason |

**Summary:** 10 of 15 frames were STOP on their own. 3 were real (13–15), 1 borderline (11), and **6 false**:
the black first frame, the flat mat (4 times, under 4 different names) and one junk low-score wall.
Frames 2, 4 and 8 were clear but still showed STOP because GO needs 2 clear frames in a row.

## 5. Fixes now in the app, replayed on this session

| Fix | Rule in the app |
|---|---|
| Skip near-black frames | mean brightness < 15/255 → UNSURE "Camera image too dark", Mirage isn't called |
| Ignore unsure detections | score < 0.45 → drawn as "(low score)", can't cause STOP (adjustable `minScore`) |
| Safe words (floor-type things) | ~45 words judged by the **last** word of the name: floor, mat, doormat, rug, carpet, blanket, tile, road, grass, shadow, reflection, ... ("woven mat" is safe, "floor lamp" isn't) |
| Ignore grazes | an object needs 3+ of its 48 floor points inside the zone (1 if it has no mask) |
| *Not added:* ignore boxes > 50% of the frame | left out on purpose: a wall right in front of you also fills the frame |

Replay of the 15 frames with the new rules:

| # | Before | After |
|---|---|---|
| 1 | STOP (black square) | **UNSURE** (too dark) |
| 3 | STOP (cushion = the mat) | STOP |
| 6 | STOP (woven mat) | **GO** |
| 7 | STOP (ottoman = the mat) | STOP |
| 10 | STOP (blanket = the mat's edge) | **GO** |
| 11 | STOP (door frame grazing the edge) | **GO** |
| 12 | STOP (junk wall, score 0.30) | **GO** |
| 13–15 | STOP (end of the hallway) | STOP (still correct) |
| 2, 4, 5, 8, 9 | GO | GO |

False STOPs: **6 → 2**. All 3 real STOPs still fire.

**What's left:** the mat when Mirage calls it "cushion" or "ottoman". A single camera can't tell a flat mat from a low
cushion: both are a blob whose bottom edge sits on the floor. Adding those names would also hide real cushions.
Real fixes are depth (the planned stereo cameras), or a softer "caution" beep for low soft objects instead of STOP.

Raw data: `raw/` is the session pulled from the phone (model-input JPGs, plus per-frame JSON with Mirage's raw output, tilt, optics and decision).
Regenerate: `python render_review.py raw frames`. It mirrors the `PathCheck.kt` rules **as recorded** (before the fixes), so the images show what the app actually did.
