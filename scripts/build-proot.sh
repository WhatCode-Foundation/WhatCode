#!/usr/bin/env bash
# Builds proot (the program that lets the built-in Linux environment run its own programs) and the two libraries it
# needs from the sources in third_party/, for every architecture Termux comes in, into the app's assets, with a
# SHA256SUMS file for each. Set ANDROID_NDK_HOME to an NDK; on Termux, clang with ndk-multilib works too.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
tp="$root/third_party"
out="$root/app/src/main/assets/proot"
version="$(tr -d '[:space:]' < "$out/VERSION")"
api=26

tools=""
if [[ -n "${ANDROID_NDK_HOME:-}" ]]; then
  tools="$(echo "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin)/"
fi
# gawk: proot's loader-info.awk uses strtonum, which other awks lack.
for t in clang llvm-objcopy llvm-objdump llvm-strip llvm-readelf make gawk; do
  command -v "${tools}$t" > /dev/null || command -v "$t" > /dev/null || { echo "Missing $t: set ANDROID_NDK_HOME to an NDK." >&2; exit 1; }
done
tool() { if [[ -x "${tools}$1" ]]; then echo "${tools}$1"; else echo "$1"; fi; }

targets=(
  "aarch64 aarch64-linux-android$api"
  "arm armv7a-linux-androideabi$api"
  "x86_64 x86_64-linux-android$api"
  "i686 i686-linux-android$api"
)

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
# proot's makefile calls plain "readelf", which a machine without binutils (F-Droid's) lacks: give it the NDK's.
mkdir "$work/bin"
ln -s "$(command -v "$(tool llvm-readelf)")" "$work/bin/readelf"
export PATH="$work/bin:$PATH"
page="-Wl,-z,max-page-size=16384"

for t in "${targets[@]}"; do
  read -r arch triple <<< "$t"
  dest="$out/$arch"
  b="$work/$arch"
  mkdir -p "$dest" "$b/include/sys" "$b/proot"
  cc="$(tool clang) --target=$triple"
  # Old Thumb code crashes proot on 32-bit ARM.
  extra=""
  [[ "$arch" == arm ]] && extra="-marm"
  map="-ffile-prefix-map=$root=. -ffile-prefix-map=$work=."

  $cc $extra $map -shared -fPIC -O2 -D_GNU_SOURCE -I"$tp/talloc" "$tp/talloc/talloc.c" \
    $page -Wl,--build-id=none -Wl,-soname,libtalloc.so.2 -s -o "$b/libtalloc.so"

  # The NDK has no _PATH_TMP (Termux patches one in): shmem.c keeps the links for its keys in the app's cache.
  $cc $extra $map -shared -fPIC -O2 -std=c11 -D_PATH_TMP='"/data/data/com.whatcode/cache/"' \
    -I"$tp/libandroid-shmem" "$tp/libandroid-shmem/shmem.c" \
    -Wl,--version-script="$tp/libandroid-shmem/exports.txt" $page -Wl,--build-id=none \
    -Wl,-soname,libandroid-shmem.so -s -llog -landroid -o "$b/libandroid-shmem.so"

  cp "$tp/talloc/talloc.h" "$b/include/"
  cp "$tp/libandroid-shmem/shm.h" "$b/include/sys/shm.h"
  cp -r "$tp/proot/src/." "$b/proot/"
  # Some of proot's files use string.h without including it, which newer compilers refuse by default.
  # HAS_LOADER_32BIT is left empty: the app does not ship a 32-bit loader beside the 64-bit one.
  CPPFLAGS="-I$b/include -DARG_MAX=131072 -DVERSION=\\\"$version\\\"" \
  CFLAGS="$extra $map -Wno-error=implicit-function-declaration" \
  LDFLAGS="-L$b $page -Wl,--build-id=none" \
    make -C "$b/proot" -f GNUmakefile proot \
      CC="$cc" GIT=true HAS_LOADER_32BIT= PROOT_WITH_LIBANDROID_SHMEM=true \
      PROOT_UNBUNDLE_LOADER=/unused \
      OBJCOPY="$(tool llvm-objcopy)" OBJDUMP="$(tool llvm-objdump)" STRIP="$(tool llvm-strip)"

  cp "$b/proot/proot" "$dest/proot"
  cp "$b/proot/loader/loader" "$dest/loader"
  "$(tool llvm-strip)" "$dest/proot" "$dest/loader"
  cp "$b/libtalloc.so" "$b/libandroid-shmem.so" "$dest/"
  chmod 644 "$dest"/*
  (cd "$dest" && sha256sum proot loader libtalloc.so libandroid-shmem.so > SHA256SUMS)
done
echo "proot $version built."
