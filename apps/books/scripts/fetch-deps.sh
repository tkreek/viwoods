#!/usr/bin/env bash
# Fetch build dependencies into deps/ (ignored):
#   foliate-js (MIT; the EPUB engine) at a pinned commit
#   esbuild (MIT; lowers the page's JavaScript for older WebViews) at a pinned version
set -euo pipefail
REPO=$(cd "$(dirname "$0")/.." && pwd -P)
COMMIT=78914aef4466eb960965702401634c2cb348e9b1
ESBUILD=0.24.2
D=$REPO/deps/foliate-js
if [[ ! -d $D/.git ]]; then
  git clone -q https://github.com/johnfactotum/foliate-js.git "$D"
fi
git -C "$D" fetch -q origin "$COMMIT" 2>/dev/null || true
git -C "$D" -c advice.detachedHead=false checkout -q "$COMMIT"

E=$REPO/deps/esbuild
if [[ $("$E/node_modules/.bin/esbuild" --version 2>/dev/null) != "$ESBUILD" ]]; then
  mkdir -p "$E"
  npm install --silent --no-save --no-package-lock --prefix "$E" "esbuild@$ESBUILD"
fi
