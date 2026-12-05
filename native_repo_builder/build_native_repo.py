#!/usr/bin/env python3
"""
Bot Factory - Android Native Package Repository Builder
=======================================================
Builds, verifies (ELF ABI + cp311 + SHA-256), trims build-only headers/tests,
and packages prebuilt Android wheels into app/src/main/assets/native_repo/
for offline/bundled, Google Play System-Integrity-compliant installation.

Also supports ingesting externally compiled Android NDK wheels via --add-local-wheel.
"""

from __future__ import annotations

import argparse
import hashlib
import io
import json
import os
import re
import shutil
import struct
import sys
import urllib.request
import zipfile
from pathlib import Path
from typing import Dict, List, Optional, Tuple

CHAQUOPY_INDEX = "https://chaquo.com/pypi-13.1"
PYPI_JSON_URL = "https://pypi.org/pypi/{pkg}/json"

ELF_MAGIC = b"\x7fELF"
ABI_ELF_MACHINE = {
    "arm64-v8a": 0xB7,    # EM_AARCH64 (183)
    "armeabi-v7a": 0x28,  # EM_ARM (40)
    "x86_64": 0x3E,       # EM_X86_64 (62)
    "x86": 0x03,          # EM_386 (3)
}

# Verified Chaquopy Python 3.11 native packages & C/C++ shared support dependencies
NATIVE_PACKAGES_SPEC = {
    "chaquopy-libcxx": {
        "display_name": "chaquopy-libcxx",
        "summary": "LLVM libc++_shared C++ runtime library for Android ABI",
        "is_support_lib": True,
        "deps": [],
        "min_api": 24,
        "import_check": "",
    },
    "chaquopy-libgfortran": {
        "display_name": "chaquopy-libgfortran",
        "summary": "GNU Fortran runtime library (libgfortran.so.3) required by OpenBLAS",
        "is_support_lib": True,
        "deps": [],
        "min_api": 21,
        "import_check": "",
    },
    "chaquopy-openblas": {
        "display_name": "chaquopy-openblas",
        "summary": "Optimized BLAS/LAPACK native library for Android (libopenblas.so)",
        "is_support_lib": True,
        "deps": ["chaquopy-libgfortran"],
        "min_api": 21,
        "import_check": "",
    },
    "chaquopy-libjpeg": {
        "display_name": "chaquopy-libjpeg",
        "summary": "JPEG native codec library for Pillow (libjpeg_chaquopy.so)",
        "is_support_lib": True,
        "deps": [],
        "min_api": 21,
        "import_check": "",
    },
    "chaquopy-freetype": {
        "display_name": "chaquopy-freetype",
        "summary": "FreeType font rendering native library (libfreetype.so)",
        "is_support_lib": True,
        "deps": [],
        "min_api": 21,
        "import_check": "",
    },
    "chaquopy-libpng": {
        "display_name": "chaquopy-libpng",
        "summary": "PNG native codec library (libpng16.so)",
        "is_support_lib": True,
        "deps": [],
        "min_api": 21,
        "import_check": "",
    },
    "chaquopy-libxml2": {
        "display_name": "chaquopy-libxml2",
        "summary": "XML C parser library (libxml2.so)",
        "is_support_lib": True,
        "deps": [],
        "min_api": 21,
        "import_check": "",
    },
    "chaquopy-libxslt": {
        "display_name": "chaquopy-libxslt",
        "summary": "XSLT C transformation library (libxslt.so, libexslt.so)",
        "is_support_lib": True,
        "deps": ["chaquopy-libxml2"],
        "min_api": 21,
        "import_check": "",
    },
    "numpy": {
        "display_name": "numpy",
        "summary": "المصفوفات متعددة الأبعاد والحوسبة العلمية السريعة بلغة C/Fortran",
        "is_support_lib": False,
        "deps": ["chaquopy-libcxx", "chaquopy-libgfortran", "chaquopy-openblas"],
        "min_api": 21,
        "import_check": "import numpy as np; arr = np.array([1, 2, 3]); assert int(arr.sum()) == 6",
    },
    "pillow": {
        "display_name": "Pillow",
        "summary": "معالجة وتحرير الصور وتغيير الأبعاد والفلاتر (PIL) عبر libjpeg وfreetype",
        "is_support_lib": False,
        "deps": ["chaquopy-libjpeg", "chaquopy-freetype", "chaquopy-libpng"],
        "min_api": 24,
        "import_check": "from PIL import Image; img = Image.new('RGB', (16, 16), 'red'); assert img.size == (16, 16)",
    },
    "pandas": {
        "display_name": "pandas",
        "summary": "تحليل الجداول والبيانات وقراءة ملفات CSV/JSON بكفاءة عالية",
        "is_support_lib": False,
        "deps": ["chaquopy-libcxx", "numpy", "python-dateutil", "pytz", "tzdata", "six"],
        "min_api": 24,
        "import_check": "import pandas as pd; df = pd.DataFrame({'a': [1, 2]}); assert len(df) == 2",
    },
    "lxml": {
        "display_name": "lxml",
        "summary": "محلل XML و HTML فائق السرعة يعتمد على libxml2 و libxslt",
        "is_support_lib": False,
        "deps": ["chaquopy-libxml2", "chaquopy-libxslt"],
        "min_api": 24,
        "import_check": "from lxml import etree; root = etree.fromstring('<bot ok=\"1\"/>'); assert root.get('ok') == '1'",
    },
    "kiwisolver": {
        "display_name": "kiwisolver",
        "summary": "محرك حل القيود C++ السريع (مطلوب لمكتبة Matplotlib)",
        "is_support_lib": True,
        "deps": ["chaquopy-libcxx"],
        "min_api": 24,
        "import_check": "import kiwisolver",
    },
    "contourpy": {
        "display_name": "contourpy",
        "summary": "حساب خطوط الكنتور C++ السريع (مطلوب لمكتبة Matplotlib)",
        "is_support_lib": True,
        "deps": ["chaquopy-libcxx", "numpy"],
        "min_api": 24,
        "import_check": "import contourpy",
    },
    "matplotlib": {
        "display_name": "matplotlib",
        "summary": "رسم المخططات البيانية والرسوم العلمية وتصديرها بصيغ PNG/SVG عبر Agg",
        "is_support_lib": False,
        "deps": [
            "chaquopy-libcxx",
            "numpy",
            "Pillow",
            "kiwisolver",
            "contourpy",
            "cycler",
            "fonttools",
            "pyparsing",
            "packaging",
            "python-dateutil",
        ],
        "min_api": 24,
        "import_check": "import matplotlib; matplotlib.use('Agg'); import matplotlib.pyplot as plt; fig, ax = plt.subplots(); ax.plot([1, 2], [3, 4])",
    },
}

