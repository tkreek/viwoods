#!/usr/bin/env bash
# Compatibility entry point; Ink Home now has its own app directory.
set -euo pipefail
READER=$(cd "$(dirname "$0")/.." && pwd -P)
exec "$READER/../home/scripts/build.sh" "$@"
