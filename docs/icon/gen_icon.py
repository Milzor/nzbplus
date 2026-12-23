#!/usr/bin/env python3
"""Generates the NZB+ launcher icon as SVG + Android VectorDrawables from one geometry."""
import math, sys, os

OUT = sys.argv[1]  # output dir for svg sources

NAVY = "#0F1B2D"
AMBER = "#FFB300"

# ---- design geometry (design units), mapped onto the 108 dp canvas ----
STROKE = 7.5
SHAFT = ((52, 29.5), (52, 61))
HEAD = ((41.5, 50.5), (52, 61), (62.5, 50.5))
BADGE_C = (72.5, 34.5)
BADGE_R = 11.5
PLUS_L = 6.2   # half length
PLUS_W = 2.1   # half width

# Transform: scale s around design centre, then move to canvas centre.
S = float(os.environ.get("S", "0.80"))
DCX, DCY = 55.2, 49.6
CX, CY = 54.0, 54.0

def T(x, y):
    return (CX + (x - DCX) * S, CY + (y - DCY) * S)

def f(v):
    s = f"{v:.2f}".rstrip("0").rstrip(".")
    return s if s != "-0" else "0"

def P(x, y):
    a, b = T(x, y)
    return f"{f(a)},{f(b)}"

def tray_path():
    # M28,59 V68 A7,7 0 0 0 35,75 H69 A7,7 0 0 0 76,68 V59
    r = 7 * S
    return (f"M{P(28,59)} L{P(28,68)} A{f(r)},{f(r)} 0 0,0 {P(35,75)} "
            f"L{P(69,75)} A{f(r)},{f(r)} 0 0,0 {P(76,68)} L{P(76,59)}")

def arrow_path():
    (x1, y1), (x2, y2) = SHAFT
    a, b, c = HEAD
    return f"M{P(x1,y1)} L{P(x2,y2)} M{P(*a)} L{P(*b)} L{P(*c)}"

def mark_path():
    return tray_path() + " " + arrow_path()

def circle_path(cx, cy, r):
    x, y = T(cx, cy); r = r * S
    return (f"M{f(x - r)},{f(y)} A{f(r)},{f(r)} 0 1,1 {f(x + r)},{f(y)} "
            f"A{f(r)},{f(r)} 0 1,1 {f(x - r)},{f(y)} Z")

def plus_path():
    cx, cy = T(*BADGE_C); L = PLUS_L * S; w = PLUS_W * S
    pts = []
    return (f"M{f(cx-w)},{f(cy-w)} L{f(cx-w)},{f(cy-L+w)} A{f(w)},{f(w)} 0 0,1 {f(cx+w)},{f(cy-L+w)} "
            f"L{f(cx+w)},{f(cy-w)} L{f(cx+L-w)},{f(cy-w)} A{f(w)},{f(w)} 0 0,1 {f(cx+L-w)},{f(cy+w)} "
            f"L{f(cx+w)},{f(cy+w)} L{f(cx+w)},{f(cy+L-w)} A{f(w)},{f(w)} 0 0,1 {f(cx-w)},{f(cy+L-w)} "
            f"L{f(cx-w)},{f(cy+w)} L{f(cx-L+w)},{f(cy+w)} A{f(w)},{f(w)} 0 0,1 {f(cx-L+w)},{f(cy-w)} Z")

SW = STROKE * S
BR = BADGE_R * S

# Soft shadow approximated by stacked translucent layers (VectorDrawable has no blur).
SHADOW_DY = 1.5
SHADOW_LAYERS = [(4.2, 0.05), (2.8, 0.07), (1.6, 0.09), (0.6, 0.12)]

def safe_zone_report():
    pts = []
    def seg(p, q, n=60):
        for i in range(n + 1):
            t = i / n
            pts.append(T(p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t))
    seg((28, 59), (28, 68)); seg((76, 59), (76, 68)); seg((35, 75), (69, 75))
    for cxy, a0 in (((35, 68), 90), ((69, 68), 0)):
        for i in range(31):
            a = math.radians(a0 + i * 3)
            pts.append(T(cxy[0] + 7 * math.cos(a), cxy[1] + 7 * math.sin(a)))
    seg(*SHAFT); seg(HEAD[0], HEAD[1]); seg(HEAD[1], HEAD[2])
    dmax = max(math.hypot(x - 54, y - 54) for x, y in pts) + SW / 2
    bx, by = T(*BADGE_C)
    dmax = max(dmax, math.hypot(bx - 54, by - 54) + BR)
    # bounding box
    xs = [p[0] for p in pts] + [bx - BR, bx + BR]
    ys = [p[1] for p in pts] + [by - BR, by + BR]
    return dmax, (min(xs) - 0, min(ys), max(xs), max(ys))

