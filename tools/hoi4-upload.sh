#!/usr/bin/env bash
# Upload HOI4 game parts and mods to a GitHub release.
#
# Usage:
#   tools/hoi4-upload.sh [owner/repo] [tag]
#
# Defaults: HOI4MMMaker/HOI5MMMakit, v1.20.1.
# The script is resumable: assets already present with the same size are
# skipped, failed uploads are retried with backoff. Small index files
# (manifest.json, mods.json) are uploaded last so the app never sees a
# manifest that points at missing parts.
set -uo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
REPO=${1:-HOI4MMMaker/HOI5MMMakit}
TAG=${2:-v1.20.1}
VERSION=${TAG#v}
GAME_DIR="$ROOT/dist/$VERSION"
MODS_DIR="$ROOT/dist/mods"
APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
APK_META="$GAME_DIR/apk.json"
ATTEMPTS=6

log() { printf '[%s] %s\n' "$(date +%H:%M:%S)" "$*"; }
die() { log "ERROR: $*"; exit 1; }

# Metadata read by the launcher's self-update check.
write_apk_meta() {
  [ -f "$APK" ] || return 0
  local aapt version_code version_name size sha url
  aapt=$(ls "$HOME/Android/Sdk/build-tools/"*/aapt 2>/dev/null | sort -V | tail -1)
  [ -n "$aapt" ] || die "aapt not found; cannot build apk.json"
  read -r version_code version_name < <("$aapt" dump badging "$APK" 2>/dev/null \
      | sed -n "s/^package:.*versionCode='\([0-9]*\)'.*versionName='\([^']*\)'.*/\1 \2/p" | head -1)
  [ -n "${version_code:-}" ] && [ -n "${version_name:-}" ] \
      || die "cannot read versionCode/versionName from $APK"
  size=$(stat -c%s "$APK")
  sha=$(sha256sum "$APK" | cut -d' ' -f1)
  url="https://github.com/$REPO/releases/download/$TAG/app-debug.apk"
  mkdir -p "$GAME_DIR"
  printf '{\n  "versionCode": %s,\n  "versionName": "%s",\n  "size": %s,\n  "sha256": "%s",\n  "url": "%s"\n}\n' \
      "$version_code" "$version_name" "$size" "$sha" "$url" > "$APK_META"
  log "apk.json: versionCode=$version_code versionName=$version_name size=$size"
}

command -v gh >/dev/null || die "gh is not installed"
gh auth status >/dev/null 2>&1 || die "gh is not logged in"

log "repo=$REPO tag=$TAG"

if ! gh repo view "$REPO" >/dev/null 2>&1; then
  log "repository not found, trying to create it"
  if ! gh repo create "$REPO" --public \
      --description "HOI4 1.20.1 game data and Russian mods for the Winlator launcher"; then
    die "cannot create $REPO. Create it in the browser: https://github.com/new?name=HOI5MMMakit&visibility=public (owner HOI4MMMaker), then rerun."
  fi
fi

if ! gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1; then
  log "creating release $TAG"
  gh release create "$TAG" --repo "$REPO" --latest \
    --title "HOI4 $VERSION" \
    --notes "HOI4 $VERSION game data, launcher APK and Russian mods." \
    || die "cannot create release $TAG"
fi

write_apk_meta

declare -A HAVE=()
declare -A HAVE_DIGEST=()
while read -r name size digest; do
  [ -n "$name" ] || continue
  HAVE["$name"]=$size
  HAVE_DIGEST["$name"]=$digest
done < <(gh api "repos/$REPO/releases/tags/$TAG" \
           --jq '.assets[] | "\(.name) \(.size) \(.digest // "-")"' 2>/dev/null)

upload_one() {
  local file=$1 name size sha attempt
  [ -f "$file" ] || return 0
  name=$(basename "$file")
  size=$(stat -c%s "$file")
  sha=$(sha256sum "$file" | cut -d' ' -f1)
  if [ "${HAVE[$name]:-}" = "$size" ]; then
    # GitHub reports "sha256:<hex>" for newer assets.  Compare the digest when
    # it is available so a rebuilt file with the same size is still uploaded.
    if [ "${HAVE_DIGEST[$name]:--}" = "-" ] \
        || [ "${HAVE_DIGEST[$name]}" = "sha256:$sha" ]; then
      log "skip $name (already uploaded, $size bytes)"
      return 0
    fi
    log "$name has the same size but a different digest, re-uploading"
  fi
  for attempt in $(seq 1 "$ATTEMPTS"); do
    log "upload $name ($size bytes), attempt $attempt/$ATTEMPTS"
    if timeout 7200 gh release upload "$TAG" "$file" --repo "$REPO" --clobber; then
      log "ok $name"
      return 0
    fi
    sleep $((attempt * 30))
  done
  log "FAILED $name after $ATTEMPTS attempts"
  return 1
}

failed=0
# Parts and mod archives first.
for f in "$GAME_DIR"/game.tar.zst.part*; do
  [ -e "$f" ] || continue
  upload_one "$f" || failed=1
done
for f in "$MODS_DIR"/*.tar.zst; do
  [ -e "$f" ] || continue
  upload_one "$f" || failed=1
done
[ -f "$APK" ] && { upload_one "$APK" || failed=1; }
[ -f "$APK_META" ] && { upload_one "$APK_META" || failed=1; }

# Index files last.
[ -f "$GAME_DIR/manifest.json" ] && { upload_one "$GAME_DIR/manifest.json" || failed=1; }
[ -f "$MODS_DIR/mods.json" ] && { upload_one "$MODS_DIR/mods.json" || failed=1; }

if [ "$failed" -ne 0 ]; then
  log "some assets failed; rerun the script to resume"
  exit 1
fi

log "verifying asset sizes"
gh release view "$TAG" --repo "$REPO" --json assets \
  --jq '.assets[] | "\(.size)\t\(.name)"' | sort -n

log "done"
