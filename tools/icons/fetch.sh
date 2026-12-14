#!/usr/bin/env bash
# Adds Material Symbols (Outlined, Apache-2.0) as vector drawables to core/ui: ic_<name>.xml.
# Usage: tools/icons/fetch.sh inbox mail star ...   (names from https://fonts.google.com/icons)
# The theme-attribute tint is stripped; Compose tints icons itself.
set -euo pipefail
out="$(cd "$(dirname "$0")/../.." && pwd)/core/ui/src/main/res/drawable"
mkdir -p "$out"
base="https://raw.githubusercontent.com/google/material-design-icons/master/symbols/android"
for name in "$@"; do
  file="$out/ic_${name}.xml"
  [ -f "$file" ] && continue
  if curl -sSfL "$base/$name/materialsymbolsoutlined/${name}_24px.xml" -o "$file.tmp"; then
    # Drop only the attribute: the line may also close the <vector> tag ("...tint=\"x\">").
    sed -E 's/[[:space:]]*android:tint="[^"]*"//' "$file.tmp" > "$file"
    rm -f "$file.tmp"
    python3 -I -c 'import sys, xml.dom.minidom as m; m.parse(sys.argv[1])' "$file" || { echo "invalid XML: $file" >&2; rm -f "$file"; exit 1; }
    echo "added ic_${name}"
  else
    rm -f "$file.tmp"
    echo "not found: $name" >&2
    exit 1
  fi
done
