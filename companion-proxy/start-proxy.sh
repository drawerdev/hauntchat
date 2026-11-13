#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

if command -v python3 >/dev/null 2>&1; then
  PYTHON_BIN="python3"
elif command -v python >/dev/null 2>&1; then
  PYTHON_BIN="python"
else
  echo "[ERROR] Python 3 was not found. Please install Python 3." >&2
  exit 1
fi

export PYTHONUTF8=1
exec "$PYTHON_BIN" "$SCRIPT_DIR/proxy.py" "$@"
