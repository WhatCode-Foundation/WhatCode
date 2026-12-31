#!/usr/bin/env bash
# Builds every native program and library the app ships, from source. Gradle runs it with --missing, which builds
# only what is not there yet; after changing one of the sources, run that one's own script.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

# An NDK installed with the Android SDK will do when none is named.
if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
  for n in "${ANDROID_NDK_ROOT:-}" "${ANDROID_NDK_LATEST_HOME:-}" "${ANDROID_HOME:-/nonexistent}"/ndk/*; do
    if [[ -n "$n" && -d "$n/toolchains" ]]; then export ANDROID_NDK_HOME="$n"; break; fi
  done
fi

need() {
  [[ "${1:-}" != --missing ]] && return 0
  for arch in aarch64 arm x86_64 i686; do [[ -f "${2/ARCH/$arch}" ]] || return 0; done
  return 1
}

if need "${1:-}" "$root/js-engine/prebuilt/ARCH/libwcjs.so"; then bash "$root/scripts/build-js-engine.sh"; fi
if need "${1:-}" "$root/rar/prebuilt/ARCH/libwcrar.so"; then bash "$root/scripts/build-rar.sh"; fi
# The server is also built again when its sources or version are not the ones its programs were built from.
server_changed() {
  [[ "$(cat "$root/app/src/main/assets/terminal-server/.sources" 2>/dev/null)" != "$(bash "$root/scripts/terminal-server-stamp.sh")" ]]
}
if need "${1:-}" "$root/app/src/main/assets/terminal-server/ARCH/wcterm" || server_changed; then bash "$root/scripts/build-terminal-server.sh"; fi
if need "${1:-}" "$root/app/src/main/assets/proot/ARCH/libandroid-shmem.so"; then bash "$root/scripts/build-proot.sh"; fi
