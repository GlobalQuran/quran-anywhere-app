#!/usr/bin/env python3
"""Builds every app icon and splash image from the Global Quran logo (GlobalQuran.com/icon.png, 1024 px, rounded square with transparent corners).

Run:  python3 scripts/make-icons.py [path/to/icon.png]      (needs Pillow: pip install pillow)

Why several versions of one logo:
  - iPhone / iPad (App Store): a full square with NO transparency. Apple rounds it itself, and an icon with transparent corners is
    given white corners when its transparency is removed. So the art is cropped just inside its rounded corners and filled out to a square.
  - Android: an "adaptive" icon, logo on its own layer over a dark background colour (never white); the phone cuts it to its own shape.
  - Windows / Mac / Linux (desktop): the rounded logo with real transparent corners. The faint light halo the master has along its
    anti-aliased edge is removed, so nothing white shows at the corners.
"""
import math, os, sys
from PIL import Image, ImageDraw

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
SRC = sys.argv[1] if len(sys.argv) > 1 else os.path.abspath(os.path.join(ROOT, "../../icon.png"))
DARK = (11, 11, 11)          # the leather behind the logo
BG = (26, 34, 36)            # the app's dark teal, for splash screens

master = Image.open(SRC).convert("RGBA")
W = master.width
assert master.size == (1024, 1024), "expected a 1024 x 1024 master"

# 1) rounded logo with clean transparent corners (desktop, web)
rounded = master.copy()
px = rounded.load()
for y in range(W):
    for x in range(W):
        r, g, b, a = px[x, y]
        if a < 255:                      # edge pixels: dark colour at the same opacity, never light
            px[x, y] = (DARK[0], DARK[1], DARK[2], a) if a > 0 else (0, 0, 0, 0)

# 2) full-bleed square, no transparency (iPhone, iPad, Play Store)
INSET = 30
full = master.crop((INSET, INSET, W - INSET, W - INSET)).resize((W, W), Image.LANCZOS)
flat = Image.new("RGB", (W, W), DARK)
flat.paste(full, mask=full.split()[3])
flat = flat.convert("RGB")
corner_alpha = full.getpixel((0, 0))[3]
assert corner_alpha == 255, "full-bleed corner is not opaque (alpha %d)" % corner_alpha

def save(img, *path):
    p = os.path.join(ROOT, *path)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    img.save(p, optimize=True)
    return p

# resources (sources kept in the project)
save(rounded, "resources", "icon-rounded-1024.png")
save(flat, "resources", "icon-fullbleed-1024.png")
save(flat.resize((512, 512), Image.LANCZOS), "resources", "play-store-icon-512.png")

# iOS
save(flat, "ios/App/App/Assets.xcassets/AppIcon.appiconset", "AppIcon-512@2x.png")

# splash: dark teal with the logo in the middle (iOS 2732 square, Android per density)
def splash(size, logo_frac=0.28):
    s = Image.new("RGB", (size, size), BG)
    L = int(size * logo_frac)
    s.paste(rounded.resize((L, L), Image.LANCZOS), ((size - L) // 2, (size - L) // 2), rounded.resize((L, L), Image.LANCZOS))
    return s
sp = splash(2732)
for n in ("splash-2732x2732.png", "splash-2732x2732-1.png", "splash-2732x2732-2.png"):
    save(sp, "ios/App/App/Assets.xcassets/Splash.imageset", n)

# Android
res = "android/app/src/main/res"
dens = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
for d, k in dens.items():
    px_icon = int(48 * k)
    ic = flat.resize((px_icon, px_icon), Image.LANCZOS).convert("RGBA")
    # legacy square icon: the logo as it is, with its own slight corner curve (about 5 %), nothing added
    save(rounded.resize((px_icon, px_icon), Image.LANCZOS), res, "mipmap-" + d, "ic_launcher.png")
    # legacy round icon
    rm = Image.new("L", (px_icon * 4, px_icon * 4), 0)
    ImageDraw.Draw(rm).ellipse((0, 0, px_icon * 4 - 1, px_icon * 4 - 1), fill=255)
    rc = flat.resize((px_icon, px_icon), Image.LANCZOS).convert("RGBA"); rc.putalpha(rm.resize((px_icon, px_icon), Image.LANCZOS))
    save(rc, res, "mipmap-" + d, "ic_launcher_round.png")
    # adaptive foreground: 108 dp canvas; the logo's full art fills the 72 dp the phone shows, so whatever shape the phone cuts (circle, squircle,
    # square) is filled by the logo itself and not by a small logo floating in a dark shape. The medallion stays inside the 66 dp safe zone.
    fp = int(108 * k)
    fg = Image.new("RGBA", (fp, fp), (0, 0, 0, 0))
    inner = int(fp * 0.70)
    lg = flat.resize((inner, inner), Image.LANCZOS).convert("RGBA")
    fg.paste(lg, ((fp - inner) // 2, (fp - inner) // 2), lg)
    save(fg, res, "mipmap-" + d, "ic_launcher_foreground.png")
    # Android splash images (portrait and landscape)
    for orient, (w, h) in (("port", (320, 480)), ("land", (480, 320))):
        sw, sh = int(w * k), int(h * k)
        s = Image.new("RGB", (sw, sh), BG)
        L = int(min(sw, sh) * 0.34)
        lg2 = rounded.resize((L, L), Image.LANCZOS)
        s.paste(lg2, ((sw - L) // 2, (sh - L) // 2), lg2)
        out_dir = "drawable-%s-%s" % (orient, d)
        save(s, res, out_dir, "splash.png")
# Android 12+ system splash: the logo on the app's dark teal. The system masks this icon to a circle two thirds of its width, so the logo sits well inside.
sp_icon = Image.new("RGBA", (960, 960), (0, 0, 0, 0))
lg = rounded.resize((430, 430), Image.LANCZOS)
sp_icon.paste(lg, ((960 - 430) // 2, (960 - 430) // 2), lg)
save(sp_icon, res, "drawable-nodpi", "gq_splash_icon.png")
with open(os.path.join(ROOT, res, "values/ic_launcher_background.xml"), "w") as f:
    f.write('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n    <color name="ic_launcher_background">#%02X%02X%02X</color>\n</resources>\n' % DARK)
vec = os.path.join(ROOT, res, "drawable-v24/ic_launcher_foreground.xml")
if os.path.exists(vec): os.remove(vec)      # the template's placeholder vector, replaced by the PNG layers above

# desktop (Electron) and web
save(rounded, "electron", "build", "icon.png")
save(rounded.resize((512, 512), Image.LANCZOS), "electron", "build", "icon-512.png")
print("icons and splash images written")