PURE_DEPS = [
    "python-dateutil",
    "pytz",
    "tzdata",
    "six",
    "cycler",
    "fonttools",
    "pyparsing",
    "packaging",
]

# Packages that exist in Chaquopy only for older Python versions or need external NDK build
UNAVAILABLE_CP311_PACKAGES = {
    "opencv-python": {
        "display_name": "opencv-python",
        "latest_known_chaquopy": "4.5.1.48 (cp310 only)",
        "reason": (
            "يتوفر في مستودع Chaquopy الرسمي حتى Python 3.10 (cp310) فقط ولا تتوفر حزمة cp311 جاهزة لـ Python 3.11. "
            "لا يمكن استخدام حزم Linux/Windows لأن ABI وBionic libc مختلفان."
        ),
        "build_recipe": "native_repo_builder/recipes/opencv-python/meta.yaml",
        "alternative": "استخدم Pillow لمعالجة الصور أو CameraX/Bitmap في أندرويد، أو ابنِ عجلة cp311 عبر NDK باستخدام native_repo_builder/ndk_build_wheel.sh.",
    },
    "scipy": {
        "display_name": "scipy",
        "latest_known_chaquopy": "1.8.1 (cp310 only)",
        "reason": (
            "يتطلب SciPy مترجم Fortran متقاطع (aarch64-linux-android-gfortran) وAndroid NDK مع OpenBLAS، "
            "ومستودع Chaquopy يوفره حتى Python 3.10 (cp310) فقط ولا تتوفر حزمة cp311 جاهزة."
        ),
        "build_recipe": "native_repo_builder/recipes/scipy/meta.yaml",
        "alternative": "استخدم NumPy للجبر الخطي والمصفوفات أو ابنِ الحزمة خارجياً باستخدام Docker + Android NDK ثم أضف ملف .whl عبر --add-local-wheel.",
    },
    "scikit-learn": {
        "display_name": "scikit-learn",
        "latest_known_chaquopy": "1.3.2 (cp310 only)",
        "reason": (
            "تعتمد scikit-learn على إضافات Cython/C++ ومكتبة SciPy غير المتوفرة كحزمة cp311 جاهزة في Chaquopy. "
            "تتطلب بناء SciPy وscikit-learn خارجياً عبر Android NDK + gfortran."
        ),
        "build_recipe": "native_repo_builder/recipes/scikit-learn/meta.yaml",
        "alternative": "استخدم NumPy + Pandas للتحليل الرقمي أو ابنِ SciPy ثم scikit-learn عبر native_repo_builder/ndk_build_wheel.sh.",
    },
}


