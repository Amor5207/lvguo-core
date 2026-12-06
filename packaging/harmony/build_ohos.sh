#!/usr/bin/env bash
# 使用 OpenHarmony NDK 交叉编译 lvguo-core 的鸿蒙原生动态库（arm64-v8a / x86_64）。
# 需预先安装 OpenHarmony SDK（提供 native/llvm 工具链）并设置 OHOS_NDK_HOME。
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT_DIR"

NDK="${OHOS_NDK_HOME:-${OHOS_SDK_NATIVE:-}}"
if [[ -z "$NDK" || ! -d "$NDK/llvm" ]]; then
  echo "error: set OHOS_NDK_HOME to OpenHarmony native SDK directory (containing llvm/)" >&2
  exit 1
fi

LLVM_BIN="$NDK/llvm/bin"
SYSROOT="$NDK/sysroot"
OUT_DIR="$ROOT_DIR/out/harmony"
mkdir -p "$OUT_DIR/arm64-v8a" "$OUT_DIR/x86_64"

rustup target add aarch64-unknown-linux-ohos x86_64-unknown-linux-ohos

export CARGO_TARGET_AARCH64_UNKNOWN_LINUX_OHOS_LINKER="$LLVM_BIN/aarch64-unknown-linux-ohos-clang"
export CC_aarch64_unknown_linux_ohos="$LLVM_BIN/aarch64-unknown-linux-ohos-clang"
export CXX_aarch64_unknown_linux_ohos="$LLVM_BIN/aarch64-unknown-linux-ohos-clang++"
export AR_aarch64_unknown_linux_ohos="$LLVM_BIN/llvm-ar"
export CFLAGS_aarch64_unknown_linux_ohos="--sysroot=$SYSROOT"

export CARGO_TARGET_X86_64_UNKNOWN_LINUX_OHOS_LINKER="$LLVM_BIN/x86_64-unknown-linux-ohos-clang"
export CC_x86_64_unknown_linux_ohos="$LLVM_BIN/x86_64-unknown-linux-ohos-clang"
export CXX_x86_64_unknown_linux_ohos="$LLVM_BIN/x86_64-unknown-linux-ohos-clang++"
export AR_x86_64_unknown_linux_ohos="$LLVM_BIN/llvm-ar"
export CFLAGS_x86_64_unknown_linux_ohos="--sysroot=$SYSROOT"

cargo build -p lvguo-core --release --locked --target aarch64-unknown-linux-ohos
cargo build -p lvguo-core --release --locked --target x86_64-unknown-linux-ohos

cp "$ROOT_DIR/target/aarch64-unknown-linux-ohos/release/liblvguo_core.so" "$OUT_DIR/arm64-v8a/liblvguo_core.so"
cp "$ROOT_DIR/target/x86_64-unknown-linux-ohos/release/liblvguo_core.so" "$OUT_DIR/x86_64/liblvguo_core.so"

echo "Built HarmonyOS libraries under $OUT_DIR"
