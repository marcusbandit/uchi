#!/usr/bin/env bash
# Build the release APK and publish it as a GitHub release, which every installed Uchi then offers.
# Usage: scripts/release.sh ["what is new"]
# Signed with this machine's debug key, so it refuses when the last release had another one:
# Android would not install it over that.
set -euo pipefail
cd "$(dirname "$0")/.."
SDK="${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}"
tools="$(printf '%s\n' "$SDK"/build-tools/* | sort -V | tail -1)"
version="$(sed -n 's/.*versionName = "\(.*\)"/\1/p' app/build.gradle.kts)"
tag="v$version"

[ -z "$(git status --porcelain)" ] || { echo "release.sh: commit first, the release is made from main." >&2; exit 1; }
git fetch -q origin main
[ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ] || { echo "release.sh: not at origin/main." >&2; exit 1; }
if gh release view "$tag" >/dev/null 2>&1; then echo "release.sh: $tag exists. Bump versionName and versionCode." >&2; exit 1; fi

scripts/build.sh :app:assembleRelease
mkdir -p dist
apk="dist/uchi-$version.apk"
cp app/build/outputs/apk/release/app-release.apk "$apk"

signer() { "$tools/apksigner" verify --print-certs "$1" | sed -n 's/.*certificate SHA-256 digest: //p' | head -1; }
code() { "$tools/aapt2" dump badging "$1" | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" | head -1; }
last="$(gh release list -L 1 --json tagName --jq '.[0].tagName // ""')"
if [ -n "$last" ]; then
  old="$(mktemp -d)"
  trap 'rm -rf "$old"' EXIT
  gh release download "$last" -p '*.apk' -D "$old"
  before="$(printf '%s\n' "$old"/*.apk | head -1)"
  [ "$(signer "$before")" = "$(signer "$apk")" ] || { echo "release.sh: signed with another key than $last. Build it where that one was built." >&2; exit 1; }
  [ "$(code "$apk")" -gt "$(code "$before")" ] || { echo "release.sh: versionCode has to go up from $(code "$before")." >&2; exit 1; }
fi

if [ $# -gt 0 ]; then gh release create "$tag" "$apk" --title "Uchi $version" --notes "$1"
else gh release create "$tag" "$apk" --title "Uchi $version" --generate-notes; fi
