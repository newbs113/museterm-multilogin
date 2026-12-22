#!/usr/bin/env python3
"""Generate macOS Terminal.app styled launcher icons (legacy + round mipmaps)."""
import os
import sys

from PIL import Image, ImageDraw

OUT_RES = sys.argv[1]
SIZES = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}


def render_icon(size: int, round_mask: bool = False) -> Image.Image:
    scale = 4
    s = size * scale
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    pad = int(s * 0.06)
    rad = int(s * 0.22) if not round_mask else s // 2
    # Outer metallic bezel
    d.rounded_rectangle([pad, pad, s - pad, s - pad], radius=rad, fill="#3D3D44")
    inner_pad = int(s * 0.085)
    inner_rad = int(s * 0.19) if not round_mask else int(s * 0.44)
    d.rounded_rectangle([inner_pad, inner_pad, s - inner_pad, s - inner_pad],
                        radius=inner_rad, fill="#161618")

    # Top title bar
    tb_bottom = int(s * 0.29)
    d.rectangle([inner_pad + int(s * 0.04), inner_pad + int(s * 0.04),
                 s - inner_pad - int(s * 0.04), tb_bottom], fill="#2A2A2E")
    d.line([inner_pad + int(s * 0.04), tb_bottom,
            s - inner_pad - int(s * 0.04), tb_bottom], fill="#3B3B42", width=max(2, scale))

    # Traffic lights
    dot_r = int(s * 0.032)
    cy = int(s * 0.195)
    for idx, col in enumerate(("#FF5F56", "#FFBD2E", "#27C93F")):
        cx = int(s * 0.22 + idx * s * 0.095)
        d.ellipse([cx - dot_r, cy - dot_r, cx + dot_r, cy + dot_r], fill=col)

    # Prompt ">_" in macOS Terminal green
    stroke = max(6, int(s * 0.065))
    # Chevron '>'
    d.line([int(s * 0.25), int(s * 0.46), int(s * 0.44), int(s * 0.59)],
           fill="#32D74B", width=stroke, joint="curve")
    d.line([int(s * 0.44), int(s * 0.59), int(s * 0.25), int(s * 0.72)],
           fill="#32D74B", width=stroke, joint="curve")
    # Cursor block '_'
    d.rounded_rectangle([int(s * 0.50), int(s * 0.66), int(s * 0.74), int(s * 0.74)],
                        radius=int(s * 0.015), fill="#32D74B")

    return img.resize((size, size), Image.LANCZOS)


for folder, sz in SIZES.items():
    target = os.path.join(OUT_RES, folder)
    os.makedirs(target, exist_ok=True)
    render_icon(sz, False).save(os.path.join(target, "ic_launcher.png"))
    render_icon(sz, True).save(os.path.join(target, "ic_launcher_round.png"))

print("Generated MuseTerm launcher icons in", OUT_RES)
