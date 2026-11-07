#!/usr/bin/env bash
# Fetch third-party code at pinned versions into deps/ (not committed).
# vw_ink_sdk_unofficial has no license file, so it is fetched, never vendored.
set -euo pipefail
REPO=$(cd "$(dirname "$0")/.." && pwd -P)
INK_URL=https://github.com/jdkruzr/vw_ink_sdk_unofficial
INK_REV=f6060bde8e3cd6f090e1df760733ecd5a843f5cc
mkdir -p "$REPO/deps"
if [[ ! -d $REPO/deps/vw-ink-sdk/.git ]]; then
  git clone -q "$INK_URL" "$REPO/deps/vw-ink-sdk"
fi
git -C "$REPO/deps/vw-ink-sdk" fetch -q origin
git -C "$REPO/deps/vw-ink-sdk" checkout -q "$INK_REV"
echo "vw-ink-sdk at $(git -C "$REPO/deps/vw-ink-sdk" rev-parse --short HEAD)"
