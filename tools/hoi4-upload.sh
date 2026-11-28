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
ATTEMPTS=6

log() { printf '[%s] %s\n' "$(date +%H:%M:%S)" "$*"; }
die() { log "ERROR: $*"; exit 1; }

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

declare -A HAVE=()
while read -r name size; do
  [ -n "$name" ] && HAVE["$name"]=$size
done < <(gh release view "$TAG" --repo "$REPO" --json assets \
           --jq '.assets[] | "\(.name) \(.size)"' 2>/dev/null)

upload_one() {
  local file=$1 name size attempt
  [ -f "$file" ] || return 0
  name=$(basename "$file")
  size=$(stat -c%s "$file")
  if [ "${HAVE[$name]:-}" = "$size" ]; then
    log "skip $name (already uploaded, $size bytes)"
    return 0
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
