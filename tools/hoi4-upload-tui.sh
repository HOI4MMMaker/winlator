#!/usr/bin/env bash
# Live terminal dashboard for tools/hoi4-upload.sh.
#
# Usage:
#   tools/hoi4-upload-tui.sh            # live view, refresh every 2 s
#   tools/hoi4-upload-tui.sh --once     # one snapshot and exit
#   tools/hoi4-upload-tui.sh --once HOI4MMMaker/HOI5MMMakit v1.20.1
#
# Read-only: it never touches the upload or the release.
set -uo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
REPO=HOI4MMMaker/HOI5MMMakit
TAG=v1.20.1
ONCE=0

for arg in "$@"; do
  case "$arg" in
    --once|-1) ONCE=1 ;;
    -h|--help)
      sed -n '2,10p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
      exit 0
      ;;
    *)
      if [ "$REPO" = "HOI4MMMaker/HOI5MMMakit" ]; then REPO=$arg
      elif [ "$TAG" = "v1.20.1" ]; then TAG=$arg
      fi
      ;;
  esac
done

VERSION=${TAG#v}
GAME_DIR="$ROOT/dist/$VERSION"
MODS_DIR="$ROOT/dist/mods"
APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
INTERVAL=${INTERVAL:-2}

CACHE_DIR=/tmp/opencode
mkdir -p "$CACHE_DIR" 2>/dev/null || CACHE_DIR=${TMPDIR:-/tmp}
CACHE="$CACHE_DIR/hoi4-upload-${TAG//\//_}.tsv"

FILES=()
for f in "$GAME_DIR"/game.tar.zst.part*; do [ -e "$f" ] && FILES+=("$f"); done
for f in "$MODS_DIR"/*.tar.zst; do [ -e "$f" ] && FILES+=("$f"); done
[ -f "$APK" ] && FILES+=("$APK")
[ -f "$GAME_DIR/apk.json" ] && FILES+=("$GAME_DIR/apk.json")
[ -f "$GAME_DIR/manifest.json" ] && FILES+=("$GAME_DIR/manifest.json")
[ -f "$MODS_DIR/mods.json" ] && FILES+=("$MODS_DIR/mods.json")

if [ ${#FILES[@]} -eq 0 ]; then
  echo "Нет файлов для загрузки в $GAME_DIR и $MODS_DIR" >&2
  exit 1
fi

TOKEN=$(gh auth token 2>/dev/null || true)

declare -A ASSET=()

load_assets() {
  ASSET=()
  [ -f "$CACHE" ] || return 0
  local n s
  while IFS=$'\t' read -r n s; do
    [ -n "$n" ] && [ -n "$s" ] && ASSET["$n"]=$s
  done < "$CACHE"
}

fetch_assets() {
  [ -n "${TOKEN:-}" ] || return 1
  command -v jq >/dev/null 2>&1 || return 1
  local tmp="$CACHE.$$.tmp" json
  json=$(timeout 8 curl -fsS -H "Authorization: token $TOKEN" \
    "https://api.github.com/repos/$REPO/releases/tags/$TAG" 2>/dev/null) || return 1
  printf '%s' "$json" \
    | jq -r '.assets[]? | select(.state == "uploaded") | "\(.name)\t\(.size)"' \
    > "$tmp" 2>/dev/null || { rm -f "$tmp"; return 1; }
  mv -f "$tmp" "$CACHE"
}

find_gh_pid() {
  local p fd t
  for p in $(pgrep -f "release upload $TAG" 2>/dev/null); do
    [ "$p" = "$$" ] && continue
    for fd in /proc/$p/fd/*; do
      [ -e "$fd" ] || continue
      t=$(readlink "$fd" 2>/dev/null) || continue
      case "$t" in
        "$ROOT"/dist/*) echo "$p"; return 0 ;;
      esac
    done
  done
  return 1
}

current_file() {
  local p=$1 a
  while IFS= read -r a; do
    case "$a" in
      "$ROOT"/dist/*) [ -f "$a" ] && { echo "$a"; return 0; } ;;
    esac
  done < <(tr '\0' '\n' < "/proc/$p/cmdline" 2>/dev/null)
  return 1
}

file_pos() {
  local p=$1 want=$2 fd t n pos
  for fd in /proc/$p/fd/*; do
    [ -e "$fd" ] || continue
    t=$(readlink "$fd" 2>/dev/null) || continue
    [ "$t" = "$want" ] || continue
    n=${fd##*/}
    pos=$(awk '/^pos:/{print $2; exit}' "/proc/$p/fdinfo/$n" 2>/dev/null)
    [ -n "${pos:-}" ] && { echo "$pos"; return 0; }
  done
  echo 0
}

