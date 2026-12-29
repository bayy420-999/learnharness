#!/usr/bin/env python3
"""Fetch pinned Termux Bun + deps, stage as jniLibs lib*.so for the Android shell.

Filename kept as stage-node.py so the CI workflow step is unchanged
(connector cannot edit workflow files). Runtime switched Node->Bun in v1
(owner request, 2026-12-29); Bun 1.5.0 is latest in Termux index.

Downloads .deb packages from packages.termux.dev, verifies SHA256 against the
pins below (from the M0 spike, 2026-12-29), extracts them, renames the Node
binary and its DT_NEEDED closure to libbun.so / liblh_*.so (libc++_shared.so
keeps its NDK name), patches DT_NEEDED/SONAME/RUNPATH=$ORIGIN with patchelf
(single invocation per file, 16K page size), and writes:

  android/app/src/main/jniLibs/arm64-v8a/*.so
  android/app/src/main/assets/cert.pem   (from ca-certificates)

Usage: python3 scripts/android/stage-node.py [--repo-root DIR] [--cache-dir DIR]
Env:   PATCHELF=/path/to/patchelf (default: patchelf from PATH)
"""
import argparse
import hashlib
import io
import os
import re
import shutil
import subprocess
import sys
import tarfile

BASE_URL = "https://packages.termux.dev/apt/termux-main/"

# package -> (filename in pool, sha256 of .deb) — pinned 2026-12-29 spike.
# abi -> package -> (filename, sha256). x86_64 exists for emulators:
# arm64 Bun SIGILLs under ndk_translation (Revyl Pixel 7, 2026-12-29),
# even with JSC JIT off. Hashes verified vs Termux Packages index.
PACKAGES = {
    "arm64-v8a": {
        "bun": ("pool/main/b/bun/bun_1.5.0_aarch64.deb",
                "c26993bc7bd53be548cec7a26a86002c7aa74a775bc97d853dc295e4304569db"),
        "libc++": ("pool/main/libc/libc++/libc++_30_aarch64.deb",
                   "53d0b84a7ba7459024257cb94d5b136fe13ef858567f65a8064b35950799f2ca"),
        "libicu": ("pool/main/libi/libicu/libicu_79.1_aarch64.deb",
                   "83c980a010e957738e3567127801d66a1b9bd7e404a4fda98788048ee57d606c"),
    },
    "x86_64": {
        "bun": ("pool/main/b/bun/bun_1.5.0_x86_64.deb",
                "7af10eb9419d33e2e85712b0ee97c9f91a8bd031fe40f9143409b4d3d5531e12"),
        "libc++": ("pool/main/libc/libc++/libc++_30_x86_64.deb",
                   "c9bcd9a8067a19c9c0e4893a72d314a2e37d6b67ce8dd05c67b9bbacad044b4f"),
        "libicu": ("pool/main/libi/libicu/libicu_79.1_x86_64.deb",
                   "541410d7b425ebde5d4027c86218081925b15dc1e5cffaa45449bdc4b2256251"),
    },
}
CERT_PACKAGE = ("pool/main/c/ca-certificates/ca-certificates_1:2026.12.03_all.deb",
                "88f0589eed0543064cf74b3c327e5dfe17a83dd00081e285c778872fddce7540")

P = "data/data/com.termux/files/usr"
# (package, path inside deb, staged name, original DT_NEEDED/SONAME name)
ITEMS = [
    ("bun", f"{P}/bin/bun", "libbun.so", None),
    ("libicu", f"{P}/lib/libicudata.so.79.1", "liblh_icudata.so", "libicudata.so.79"),
    ("libicu", f"{P}/lib/libicuuc.so.79.1", "liblh_icuuc.so", "libicuuc.so.79"),
    ("libicu", f"{P}/lib/libicui18n.so.79.1", "liblh_icui18n.so", "libicui18n.so.79"),
    ("libc++", f"{P}/lib/libc++_shared.so", "libc++_shared.so", "libc++_shared.so"),
]
RENAME = {orig: staged for _, _, staged, orig in ITEMS if orig and orig != staged}
CERT_SRC = ("ca-certificates", f"{P}/etc/tls/cert.pem")


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def download(url, dest):
    # curl first (works through proxies that break python TLS), urllib fallback.
    if shutil.which("curl"):
        subprocess.run(["curl", "-fsSL", "--retry", "3", "-o", dest, url], check=True)
    else:
        import urllib.request
        urllib.request.urlretrieve(url, dest)


def fetch_deb(pkg, cache_dir, spec=None):
    filename, pin = spec or PACKAGES["arm64-v8a"][pkg]
    dest = os.path.join(cache_dir, os.path.basename(filename))
    if os.path.exists(dest) and sha256_file(dest) == pin:
        print(f"{pkg}: cached, sha256 ok")
        return dest
    print(f"{pkg}: downloading {filename}")
    download(BASE_URL + filename.replace(":", "%3a"), dest)
    got = sha256_file(dest)
    if got != pin:
        sys.exit(f"FATAL {pkg}: sha256 mismatch\n  pinned {pin}\n  got    {got}")
    print(f"{pkg}: sha256 ok")
    return dest


