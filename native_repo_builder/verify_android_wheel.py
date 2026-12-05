#!/usr/bin/env python3
"""
Bot Factory - Standalone Android Wheel Validator
================================================
Validates `.whl` archives for:
- Compatibility with Python 3.11 (`cp311`, `py3-none-any`, `py2.py3-none-any`, `py3-none-android`)
- Rejection of host Linux/macOS/Windows binaries (`manylinux`, `musllinux`, `win_amd64`, `macosx`)
- ELF magic & `e_machine` verification for every `.so` inside native Android wheels
- SHA-256 digest computation
"""

from __future__ import annotations

import argparse
import hashlib
import os
import struct
import sys
import zipfile
from pathlib import Path
from typing import Dict, List, Tuple

ELF_MAGIC = b"\x7fELF"
ABI_ELF_MACHINE: Dict[str, int] = {
    "arm64-v8a": 0xB7,
    "arm64_v8a": 0xB7,
    "armeabi-v7a": 0x28,
    "armeabi_v7a": 0x28,
    "x86_64": 0x3E,
    "x86": 0x03,
}


def inspect_wheel(wheel_path: Path, expected_abi: str | None = None) -> Tuple[bool, List[str]]:
    errors: List[str] = []
    if not wheel_path.exists() or not wheel_path.is_file():
        return False, [f"File not found: {wheel_path}"]

    fname = wheel_path.name
    lower = fname.lower()

    for bad_tag in ("manylinux", "musllinux", "linux_x86_64", "linux_aarch64", "win32", "win_amd64", "macosx"):
        if bad_tag in lower:
            errors.append(f"Rejected non-Android platform tag '{bad_tag}' in {fname}")

    is_pure = lower.endswith("-py3-none-any.whl") or lower.endswith("-py2.py3-none-any.whl")
    if not is_pure:
        if "android" not in lower:
            errors.append(f"Native wheel '{fname}' does not target Android ABI")
        if "cp311" not in lower and "py3-none-android" not in lower:
            errors.append(f"Wheel '{fname}' does not target Python 3.11 (cp311) or py3-none-android")

    inferred_abi = expected_abi
    if inferred_abi is None and not is_pure:
        for abi_key in ("arm64_v8a", "armeabi_v7a", "x86_64", "x86"):
            if abi_key in lower:
                inferred_abi = abi_key
                break

    expected_machine = ABI_ELF_MACHINE.get(inferred_abi or "")
    so_count = 0
    file_count = 0
    with zipfile.ZipFile(wheel_path, "r") as zf:
        for info in zf.infolist():
            if info.is_dir():
                continue
            file_count += 1
            if ".so" in os.path.basename(info.filename):
                so_count += 1
                data = zf.read(info.filename)
                if len(data) < 20 or data[:4] != ELF_MAGIC:
                    errors.append(f"Invalid ELF header in {info.filename}")
                    continue
                if is_pure:
                    errors.append(f"Pure-Python wheel unexpectedly contains native .so: {info.filename}")
                    continue
                ei_data = data[5]
                endian = "<" if ei_data == 1 else ">"
                e_machine = struct.unpack(endian + "H", data[18:20])[0]
                if expected_machine is not None and e_machine != expected_machine:
                    errors.append(
                        f"ABI mismatch in {info.filename}: ELF e_machine=0x{e_machine:x}, expected 0x{expected_machine:x} ({inferred_abi})"
                    )

    sha256 = hashlib.sha256(wheel_path.read_bytes()).hexdigest()
    if not errors:
        print(f"OK  {fname}: files={file_count}, .so={so_count}, abi={inferred_abi or 'any'}, sha256={sha256}")
        return True, []
    for err in errors:
        print(f"ERR {fname}: {err}", file=sys.stderr)
    return False, errors


def main() -> None:
    parser = argparse.ArgumentParser(description="Verify Android Python 3.11 wheel integrity and ELF ABI")
    parser.add_argument("target", help="Path to a .whl file or directory of .whl files")
    parser.add_argument("--abi", default=None, help="Expected Android ABI (e.g. arm64-v8a, x86_64)")
    args = parser.parse_args()

    target = Path(args.target)
    wheels = [target] if target.is_file() else sorted(target.glob("*.whl"))
    if not wheels:
        print(f"No .whl files found at {target}", file=sys.stderr)
        sys.exit(1)

    all_ok = True
    for whl in wheels:
        ok, _ = inspect_wheel(whl, args.abi)
        if not ok:
            all_ok = False
    sys.exit(0 if all_ok else 2)


if __name__ == "__main__":
    main()