human() {
  awk -v b="${1:-0}" 'BEGIN{
    split("Б КБ МБ ГБ ТБ",u," ");
    i=1; while (b>=1024 && i<5) { b/=1024; i++ }
    if (i==1) printf "%d %s", b, u[i];
    else printf "%.1f %s", b, u[i];
  }'
}

fmt_eta() {
  local s=${1:-0}
  if [ "$s" -lt 60 ]; then echo "$s с"
  elif [ "$s" -lt 3600 ]; then echo "$((s/60)) мин"
  else echo "$((s/3600)) ч $((s%3600/60)) мин"
  fi
}

make_bar() {
  local pct=$1 w=$2 fill out=""
  fill=$((pct * w / 100))
  [ "$fill" -gt "$w" ] && fill=$w
  [ "$fill" -lt 0 ] && fill=0
  [ "$fill" -gt 0 ] && out+=$(printf '█%.0s' $(seq 1 "$fill"))
  [ "$w" -gt "$fill" ] && out+=$(printf '░%.0s' $(seq 1 $((w - fill))))
  printf '%s' "$out"
}

# Colors only on a real terminal.
if [ -t 1 ] && [ -z "${NO_COLOR:-}" ]; then
  C_RESET=$'\033[0m'; C_BOLD=$'\033[1m'; C_DIM=$'\033[2m'
  C_GREEN=$'\033[32m'; C_YELLOW=$'\033[33m'; C_RED=$'\033[31m'; C_CYAN=$'\033[36m'
else
  C_RESET=; C_BOLD=; C_DIM=; C_GREEN=; C_YELLOW=; C_RED=; C_CYAN=
fi

last_fetch=0
last_file=""
last_pos=0
last_time=0
speed=0
retry=0

