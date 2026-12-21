#!/usr/bin/env bash
# Adds Material Symbols (Rounded, Apache-2.0) as vector drawables to core/ui: ic_<name>.xml.
# Usage: tools/icons/fetch.sh [-f] inbox mail star:fill ...   (names from https://fonts.google.com/icons)
#   <name>:fill  the filled variant, saved as ic_<name>_filled.xml
#   -f           replace files that already exist
# Rounded because its strokes and corners sit closest to the iOS look (ADR 0028).
# The theme-attribute tint is stripped; Compose tints icons itself.
set -euo pipefail
out="$(cd "$(dirname "$0")/../.." && pwd)/core/ui/src/main/res/drawable"
mkdir -p "$out"
base="https://raw.githubusercontent.com/google/material-design-icons/master/symbols/android"
force=0
if [ "${1:-}" = "-f" ]; then force=1; shift; fi

fetch() {
  local name="${1%%:*}" remote_suffix="" local_suffix=""
  if [ "$1" != "$name" ]; then remote_suffix="_fill1"; local_suffix="_filled"; fi
  local file="$out/ic_${name}${local_suffix}.xml"
  if [ -f "$file" ] && [ "$force" = 0 ]; then return 0; fi
  if ! curl -sSfL --retry 3 "$base/$name/materialsymbolsrounded/${name}${remote_suffix}_24px.xml" -o "$file.tmp"; then
    rm -f "$file.tmp"
    echo "not found: $1" >&2
    return 1
  fi
  # Drop only the attribute: the line may also close the <vector> tag ("...tint=\"x\">").
  sed -E 's/[[:space:]]*android:tint="[^"]*"//' "$file.tmp" > "$file.new"
  rm -f "$file.tmp"
  python3 -I -c 'import sys, xml.dom.minidom as m; m.parse(sys.argv[1])' "$file.new" || { echo "invalid XML: $1" >&2; rm -f "$file.new"; return 1; }
  mv "$file.new" "$file"
  echo "added ic_${name}${local_suffix}"
}

pids=()
for spec in "$@"; do
  fetch "$spec" &
  pids+=($!)
  if [ "${#pids[@]}" -ge 12 ]; then wait "${pids[0]}"; pids=("${pids[@]:1}"); fi
done
for pid in "${pids[@]}"; do wait "$pid"; done