def http_get(url: str) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": "BotFactory-NativeRepoBuilder/1.0"})
    with urllib.request.urlopen(req, timeout=60) as resp:
        return resp.read()


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def verify_elf_machine(elf_bytes: bytes, expected_abi: str) -> Tuple[bool, str]:
    if len(elf_bytes) < 20 or elf_bytes[:4] != ELF_MAGIC:
        return False, "Missing ELF header"
    ei_data = elf_bytes[5]  # 1 = little endian, 2 = big endian
    endian = "<" if ei_data == 1 else ">"
    e_machine = struct.unpack(endian + "H", elf_bytes[18:20])[0]
    expected_machine = ABI_ELF_MACHINE.get(expected_abi)
    if expected_machine is not None and e_machine != expected_machine:
        return False, f"ELF e_machine=0x{e_machine:x} != expected 0x{expected_machine:x} for {expected_abi}"
    return True, f"ELF(0x{e_machine:x})"


def should_strip_from_runtime_wheel(member_name: str) -> bool:
    norm = member_name.replace("\\", "/")
    if norm.startswith("chaquopy/include/"):
        return True
    if norm.startswith("chaquopy/lib/cmake/") or norm.startswith("chaquopy/lib/pkgconfig/"):
        return True
    if norm.endswith(".a") or norm.endswith(".la"):
        return True
    # Strip large unit-test suites inside heavy packages while keeping core runtime & mpl-data
    parts = norm.split("/")
    if len(parts) >= 2 and parts[0] in ("numpy", "pandas", "matplotlib", "mpl_toolkits", "kiwisolver", "contourpy"):
        if "tests" in parts or "testing" in parts:
            return True
    return False


def trim_and_verify_wheel(raw_wheel: bytes, expected_abi: Optional[str]) -> Tuple[bytes, int, int]:
    """Verifies ELF binaries (for native wheels) and strips build-time headers/tests."""
    in_buf = io.BytesIO(raw_wheel)
    out_buf = io.BytesIO()
    kept_files = 0
    so_count = 0

    with zipfile.ZipFile(in_buf, "r") as zin, zipfile.ZipFile(
        out_buf, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6
    ) as zout:
        for info in zin.infolist():
            if info.is_dir():
                continue
            if should_strip_from_runtime_wheel(info.filename):
                continue
            payload = zin.read(info.filename)
            if ".so" in os.path.basename(info.filename) and expected_abi is not None:
                ok, msg = verify_elf_machine(payload, expected_abi)
                if not ok:
                    raise ValueError(f"Invalid native binary {info.filename}: {msg}")
                so_count += 1
            zout.writestr(info.filename, payload)
            kept_files += 1

    return out_buf.getvalue(), kept_files, so_count


def find_chaquopy_wheel(pkg: str, abi: str) -> Tuple[str, str]:
    abi_token = abi.replace("-", "_")
    url = f"{CHAQUOPY_INDEX}/{pkg}/"
    html = http_get(url).decode("utf-8", "ignore")
    # Match cp311 wheels or py3-none-android_XX_<abi> support wheels
    pattern = re.compile(
        rf'href="([^"]*?(?:cp311-cp311|py3-none)-android_\d+_{re.escape(abi_token)}\.whl)"'
    )
    matches = pattern.findall(html)
    if not matches:
        # fallback text scan
        text_pat = re.compile(
            rf'([A-Za-z0-9_.\-]+-(?:cp311-cp311|py3-none)-android_\d+_{re.escape(abi_token)}\.whl)'
        )
        names = text_pat.findall(html)
        if not names:
            raise RuntimeError(f"No Python 3.11 Android wheel found for {pkg} ({abi}) at {url}")
        filename = names[-1]
        return filename, f"{url}{filename}"
    href = matches[-1]
    filename = os.path.basename(href)
    full_url = href if href.startswith("http") else f"{url}{href}"
    return filename, full_url