render() {
  local now pid cur pos size pct total uploaded cur_pct cur_size
  local width barw name s a status icon color line pct2
  now=$(date +%s)

  if [ $((now - last_fetch)) -ge 12 ] || [ ! -f "$CACHE" ]; then
    if fetch_assets; then last_fetch=$now; fi
  fi
  load_assets

  pid=$(find_gh_pid | head -1) || pid=""
  cur=""; pos=0
  if [ -n "$pid" ]; then
    cur=$(current_file "$pid") || cur=""
    [ -n "$cur" ] && pos=$(file_pos "$pid" "$cur")
  fi

  if [ -n "$cur" ]; then
    size=$(stat -c%s "$cur" 2>/dev/null || echo 0)
    [ "$pos" -gt "$size" ] && pos=$size
    # One-shot mode has no previous sample: measure speed over 2 seconds.
    if [ "$ONCE" -eq 1 ] && [ "$speed" -eq 0 ]; then
      local p2 t2
      sleep 2
      p2=$(file_pos "$pid" "$cur"); t2=$(date +%s)
      if [ "$p2" -ge "$pos" ] && [ "$t2" -gt "$now" ]; then
        speed=$(( (p2 - pos) / (t2 - now) ))
        pos=$p2
        [ "$pos" -gt "$size" ] && pos=$size
      fi
    fi
    if [ "$cur" = "$last_file" ] && [ "$now" -gt "$last_time" ]; then
      if [ "$pos" -ge "$last_pos" ]; then
        local inst=$(( (pos - last_pos) / (now - last_time) ))
        [ "$inst" -gt 0 ] && speed=$(( (speed * 3 + inst) / 4 ))
      else
        retry=1; speed=0
      fi
    fi
    last_file=$cur; last_pos=$pos; last_time=$now
  else
    last_file=""; last_pos=0; last_time=$now
    speed=0
  fi

  total=0
  for f in "${FILES[@]}"; do total=$((total + $(stat -c%s "$f"))); done

  uploaded=0
  for f in "${FILES[@]}"; do
    name=$(basename "$f"); s=$(stat -c%s "$f"); a=${ASSET[$name]:-}
    [ -n "$a" ] && [ "$a" -eq "$s" ] && uploaded=$((uploaded + s))
  done
  if [ -n "$cur" ] && [ "${ASSET[$(basename "$cur")]:-}" != "$(stat -c%s "$cur")" ]; then
    uploaded=$((uploaded + pos))
  fi
  [ "$uploaded" -gt "$total" ] && uploaded=$total

  pct=0; [ "$total" -gt 0 ] && pct=$((uploaded * 100 / total))

  width=${COLUMNS:-0}
  [ "$width" -lt 60 ] 2>/dev/null && width=$(tput cols 2>/dev/null || echo 72)
  [ -z "$width" ] && width=72
  [ "$width" -lt 60 ] && width=60
  [ "$width" -gt 110 ] && width=110
  barw=$((width - 34))
  [ "$barw" -lt 20 ] && barw=20
  [ "$barw" -gt 40 ] && barw=40

  printf '%s%s HOI5MMMakit · загрузка релиза %s%s\n' "$C_BOLD" "$C_CYAN" "$TAG" "$C_RESET"
  printf '%s github.com/%s/releases/tag/%s%s\n' "$C_DIM" "$REPO" "$TAG" "$C_RESET"
  printf '%s\n' "$(printf '─%.0s' $(seq 1 "$width"))"

  printf ' Общий прогресс  %s%s%s  %3d%%  %s / %s\n' \
    "$C_GREEN" "$(make_bar "$pct" "$barw")" "$C_RESET" \
    "$pct" "$(human "$uploaded")" "$(human "$total")"

  if [ -n "$cur" ]; then
    size=$(stat -c%s "$cur" 2>/dev/null || echo 0)
    cur_pct=0; [ "$size" -gt 0 ] && cur_pct=$((pos * 100 / size))
    local eta="—" eta_txt="—"
    [ "$speed" -gt 0 ] && [ "$size" -gt "$pos" ] && { eta=$(fmt_eta $(( (size - pos) / speed ))); eta_txt="~$eta"; }
    printf ' Текущий файл    %s  %d%%  %s / %s  %s/с  %s\n' \
      "$(basename "$cur")" "$cur_pct" "$(human "$pos")" "$(human "$size")" \
      "$(human "$speed")" "$eta_txt"
    if [ "$speed" -gt 0 ] && [ "$total" -gt "$uploaded" ]; then
      printf ' Осталось        ~%s при текущей скорости\n' \
        "$(fmt_eta $(( (total - uploaded) / speed )))"
    fi
    if [ "$retry" -eq 1 ]; then
      printf ' %sПовторная отправка — скорость сброшена%s\n' "$C_YELLOW" "$C_RESET"
      retry=0
    fi
  elif [ "$pct" -ge 100 ]; then
    printf ' %sВсе файлы загружены%s\n' "$C_GREEN" "$C_RESET"
  else
    printf ' %sЗагрузчик не запущен — ждём старта%s\n' "$C_YELLOW" "$C_RESET"
  fi

  printf '%s\n' "$(printf '─%.0s' $(seq 1 "$width"))"
  printf ' %-33s %9s  %s\n' "Файл" "Размер" "Статус"

  for f in "${FILES[@]}"; do
    name=$(basename "$f"); s=$(stat -c%s "$f"); a=${ASSET[$name]:-}
    line=$(printf '%-33.33s %9s  ' "$name" "$(human "$s")")
    if [ -n "$a" ] && [ "$a" -eq "$s" ]; then
      printf '%s%s%s✓ загружен%s\n' "$line" "$C_GREEN" "" "$C_RESET"
    elif [ "$f" = "$cur" ]; then
      pct2=0; [ "$s" -gt 0 ] && pct2=$((pos * 100 / s))
      printf '%s%s↑ %d%% · %s/с%s\n' "$line" "$C_YELLOW" "$pct2" "$(human "$speed")" "$C_RESET"
    elif [ -n "$a" ]; then
      printf '%s%s… на GitHub %s (не совпадает размер)%s\n' "$line" "$C_YELLOW" "$(human "$a")" "$C_RESET"
    else
      printf '%s… в очереди%s\n' "$line" "$C_RESET"
    fi
  done

  printf '%s\n' "$(printf '─%.0s' $(seq 1 "$width"))"
  printf ' На GitHub: %d из %d файлов · обновлено %s · Ctrl-C — выход\n' \
    "${#ASSET[@]}" "${#FILES[@]}" "$(date +%H:%M:%S)"
  if [ -n "$pid" ]; then
    printf ' Загрузчик: работает (pid %s)\n' "$pid"
  else
    printf ' Загрузчик: %sне найден%s\n' "$C_DIM" "$C_RESET"
  fi
}

if [ "$ONCE" -eq 1 ]; then
  render
  exit 0
fi

cleanup() {
  tput cnorm 2>/dev/null || true
  printf '\n'
}
trap cleanup EXIT INT TERM
tput civis 2>/dev/null || true

while true; do
  printf '\033[H\033[2J'
  render
  sleep "$INTERVAL"
done
