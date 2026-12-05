#!/usr/bin/env bash
set -euo pipefail

# Bot Factory — External Android NDK Wheel Builder (Chaquopy Python 3.11)
# -----------------------------------------------------------------------
# Builds native C/C++/Rust Python 3.11 wheels for Android ARM64 (arm64-v8a)
# or x86_64 using Chaquopy's official NDK build-wheel pipeline, then ingests
# the resulting .whl into app/src/main/assets/native_repo/.
#
# Prerequisites on workstation:
#   - Docker or Linux x86_64 host
#   - Android NDK (r26b+ recommended, API level 24+)
#   - Python 3.11 + pip
#   - Rust toolchain (only if compiling Rust-based wheels like cryptography/pydantic-core)
#
# Usage:
#   ./native_repo_builder/ndk_build_wheel.sh <package-name> [arm64-v8a|x86_64|armeabi-v7a]

PKG_NAME="${1:-}"
TARGET_ABI="${2:-arm64-v8a}"
API_LEVEL="${ANDROID_API_LEVEL:-24}"
PYTHON_VER="3.11"

if [[ -z "$PKG_NAME" ]]; then
  echo "Usage: $0 <package-name> [arm64-v8a|x86_64|armeabi-v7a]"
  exit 1
fi

if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
  echo "ERROR: ANDROID_NDK_HOME is not set."
  echo "Install Android NDK r26b+ and export ANDROID_NDK_HOME=/path/to/android-ndk"
  exit 2
fi

WORKDIR="$(pwd)/native_repo_builder/.build_work/${PKG_NAME}_${TARGET_ABI}"
mkdir -p "$WORKDIR"

echo "==> Preparing Chaquopy build-wheel environment for ${PKG_NAME} (Python ${PYTHON_VER}, ABI=${TARGET_ABI}, API=${API_LEVEL})"
if [[ ! -d "$WORKDIR/chaquopy" ]]; then
  git clone --depth=1 https://github.com/chaquo/chaquopy.git "$WORKDIR/chaquopy"
fi

RECIPE_SRC="$(pwd)/native_repo_builder/recipes/${PKG_NAME}"
if [[ -d "$RECIPE_SRC" ]]; then
  echo "==> Copying custom recipe from $RECIPE_SRC"
  mkdir -p "$WORKDIR/chaquopy/server/pypi/packages/${PKG_NAME}"
  cp -r "$RECIPE_SRC/"* "$WORKDIR/chaquopy/server/pypi/packages/${PKG_NAME}/"
fi

echo "==> Building wheel using Android NDK: $ANDROID_NDK_HOME"
python3 "$WORKDIR/chaquopy/server/pypi/build-wheel.py" \
  --python "$PYTHON_VER" \
  --abi "$TARGET_ABI" \
  --api-level "$API_LEVEL" \
  --ndk "$ANDROID_NDK_HOME" \
  "$PKG_NAME"

BUILT_WHL="$(find "$WORKDIR/chaquopy/server/pypi/dist" -name "*${TARGET_ABI//-/_}*.whl" | head -n 1)"
if [[ -z "$BUILT_WHL" ]]; then
  echo "ERROR: Build completed without producing a .whl for ${TARGET_ABI}"
  exit 3
fi

echo "==> Ingesting verified wheel into Bot Factory Native Repository..."
python3 "$(pwd)/native_repo_builder/build_native_repo.py" \
  --add-local-wheel "$BUILT_WHL" \
  --abi "$TARGET_ABI" \
  --package-name "$PKG_NAME"

echo "==> Done! Rebuild the Android app to package the updated native_repo."
