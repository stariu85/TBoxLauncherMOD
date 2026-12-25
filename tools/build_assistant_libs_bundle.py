#!/usr/bin/env python3
"""Builds assistant_libs_arm64.zip containing arm64-v8a native libraries for the voice assistant.

Reads versions from gradle/libs.versions.toml and locates the AAR artifacts in the local Gradle
cache. Produces a deterministic deflate-9 zip with a manifest.json (bundleId, per-file size and
SHA-256) ready to be uploaded alongside the assistant model weights in Mail.ru Cloud.
"""

from __future__ import annotations

import argparse
import glob
import hashlib
import json
import os
import re
import sys
import zipfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
VERSIONS_TOML = REPO_ROOT / "gradle" / "libs.versions.toml"
DEFAULT_OUT = Path.home() / "tbox_voice_sft" / "assistant_libs" / "assistant_libs_arm64.zip"
ABI = "arm64-v8a"
FIXED_ZIP_DATE = (2026, 1, 1, 0, 0, 0)

# Excluded because they are unused at runtime:
# - libggml-rpc.so (remote RPC backend)
# - libsherpa-onnx-c-api.so / libsherpa-onnx-cxx-api.so (not in DT_NEEDED of libsherpa-onnx-jni.so)
LLAMA_EXCLUDED = {"libggml-rpc.so"}
SHERPA_EXCLUDED = {"libsherpa-onnx-c-api.so", "libsherpa-onnx-cxx-api.so"}


def read_toml_version(key: str) -> str:
    text = VERSIONS_TOML.read_text(encoding="utf-8")
    match = re.search(rf'^\s*{re.escape(key)}\s*=\s*"([^"]+)"\s*$', text, re.MULTILINE)
    if not match:
        raise RuntimeError(f"Version key '{key}' not found in {VERSIONS_TOML}")
    return match.group(1)


def find_aar_in_gradle_cache(group: str, artifact: str, version: str) -> Path:
    cache_root = Path.home() / ".gradle" / "caches" / "modules-2" / "files-2.1"
    pattern = str(cache_root / group / artifact / version / "*" / f"{artifact}-{version}.aar")
    hits = sorted(glob.glob(pattern))
    if not hits:
        raise FileNotFoundError(
            f"AAR not found in Gradle cache: {group}:{artifact}:{version} (pattern: {pattern})"
        )
    return Path(hits[-1])


def extract_so_entries(aar_path: Path, abi: str, excluded: set[str]) -> dict[str, bytes]:
    prefix = f"jni/{abi}/"
    result: dict[str, bytes] = {}
    with zipfile.ZipFile(aar_path, "r") as zf:
        for info in zf.infolist():
            if not info.filename.startswith(prefix) or not info.filename.endswith(".so"):
                continue
            name = info.filename[len(prefix):]
            if "/" in name or name in excluded:
                continue
            result[name] = zf.read(info.filename)
    if not result:
        raise RuntimeError(f"No .so files found under {prefix} in {aar_path}")
    return result


def build_bundle(llama_aar: Path, sherpa_aar: Path, llama_ver: str, sherpa_ver: str, out_path: Path) -> None:
    bundle_id = f"llama-{llama_ver}_sherpa-{sherpa_ver}_{ABI}"
    llama_libs = extract_so_entries(llama_aar, ABI, LLAMA_EXCLUDED)
    sherpa_libs = extract_so_entries(sherpa_aar, ABI, SHERPA_EXCLUDED)

    all_libs: dict[str, bytes] = {}
    for src in (llama_libs, sherpa_libs):
        for name, data in src.items():
            if name in all_libs:
                raise RuntimeError(f"Duplicate native library name: {name}")
            all_libs[name] = data

    files_meta: dict[str, dict[str, object]] = {}
    total_raw = 0
    for name in sorted(all_libs):
        data = all_libs[name]
        total_raw += len(data)
        files_meta[name] = {
            "size": len(data),
            "sha256": hashlib.sha256(data).hexdigest(),
        }

    manifest = {
        "bundleId": bundle_id,
        "abi": ABI,
        "llamaVersion": llama_ver,
        "sherpaVersion": sherpa_ver,
        "files": files_meta,
    }
    manifest_bytes = json.dumps(manifest, indent=2, sort_keys=True).encode("utf-8") + b"\n"

    out_path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(out_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as out_zip:
        for name in sorted(all_libs):
            zi = zipfile.ZipInfo(name, date_time=FIXED_ZIP_DATE)
            zi.compress_type = zipfile.ZIP_DEFLATED
            zi.external_attr = 0o100444 << 16
            out_zip.writestr(zi, all_libs[name])
        mi = zipfile.ZipInfo("manifest.json", date_time=FIXED_ZIP_DATE)
        mi.compress_type = zipfile.ZIP_DEFLATED
        mi.external_attr = 0o100444 << 16
        out_zip.writestr(mi, manifest_bytes)

    zip_bytes = out_path.read_bytes()
    zip_sha256 = hashlib.sha256(zip_bytes).hexdigest()

    print(f"Bundle created: {out_path}")
    print(f"  bundleId:  {bundle_id}")
    print(f"  files:     {len(all_libs)} .so + manifest.json")
    print(f"  raw size:  {total_raw / (1024 * 1024):.2f} MiB ({total_raw} bytes)")
    print(f"  zip size:  {len(zip_bytes) / (1024 * 1024):.2f} MiB ({len(zip_bytes)} bytes)")
    print(f"  zip sha256:{zip_sha256}")


def main() -> int:
    parser = argparse.ArgumentParser(description="Build assistant native libs zip bundle.")
    parser.add_argument("--out", type=Path, default=DEFAULT_OUT, help="Output zip path.")
    parser.add_argument("--llama-aar", type=Path, default=None, help="Explicit path to llama-android AAR.")
    parser.add_argument("--sherpa-aar", type=Path, default=None, help="Explicit path to sherpa-onnx AAR.")
    args = parser.parse_args()

    llama_ver = read_toml_version("llamaAndroid")
    sherpa_ver = read_toml_version("sherpaOnnx")

    llama_aar = args.llama_aar or find_aar_in_gradle_cache("net.ladenthin", "llama-android", llama_ver)
    sherpa_aar = args.sherpa_aar or find_aar_in_gradle_cache("com.github.k2-fsa.sherpa-onnx", "sherpa-onnx", sherpa_ver)

    print(f"Using llama-android: {llama_aar}")
    print(f"Using sherpa-onnx:   {sherpa_aar}")
    build_bundle(llama_aar, sherpa_aar, llama_ver, sherpa_ver, args.out)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