def deb_data_tar(deb_path):
    """Return a TarFile over the deb's data.tar.* member (ar archive parse)."""
    with open(deb_path, "rb") as f:
        data = f.read()
    if data[:8] != b"!<arch>\n":
        sys.exit(f"FATAL {deb_path}: not an ar archive")
    off = 8
    while off + 60 <= len(data):
        header = data[off:off + 60]
        name = header[0:16].decode("ascii", "replace").strip()
        size = int(header[48:58].decode("ascii").strip())
        body = data[off + 60:off + 60 + size]
        if name.startswith("data.tar"):
            return tarfile.open(fileobj=io.BytesIO(body), mode="r:*")
        off += 60 + size + (size % 2)
    sys.exit(f"FATAL {deb_path}: no data.tar member")


def extract_member(deb_path, member, dest):
    tf = deb_data_tar(deb_path)
    for cand in (member, "./" + member):
        try:
            fobj = tf.extractfile(cand)
        except KeyError:
            fobj = None
        if fobj is not None:
            os.makedirs(os.path.dirname(dest), exist_ok=True)
            with open(dest, "wb") as out:
                shutil.copyfileobj(fobj, out)
            return
    sys.exit(f"FATAL {deb_path}: member {member} not found")


def needed_libs(path):
    out = subprocess.run(["readelf", "-d", path], capture_output=True, text=True).stdout
    return re.findall(r"\(NEEDED\)\s+Shared library: \[([^\]]+)\]", out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--repo-root", default=os.getcwd())
    ap.add_argument("--cache-dir", default=None,
                    help="deb cache (default: <repo>/.android-build-cache/termux-debs)")
    args = ap.parse_args()
    repo = os.path.abspath(args.repo_root)
    cache = args.cache_dir or os.path.join(repo, ".android-build-cache", "termux-debs")
    os.makedirs(cache, exist_ok=True)
    patchelf = os.environ.get("PATCHELF") or shutil.which("patchelf")
    if not patchelf:
        sys.exit("FATAL: patchelf not found (apt-get install patchelf, or set PATCHELF)")

    assets = os.path.join(repo, "android/app/src/main/assets")
    os.makedirs(assets, exist_ok=True)
    cert_deb = fetch_deb("ca-certificates", cache, CERT_PACKAGE)
    total = 0
    for abi, pkgs in PACKAGES.items():
      debs = {pkg: fetch_deb(pkg, cache, spec) for pkg, spec in pkgs.items()}
      jni = os.path.join(repo, "android/app/src/main/jniLibs", abi)
      os.makedirs(jni, exist_ok=True)
      for stale in os.listdir(jni):
        if stale.endswith(".so"):
            os.remove(os.path.join(jni, stale))
      for pkg, member, staged, _orig in ITEMS:
          dst = os.path.join(jni, staged)
          extract_member(debs[pkg], member, dst)
          os.chmod(dst, 0o755)
          # One patchelf invocation per file (separate invocations each rewrite
          # and grow the file) + explicit 16K page size.
          cmd = [patchelf, "--page-size", "16384"]
          for old, new in RENAME.items():
              if old in needed_libs(dst):
                  cmd += ["--replace-needed", old, new]
          if staged != "libbun.so":
              cmd += ["--set-soname", staged]
          cmd += ["--set-rpath", "$ORIGIN", dst]
          r = subprocess.run(cmd, capture_output=True, text=True)
          if r.returncode != 0:
              print(f"::error::patchelf failed for {staged}: {r.stderr.strip()[:500]}")
              sys.exit(1)
          size = os.path.getsize(dst)
          total += size
          print(f"{abi}/{staged}: {size} bytes, NEEDED={','.join(needed_libs(dst))}")

    extract_member(cert_deb, CERT_SRC[1], os.path.join(assets, "cert.pem"))
    print(f"cert.pem: {os.path.getsize(os.path.join(assets, 'cert.pem'))} bytes")
    print(f"TOTAL jniLibs {total} bytes ({total / 1048576:.1f} MiB), {len(ITEMS)} libs")
    # Binary icon PNGs cannot be committed via the UTF-8 snapshot push;
    # generate them from upstream build/icon.png before Gradle runs.
    subprocess.run([sys.executable,
                    os.path.join(os.path.dirname(os.path.abspath(__file__)), "gen-icons.py"),
                    "--repo-root", repo], check=True)
    subprocess.run([sys.executable,
                    os.path.join(os.path.dirname(os.path.abspath(__file__)), "gen-fonts.py"),
                    "--repo-root", repo], check=True)


if __name__ == "__main__":
    try:
        main()
    except SystemExit:
        raise
    except Exception as e:
        import traceback
        for line in traceback.format_exc().splitlines()[-6:]:
            print(f"::error::{line}")
        raise
