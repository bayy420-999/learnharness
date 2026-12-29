#!/usr/bin/env python3
"""Build the Next standalone server and curate it for Android arm64.

Pipeline (mirrors docs/desktop-release.md + M0 spike curation 2026-12-29):
  1. npm run plugins:setup && npm run build && node scripts/build-server.mjs
     (skip with --skip-build to reuse an existing .next/standalone)
  2. Copy .next/standalone dereferencing symlinks.
  3. Swap host natives for android-arm64 ones, fetched from the exact
     resolved/integrity pins in package-lock.json:
       @napi-rs/canvas-android-arm64, @resvg/resvg-js-android-arm64
     Drop natives with no Android build: sherpa-onnx-<host> (local Parakeet
     deferred; JS kept, worker errors if selected), @img/sharp-<host> +
     sharp-libvips-<host> (sharp falls back to @img/sharp-wasm32).
  4. Verify every remaining ELF is aarch64; fail otherwise.
  5. Zip to android/app/src/main/assets/server-bundle.zip (server.js at root).

Assumes `npm ci` already ran. Usage:
  python3 scripts/android/build-bundle.py [--repo-root DIR] [--skip-build]
"""
import argparse
import base64
import hashlib
import io
import json
import os
import shutil
import subprocess
import sys
import tarfile
import zipfile

ANDROID_NATIVES = ["@napi-rs/canvas-android-arm64", "@resvg/resvg-js-android-arm64"]
# Directories removed from the curated bundle (host-platform natives).
REMOVE_GLOBS = [
    ("node_modules/@napi-rs", "canvas-linux-"),
    ("node_modules/@napi-rs", "canvas-darwin-"),
    ("node_modules/@napi-rs", "canvas-win32-"),
    ("node_modules/@resvg", "resvg-js-linux-"),
    ("node_modules/@resvg", "resvg-js-darwin-"),
    ("node_modules/@resvg", "resvg-js-win32-"),
    ("node_modules/@img", "sharp-linux-"),
    ("node_modules/@img", "sharp-darwin-"),
    ("node_modules/@img", "sharp-win32-"),
    ("node_modules/@img", "sharp-libvips-"),
    ("node_modules", "sherpa-onnx-linux-"),
    ("node_modules", "sherpa-onnx-darwin-"),
    ("node_modules", "sherpa-onnx-win-"),
]


def run(cmd, cwd):
    print("+", " ".join(cmd), flush=True)
    subprocess.run(cmd, cwd=cwd, check=True)


def download(url, dest):
    if shutil.which("curl"):
        subprocess.run(["curl", "-fsSL", "--retry", "3", "-o", dest, url], check=True)
    else:
        import urllib.request
        urllib.request.urlretrieve(url, dest)


def fetch_android_native(repo, bundle, pkg, cache):
    lock = json.load(open(os.path.join(repo, "package-lock.json")))
    entry = lock["packages"][f"node_modules/{pkg}"]
    url, integrity = entry["resolved"], entry["integrity"]
    dest = os.path.join(cache, os.path.basename(url))
    if not os.path.exists(dest):
        print(f"{pkg}@{entry['version']}: downloading {url}")
        download(url, dest)
    digest = base64.b64encode(hashlib.sha512(open(dest, "rb").read()).digest()).decode()
    if f"sha512-{digest}" != integrity:
        sys.exit(f"FATAL {pkg}: sha512 mismatch vs package-lock.json integrity")
    print(f"{pkg}@{entry['version']}: sha512 ok")
    out_dir = os.path.join(bundle, "node_modules", pkg)
    if os.path.isdir(out_dir):
        shutil.rmtree(out_dir)
    os.makedirs(out_dir)
    with tarfile.open(dest, "r:gz") as tf:
        for m in tf.getmembers():
            if not m.name.startswith("package/") or ".." in m.name.split("/"):
                sys.exit(f"FATAL {pkg}: unexpected tar entry {m.name}")
            rel = m.name[len("package/"):]
            if not rel:
                continue
            target = os.path.join(out_dir, rel)
            if m.isdir():
                os.makedirs(target, exist_ok=True)
            elif m.isfile():
                os.makedirs(os.path.dirname(target), exist_ok=True)
                with open(target, "wb") as f:
                    shutil.copyfileobj(tf.extractfile(m), f)
                os.chmod(target, m.mode & 0o777)


