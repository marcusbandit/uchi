#!/usr/bin/env bash
# The short loop: build with a warm daemon, install over the running copy, open it.
# Usage: scripts/quick.sh
set -euo pipefail
cd "$(dirname "$0")/.."
UCHI_DAEMON=1 scripts/build.sh -q :app:assembleDebug
exec scripts/run.sh --no-build
