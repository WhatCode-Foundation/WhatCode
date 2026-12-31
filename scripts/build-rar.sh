#!/usr/bin/env bash
# Builds the RAR reader (rar/: the bridge to the app; third_party/libarchive: the parts of libarchive that read RAR)
# for every architecture the app ships for and puts the libraries in rar/prebuilt/. The built files are not committed:
# Gradle builds them when they are missing (scripts/build-native.sh). Run this after changing either folder.
#
# On Termux the compiler is clang with the ndk-multilib package; anywhere else set ANDROID_NDK_HOME to an NDK.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
out="$root/rar/prebuilt"
lib="$root/third_party/libarchive"
api=26

targets=(
  "aarch64 aarch64-linux-android$api"
  "arm armv7a-linux-androideabi$api"
  "x86_64 x86_64-linux-android$api"
  "i686 i686-linux-android$api"
)

cc=clang
if [[ -n "${ANDROID_NDK_HOME:-}" ]]; then
  cc="$(echo "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/clang)"
fi
command -v "$cc" > /dev/null || { echo "No C compiler: install clang and ndk-multilib, or set ANDROID_NDK_HOME." >&2; exit 1; }

for t in "${targets[@]}"; do
  read -r arch triple <<< "$t"
  mkdir -p "$out/$arch"
  # 64-bit file offsets for archives over 2 GB on 32-bit phones; 16 KB pages; no build id and no paths in the file.
  "$cc" --target="$triple" -shared -fPIC -O2 -std=gnu11 \
    -fvisibility=hidden -ffunction-sections -fdata-sections -ffile-prefix-map="$root"=. \
    -D_GNU_SOURCE -D_FILE_OFFSET_BITS=64 -DHAVE_CONFIG_H -I"$root/rar/config" -I"$lib" \
    -Wl,--gc-sections -Wl,-z,max-page-size=16384 -Wl,-z,noexecstack -Wl,--build-id=none -Wl,-soname,libwcrar.so -s \
    -Wl,--no-undefined "$root/rar/jni/rar.c" "$lib"/*.c -o "$out/$arch/libwcrar.so"
  printf '  %-8s %8s bytes\n' "$arch" "$(wc -c < "$out/$arch/libwcrar.so" | tr -d ' ')"
done
