#!/bin/bash
# Builds libheokami_easytier.so (EasyTier core + JNI bridge) for Android and copies it into
# app/src/main/jniLibs.
#
# The core is EasyTier from our fork (Ainierheokami/EasyTier, LGPL-3.0, like upstream): branch
# EASYTIER_BRANCH is upstream's tag v2.6.4 plus our patches as commits, pinned to EASYTIER_COMMIT and
# checked out into vendor/.
#
# Needs: Rust 1.95 with the aarch64-linux-android target, cargo-ndk, protoc with the
# well-known types (libprotobuf-dev), libclang (libclang-dev), and an NDK in ANDROID_NDK_HOME.
#
#   ANDROID_NDK_HOME=/path/to/ndk native/easytier-bridge/build.sh [abi ...]
#
# ABIs default to arm64-v8a. CARGO_TARGET_DIR may point outside the repository.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
JNI_LIBS="$HERE/../../app/src/main/jniLibs"
TOOLCHAIN=1.95
EASYTIER_REPO=https://github.com/Ainierheokami/EasyTier.git
EASYTIER_BRANCH=heokami/v2.6.4
EASYTIER_COMMIT=83630a06c9cb11cc82f1b4a383d6185ce5834017
ABIS=("$@")
[ ${#ABIS[@]} -gt 0 ] || ABIS=(arm64-v8a)

: "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME to the Android NDK}"
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-$HERE/target}"

cd "$HERE"

# EasyTier source: the fork's branch at the pinned commit.
VENDOR="$HERE/vendor/EasyTier"
if [ ! -d "$VENDOR/.git" ]; then
    rm -rf "$VENDOR"
    git clone -q --depth 1 --branch "$EASYTIER_BRANCH" "$EASYTIER_REPO" "$VENDOR"
fi
if [ "$(git -C "$VENDOR" rev-parse HEAD)" != "$EASYTIER_COMMIT" ]; then
    git -C "$VENDOR" fetch -q --depth 1 origin "$EASYTIER_COMMIT"
    git -C "$VENDOR" checkout -q --detach "$EASYTIER_COMMIT"
fi
[ -z "$(git -C "$VENDOR" status --porcelain)" ] \
    || { echo "vendor/EasyTier has local changes: remove it and run again" >&2; exit 1; }

args=()
for abi in "${ABIS[@]}"; do args+=(-t "$abi"); done

# 16 KB pages (Android 15+ devices may use them): align the library's segments for both sizes.
export RUSTFLAGS="${RUSTFLAGS:-} -C link-arg=-Wl,-z,max-page-size=16384"

# API 21 is the app's minSdk.
cargo +"$TOOLCHAIN" ndk "${args[@]}" -P 21 -o "$JNI_LIBS" build --release --locked

for abi in "${ABIS[@]}"; do
    so="$JNI_LIBS/$abi/libheokami_easytier.so"
    ls -l "$so"
    sha256sum "$so"
done
