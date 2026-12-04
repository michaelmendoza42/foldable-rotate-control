# SPDX-License-Identifier: GPL-3.0-or-later
# Copyright (C) 2026 Michael Mendoza
"""Generate the adaptive launcher icon (108x108 dp grid) as SVG previews and Android vector drawables."""
import math, os, sys

OUT_RES = sys.argv[1]          # app/src/main/res
PREVIEW = sys.argv[2]          # scratch dir for SVG previews

C = 54.0
# Palette
BG_A, BG_B = "#3B2BB8", "#0FA3B1"      # indigo -> teal diagonal
BODY = "#FFFFFF"
SCREEN_A, SCREEN_B = "#1C1F4A", "#2E3A8C"
HINGE = "#C9D3FF"
ARROW = "#FFC14D"
GLINT = "#FFFFFF"

def f(v): return f"{v:.2f}".rstrip("0").rstrip(".")

def rrect(x, y, w, h, r):
    return (f"M{f(x+r)},{f(y)} H{f(x+w-r)} A{f(r)},{f(r)} 0 0 1 {f(x+w)},{f(y+r)} V{f(y+h-r)} "
            f"A{f(r)},{f(r)} 0 0 1 {f(x+w-r)},{f(y+h)} H{f(x+r)} A{f(r)},{f(r)} 0 0 1 {f(x)},{f(y+h-r)} "
            f"V{f(y+r)} A{f(r)},{f(r)} 0 0 1 {f(x+r)},{f(y)} Z")

def pt(r, deg):
    a = math.radians(deg)
    return C + r * math.cos(a), C + r * math.sin(a)

def arc(r, a0, a1):
    x0, y0 = pt(r, a0); x1, y1 = pt(r, a1)
    large = 1 if (a1 - a0) % 360 > 180 else 0
    return f"M{f(x0)},{f(y0)} A{f(r)},{f(r)} 0 {large} 1 {f(x1)},{f(y1)}"

def arrowhead(r, deg, size):
    """Triangle at angle deg on circle r, pointing clockwise (tangent direction)."""
    a = math.radians(deg)
    tx, ty = -math.sin(a), math.cos(a)          # clockwise tangent (y down)
    nx, ny = math.cos(a), math.sin(a)           # outward normal
    bx, by = pt(r, deg)
    tip = (bx + tx * size * 1.3, by + ty * size * 1.3)
    p1 = (bx + nx * size * 0.75, by + ny * size * 0.75)
    p2 = (bx - nx * size * 0.75, by - ny * size * 0.75)
    return f"M{f(tip[0])},{f(tip[1])} L{f(p1[0])},{f(p1[1])} L{f(p2[0])},{f(p2[1])} Z"

# Unfolded phone: two panels around a hinge at x=54. Inner screen of a book foldable is near-square.
PW, PH, GAP = 18.5, 32.0, 1.8
top = C - PH / 2
left_x = C - GAP / 2 - PW
right_x = C + GAP / 2
body_l = rrect(left_x, top, PW, PH, 3.2)
body_r = rrect(right_x, top, PW, PH, 3.2)
inset = 1.7
screen_l = rrect(left_x + inset, top + inset, PW - inset, PH - 2 * inset, 1.8)
screen_r = rrect(right_x, top + inset, PW - inset, PH - 2 * inset, 1.8)
hinge = rrect(C - GAP / 2, top + 2.5, GAP, PH - 5, GAP / 2)
# small glint across the screens
glint = f"M{f(left_x+3.5)},{f(top+PH-6)} L{f(left_x+9)},{f(top+PH-11.5)} L{f(left_x+11)},{f(top+PH-11.5)} L{f(left_x+5.5)},{f(top+PH-6)} Z"

# Rotation arrows: two arcs around the phone, each ending in an arrowhead (clockwise).
R, SW = 28.5, 4.4
arc_top = arc(R, 200, 300)
arc_bot = arc(R, 20, 120)
head_top = arrowhead(R, 300, 6.4)
head_bot = arrowhead(R, 120, 6.4)

def svg(layers, bg=True):
    defs = f"""<defs>
  <linearGradient id="bg" x1="0" y1="0" x2="108" y2="108" gradientUnits="userSpaceOnUse">
    <stop offset="0" stop-color="{BG_A}"/><stop offset="1" stop-color="{BG_B}"/></linearGradient>
  <linearGradient id="scr" x1="36" y1="38" x2="72" y2="70" gradientUnits="userSpaceOnUse">
    <stop offset="0" stop-color="{SCREEN_B}"/><stop offset="1" stop-color="{SCREEN_A}"/></linearGradient>
</defs>"""
    body = (f'<rect width="108" height="108" fill="url(#bg)"/>' if bg else "") + layers
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="432" height="432">{defs}{body}</svg>'

fg_svg = (
    f'<path d="{arc_top}" fill="none" stroke="{ARROW}" stroke-width="{SW}" stroke-linecap="round"/>'
    f'<path d="{arc_bot}" fill="none" stroke="{ARROW}" stroke-width="{SW}" stroke-linecap="round"/>'
    f'<path d="{head_top}" fill="{ARROW}"/><path d="{head_bot}" fill="{ARROW}"/>'
    f'<path d="{body_l}" fill="{BODY}"/><path d="{body_r}" fill="{BODY}"/>'
    f'<path d="{screen_l}" fill="url(#scr)"/><path d="{screen_r}" fill="url(#scr)"/>'
    f'<path d="{hinge}" fill="{HINGE}"/>'
    f'<path d="{glint}" fill="{GLINT}" fill-opacity="0.18"/>'
)
os.makedirs(PREVIEW, exist_ok=True)
open(f"{PREVIEW}/icon_full.svg", "w").write(svg(fg_svg))
# circle-masked and squircle previews, as launchers show them
open(f"{PREVIEW}/icon_circle.svg", "w").write(svg(fg_svg).replace(
    '<rect width="108" height="108" fill="url(#bg)"/>',
    '<clipPath id="m"><circle cx="54" cy="54" r="36"/></clipPath><g clip-path="url(#m)"><rect width="108" height="108" fill="url(#bg)"/>'
).replace("</svg>", "</g></svg>").replace('<path d="M', '<path d="M', 1))