def find_pypi_pure_wheel(pkg: str) -> Tuple[str, str, str]:
    data = json.loads(http_get(PYPI_JSON_URL.format(pkg=pkg)).decode("utf-8"))
    version = data["info"]["version"]
    for item in data.get("urls", []):
        if item.get("packagetype") == "bdist_wheel":
            fname = item.get("filename", "")
            if fname.endswith("-py3-none-any.whl") or fname.endswith("-py2.py3-none-any.whl"):
                return version, fname, item["url"]
    raise RuntimeError(f"No pure-Python wheel found on PyPI for {pkg}")


def extract_version_from_wheel_name(filename: str) -> str:
    parts = filename.split("-")
    return parts[1] if len(parts) >= 2 else "0.0.0"


def build_repository(output_dir: Path, abis: List[str]) -> None:
    wheels_dir = output_dir / "wheels"
    wheels_dir.mkdir(parents=True, exist_ok=True)

    manifest: Dict[str, object] = {
        "schema_version": 1,
        "python_version": "3.11",
        "chaquopy_version": "17.2.0",
        "supported_abis": abis,
        "packages": {},
        "unavailable_packages": UNAVAILABLE_CP311_PACKAGES,
    }

    packages_map: Dict[str, object] = {}

    # 1. Pure-Python shared dependencies required by pandas
    for pkg in PURE_DEPS:
        print(f"[pure] Resolving {pkg} from PyPI...")
        ver, fname, url = find_pypi_pure_wheel(pkg)
        raw = http_get(url)
        trimmed, files_cnt, _ = trim_and_verify_wheel(raw, expected_abi=None)
        dest = wheels_dir / fname
        dest.write_bytes(trimmed)
        digest = sha256_bytes(trimmed)
        pure_import_map = {
            "python-dateutil": "dateutil",
            "fonttools": "fontTools",
        }
        mod_import = pure_import_map.get(pkg.lower(), pkg.replace("-", "_"))
        packages_map[pkg.lower()] = {
            "name": pkg,
            "version": ver,
            "summary": f"Pure-Python dependency ({pkg})",
            "is_native": False,
            "is_support_lib": True,
            "min_api": 21,
            "dependencies": [],
            "import_check": f"import {mod_import}",
            "artifacts": {
                "any": {
                    "filename": fname,
                    "asset_path": f"native_repo/wheels/{fname}",
                    "sha256": digest,
                    "size_bytes": len(trimmed),
                    "file_count": files_cnt,
                    "so_count": 0,
                }
            },
        }
        print(f"  -> {fname} ({len(trimmed)//1024} KB, sha256={digest[:12]}...)")

    # 2. Native Android cp311 packages + C/C++ support wheels per ABI
    for pkg, meta in NATIVE_PACKAGES_SPEC.items():
        print(f"[native] Resolving {pkg} for ABIs {abis}...")
        artifacts: Dict[str, object] = {}
        pkg_version = "0.0.0"
        for abi in abis:
            fname, url = find_chaquopy_wheel(pkg, abi)
            pkg_version = extract_version_from_wheel_name(fname)
            raw = http_get(url)
            trimmed, files_cnt, so_cnt = trim_and_verify_wheel(raw, expected_abi=abi)
            dest = wheels_dir / fname
            dest.write_bytes(trimmed)
            digest = sha256_bytes(trimmed)
            artifacts[abi] = {
                "filename": fname,
                "asset_path": f"native_repo/wheels/{fname}",
                "sha256": digest,
                "size_bytes": len(trimmed),
                "file_count": files_cnt,
                "so_count": so_cnt,
            }
            print(f"  [{abi}] {fname}: {len(trimmed)//1024} KB, .so={so_cnt}, sha256={digest[:12]}...")

        packages_map[pkg.lower()] = {
            "name": meta["display_name"],
            "version": pkg_version,
            "summary": meta["summary"],
            "is_native": True,
            "is_support_lib": meta["is_support_lib"],
            "min_api": meta["min_api"],
            "dependencies": meta["deps"],
            "import_check": meta["import_check"],
            "artifacts": artifacts,
        }

    manifest["packages"] = packages_map
    manifest_path = output_dir / "repo_manifest.json"
    manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    total_kb = sum(p.stat().st_size for p in wheels_dir.glob("*.whl")) // 1024
    print(f"\nDONE: Generated {manifest_path} ({len(packages_map)} packages, total wheels = {total_kb} KB)")


