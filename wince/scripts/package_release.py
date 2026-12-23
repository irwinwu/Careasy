#!/usr/bin/env python3
"""Build the deterministic Careasy WinCE 1.0.0 device package."""

from __future__ import annotations

import argparse
import hashlib
import re
import shutil
import struct
import zipfile
from pathlib import Path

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


def write_manifest(files: dict[str, bytes]) -> bytes:
    return "".join(f"{digest(files[name])}  {name}\n" for name in sorted(files)).encode("utf-8")


def package(version: str, wince_root: Path, output_root: Path) -> None:
    repository_root = wince_root.parent
    ui_header = (wince_root / "include/ui_main.h").read_text(encoding="utf-8")
    match = re.search(r'^#define CAREASY_VERSION_STR "([^"]+)"', ui_header, re.MULTILINE)
    if not match or match.group(1) != version:
        found = match.group(1) if match else "missing"
        raise ValueError(f"Version mismatch: requested {version}, ui_main.h has {found}")

    executable = (wince_root / "build/Careasy.exe").read_bytes()
    driver = (wince_root / "build/adb_driver.dll").read_bytes()
    validate_pe(executable, "Careasy.exe")
    validate_pe(driver, "adb_driver.dll")
    gsfinder = (repository_root / "vendor/gsfinder/GSFinder.exe").read_bytes()
    validate_gsfinder(gsfinder, "GSFinder.exe")

    files = {
        "Careasy.exe": executable,
        "adb_driver.dll": driver,
        "GSFinder.exe": gsfinder,
        "careasy.ini": (wince_root / "careasy.ini").read_bytes(),
        "README.md": (wince_root / "README.md").read_bytes(),
        "docs/使用说明.md": (repository_root / "docs/使用说明.md").read_bytes(),
        "THIRD_PARTY_NOTICES.md": (repository_root / "THIRD_PARTY_NOTICES.md").read_bytes(),
        "licenses/ZCarlink-MIT.txt": (repository_root / "ZCARLINK-LICENSE").read_bytes(),
        "licenses/GSFinder-NOTICE.txt": (
            repository_root / "vendor/gsfinder/NOTICE.txt"
        ).read_bytes(),
    }
    files["SHA256SUMS.txt"] = write_manifest(files)

    package_name = f"Careasy-WinCE-{version}"
    package_dir = output_root / package_name
    if package_dir.exists():
        shutil.rmtree(package_dir)
    for name, content in files.items():
        destination = package_dir / name
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_bytes(content)

    archive = output_root / f"{package_name}-wince-arm.zip"
    with zipfile.ZipFile(archive, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as output:
        for name, content in sorted(files.items()):
            info = zipfile.ZipInfo(f"{package_name}/{name}", date_time=(2026, 12, 23, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o100644 << 16
            output.writestr(info, content)

    with zipfile.ZipFile(archive) as checked:
        if checked.testzip() is not None:
            raise ValueError("Archive CRC validation failed")
        for name, content in files.items():
            if checked.read(f"{package_name}/{name}") != content:
                raise ValueError(f"Archive readback mismatch: {name}")

    checksum = f"{digest(archive.read_bytes())}  {archive.name}\n"
    (output_root / "SHA256SUMS.txt").write_text(checksum, encoding="utf-8")
    print(f"Created {archive} ({archive.stat().st_size} bytes)")
    print(checksum.strip())


def main() -> None:
    wince_root = Path(__file__).resolve().parents[1]
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", default="1.0.0")
    parser.add_argument("--output", type=Path, default=wince_root / "dist")
    arguments = parser.parse_args()
    if not re.fullmatch(r"\d+\.\d+\.\d+(?:-[A-Za-z0-9.]+)?", arguments.version):
        parser.error("Version must be numeric <major>.<minor>.<patch>")
    package(arguments.version, wince_root, arguments.output.resolve())


if __name__ == "__main__":
    main()
