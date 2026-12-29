#!/usr/bin/env python3
"""Generate Android launcher/splash PNGs from upstream build/icon.png.

The fork is pushed via the GitHub API snapshot flow (UTF-8 only), so binary
PNGs cannot be committed; CI generates them here before Gradle runs.
Called at the end of stage-node.py (workflow step unchanged).

Uses sharp from the repo's node_modules (npm ci has already run in CI) —
no PIL/pip dependency. Upstream mark: #141414 squircle, white ring+dot,
#949494 arc; app --background is also #141414.
"""
import argparse
import os
import subprocess
import sys
import tempfile

JS = r"""
const fs = require("fs");
const path = require("path");
const sharp = require(path.join(process.argv[2], "node_modules", "sharp"));
const repo = process.argv[2];
const iconPath = path.join(repo, "build/icon.png");
const res = path.join(repo, "android/app/src/main/res");
const BG = { r: 20, g: 20, b: 20, alpha: 1 };
const DENSITIES = { mdpi: 1, hdpi: 1.5, xhdpi: 2, xxhdpi: 3, xxxhdpi: 4 };

async function glyphPng() {
  const { data, info } = await sharp(iconPath).ensureAlpha().raw()
    .toBuffer({ resolveWithObject: true });
  let minX = info.width, minY = info.height, maxX = 0, maxY = 0;
  for (let y = 0; y < info.height; y++) {
    for (let x = 0; x < info.width; x++) {
      const i = (y * info.width + x) * 4;
      const near = Math.abs(data[i] - 20) < 12 && Math.abs(data[i + 1] - 20) < 12
        && Math.abs(data[i + 2] - 20) < 12;
      if (near) data[i + 3] = 0;
      if (data[i + 3] > 0) {
        if (x < minX) minX = x; if (x > maxX) maxX = x;
        if (y < minY) minY = y; if (y > maxY) maxY = y;
      }
    }
  }
  return sharp(data, { raw: { width: info.width, height: info.height, channels: 4 } })
    .extract({ left: minX, top: minY, width: maxX - minX + 1, height: maxY - minY + 1 })
    .png().toBuffer();
}

async function save(buf, file) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, buf);
  console.log(`${file}: ${buf.length}B`);
}

(async () => {
  const glyph = await glyphPng();
  for (const [name, scale] of Object.entries(DENSITIES)) {
    const legacy = Math.round(48 * scale), layer = Math.round(108 * scale);
    const dir = path.join(res, `mipmap-${name}`);
    await save(await sharp(iconPath).resize(legacy, legacy).png().toBuffer(),
      path.join(dir, "ic_launcher.png"));
    const circle = Buffer.from(
      `<svg width="${legacy}" height="${legacy}"><circle cx="${legacy / 2}" cy="${legacy / 2}" r="${legacy / 2}" fill="#fff"/></svg>`);
    await save(await sharp({ create: { width: legacy, height: legacy, channels: 4, background: BG } })
      .composite([
        { input: await sharp(iconPath).resize(legacy, legacy).png().toBuffer() },
        { input: circle, blend: "dest-in" },
      ]).png().toBuffer(), path.join(dir, "ic_launcher_round.png"));
    const target = Math.round(65 * scale); // glyph in 66dp adaptive safe zone
    await save(await sharp({ create: { width: layer, height: layer, channels: 4,
        background: { r: 0, g: 0, b: 0, alpha: 0 } } })
      .composite([{ input: await sharp(glyph).resize(target, target).png().toBuffer(),
        left: Math.round((layer - target) / 2), top: Math.round((layer - target) / 2) }])
      .png().toBuffer(), path.join(dir, "ic_launcher_foreground.png"));
  }
  await save(await sharp(glyph).resize(512, 512).png().toBuffer(),
    path.join(res, "drawable-nodpi/splash_logo.png"));
})().catch((e) => { console.error(e); process.exit(1); });
"""


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--repo-root", default=os.getcwd())
    args = ap.parse_args()
    repo = os.path.abspath(args.repo_root)
    with tempfile.NamedTemporaryFile("w", suffix=".cjs", delete=False) as f:
        f.write(JS)
        script = f.name
    try:
        subprocess.run(["node", script, repo], check=True)
    finally:
        os.unlink(script)


if __name__ == "__main__":
    main()
