#!/usr/bin/env bash
# Pull the warm Mesa/DXVK shader caches from the phone into the asset tree
# that Hoi4Installer.ensureShaderCache() seeds on fresh installs:
#   app/src/main/assets/hoi4/shadercache/mesa/   <- .cache/mesa_shader_cache
#   app/src/main/assets/hoi4/shadercache/dxvk/   <- .cache/*.dxvk-cache
#
# Run after a session that actually played (menu + map at least), so the
# caches hold the HOI4 shaders. Device caches are never overwritten by the
# bundle at runtime; this only refreshes the shipped snapshot.
set -euo pipefail

PKG=com.winlator.cmod
REPO=$(cd "$(dirname "$0")/.." && pwd)
OUT=$REPO/app/src/main/assets/hoi4/shadercache
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

HOME_DIR=$(adb shell "run-as $PKG sh -c 'ls -d files/imagefs/home/xuser-* 2>/dev/null | head -1'" | tr -d '\r')
[ -n "$HOME_DIR" ] || { echo "no container home found on device" >&2; exit 1; }
echo "container home: $HOME_DIR"

adb exec-out run-as "$PKG" sh -c "cd '$HOME_DIR/.cache' && tar cf - mesa_shader_cache *.dxvk-cache 2>/dev/null" > "$TMP/cache.tar"
mkdir -p "$OUT/mesa" "$OUT/dxvk"
tar -xf "$TMP/cache.tar" -C "$TMP"
cp -r "$TMP/mesa_shader_cache/." "$OUT/mesa/" 2>/dev/null || true
cp "$TMP"/*.dxvk-cache "$OUT/dxvk/" 2>/dev/null || true

echo "mesa files: $(find "$OUT/mesa" -type f | wc -l), dxvk files: $(find "$OUT/dxvk" -type f | wc -l)"
du -sh "$OUT"
