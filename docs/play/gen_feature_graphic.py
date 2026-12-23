#!/usr/bin/env python3
"""Generates the Google Play feature graphic (1024x500, 24-bit PNG without alpha).

Usage: docs/play/gen_feature_graphic.py   (needs rsvg-convert; writes docs/play/feature-graphic.{svg,png})
The icon is taken from docs/icon/nzbplus-icon.svg so both stay in sync.
"""
import os
import re
import struct
import subprocess
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
ICON = os.path.join(HERE, "..", "icon", "nzbplus-icon.svg")
SVG_OUT = os.path.join(HERE, "feature-graphic.svg")
PNG_OUT = os.path.join(HERE, "feature-graphic.png")

W, H = 1024, 500
NAVY = (0x0F, 0x1B, 0x2D)
FONT = "Avenir Next, Roboto, Helvetica Neue, Arial, sans-serif"


def icon_inner():
    svg = open(ICON, encoding="utf-8").read()
    body = re.search(r"<svg[^>]*>(.*)</svg>", svg, re.S).group(1)
    # Prefix ids so they cannot clash with the ones of the graphic itself.
    body = re.sub(r'id="(\w+)"', r'id="i_\1"', body)
    return body.replace("url(#", "url(#i_")


def progress_row(y, label, frac, size):
    x0, width = 560, 380
    return f"""
  <text x="{x0}" y="{y}" font-family="{FONT}" font-size="17" fill="#C9D3E3">{label}</text>
  <text x="{x0 + width}" y="{y}" font-family="{FONT}" font-size="15" fill="#8796AD" text-anchor="end">{size}</text>
  <rect x="{x0}" y="{y + 10}" width="{width}" height="8" rx="4" fill="#24344F"/>
  <rect x="{x0}" y="{y + 10}" width="{width * frac:.0f}" height="8" rx="4" fill="url(#bar)"/>"""


def build_svg():
    return f"""<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">
<defs>
  <linearGradient id="bg" x1="0" y1="0" x2="0" y2="1">
    <stop offset="0" stop-color="#1D3252"/><stop offset="0.6" stop-color="#0F1B2D"/><stop offset="1" stop-color="#091221"/>
  </linearGradient>
  <radialGradient id="glow" cx="0.22" cy="0.35" r="0.6">
    <stop offset="0" stop-color="#5B8BD6" stop-opacity="0.22"/><stop offset="1" stop-color="#5B8BD6" stop-opacity="0"/>
  </radialGradient>
  <linearGradient id="bar" x1="0" y1="0" x2="1" y2="0">
    <stop offset="0" stop-color="#FFC94A"/><stop offset="1" stop-color="#FFA000"/>
  </linearGradient>
  <clipPath id="iconclip"><rect width="108" height="108" rx="24"/></clipPath>
</defs>
<rect width="{W}" height="{H}" fill="url(#bg)"/>
<rect width="{W}" height="{H}" fill="url(#glow)"/>

<!-- Icon -->
<g transform="translate(70,60) scale(2.5)">
  <rect x="0" y="3" width="108" height="108" rx="24" fill="#000" fill-opacity="0.25"/>
  <g clip-path="url(#iconclip)">{icon_inner()}</g>
</g>

<!-- Wordmark and tagline -->
<text x="560" y="150" font-family="{FONT}" font-size="96" font-weight="700" fill="#FFFFFF" letter-spacing="1">NZB<tspan fill="#FFB300">+</tspan></text>
<text x="562" y="196" font-family="{FONT}" font-size="26" font-weight="500" fill="#DCE5F2">Usenet download client for tablets</text>
{progress_row(262, "project-files.part01.rar", 1.0, "100 %")}
{progress_row(318, "backup-2026-12.zip", 0.64, "64 %")}
{progress_row(374, "linux-distro.iso", 0.28, "28 %")}
<text x="560" y="450" font-family="{FONT}" font-size="18" fill="#FFB300" font-weight="600">Verify · Repair · Extract · TLS</text>
</svg>
"""


def png_chunks(data):
    pos = 8
    while pos < len(data):
        (length,) = struct.unpack(">I", data[pos:pos + 4])
        kind = data[pos + 4:pos + 8]
        yield kind, data[pos + 8:pos + 8 + length]
        pos += 12 + length


def unfilter(raw, width, bpp):
    stride = width * bpp
    rows, prev, i = [], bytearray(stride), 0
    while i < len(raw):
        ftype, line = raw[i], bytearray(raw[i + 1:i + 1 + stride])
        i += 1 + stride
        for x in range(stride):
            a = line[x - bpp] if x >= bpp else 0
            b = prev[x]
            c = prev[x - bpp] if x >= bpp else 0
            if ftype == 1:
                line[x] = (line[x] + a) & 0xFF
            elif ftype == 2:
                line[x] = (line[x] + b) & 0xFF
            elif ftype == 3:
                line[x] = (line[x] + (a + b) // 2) & 0xFF
            elif ftype == 4:
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                pred = a if pa <= pb and pa <= pc else (b if pb <= pc else c)
                line[x] = (line[x] + pred) & 0xFF
        rows.append(line)
        prev = line
    return rows


def rgba_to_rgb_png(src, dst):
    data = open(src, "rb").read()
    ihdr, idat = None, b""
    for kind, body in png_chunks(data):
        if kind == b"IHDR":
            ihdr = struct.unpack(">IIBBBBB", body)
        elif kind == b"IDAT":
            idat += body
    width, height, depth, color, _, _, interlace = ihdr
    if color == 2:  # already RGB without alpha (opaque background)
        open(dst, "wb").write(data)
        return
    assert depth == 8 and color == 6 and interlace == 0, ihdr
    out = bytearray()
    for row in unfilter(zlib.decompress(idat), width, 4):
        out.append(0)
        for x in range(width):
            r, g, b, a = row[4 * x:4 * x + 4]
            # rsvg writes premultiplied-free RGBA; composite over navy.
            out += bytes(((r * a + n * (255 - a)) // 255) for r, n in zip((r, g, b), NAVY))

    def chunk(kind, body):
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body) & 0xFFFFFFFF)

    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(bytes(out), 9)) + chunk(b"IEND", b"")
    open(dst, "wb").write(png)


if __name__ == "__main__":
    open(SVG_OUT, "w", encoding="utf-8").write(build_svg())
    tmp = PNG_OUT + ".rgba.png"
    subprocess.run(["rsvg-convert", "-w", str(W), "-h", str(H), "-o", tmp, SVG_OUT], check=True)
    rgba_to_rgb_png(tmp, PNG_OUT)
    os.remove(tmp)
    print(PNG_OUT)
