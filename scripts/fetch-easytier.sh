#!/bin/bash
# Downloads the prebuilt libheokami_easytier.so (EasyTier core + JNI bridge) into
# app/src/main/jniLibs, so a fresh clone builds a complete APK without compiling EasyTier
# (about 20 minutes and a Rust toolchain).
#
# CI publishes the library once per version of native/easytier-bridge, as the asset of a
# prerelease named easytier-native-<12-char git tree id of that directory>. This script picks
# the one that matches the checked-out commit.
#
#   scripts/fetch-easytier.sh
#
# Without the library the app still builds and streams; only EasyTier is unavailable.
# If no prebuilt exists for your tree (e.g. you changed native/easytier-bridge), build it with
# native/easytier-bridge/build.sh instead.
set -euo pipefail

REPO=Ainierheokami/moonlight-android
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

key="$(git rev-parse --short=12 HEAD:native/easytier-bridge)"
if ! git diff --quiet HEAD -- native/easytier-bridge; then
  echo "warning: native/easytier-bridge has local changes; the prebuilt matches HEAD, not your edits" >&2
fi
url="https://github.com/$REPO/releases/download/easytier-native-$key/easytier-jniLibs.tar.gz"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
echo "Downloading $url"
if ! curl -fL --retry 3 -o "$tmp/easytier.tar.gz" "$url"; then
  echo "No prebuilt EasyTier library for tree $key." >&2
  echo "Build it with native/easytier-bridge/build.sh, or build the app without EasyTier." >&2
  exit 1
fi

mkdir -p "$tmp/x" app/src/main/jniLibs
tar -xzf "$tmp/easytier.tar.gz" -C "$tmp/x"
found=0
while IFS= read -r so; do
  abi="$(basename "$(dirname "$so")")"
  mkdir -p "app/src/main/jniLibs/$abi"
  cp "$so" "app/src/main/jniLibs/$abi/"
  echo "Installed app/src/main/jniLibs/$abi/libheokami_easytier.so"
  found=1
done < <(find "$tmp/x" -name libheokami_easytier.so)
[ "$found" = 1 ] || { echo "The archive has no libheokami_easytier.so" >&2; exit 1; }
