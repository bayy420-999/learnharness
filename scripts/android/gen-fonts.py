#!/usr/bin/env python3
"""Fetch Inter 4.1 (SIL OFL 1.1) static weights into res/font.

Binary TTFs cannot be committed via the UTF-8 snapshot push (same reason
as gen-icons.py), so CI staging downloads the pinned release zip, verifies
SHA256, and extracts the four weights NativeUi references. License text is
committed at android/INTER-LICENSE.txt.
"""
import argparse, hashlib, io, os, sys, urllib.request, zipfile

URL = "https://github.com/rsms/inter/releases/download/v4.1/Inter-4.1.zip"
SHA256 = "9883fdd4a49d4fb66bd8177ba6625ef9a64aa45899767dde3d36aa425756b11e"
WANTED = {
    "extras/ttf/Inter-Regular.ttf": "inter_regular.ttf",
    "extras/ttf/Inter-Medium.ttf": "inter_medium.ttf",
    "extras/ttf/Inter-SemiBold.ttf": "inter_semibold.ttf",
    "extras/ttf/Inter-Bold.ttf": "inter_bold.ttf",
}

def main():
    ap = argparse.ArgumentParser(); ap.add_argument("--repo-root", default=".")
    repo = ap.parse_args().repo_root
    dst = os.path.join(repo, "android/app/src/main/res/font")
    if all(os.path.exists(os.path.join(dst, v)) for v in WANTED.values()):
        print("inter fonts already present"); return
    data = urllib.request.urlopen(URL, timeout=120).read()
    digest = hashlib.sha256(data).hexdigest()
    if digest != SHA256:
        print(f"::error::Inter zip sha256 {digest} != pin {SHA256}"); sys.exit(1)
    os.makedirs(dst, exist_ok=True)
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        for src, name in WANTED.items():
            with open(os.path.join(dst, name), "wb") as f:
                f.write(z.read(src))
            print(f"font {name}: {os.path.getsize(os.path.join(dst, name))} bytes")

if __name__ == "__main__":
    main()
