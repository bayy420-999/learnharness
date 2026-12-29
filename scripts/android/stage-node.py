#!/usr/bin/env python3
"""Fetch pinned Termux Node + deps, stage as jniLibs lib*.so for the Android shell.

Downloads .deb packages from packages.termux.dev, verifies SHA256 against the
pins below (from the M0 spike, 2026-12-29), extracts them, renames the Node
binary and its DT_NEEDED closure to libnode.so / liblh_*.so (libc++_shared.so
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
PACKAGES = {
    "nodejs-lts": ("pool/main/n/nodejs-lts/nodejs-lts_24.24.0-1_aarch64.deb",
                   "b7c171b8f490714933be33d522877fd933c49383e75646bb362019b2154a8678"),
    "libc++": ("pool/main/libc/libc++/libc++_30_aarch64.deb",
               "53d0b84a7ba7459024257cb94d5b136fe13ef858567f65a8064b35950799f2ca"),
    "openssl": ("pool/main/o/openssl/openssl_1:4.1.1_aarch64.deb",
                "7fc9cc8ce4e8212cabb70d782dbfdebffab1a42a5f9aee15b706be19e51a5368"),
    "c-ares": ("pool/main/c/c-ares/c-ares_1.34.9_aarch64.deb",
               "623d84855e176f3f2a415d24c0e1d2f529356f4b5439bb3313e6d7ff0da4585c"),
    "libicu": ("pool/main/libi/libicu/libicu_79.1_aarch64.deb",
               "83c980a010e957738e3567127801d66a1b9bd7e404a4fda98788048ee57d606c"),
    "libsqlite": ("pool/main/libs/libsqlite/libsqlite_3.55.0_aarch64.deb",
                  "0c8374c392f60b43eb61437dae1b30d1a45807960a6b80f356a398b6b722ea3a"),
    "zlib": ("pool/main/z/zlib/zlib_1.4_aarch64.deb",
             "e3027565ae50bcd8ba5113c988b589754ae192c9cc3e6afbe3e4ed7c06b2598e"),
    "ca-certificates": ("pool/main/c/ca-certificates/ca-certificates_1:2026.12.03_all.deb",
                        "88f0589eed0543064cf74b3c327e5dfe17a83dd00081e285c778872fddce7540"),
}

P = "data/data/com.termux/files/usr"
# (package, path inside deb, staged name, original DT_NEEDED/SONAME name)
ITEMS = [
    ("nodejs-lts", f"{P}/bin/node", "libnode.so", None),
    ("zlib", f"{P}/lib/libz.so.1.4", "liblh_z.so", "libz.so.1"),
    ("c-ares", f"{P}/lib/libcares.so", "liblh_cares.so", "libcares.so"),
    ("libsqlite", f"{P}/lib/libsqlite3.so.3.55.0", "liblh_sqlite3.so", "libsqlite3.so"),
    ("openssl", f"{P}/lib/libcrypto.so.4", "liblh_crypto.so", "libcrypto.so.4"),
    ("openssl", f"{P}/lib/libssl.so.4", "liblh_ssl.so", "libssl.so.4"),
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


def fetch_deb(pkg, cache_dir):
    filename, pin = PACKAGES[pkg]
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

    debs = {pkg: fetch_deb(pkg, cache) for pkg in PACKAGES}

    jni = os.path.join(repo, "android/app/src/main/jniLibs/arm64-v8a")
    assets = os.path.join(repo, "android/app/src/main/assets")
    os.makedirs(jni, exist_ok=True)
    os.makedirs(assets, exist_ok=True)

    total = 0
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
        if staged != "libnode.so":
            cmd += ["--set-soname", staged]
        cmd += ["--set-rpath", "$ORIGIN", dst]
        subprocess.run(cmd, check=True, capture_output=True, text=True)
        size = os.path.getsize(dst)
        total += size
        print(f"{staged}: {size} bytes, NEEDED={','.join(needed_libs(dst))}")

    extract_member(debs[CERT_SRC[0]], CERT_SRC[1], os.path.join(assets, "cert.pem"))
    print(f"cert.pem: {os.path.getsize(os.path.join(assets, 'cert.pem'))} bytes")
    print(f"TOTAL jniLibs {total} bytes ({total / 1048576:.1f} MiB), {len(ITEMS)} libs")


if __name__ == "__main__":
    main()
