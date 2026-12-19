"""Draw what the live path check considered on each recorded frame (mirrors PathCheck.kt)."""
import glob, json, os, re, sys
from math import atan, tan, cos, sin, radians, pi
from PIL import Image, ImageDraw, ImageFont

src, out_dir = sys.argv[1], sys.argv[2]
os.makedirs(out_dir, exist_ok=True)
SURF = {"floor", "flooring", "ground", "road", "street", "sidewalk", "pavement", "carpet", "rug", "tile", "tiles",
        "grass", "lawn", "asphalt", "dirt", "sand", "snow", "path", "pathway", "walkway", "shadow"}
font = ImageFont.truetype("arial.ttf", 11)
big = ImageFont.truetype("arialbd.ttf", 13)
SCALE = 2  # upscale the 328x512 model input so labels are readable


def contacts(obj, columns=48):
    x1, y1, x2, y2 = [min(max(v / 1000, 0), 1) for v in obj["bbox"]]
    polys = [p for p in (obj.get("mask") or []) if len(p) >= 6]
    if not polys:
        return [(x1, y2), (x2, y2)]
    pts = []
    for i in range(columns):
        x = x1 + (x2 - x1) * (i + 0.5) / columns
        low = None
        for p in polys:
            q = [v / 1000 for v in p[: len(p) // 2 * 2]]
            n = len(q) // 2
            for k in range(n):
                ax, ay, bx, by = q[2 * k], q[2 * k + 1], q[(2 * k + 2) % len(q)], q[(2 * k + 3) % len(q)]
                if (ax <= x < bx) or (bx <= x < ax):
                    y = ay + (x - ax) * (by - ay) / (bx - ax)
                    low = y if low is None else max(low, y)
        if low is not None:
            pts.append((x, min(low, 1.0)))
    return pts


rows = []
for f in sorted(glob.glob(os.path.join(src, "frame_*.json"))):
    rec = json.load(open(f, encoding="utf-8"))
    n = rec["frame"]
    im = Image.open(f.replace(".json", ".jpg")).convert("RGB")
    sw, sh = im.size[0] * SCALE, im.size[1] * SCALE
    im = im.resize((sw, sh))
    raw_im = im.copy()
    base = im.convert("RGBA")
    def layer(fn):
        global base
        l = Image.new("RGBA", (sw, sh), (0, 0, 0, 0)); fn(ImageDraw.Draw(l)); base = Image.alpha_composite(base, l)
    top = Image.new("RGBA", (sw, sh), (0, 0, 0, 0))
    d = ImageDraw.Draw(top)  # dots, labels, corridor lines: drawn last, on top of everything
    raw = rec.get("raw_objects")
    if isinstance(raw, str):
        raw = json.loads(re.sub(r"-?nan(\([a-z]*\))?", "null", raw, flags=re.I))
    objs = (raw or {}).get("objects", [])
    st = rec["settings"]; stop, half, h = st["stop_distance_m"], st["path_width_m"] / 2, st["camera_height_m"]
    W, H, fpx = rec["view"]["width"], rec["view"]["height"], rec["view"]["focal_px"]
    tilt = rec.get("tilt")
    notes = []
    if tilt:
        p = radians(tilt["pitch_deg"]); cx, cy = W / 2, H / 2
        dist = lambda v: (lambda b: None if b <= 0 else h / tan(b))(min(p + atan((v - cy) / fpx), pi / 2 - 1e-3))
        depth = lambda dd: dd * cos(p) + h * sin(p)
        row = lambda dd: (cy + fpx * tan(atan(h / dd) - p)) / H * sh
        col = lambda x, dd: (cx + fpx * x / depth(dd)) / W * sw
        near = dist(H)
        # The decision zone: inside the corridor, between the bottom of the view and the stop line.
        steps = [near + (stop - near) * i / 20 for i in range(21)]
        zone = [(col(-half, s), row(s)) for s in steps] + [(col(half, s), row(s)) for s in reversed(steps)]
        corridor = lambda dd: dd.polygon(zone, fill=(0, 229, 255, 70), outline=(0, 229, 255, 255))
        for x in (-half, half):
            d.line([(col(x, near), row(near)), (col(x, 6), row(6))], fill=(0, 229, 255, 255), width=3)
        d.line([(col(-half, stop), row(stop)), (col(half, stop), row(stop))], fill=(255, 0, 0, 255), width=4)
        for dd in (1, 3):
            if dd > near:
                d.line([(col(-half, dd), row(dd)), (col(half, dd), row(dd))], fill=(255, 255, 255, 160), width=1)
                d.text((col(half, dd) + 4, row(dd) - 7), f"{dd} m", fill=(255, 255, 255, 255), font=font)
    for o in objs:
        name = o.get("name", "?")
        surface = any(w in SURF for w in re.split(r"[^a-z]+", name.lower()))
        x1, y1, x2, y2 = [min(max(v / 1000, 0), 1) for v in o["bbox"]]
        pts = contacts(o)
        hits = []
        if tilt:
            for x, y in pts:
                dd = dist(y * H)
                if dd is not None and abs((x * W - cx) * depth(dd) / fpx) <= half:
                    hits.append((x, y, dd))
        dmin = min((t[2] for t in hits), default=None)
        blocking = dmin is not None and not surface and dmin <= stop
        color = (255, 40, 40) if blocking else ((255, 196, 0) if hits and not surface else (190, 190, 190))
        def masks(dd, o=o, color=color, blocking=blocking):
            for poly in o.get("mask") or []:
                q = [(poly[i] / 1000 * sw, poly[i + 1] / 1000 * sh) for i in range(0, len(poly) - 1, 2)]
                if len(q) >= 3:
                    dd.polygon(q, fill=color + ((90,) if blocking else (30,)), outline=color + (200,))
        layer(masks)
        d.rectangle([x1 * sw, y1 * sh, x2 * sw, y2 * sh], outline=color + (255,), width=2 if blocking else 1)
        for x, y in pts:
            inside = any(abs(x - t[0]) < 1e-9 for t in hits)
            r = 3 if inside else 2
            d.ellipse([x * sw - r, y * sh - r, x * sw + r, y * sh + r],
                      fill=((255, 40, 40) if blocking and inside else (255, 196, 0) if inside else (120, 255, 120)) + (255,))
        tag = f"{name}" + (f" {dmin:.1f}m" if dmin is not None else "") + (" [floor-ignored]" if surface else "")
        d.text((x1 * sw + 3, y1 * sh + 2), tag, fill=color + (255,), font=font)
        rec_d = [a["distance_m"] for a in rec["assessments"] if a["name"] == name and abs(a["box"][0] - x1) < 0.006 and abs(a["box"][1] - y1) < 0.006]
        if rec_d and not ((rec_d[0] is None and dmin is None) or (rec_d[0] is not None and dmin is not None and abs(rec_d[0] - dmin) < 0.02)):
            print("MISMATCH", n, name, rec_d, dmin)
        notes.append(dict(name=name, score=o.get("score"), box=[round(v, 2) for v in (x1, y1, x2, y2)],
                          surface=surface, in_path=bool(hits), n_inside=sum(1 for t in hits if t[2] <= stop), dist=dmin, blocking=blocking,
                          area=round((x2 - x1) * (y2 - y1), 2)))
    if tilt:
        layer(corridor)
    im = Image.alpha_composite(base, top).convert("RGB")
    col_ = {"Stop": (255, 70, 70), "Go": (80, 220, 80)}.get(rec["decision"], (200, 200, 200))
    vote = rec.get("mirage_vote") or {}
    gap = 8
    lum = sum(raw_im.convert("L").getdata()) / (sw * sh)
    left = raw_im.copy(); ld = ImageDraw.Draw(left)
    ld.rectangle([0, 0, sw - 1, sh - 1], outline=(80, 255, 80), width=4)
    ld.rectangle([0, sh - 22, sw, sh], fill=(0, 0, 0))
    ld.text((6, sh - 18), f"MODEL INPUT: whole frame {rec['input']['width']}x{rec['input']['height']} (no crop)", fill=(80, 255, 80), font=font)
    rd = ImageDraw.Draw(im)
    rd.rectangle([0, sh - 22, sw, sh], fill=(0, 0, 0))
    rd.text((6, sh - 18), "DECISION: only objects touching the cyan zone", fill=(0, 229, 255), font=font)
    head = Image.new("RGB", (2 * sw + gap, 46), (0, 0, 0)); hd = ImageDraw.Draw(head)
    hd.text((6, 4), f"#{n}  shown: {rec['decision'].upper()}   this frame: {rec['frame_decision'].upper()}", fill=col_, font=big)
    hd.text((6, 24), (f"{rec['reason']}  |  pitch {tilt['pitch_deg']:.0f}°, roll {tilt['roll_deg']:.0f}°  |  Mirage vote blocked {vote.get('blocked', 0):.2f}, streak {rec.get('vote_streak')}  |  brightness {lum:.0f}/255") if tilt else rec["reason"], fill=(230, 230, 230), font=font)
    full = Image.new("RGB", (2 * sw + gap, sh + 46), (0, 0, 0)); full.paste(head, (0, 0)); full.paste(left, (0, 46)); full.paste(im, (sw + gap, 46))
    full.save(os.path.join(out_dir, f"frame_{n:02d}.jpg"), quality=85)
    rows.append(dict(lum=round(lum), frame=n, decision=rec["decision"], frame_decision=rec["frame_decision"], reason=rec["reason"],
                     pitch=tilt and tilt["pitch_deg"], vote=vote.get("blocked"), objects=notes,
                     detect_ms=rec.get("detect_ms"), vote_ms=rec.get("vote_ms")))
json.dump(rows, open(os.path.join(out_dir, "frames.json"), "w"), indent=1)
print(len(rows), "frames")