# ---------------- SVG ----------------
def svg_defs():
    bx, by = T(*BADGE_C)
    return f"""<defs>
  <linearGradient id="bg" gradientUnits="userSpaceOnUse" x1="54" y1="0" x2="54" y2="108">
    <stop offset="0" stop-color="#1D3252"/><stop offset="0.55" stop-color="{NAVY}"/><stop offset="1" stop-color="#091221"/>
  </linearGradient>
  <radialGradient id="glow" gradientUnits="userSpaceOnUse" cx="40" cy="30" r="62">
    <stop offset="0" stop-color="#FFFFFF" stop-opacity="0.11"/><stop offset="1" stop-color="#FFFFFF" stop-opacity="0"/>
  </radialGradient>
  <linearGradient id="white" gradientUnits="userSpaceOnUse" x1="54" y1="30" x2="54" y2="80">
    <stop offset="0" stop-color="#FFFFFF"/><stop offset="1" stop-color="#DCE5F2"/>
  </linearGradient>
  <linearGradient id="amber" gradientUnits="userSpaceOnUse" x1="{f(bx)}" y1="{f(by-BR)}" x2="{f(bx)}" y2="{f(by+BR)}">
    <stop offset="0" stop-color="#FFC94A"/><stop offset="1" stop-color="#FFA000"/>
  </linearGradient>
</defs>"""

def svg_background():
    return ('<rect width="108" height="108" fill="url(#bg)"/>\n'
            '<rect width="108" height="108" fill="url(#glow)"/>')

def svg_foreground():
    out = []
    bx, by = T(*BADGE_C)
    sh = f'transform="translate(0,{SHADOW_DY})"'
    for extra, a in SHADOW_LAYERS:
        out.append(f'<path {sh} d="{mark_path()}" fill="none" stroke="#000" stroke-opacity="{a}" '
                   f'stroke-width="{f(SW+extra)}" stroke-linecap="round" stroke-linejoin="round"/>')
        out.append(f'<path {sh} d="{circle_path(*BADGE_C, BADGE_R + extra/2/S)}" fill="#000" fill-opacity="{a}"/>')
    out.append(f'<path d="{mark_path()}" fill="none" stroke="url(#white)" stroke-width="{f(SW)}" '
               f'stroke-linecap="round" stroke-linejoin="round"/>')
    out.append(f'<path d="{circle_path(*BADGE_C, BADGE_R)}" fill="url(#amber)"/>')
    out.append(f'<path d="{plus_path()}" fill="{NAVY}"/>')
    return "\n".join(out)

def svg_mono():
    return (f'<path d="{mark_path()}" fill="none" stroke="#000" stroke-width="{f(SW)}" '
            f'stroke-linecap="round" stroke-linejoin="round"/>\n'
            f'<path d="{circle_path(*BADGE_C, BADGE_R)} {plus_path()}" fill="#000" fill-rule="evenodd"/>')

def svg_doc(body, defs=True):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="108" height="108">\n'
            + (svg_defs() + "\n" if defs else "") + body + "\n</svg>\n")

# ---------------- VectorDrawable ----------------
VD_HEAD = ('<?xml version="1.0" encoding="utf-8"?>\n'
           '<!-- Generated from docs/icon/nzbplus-icon.svg geometry. 108x108 dp adaptive-icon layer. -->\n'
           '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
           '    xmlns:aapt="http://schemas.android.com/aapt"\n'
           '    android:width="108dp"\n    android:height="108dp"\n'
           '    android:viewportWidth="108"\n    android:viewportHeight="108">\n')

def hexa(color, alpha):
    return "#%02X%s" % (round(alpha * 255), color.lstrip("#"))

