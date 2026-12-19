"""Annotate a recorded live session with the current PathCheck.kt rules.

usage: python render_session.py <session_dir> <out_dir> [scale]
Left panel = exact model input, right panel = what the decision used. Also writes frames.json.
"""
import glob, json, os, re, sys
from math import atan, tan, cos, sin, radians, pi
from PIL import Image, ImageDraw, ImageFont

src, out_dir = sys.argv[1], sys.argv[2]
SCALE = float(sys.argv[3]) if len(sys.argv) > 3 else 2
os.makedirs(out_dir, exist_ok=True)
info = json.load(open(os.path.join(src, "session.json"), encoding="utf-8"))
SURF = set(info.get("surface_words") or [])
MIN_POINTS = info.get("min_zone_points", 3)
font = ImageFont.truetype("arial.ttf", 11)
big = ImageFont.truetype("arialbd.ttf", 13)
RED, AMBER, GREY, CYAN = (255, 40, 40), (255, 196, 0), (190, 190, 190), (0, 229, 255)


def is_surface(name):
    words = [w for w in re.split(r"[^a-z]+", name.lower()) if w]
    return bool(words) and (words[-1] in SURF or words[-1].removesuffix("s") in SURF)


def contacts(o, columns=48):
    x1, y1, x2, y2 = [min(max(v / 1000, 0), 1) for v in o["bbox"]]
    polys = [[v / 1000 for v in p[: len(p) // 2 * 2]] for p in (o.get("mask") or []) if len(p) >= 6]
    if not polys:
        return [(x1, y2), (x2, y2)], False
    pts = []
    for i in range(columns):
        x = x1 + (x2 - x1) * (i + 0.5) / columns
        low = None
        for q in polys:
            n = len(q)
            for k in range(0, n, 2):
                ax, ay, bx, by = q[k], q[k + 1], q[(k + 2) % n], q[(k + 3) % n]
                if (ax <= x < bx) or (bx <= x < ax):
                    y = ay + (x - ax) * (by - ay) / (bx - ax)
                    low = y if low is None else max(low, y)
        if low is not None:
            pts.append((x, min(low, 1.0)))
    return pts, True


rows, mismatches = [], 0
for f in sorted(glob.glob(os.path.join(src, "frame_*.json"))):
    rec = json.load(open(f, encoding="utf-8"))
    n = rec["frame"]
    raw_im = Image.open(f.replace(".json", ".jpg")).convert("RGB")
    sw, sh = int(raw_im.size[0] * SCALE), int(raw_im.size[1] * SCALE)
    raw_im = raw_im.resize((sw, sh))
    base = raw_im.convert("RGBA")

    def layer(fn):
        global base
        lay = Image.new("RGBA", (sw, sh), (0, 0, 0, 0))
        fn(ImageDraw.Draw(lay))
        base = Image.alpha_composite(base, lay)

    top = Image.new("RGBA", (sw, sh), (0, 0, 0, 0))
    d = ImageDraw.Draw(top)
    raw = rec.get("raw_objects")
    if isinstance(raw, str):
        raw = json.loads(re.sub(r"-?nan(\([a-z]*\))?", "null", raw, flags=re.I))
    objs = (raw or {}).get("objects", []) if rec["reason"] != "Camera image too dark" else []
    st = rec["settings"]
    stop, half, h, min_score = st["stop_distance_m"], st["path_width_m"] / 2, st["camera_height_m"], st.get("min_score", 0.45)
    W, H, fpx = rec["view"]["width"], rec["view"]["height"], rec["view"]["focal_px"]
    tilt = rec.get("tilt")
    geo = tilt is not None and rec["frame_decision"] != "Unsure"
    if geo:
        p = radians(tilt["pitch_deg"]); cx, cy = W / 2, H / 2
        dist = lambda v: (lambda b: None if b <= 0 else h / tan(b))(min(p + atan((v - cy) / fpx), pi / 2 - 1e-3))
        depth = lambda dd: dd * cos(p) + h * sin(p)
        row = lambda dd: (cy + fpx * tan(atan(h / dd) - p)) / H * sh
        col = lambda x, dd: (cx + fpx * x / depth(dd)) / W * sw
        near = dist(H)
    notes = []
    recorded = rec["assessments"]
    for idx, o in enumerate(objs):
        name = o.get("name", "?")
        score = o.get("score")
        surface = is_surface(name)
        x1, y1, x2, y2 = [min(max(v / 1000, 0), 1) for v in o["bbox"]]
        pts, has_mask = contacts(o)
        hits = []
        if geo:
            for x, y in pts:
                dd = dist(y * H)
                if dd is not None and abs((x * W - cx) * depth(dd) / fpx) <= half:
                    hits.append((x, y, dd))
        zone = sum(1 for t in hits if t[2] <= stop)
        ignored = None
        if zone:
            if surface: ignored = "floor"
            elif score is not None and score < min_score: ignored = "low score"
            elif zone < (MIN_POINTS if has_mask else 1): ignored = "edge"
        blocking = zone > 0 and ignored is None
        dmin = min((t[2] for t in hits), default=None)
        if idx < len(recorded) and (recorded[idx]["blocking"] != blocking or recorded[idx].get("ignored") != ignored):
            mismatches += 1
            print("MISMATCH", n, name, recorded[idx]["blocking"], recorded[idx].get("ignored"), "vs", blocking, ignored)
        color = RED if blocking else (AMBER if hits and ignored is None and not surface else GREY)

        def masks(dd, o=o, color=color, blocking=blocking):
            for poly in o.get("mask") or []:
                q = [(poly[i] / 1000 * sw, poly[i + 1] / 1000 * sh) for i in range(0, len(poly) - 1, 2)]
                if len(q) >= 3:
                    dd.polygon(q, fill=color + ((90,) if blocking else (30,)), outline=color + (200,))
        layer(masks)
        d.rectangle([x1 * sw, y1 * sh, x2 * sw, y2 * sh], outline=color + (255,), width=2 if blocking else 1)
        inside = {round(t[0], 9) for t in hits if t[2] <= stop}
        for x, y in pts:
            r = 3 if round(x, 9) in inside else 2
            fill = (RED if blocking else AMBER) if round(x, 9) in inside else (120, 255, 120)
            d.ellipse([x * sw - r, y * sh - r, x * sw + r, y * sh + r], fill=fill + (255,))
        tag = name + (f" {dmin:.1f}m" if dmin is not None else "") + (f" ({ignored})" if ignored and ignored != "floor" else "") + (" [floor]" if surface else "")
        d.text((x1 * sw + 3, y1 * sh + 2), tag, fill=color + (255,), font=font)
        notes.append(dict(name=name, score=score, surface=surface, zone_points=zone, ignored=ignored, blocking=blocking, dist=dmin))
    if geo and near is not None and stop > near:
        zone_poly = [(col(-half, near), row(near)), (col(-half, stop), row(stop)), (col(half, stop), row(stop)), (col(half, near), row(near))]
        layer(lambda dd: dd.polygon(zone_poly, fill=CYAN + (70,), outline=CYAN + (255,)))
        for x in (-half, half):
            d.line([(col(x, near), row(near)), (col(x, 6), row(6))], fill=CYAN + (255,), width=3)
        d.line([(col(-half, stop), row(stop)), (col(half, stop), row(stop))], fill=(255, 0, 0, 255), width=4)
        for dd in (1, 2, 3):
            if dd > near and dd != stop:
                d.line([(col(-half, dd), row(dd)), (col(half, dd), row(dd))], fill=(255, 255, 255, 160), width=1)
                d.text((col(half, dd) + 4, row(dd) - 7), f"{dd} m", fill=(255, 255, 255, 255), font=font)
    im = Image.alpha_composite(base, top).convert("RGB")
    vote = rec.get("mirage_vote") or {}
    left = raw_im.copy(); ld = ImageDraw.Draw(left)
    ld.rectangle([0, 0, sw - 1, sh - 1], outline=(80, 255, 80), width=4)
    ld.rectangle([0, sh - 22, sw, sh], fill=(0, 0, 0))
    ld.text((6, sh - 18), f"MODEL INPUT: whole frame {rec['input']['width']}x{rec['input']['height']} (no crop)", fill=(80, 255, 80), font=font)
    rd = ImageDraw.Draw(im)
    rd.rectangle([0, sh - 22, sw, sh], fill=(0, 0, 0))
    rd.text((6, sh - 18), f"DECISION: only the shaded zone counts (stop at {stop:g} m)", fill=CYAN, font=font)
    gap = 8
    head = Image.new("RGB", (2 * sw + gap, 46), (0, 0, 0)); hd = ImageDraw.Draw(head)
    col_ = {"Stop": (255, 70, 70), "Go": (80, 220, 80)}.get(rec["decision"], (200, 200, 200))
    hd.text((6, 4), f"#{n}  shown: {rec['decision'].upper()}   this frame: {rec['frame_decision'].upper()}   |   {rec['reason']}", fill=col_, font=big)
    near_txt = f"{rec['view_starts_m']:.2f} m" if rec.get("view_starts_m") is not None else "-"
    hd.text((6, 26), (f"height {h:g} m  tilt {tilt['pitch_deg']:.0f}°  near {near_txt}  |  vote blocked {vote.get('blocked', 0):.2f} (streak {rec.get('vote_streak')})  |  brightness {rec.get('brightness', 0):.0f}" if tilt else ""), fill=(230, 230, 230), font=font)
    full = Image.new("RGB", (2 * sw + gap, sh + 46), (0, 0, 0)); full.paste(head, (0, 0)); full.paste(left, (0, 46)); full.paste(im, (sw + gap, 46))
    full.save(os.path.join(out_dir, f"frame_{n:03d}.jpg"), quality=82)
    rows.append(dict(frame=n, decision=rec["decision"], frame_decision=rec["frame_decision"], reason=rec["reason"],
                     vote_triggered=rec.get("vote_triggered"), vote=vote.get("blocked"), stop=stop,
                     pitch=tilt and tilt["pitch_deg"], near=rec.get("view_starts_m"), objects=notes))
json.dump(rows, open(os.path.join(out_dir, "frames.json"), "w"), indent=1)
print(len(rows), "frames,", mismatches, "mismatches vs the app")
