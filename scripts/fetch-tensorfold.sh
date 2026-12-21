#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/app/src/main/jniLibs/arm64-v8a"

TENSORFOLD_BRANCH=android-0.6
TENSORFOLD_COMMIT=a9e3f7a7b8357f000118165fce48bf8b7e7d6bed

ZIG_VERSION=0.17.0
case "$(uname -s)-$(uname -m)" in
  Darwin-arm64) ZIG_HOST=aarch64-macos NDK_HOST=darwin-x86_64 ZIG_SHA=b607e9b9234790a008116ae5bdb71c6243b84b9fb42a53a9e70fde41c06c536a ;;
  Darwin-x86_64) ZIG_HOST=x86_64-macos NDK_HOST=darwin-x86_64 ZIG_SHA=4f9a1c5269aa17ebda5e6d3c2b89d6cbf36f7d2b22a0306e9ab98f25f95529c6 ;;
  Linux-x86_64) ZIG_HOST=x86_64-linux NDK_HOST=linux-x86_64 ZIG_SHA=1cbe9df9f27e6b78d14ccbca43b6703a404ef79ef1c463de901d7f088d4e2026 ;;
  *) echo "no Zig $ZIG_VERSION pinned for $(uname -s)-$(uname -m)" >&2; exit 1 ;;
esac

NDK_VERSION="$(sed -n 's/^NDK_VERSION=//p' "$ROOT/scripts/fetch-proot.sh")"
SDK="${ANDROID_HOME:-$(sed -n 's/^sdk\.dir=//p' "$ROOT/local.properties" 2>/dev/null)}"
NDK="$SDK/ndk/$NDK_VERSION"
[ -d "$NDK" ] || { echo "no NDK at $NDK; install ndk;$NDK_VERSION with sdkmanager" >&2; exit 1; }

ZIG_DIR="$ROOT/build/zig/zig-$ZIG_HOST-$ZIG_VERSION"
ZIG="$ZIG_DIR/zig"
if [ ! -x "$ZIG" ]; then
  echo "fetching zig $ZIG_VERSION"
  mkdir -p "$ROOT/build/zig"
  tarball="$ROOT/build/zig/zig-$ZIG_HOST-$ZIG_VERSION.tar.xz"
  curl -fsSL "https://ziglang.org/download/$ZIG_VERSION/zig-$ZIG_HOST-$ZIG_VERSION.tar.xz" -o "$tarball"
  echo "$ZIG_SHA  $tarball" | shasum -a 256 -c --status || { echo "zig $ZIG_VERSION: SHA256 mismatch" >&2; exit 1; }
  tar xf "$tarball" -C "$ROOT/build/zig"
  rm "$tarball"
fi

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
SRC="$WORK/tensorfold"
echo "fetching tensorfold $TENSORFOLD_BRANCH"
git init -q "$SRC"
git -C "$SRC" fetch -q --depth 1 https://github.com/ThinkOffApp/TensorFold.git "$TENSORFOLD_COMMIT"
git -C "$SRC" checkout -q FETCH_HEAD
[ "$(git -C "$SRC" rev-parse HEAD)" = "$TENSORFOLD_COMMIT" ] || { echo "tensorfold: not commit $TENSORFOLD_COMMIT" >&2; exit 1; }

echo "building libtensorfold_vulkan.so"
ANDROID_NDK_HOME="$NDK" NDK_HOST_TAG="$NDK_HOST" ZIG="$ZIG" VK_OUT_DIR="$WORK/out" ZIG_GLOBAL_CACHE_DIR="$WORK/zig-cache" \
  sh "$SRC/vulkan_m1/build_android_lib.sh" >"$WORK/build.log" 2>&1 || { tail -30 "$WORK/build.log" >&2; exit 1; }

mkdir -p "$OUT"
cp "$WORK/out/libtensorfold_vulkan.so" "$OUT/"
cp "$SRC/LICENSE" "$OUT/.tensorfold-LICENSE"
echo "$TENSORFOLD_COMMIT" >"$OUT/.tensorfold-source"
ls -l "$OUT/libtensorfold_vulkan.so"
