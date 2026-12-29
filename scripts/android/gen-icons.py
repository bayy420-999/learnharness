#!/usr/bin/env python3
"""Generate Android launcher/splash PNGs from upstream build/icon.png.

The fork is pushed via the GitHub API snapshot flow (UTF-8 only), so binary
PNGs cannot be committed; CI generates them here before Gradle runs.
Called at the end of stage-node.py (workflow step unchanged). Also runnable
standalone: python3 scripts/android/gen-icons.py [--repo-root DIR]

Upstream mark: #141414 squircle, white ring+dot, #949494 arc, transparent
corners; --background in app/globals.css is also #141414.
"""
import argparse
import os
import subprocess
import sys

try:
    from PIL import Image, ImageDraw
except ImportError:
    subprocess.run([sys.executable, "-m", "pip", "install", "--quiet",
                    "--break-system-packages", "pillow"],
                   check=True)
    from PIL import Image, ImageDraw

BG = (20, 20, 20)
DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}


def glyph(icon):
    """Icon with background-colored pixels made transparent (AA fringe kept)."""
    img = icon.convert("RGBA")
    px = img.load()
    for y in range(img.height):
        for x in range(img.width):
            r, g, b, a = px[x, y]
            if a and abs(r - BG[0]) < 12 and abs(g - BG[1]) < 12 and abs(b - BG[2]) < 12:
                px[x, y] = (r, g, b, 0)
    return img


def save(img, path):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path)
    print(f"{path}: {img.width}x{img.height} {os.path.getsize(path)}B")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--repo-root", default=os.getcwd())
    args = ap.parse_args()
    repo = os.path.abspath(args.repo_root)
    icon = Image.open(os.path.join(repo, "build/icon.png")).convert("RGBA")
    res = os.path.join(repo, "android/app/src/main/res")
    glyph_img = glyph(icon)
    # Trim transparent border so the glyph can be inset precisely.
    bbox = glyph_img.getbbox()
    trimmed = glyph_img.crop(bbox) if bbox else glyph_img

    for name, scale in DENSITIES.items():
        legacy = int(48 * scale)
        layer = int(108 * scale)
        d = os.path.join(res, f"mipmap-{name}")
        save(icon.resize((legacy, legacy), Image.LANCZOS),
             os.path.join(d, "ic_launcher.png"))
        # Round: mark circle-masked on solid background.
        round_img = Image.new("RGBA", (legacy, legacy), BG + (255,))
        round_img.alpha_composite(icon.resize((legacy, legacy), Image.LANCZOS))
        mask = Image.new("L", (legacy * 4, legacy * 4), 0)
        ImageDraw.Draw(mask).ellipse((0, 0, legacy * 4, legacy * 4), fill=255)
        round_img.putalpha(mask.resize((legacy, legacy), Image.LANCZOS))
        save(round_img, os.path.join(d, "ic_launcher_round.png"))
        # Adaptive foreground: glyph ~65dp inside 108dp layer (66dp safe zone).
        fg = Image.new("RGBA", (layer, layer), (0, 0, 0, 0))
        target = int(65 * scale)
        g = trimmed.resize((target, target), Image.LANCZOS)
        fg.alpha_composite(g, ((layer - target) // 2, (layer - target) // 2))
        save(fg, os.path.join(d, "ic_launcher_foreground.png"))

    save(trimmed.resize((512, 512), Image.LANCZOS),
         os.path.join(res, "drawable-nodpi/splash_logo.png"))


if __name__ == "__main__":
    main()