def vd_grad(attr, kind, coords, stops):
    items = "\n".join(f'                <item android:offset="{o}" android:color="{c}" />' for o, c in stops)
    co = " ".join(f'android:{k}="{v}"' for k, v in coords.items())
    return (f'        <aapt:attr name="android:{attr}">\n'
            f'            <gradient android:type="{kind}" {co}>\n{items}\n            </gradient>\n'
            f'        </aapt:attr>\n')

def vd_background():
    return (VD_HEAD +
            '    <path android:pathData="M0,0h108v108h-108z">\n' +
            vd_grad("fillColor", "linear", {"startX": 54, "startY": 0, "endX": 54, "endY": 108},
                    [(0, "#FF1D3252"), (0.55, "#FF0F1B2D"), (1, "#FF091221")]) +
            '    </path>\n'
            '    <path android:pathData="M0,0h108v108h-108z">\n' +
            vd_grad("fillColor", "radial", {"centerX": 40, "centerY": 30, "gradientRadius": 62},
                    [(0, "#1CFFFFFF"), (1, "#00FFFFFF")]) +
            '    </path>\n</vector>\n')

def vd_foreground():
    bx, by = T(*BADGE_C)
    parts = [VD_HEAD, '    <!-- soft shadow: stacked translucent layers -->\n',
             f'    <group android:translateY="{SHADOW_DY}">\n']
    for extra, a in SHADOW_LAYERS:
        parts.append(f'        <path android:pathData="{mark_path()}"\n'
                     f'            android:strokeColor="{hexa("#000000", a)}" android:strokeWidth="{f(SW+extra)}"\n'
                     f'            android:strokeLineCap="round" android:strokeLineJoin="round" />\n')
        parts.append(f'        <path android:pathData="{circle_path(*BADGE_C, BADGE_R + extra/2/S)}"\n'
                     f'            android:fillColor="{hexa("#000000", a)}" />\n')
    parts.append('    </group>\n')
    parts.append(f'    <path android:pathData="{mark_path()}"\n'
                 f'        android:strokeWidth="{f(SW)}" android:strokeLineCap="round" android:strokeLineJoin="round">\n' +
                 vd_grad("strokeColor", "linear", {"startX": 54, "startY": 30, "endX": 54, "endY": 80},
                         [(0, "#FFFFFFFF"), (1, "#FFDCE5F2")]) + '    </path>\n')
    parts.append(f'    <path android:pathData="{circle_path(*BADGE_C, BADGE_R)}">\n' +
                 vd_grad("fillColor", "linear", {"startX": f(bx), "startY": f(by-BR), "endX": f(bx), "endY": f(by+BR)},
                         [(0, "#FFFFC94A"), (1, "#FFFFA000")]) + '    </path>\n')
    parts.append(f'    <path android:pathData="{plus_path()}"\n        android:fillColor="{NAVY}" />\n')
    parts.append('</vector>\n')
    return "".join(parts)

def vd_mono():
    return (VD_HEAD.replace('    xmlns:aapt="http://schemas.android.com/aapt"\n', '') +
            f'    <path android:pathData="{mark_path()}"\n'
            f'        android:strokeColor="#FFFFFFFF" android:strokeWidth="{f(SW)}"\n'
            f'        android:strokeLineCap="round" android:strokeLineJoin="round" />\n'
            f'    <path android:pathData="{circle_path(*BADGE_C, BADGE_R)} {plus_path()}"\n'
            f'        android:fillColor="#FFFFFFFF" android:fillType="evenOdd" />\n'
            '</vector>\n')

if __name__ == "__main__":
    d, bb = safe_zone_report()
    print(f"scale={S} max radius from centre={d:.2f} (safe zone 33) bbox={[round(v,1) for v in bb]}")
    os.makedirs(OUT, exist_ok=True)
    open(f"{OUT}/icon.svg", "w").write(svg_doc(svg_background() + "\n" + svg_foreground()))
    open(f"{OUT}/fg.svg", "w").write(svg_doc(svg_foreground()))
    open(f"{OUT}/bg.svg", "w").write(svg_doc(svg_background()))
    open(f"{OUT}/mono.svg", "w").write(svg_doc(svg_mono(), defs=False))
    open(f"{OUT}/ic_launcher_background.xml", "w").write(vd_background())
    open(f"{OUT}/ic_launcher_foreground.xml", "w").write(vd_foreground())
    open(f"{OUT}/ic_launcher_monochrome.xml", "w").write(vd_mono())