def add_local_wheel(output_dir: Path, wheel_path: Path, abi: str, pkg_name: Optional[str]) -> None:
    """Ingests a custom Android NDK-built .whl into the repository after verifying cp311 + ELF ABI."""
    if not wheel_path.exists():
        raise FileNotFoundError(f"Wheel not found: {wheel_path}")
    fname = wheel_path.name
    if "linux" in fname or "win" in fname or "macosx" in fname:
        raise ValueError(f"Refusing non-Android wheel '{fname}'. Must be built for Android ABI ({abi}).")
    if "cp311" not in fname and "py3-none-android" not in fname:
        raise ValueError(f"Wheel '{fname}' does not target Python 3.11 (cp311) or py3-none-android.")

    raw = wheel_path.read_bytes()
    trimmed, files_cnt, so_cnt = trim_and_verify_wheel(raw, expected_abi=abi)
    wheels_dir = output_dir / "wheels"
    wheels_dir.mkdir(parents=True, exist_ok=True)
    dest = wheels_dir / fname
    dest.write_bytes(trimmed)
    digest = sha256_bytes(trimmed)

    manifest_path = output_dir / "repo_manifest.json"
    manifest = json.loads(manifest_path.read_text(encoding="utf-8")) if manifest_path.exists() else {
        "schema_version": 1, "python_version": "3.11", "chaquopy_version": "17.2.0",
        "supported_abis": [abi], "packages": {}, "unavailable_packages": UNAVAILABLE_CP311_PACKAGES,
    }
    inferred = (pkg_name or fname.split("-")[0]).replace("_", "-").lower()
    ver = extract_version_from_wheel_name(fname)
    entry = manifest["packages"].setdefault(inferred, {
        "name": pkg_name or inferred,
        "version": ver,
        "summary": f"Custom Android NDK built package ({inferred})",
        "is_native": True,
        "is_support_lib": False,
        "min_api": 24,
        "dependencies": [],
        "import_check": f"import {inferred.replace('-', '_')}",
        "artifacts": {},
    })
    entry["version"] = ver
    entry["artifacts"][abi] = {
        "filename": fname,
        "asset_path": f"native_repo/wheels/{fname}",
        "sha256": digest,
        "size_bytes": len(trimmed),
        "file_count": files_cnt,
        "so_count": so_cnt,
    }
    if abi not in manifest["supported_abis"]:
        manifest["supported_abis"].append(abi)
    manifest.get("unavailable_packages", {}).pop(inferred, None)
    manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"Added custom Android wheel {fname} ({abi}, .so={so_cnt}, sha256={digest[:12]}...)")


def main() -> None:
    parser = argparse.ArgumentParser(description="Build Bot Factory Android Native Package Repository")
    parser.add_argument(
        "--output",
        default="app/src/main/assets/native_repo",
        help="Destination directory for repo_manifest.json and wheels/",
    )
    parser.add_argument(
        "--abis",
        default="arm64-v8a,x86_64",
        help="Comma-separated Android ABIs to package (e.g. arm64-v8a,x86_64,armeabi-v7a,x86)",
    )
    parser.add_argument("--add-local-wheel", help="Path to an externally NDK-built Android .whl file")
    parser.add_argument("--abi", default="arm64-v8a", help="Target ABI for --add-local-wheel")
    parser.add_argument("--package-name", help="Override package name for --add-local-wheel")

    args = parser.parse_args()
    out_dir = Path(args.output)
    if args.add_local_wheel:
        add_local_wheel(out_dir, Path(args.add_local_wheel), args.abi, args.package_name)
    else:
        abis = [a.strip() for a in args.abis.split(",") if a.strip()]
        build_repository(out_dir, abis)


if __name__ == "__main__":
    main()
