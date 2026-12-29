#!/usr/bin/env bash
# Keeps VERSION_CODE in step with VERSION, and the F-Droid recipe on the newest released tag.
# The "Sync versions" workflow runs it; run it in the repository's root with the tags fetched.
set -euo pipefail

# 1.2.3 is 1020300, 0.0.16 is 1600.
code_of() {
  local major minor patch
  IFS=. read -r major minor patch <<< "$1"
  echo "$((10#$major * 1000000 + 10#$minor * 10000 + 10#$patch * 100))"
}

code_of "$(tr -d '[:space:]' < VERSION)" > VERSION_CODE

recipe=fdroid/com.whatcode.yml
named="$(sed -nE 's/^CurrentVersion: *//p' "$recipe")"
tag="$(git tag -l 'v*' | grep -E '^v[0-9]+\.[0-9]+\.[0-9]+$' | sort -V | tail -n 1)"
released="${tag#v}"
# The recipe may name the version about to be released; never move it back to an older one.
if [[ -n "$tag" && "$(printf '%s\n%s\n' "$named" "$released" | sort -V | tail -n 1)" == "$released" ]]; then
  code="$(code_of "$released")"
  sed -i -E \
    -e "s/^(  - versionName: ).*/\1$released/" \
    -e "s/^(    versionCode: ).*/\1$code/" \
    -e "s/^(    commit: ).*/\1$tag/" \
    -e "s/^(CurrentVersion: ).*/\1$released/" \
    -e "s/^(CurrentVersionCode: ).*/\1$code/" \
    "$recipe"
fi
