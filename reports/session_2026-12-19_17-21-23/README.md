# Live path check: walk-through on 2026-12-19 17:21 (new build)

First session with the new filters: skip dark frames, min score 0.45, floor-type safe words, 3+ points in the zone.
A walk through the house with a water bottle placed in the path as a test obstacle.
Every annotation is recomputed from the recorded data and matches the phone's own decision for all 154 frames.

![overview](overview.jpg)

| | |
|---|---|
| Frames | 154 in 2 min (121 s), Nothing AIN065 |
| Speed | 1.3 analysed frames/s, median latency 736 ms (objects 544 ms + vote 181 ms) |
| Settings | height 1.5 m, path 0.8 m, stop distance **2 m** for frames 1–51, **1 m** from frame 53 |
| Tilt | 37–54°, so the bottom of the screen met the floor 0–0.45 m ahead ("Near") |
| Screen showed | GO 71 · STOP 77 · UNSURE 6 |
| Per frame | GO 87 · STOP 62 · UNSURE 5 |

## What worked

- **Dark start:** frames 1–5 were black while the camera started. They show UNSURE "Camera image too dark" and Mirage isn't called.
  In the previous session the same situation gave a STOP for a made-up "black square".
- **Bottle test:** STOP every time the bottle was inside the stop distance (frames 40–47, 55, 58) and GO when it was
  beyond it (137–154, bottle 1.5–2.5 m away with stop at 1 m). Mirage named it bottle, canister, jar, container or box.
  The name doesn't matter for the decision.
- **The new filters did their job:** with the old rules, **24 more frames** would have been STOP. Inside the zone the app
  ignored 73 low-score detections and 7 grazes. The doormat came back as "carpet" or "blanket", both safe words.
- **No missed obstacle** stands out in the GO frames. Frame 90 is the one doubtful case (see below), and the screen
  still showed STOP there.

## The 62 STOP frames

| Kind | Frames | Count |
|---|---|---|
| **Real:** an obstacle in the path within the stop distance | bottle 40–47, 55, 58 · red chair 13 · end-of-hallway door/grille 19–21, 82–89, 91–93 · wall corner 48–50 · furniture at the path edge 7 · washing machine 87, 96, 102, 109–114 (Mirage called it fridge, toilet or sink) · kitchen counter and tub 122–125 · chair and door 127–129 | 46 |
| **Mirage vote** (blocked ≥ 0.77 for 3 frames) | 97, 99–101, 105–106 (narrow gap past the washing machine) · 132–133 (door about 1.3 m ahead, just past the 1 m line) | 8 |
| Borderline | 68 (motion blur while turning by a wall) · 98 (only 3 points in the zone) · 107–108 (something at the bottom-right corner) | 4 |
| **False** | 131, 135, 136, 148: **Mirage labelled the floor itself** as "wall", "bed" or "table" | 4 |

In frames 44, 56 and 57 the decision was right (the bottle was in the zone), but the **reason** shown was one of those
floor-as-object detections ("wooden surface 0.1 m", "table 0.2 m").

## What's still wrong

1. **Floor labelled as an object** (4 false STOPs, plus 3 wrong reasons). The outline covers the floor down to the bottom
   of the screen, so it lands in the zone at 0.1–0.2 m. See [135](frames/frame_135.jpg). Next fixes to try:
   - add `surface` to the safe words
   - treat an outline that fills most of the zone and only touches the floor at the very bottom edge of the frame as floor.
     This needs testing so it can't hide something right at your feet.
2. **Possible miss, [frame 90](frames/frame_090.jpg)** (screen still showed STOP): standing right beside the door, Mirage
   outlined the door only at the top, not down to the floor, so nothing reached the zone.
3. **Labels jump around:** the washing machine was called refrigerator, toilet, sink, cabinet and chair; the bottle went
   by five names. This doesn't affect STOP, but it matters if names are ever spoken out loud.
4. **Speed:** 1.3 frames/s with the vote on. Switching the vote off saves about 180 ms a frame, but it added 8 STOPs here.

## Key frames (left: exact model input · right: what the decision used)

| | |
|---|---|
| [001](frames/frame_001.jpg) dark start, skipped | [042](frames/frame_042.jpg) bottle 1.2 m → STOP |
| [013](frames/frame_013.jpg) chair 1.7 m → STOP | [149](frames/frame_149.jpg) bottle past the 1 m line → GO |
| [081](frames/frame_081.jpg) doormat = safe word, door just past 1 m → GO | [083](frames/frame_083.jpg) door 0.6 m → STOP |
| [100](frames/frame_100.jpg) vote-triggered STOP | [124](frames/frame_124.jpg) kitchen counter 0.5 m → STOP |
| [135](frames/frame_135.jpg) **false**: floor called "bed" | [090](frames/frame_090.jpg) possible miss beside the door |

![bottle STOP](frames/frame_042.jpg)

**All 154 frames** (decision side only, 28 per sheet):
[1–28](sheets/sheet_1.jpg) · [29–56](sheets/sheet_2.jpg) · [57–84](sheets/sheet_3.jpg) · [85–112](sheets/sheet_4.jpg) ·
[113–140](sheets/sheet_5.jpg) · [141–154](sheets/sheet_6.jpg)

## How to read the images

| Mark | Meaning |
|---|---|
| Green border (left) | the exact image Mirage received: the whole screen, never cropped |
| Shaded cyan zone | the stop zone: 0.8 m wide, from the bottom of the screen to the red line |
| Red line | stop distance (2 m, later 1 m) |
| **Red** outline | object that caused STOP (`name distance`) |
| **Amber** outline | in the 0.8 m corridor but beyond the stop line |
| Grey outline | outside the corridor, or ignored: `(low score)`, `(edge)` or `[floor]` (safe word) |
| Dots | floor contacts: red/amber = inside the zone, green = outside |
| Header | `shown` = what the screen said, `this frame` = this frame alone; height, tilt, Near, vote, brightness |

`raw/` is the full session pulled from the phone: model-input JPGs, plus per-frame JSON with Mirage's raw output, tilt,
optics, assessments and decision. Regenerate the images with `python render_session.py raw <out_dir> 1.5`. The script
also checks its maths against the phone's recorded decisions.
