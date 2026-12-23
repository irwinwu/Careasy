#!/usr/bin/env python3
"""Build Careasy's all-in-one release ZIP and release assets."""

from __future__ import annotations

import argparse
import hashlib
import re
import shutil
import struct
import zipfile
from pathlib import Path

ZIP_TIMESTAMP = (2026, 12, 23, 0, 0, 0)
GSFINDER_SHA256 = "de949822f8a8c5503b013581a0d593584502b6e4e474e5387822dad12a6940f6"


def digest(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def validate_pe(data: bytes, label: str) -> None:
    if len(data) < 256 or data[:2] != b"MZ":
        raise ValueError(f"{label}: missing MZ header")
    header = struct.unpack_from("<I", data, 60)[0]
    if header + 96 > len(data) or data[header : header + 4] != b"PE\0\0":
        raise ValueError(f"{label}: invalid PE signature")
    machine = struct.unpack_from("<H", data, header + 4)[0]
    optional = header + 24
    magic = struct.unpack_from("<H", data, optional)[0]
    major, minor = struct.unpack_from("<HH", data, optional + 48)
    subsystem = struct.unpack_from("<H", data, optional + 68)[0]
    if (machine, magic, major, minor, subsystem) != (0x1C2, 0x10B, 6, 0, 9):
        raise ValueError(
            f"{label}: expected ARM/Thumb PE32 Windows CE GUI 6.0, got "
            f"machine=0x{machine:04x} magic=0x{magic:04x} "
            f"os={major}.{minor} subsystem={subsystem}"
        )


def validate_gsfinder(data: bytes, label: str) -> None:
    if digest(data) != GSFINDER_SHA256:
        raise ValueError(f"{label}: unexpected GSFinder.exe SHA-256")
    if len(data) < 256 or data[:2] != b"MZ":
        raise ValueError(f"{label}: missing MZ header")
    header = struct.unpack_from("<I", data, 60)[0]
    if header + 96 > len(data) or data[header : header + 4] != b"PE\0\0":
        raise ValueError(f"{label}: invalid PE signature")
    machine = struct.unpack_from("<H", data, header + 4)[0]
    optional = header + 24
    magic = struct.unpack_from("<H", data, optional)[0]
    major = struct.unpack_from("<H", data, optional + 48)[0]
    subsystem = struct.unpack_from("<H", data, optional + 68)[0]
    if (machine, magic, subsystem) != (0x1C2, 0x10B, 9) or major < 5:
        raise ValueError(f"{label}: expected ARM/Thumb Windows CE GUI executable")


def read_mobile_version(root: Path) -> str:
    text = (root / "mobile/version.properties").read_text(encoding="utf-8")
    match = re.search(r"^VERSION_NAME=([^\s]+)$", text, re.MULTILINE)
    if not match:
        raise ValueError("mobile/version.properties is missing VERSION_NAME")
    return match.group(1)


def read_wince_version(root: Path) -> str:
    text = (root / "wince/include/ui_main.h").read_text(encoding="utf-8")
    match = re.search(r'^#define CAREASY_VERSION_STR "([^"]+)"', text, re.MULTILINE)
    if not match:
        raise ValueError("wince/include/ui_main.h is missing CAREASY_VERSION_STR")
    return match.group(1)


def manifest(files: dict[str, bytes]) -> bytes:
    return "".join(f"{digest(files[name])}  {name}\n" for name in sorted(files)).encode("utf-8")


def add_tree(files: dict[str, bytes], source: Path, prefix: str) -> None:
    for path in sorted(source.rglob("*")):
        if not path.is_file():
            continue
        relative = path.relative_to(source).as_posix()
        if path.name in {".DS_Store", "Thumbs.db"} or relative.endswith(".log"):
            continue
        files[f"{prefix}/{relative}"] = path.read_bytes()


def build_bundle(
    root: Path, output: Path, mobile_version: str, wince_version: str
) -> Path:
    apk = root / f"mobile/dist/Careasy-{mobile_version}.apk"
    if not apk.is_file():
        raise FileNotFoundError(f"Missing Android APK: {apk}")

    wince_package = root / f"wince/dist/Careasy-WinCE-{wince_version}"
    required_wince = ("Careasy.exe", "adb_driver.dll", "careasy.ini")
    for name in required_wince:
        if not (wince_package / name).is_file():
            raise FileNotFoundError(f"Missing WinCE file: {wince_package / name}")
    validate_pe((wince_package / "Careasy.exe").read_bytes(), "Careasy.exe")
    validate_pe((wince_package / "adb_driver.dll").read_bytes(), "adb_driver.dll")
    gsfinder = (root / "vendor/gsfinder/GSFinder.exe").read_bytes()
    validate_gsfinder(gsfinder, "GSFinder.exe")
    gsfinder_notice = (root / "vendor/gsfinder/NOTICE.txt").read_bytes()

    bundle_name = f"Careasy-{mobile_version}"
    files: dict[str, bytes] = {}
    files[f"{bundle_name}/Careasy-{mobile_version}.apk"] = apk.read_bytes()
    add_tree(files, wince_package, f"{bundle_name}/Careasy")
    files[f"{bundle_name}/Careasy/GSFinder.exe"] = gsfinder
    files[f"{bundle_name}/Careasy/licenses/GSFinder-NOTICE.txt"] = gsfinder_notice
    files[f"{bundle_name}/licenses/GSFinder-NOTICE.txt"] = gsfinder_notice
    files[f"{bundle_name}/使用说明.txt"] = (root / "docs/快速开始.txt").read_bytes()
    files[f"{bundle_name}/docs/使用说明.md"] = (root / "docs/使用说明.md").read_bytes()
    files[f"{bundle_name}/docs/架构与实现原理.md"] = (
        root / "docs/架构与实现原理.md"
    ).read_bytes()
    files[f"{bundle_name}/docs/构建说明.md"] = (root / "docs/构建说明.md").read_bytes()
    files[f"{bundle_name}/README.md"] = (root / "README.md").read_bytes()
    files[f"{bundle_name}/THIRD_PARTY_NOTICES.md"] = (
        root / "THIRD_PARTY_NOTICES.md"
    ).read_bytes()
    files[f"{bundle_name}/licenses/GPL-3.0-or-later.txt"] = (
        root / "mobile/LICENSE"
    ).read_bytes()
    files[f"{bundle_name}/licenses/ZCarlink-MIT.txt"] = (
        root / "ZCARLINK-LICENSE"
    ).read_bytes()
    files[f"{bundle_name}/SHA256SUMS.txt"] = manifest(
        {name[len(bundle_name) + 1 :]: payload for name, payload in files.items()}
    )

    output.mkdir(parents=True, exist_ok=True)
    bundle = output / f"Careasy-{mobile_version}-All-In-One.zip"
    with zipfile.ZipFile(bundle, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for name in sorted(files):
            info = zipfile.ZipInfo(name, date_time=ZIP_TIMESTAMP)
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o100644 << 16
            archive.writestr(info, files[name])

    with zipfile.ZipFile(bundle) as checked:
        if checked.testzip() is not None:
            raise ValueError("All-in-one archive CRC validation failed")
        for name, payload in files.items():
            if checked.read(name) != payload:
                raise ValueError(f"All-in-one readback mismatch: {name}")
    return bundle


def stage_release_assets(
    root: Path, output: Path, bundle: Path, mobile_version: str, wince_version: str
) -> None:
    apk = root / f"mobile/dist/Careasy-{mobile_version}.apk"
    wince_zip = root / f"wince/dist/Careasy-WinCE-{wince_version}-wince-arm.zip"
    if not wince_zip.is_file():
        raise FileNotFoundError(f"Missing WinCE release ZIP: {wince_zip}")

    assets = {
        bundle.name: bundle.read_bytes(),
        apk.name: apk.read_bytes(),
        wince_zip.name: wince_zip.read_bytes(),
    }
    for name, payload in assets.items():
        (output / name).write_bytes(payload)
    checksums = "".join(
        f"{digest(assets[name])}  {name}\n" for name in sorted(assets)
    )
    (output / "SHA256SUMS.txt").write_text(checksums, encoding="utf-8")


def main() -> None:
    root = Path(__file__).resolve().parents[1]
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mobile-version", default=None)
    parser.add_argument("--wince-version", default=None)
    parser.add_argument("--output", type=Path, default=root / "release")
    arguments = parser.parse_args()
    mobile_version = arguments.mobile_version or read_mobile_version(root)
    wince_version = arguments.wince_version or read_wince_version(root)
    if not re.fullmatch(r"\d+\.\d+\.\d+", mobile_version):
        parser.error("Mobile version must be numeric <major>.<minor>.<patch>")
    if not re.fullmatch(r"\d+\.\d+\.\d+", wince_version):
        parser.error("WinCE version must be numeric <major>.<minor>.<patch>")

    output = arguments.output.resolve()
    if output.exists():
        shutil.rmtree(output)
    bundle = build_bundle(root, output, mobile_version, wince_version)
    stage_release_assets(root, output, bundle, mobile_version, wince_version)
    print(f"Created {bundle} ({bundle.stat().st_size} bytes)")
    print((output / "SHA256SUMS.txt").read_text(encoding="utf-8"), end="")


if __name__ == "__main__":
    main()