def check_elfs(bundle):
    elfs = []
    for root, _dirs, files in os.walk(bundle):
        for name in files:
            path = os.path.join(root, name)
            with open(path, "rb") as f:
                head = f.read(20)
            if head[:4] == b"\x7fELF":
                machine = int.from_bytes(head[18:20], "little")
                elfs.append((os.path.relpath(path, bundle), machine))
    bad = [(p, m) for p, m in elfs if m != 0xB7]  # EM_AARCH64
    for p, m in elfs:
        print(f"ELF {p} machine=0x{m:x}")
    if bad:
        sys.exit(f"FATAL: non-aarch64 ELF files remain: {bad}")
    if not elfs:
        sys.exit("FATAL: no ELF natives in bundle (canvas/resvg swap failed?)")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--repo-root", default=os.getcwd())
    ap.add_argument("--skip-build", action="store_true",
                    help="reuse existing .next/standalone")
    args = ap.parse_args()
    repo = os.path.abspath(args.repo_root)
    cache = os.path.join(repo, ".android-build-cache", "npm-natives")
    os.makedirs(cache, exist_ok=True)

    if not args.skip_build:
        run(["npm", "run", "plugins:setup"], repo)
        run(["npm", "run", "build"], repo)
        run(["node", "scripts/build-server.mjs"], repo)

    standalone = os.path.join(repo, ".next/standalone")
    if not os.path.isfile(os.path.join(standalone, "server.js")):
        sys.exit(f"FATAL: {standalone}/server.js missing (build first)")
    bundle = os.path.join(repo, ".android-build-cache", "bundle-android")
    if os.path.isdir(bundle):
        shutil.rmtree(bundle)
    print(f"copying {standalone} -> {bundle} (dereferencing symlinks)")
    shutil.copytree(standalone, bundle, symlinks=False)

    for parent, prefix in REMOVE_GLOBS:
        parent_abs = os.path.join(bundle, parent)
        if not os.path.isdir(parent_abs):
            continue
        for name in sorted(os.listdir(parent_abs)):
            if name.startswith(prefix):
                path = os.path.join(parent_abs, name)
                print(f"REMOVE {parent}/{name}")
                shutil.rmtree(path)

    for pkg in ANDROID_NATIVES:
        fetch_android_native(repo, bundle, pkg, cache)

    # Leak guard: no user data / secrets at bundle root.
    for bad in ("data", "auth.json", ".env"):
        if os.path.exists(os.path.join(bundle, bad)):
            sys.exit(f"FATAL: {bad} present in bundle root")

    check_elfs(bundle)

    assets = os.path.join(repo, "android/app/src/main/assets")
    os.makedirs(assets, exist_ok=True)
    zip_path = os.path.join(assets, "server-bundle.zip")
    count = 0
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as zf:
        for root, dirs, files in os.walk(bundle):
            dirs.sort()
            for name in sorted(files):
                path = os.path.join(root, name)
                arc = os.path.relpath(path, bundle)
                info = zipfile.ZipInfo(arc, date_time=(1980, 1, 1, 0, 0, 0))
                info.compress_type = zipfile.ZIP_DEFLATED
                info.external_attr = (os.stat(path).st_mode & 0xFFFF) << 16
                with open(path, "rb") as f:
                    zf.writestr(info, f.read())
                count += 1
    size = os.path.getsize(zip_path)
    sha = hashlib.sha256(open(zip_path, "rb").read()).hexdigest()
    print(f"server-bundle.zip: {size} bytes, {count} entries, sha256={sha}")


if __name__ == "__main__":
    main()
