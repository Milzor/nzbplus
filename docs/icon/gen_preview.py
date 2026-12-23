#!/usr/bin/env python3
"""Builds preview.svg (masks, sizes, light/dark) and legacy-icon SVGs from icon.svg parts."""
import math, re, sys
D = sys.argv[1]

def body(name):
    s = open(f"{D}/{name}").read()
    return re.sub(r"^<svg[^>]*>\n|</svg>\n?$", "", s)

ICON = body("icon.svg")
MONO = body("mono.svg")

def squircle(cx, cy, r, n=4.0, k=240):
    pts = []
    for i in range(k):
        t = 2 * math.pi * i / k
        c, s = math.cos(t), math.sin(t)
        x = cx + r * math.copysign(abs(c) ** (2 / n), c)
        y = cy + r * math.copysign(abs(s) ** (2 / n), s)
        pts.append(f"{x:.2f},{y:.2f}")
    return "M" + " L".join(pts) + " Z"

SHAPES = {
    "circle": "M18,54 A36,36 0 1,1 90,54 A36,36 0 1,1 18,54 Z",
    "squircle": squircle(54, 54, 36),
    "rounded": "M30,18 H78 A12,12 0 0 1 90,30 V78 A12,12 0 0 1 78,90 H30 A12,12 0 0 1 18,78 V30 A12,12 0 0 1 30,18 Z",
}

uid = [0]
def masked_icon(x, y, size, shape, content=ICON, extra_bg=None):
    """Render the 72 dp visible area (18..90) of the 108 canvas, clipped to a launcher shape."""
    uid[0] += 1
    cid = f"m{uid[0]}"
    bg = f'<rect x="0" y="0" width="108" height="108" fill="{extra_bg}"/>' if extra_bg else ""
    return (f'<svg x="{x}" y="{y}" width="{size}" height="{size}" viewBox="18 18 72 72">'
            f'<clipPath id="{cid}"><path d="{SHAPES[shape]}"/></clipPath>'
            f'<g clip-path="url(#{cid})">{bg}{content}</g></svg>')

def themed(x, y, size, shape, dark):
    # Android 13 themed icon: monochrome layer tinted, on a tonal background
    bgc, fgc = ("#1F2A3A", "#FFD27A") if dark else ("#FFE7B0", "#3A2A00")
    tinted = MONO.replace('stroke="#000"', f'stroke="{fgc}"').replace('fill="#000"', f'fill="{fgc}"')
    return masked_icon(x, y, size, shape, tinted, extra_bg=bgc)

SIZES = [192, 128, 96, 72, 48]
W, H = 1400, 1080
out = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">',
       '<style>text{font-family:Helvetica,Arial,sans-serif}</style>']
panel_w = W // 2
for pi, (dark, bgc, txt) in enumerate([(False, "#EEF1F5", "#2B3440"), (True, "#101317", "#C9D1DC")]):
    px = pi * panel_w
    out.append(f'<rect x="{px}" y="0" width="{panel_w}" height="{H}" fill="{bgc}"/>')
    out.append(f'<text x="{px+40}" y="50" font-size="24" font-weight="700" fill="{txt}">'
               f'NZB+ launcher icon · {"dark" if dark else "light"} background</text>')
    rows = [("circle", "Circle mask"), ("squircle", "Squircle mask (Samsung One UI)"),
            ("rounded", "Rounded square (legacy)")]
    y = 90
    for shape, label in rows:
        out.append(f'<text x="{px+40}" y="{y+16}" font-size="16" fill="{txt}">{label}</text>')
        x = px + 40; yy = y + 30
        for s in SIZES:
            out.append(masked_icon(x, yy + (192 - s), s, shape))
            out.append(f'<text x="{x + s/2}" y="{yy+192+20}" font-size="12" text-anchor="middle" fill="{txt}">{s}px</text>')
            x += s + 26
        y += 270
    # themed icons + safe-zone check row
    out.append(f'<text x="{px+40}" y="{y+16}" font-size="16" fill="{txt}">Themed (Android 13+) · safe-zone check</text>')
    yy = y + 30
    x = px + 40
    for s in (96, 72, 48):
        out.append(themed(x, yy + (96 - s), s, "circle", dark)); x += s + 26
    for s in (96, 48):
        out.append(themed(x, yy + (96 - s), s, "squircle", dark)); x += s + 26
    # full 108 canvas with 72 dp visible area and 66 dp safe zone
    out.append(f'<svg x="{x+10}" y="{yy-10}" width="140" height="140" viewBox="0 0 108 108">{ICON}'
               '<rect x="18" y="18" width="72" height="72" fill="none" stroke="#FF5252" stroke-width="0.6" stroke-dasharray="2 1.5"/>'
               '<circle cx="54" cy="54" r="33" fill="none" stroke="#4CFF7A" stroke-width="0.6" stroke-dasharray="2 1.5"/></svg>')
out.append("</svg>")
open(f"{D}/preview.svg", "w").write("\n".join(out))

# legacy icons: shape fills 44/48 of the bitmap with the visible 72 dp area
for shape, name in (("rounded", "legacy_square"), ("circle", "legacy_round")):
    vb = 72 * 48 / 44
    o = 54 - vb / 2
    clip = SHAPES[shape]
    open(f"{D}/{name}.svg", "w").write(
        f'<svg xmlns="http://www.w3.org/2000/svg" width="48" height="48" viewBox="{o:.3f} {o:.3f} {vb:.3f} {vb:.3f}">'
        f'<defs><filter id="ds" x="-20%" y="-20%" width="140%" height="140%"><feDropShadow dx="0" dy="0.9" stdDeviation="0.9" flood-opacity="0.35"/></filter>'
        f'<clipPath id="c"><path d="{clip}"/></clipPath></defs>'
        f'<path d="{clip}" fill="#0F1B2D" filter="url(#ds)"/>'
        f'<g clip-path="url(#c)">{ICON}</g></svg>')
