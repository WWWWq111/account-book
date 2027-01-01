#!/usr/bin/env bash
# 正式发布入口（Git Bash / Linux / macOS）；完整流程与回滚说明见 scripts/release.py。
set -euo pipefail
SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
if command -v python3 >/dev/null 2>&1; then
  exec python3 "$SCRIPT_DIR/release.py" "$@"
else
  exec python "$SCRIPT_DIR/release.py" "$@"
fi