# ---- Android vector drawables ----
A = 'xmlns:android="http://schemas.android.com/apk/res/android"'
AAPT = 'xmlns:aapt="http://schemas.android.com/aapt"'

def grad(x1, y1, x2, y2, c0, c1):
    return (f'<aapt:attr name="android:fillColor"><gradient android:type="linear" '
            f'android:startX="{x1}" android:startY="{y1}" android:endX="{x2}" android:endY="{y2}" '
            f'android:startColor="{c0}" android:endColor="{c1}"/></aapt:attr>')

def vd(body, aapt=False):
    return (f'<vector {A} {AAPT if aapt else ""}\n    android:width="108dp" android:height="108dp"\n'
            f'    android:viewportWidth="108" android:viewportHeight="108">\n{body}</vector>\n')

def p(d, fill=None, stroke=None, sw=None, alpha=None, inner=""):
    a = [f'android:pathData="{d}"']
    if fill: a.append(f'android:fillColor="{fill}"')
    if alpha is not None: a.append(f'android:fillAlpha="{alpha}"')
    if stroke: a += [f'android:strokeColor="{stroke}"', f'android:strokeWidth="{sw}"', 'android:strokeLineCap="round"']
    if inner: return f'    <path {" ".join(a)}>\n        {inner}\n    </path>\n'
    return f'    <path {" ".join(a)} />\n'

bg_vd = vd(p("M0,0h108v108h-108z", inner=grad(0, 0, 108, 108, BG_A, BG_B)), aapt=True)
fg_vd = vd(
    p(arc_top, stroke=ARROW, sw=SW) + p(arc_bot, stroke=ARROW, sw=SW) +
    p(head_top, fill=ARROW) + p(head_bot, fill=ARROW) +
    p(body_l, fill=BODY) + p(body_r, fill=BODY) +
    p(screen_l, inner=grad(36, 38, 72, 70, SCREEN_B, SCREEN_A)) +
    p(screen_r, inner=grad(36, 38, 72, 70, SCREEN_B, SCREEN_A)) +
    p(hinge, fill=HINGE) + p(glint, fill=GLINT, alpha=0.18),
    aapt=True)
# Monochrome (themed icons): one color; screens cut out so the phone reads as an outline.
mono_vd = vd(
    p(arc_top, stroke="#FFFFFFFF", sw=SW) + p(arc_bot, stroke="#FFFFFFFF", sw=SW) +
    p(head_top, fill="#FFFFFFFF") + p(head_bot, fill="#FFFFFFFF") +
    f'    <path android:fillType="evenOdd" android:fillColor="#FFFFFFFF" android:pathData="{body_l} {screen_l}" />\n'
    f'    <path android:fillType="evenOdd" android:fillColor="#FFFFFFFF" android:pathData="{body_r} {screen_r}" />\n'
)
# Notification icon (24dp, white silhouette): same mark scaled from the 108 grid's central 72dp.
notif_vd = (f'<vector {A}\n    android:width="24dp" android:height="24dp"\n'
            f'    android:viewportWidth="108" android:viewportHeight="108">\n'
            f'    <group android:scaleX="1.5" android:scaleY="1.5" android:pivotX="54" android:pivotY="54">\n'
            + p(arc_top, stroke="#FFFFFFFF", sw=SW * 1.2) + p(arc_bot, stroke="#FFFFFFFF", sw=SW * 1.2)
            + p(head_top, fill="#FFFFFFFF") + p(head_bot, fill="#FFFFFFFF")
            + f'    <path android:fillType="evenOdd" android:fillColor="#FFFFFFFF" android:pathData="{body_l} {screen_l}" />\n'
            f'    <path android:fillType="evenOdd" android:fillColor="#FFFFFFFF" android:pathData="{body_r} {screen_r}" />\n'
            + '    </group>\n</vector>\n')

d = f"{OUT_RES}/drawable"
os.makedirs(d, exist_ok=True)
open(f"{d}/ic_launcher_background.xml", "w").write(bg_vd)
open(f"{d}/ic_launcher_foreground.xml", "w").write(fg_vd)
open(f"{d}/ic_launcher_monochrome.xml", "w").write(mono_vd)
open(f"{d}/ic_notification.xml", "w").write(notif_vd)
os.makedirs(f"{OUT_RES}/mipmap-anydpi", exist_ok=True)
adaptive = (f'<?xml version="1.0" encoding="utf-8"?>\n<adaptive-icon {A}>\n'
            '    <background android:drawable="@drawable/ic_launcher_background" />\n'
            '    <foreground android:drawable="@drawable/ic_launcher_foreground" />\n'
            '    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n</adaptive-icon>\n')
open(f"{OUT_RES}/mipmap-anydpi/ic_launcher.xml", "w").write(adaptive)
open(f"{OUT_RES}/mipmap-anydpi/ic_launcher_round.xml", "w").write(adaptive)
print("written")

# Play Store icon (512x512, full-bleed square; Play applies its own rounded mask):
# crop the 108 grid to viewBox "12 12 84 84" so the mark fills it like the launcher icon, e.g.
#   sed 's/viewBox="0 0 108 108" width="432" height="432"/viewBox="12 12 84 84" width="512" height="512"/' \
#       icon_full.svg > icon_512.svg   # then screenshot at 512x512 with Playwright -> store/icon-512.png
