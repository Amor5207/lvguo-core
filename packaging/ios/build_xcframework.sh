#!/usr/bin/env bash
# 在 macOS 上编译 lvguo-core 的 iOS 静态库并打包为 LvguoCore.xcframework。
# 产出路径：out/ios/LvguoCore.xcframework
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT_DIR"

if [[ "$(uname -s)" != "Darwin" ]]; then
  echo "error: build_xcframework.sh must run on macOS (xcodebuild & Apple SDK required)" >&2
  exit 1
fi

DEVICE_TARGET="aarch64-apple-ios"
SIM_ARM64_TARGET="aarch64-apple-ios-sim"
SIM_X64_TARGET="x86_64-apple-ios"

rustup target add "$DEVICE_TARGET" "$SIM_ARM64_TARGET" "$SIM_X64_TARGET"

export IPHONEOS_DEPLOYMENT_TARGET="${IPHONEOS_DEPLOYMENT_TARGET:-15.0}"

# 消除编译机本机路径泄露，保持产物确定性
SEP=$'\x1f'
export CARGO_ENCODED_RUSTFLAGS="--remap-path-prefix=$HOME=/home${SEP}--remap-path-prefix=${CARGO_HOME:-$HOME/.cargo}=/cargo${SEP}--remap-path-prefix=$(pwd -P)=/src${SEP}--remap-path-prefix=$ROOT_DIR=/src"
export CFLAGS="-ffile-prefix-map=$HOME=/home -fdebug-prefix-map=$HOME=/home"

cargo build -p lvguo-core --release --locked --target "$DEVICE_TARGET"
cargo build -p lvguo-core --release --locked --target "$SIM_ARM64_TARGET"
cargo build -p lvguo-core --release --locked --target "$SIM_X64_TARGET"

OUT_DIR="$ROOT_DIR/out/ios"
HEADERS_DIR="$OUT_DIR/headers"
SIM_FAT_DIR="$OUT_DIR/sim-fat"
XC_OUT="$OUT_DIR/LvguoCore.xcframework"

rm -rf "$OUT_DIR"
mkdir -p "$HEADERS_DIR" "$SIM_FAT_DIR"

cp "$ROOT_DIR/sdk/lvguo_core.h" "$HEADERS_DIR/lvguo_core.h"
cp "$ROOT_DIR/sdk/ios/module.modulemap" "$HEADERS_DIR/module.modulemap"

lipo -create \
  "$ROOT_DIR/target/$SIM_ARM64_TARGET/release/liblvguo_core.a" \
  "$ROOT_DIR/target/$SIM_X64_TARGET/release/liblvguo_core.a" \
  -output "$SIM_FAT_DIR/liblvguo_core.a"

xcodebuild -create-xcframework \
  -library "$ROOT_DIR/target/$DEVICE_TARGET/release/liblvguo_core.a" -headers "$HEADERS_DIR" \
  -library "$SIM_FAT_DIR/liblvguo_core.a" -headers "$HEADERS_DIR" \
  -output "$XC_OUT"

echo "Built XCFramework: $XC_OUT"
