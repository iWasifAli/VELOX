#!/bin/sh
# The Vercel Rust builder invokes this script before packaging src/main.rs.
set -eu
cd "$(dirname "$0")"
export PATH="$HOME/.cargo/bin:$PATH"
case "${VELOX_EXPECTED_MODE:?Missing deployment mode}:${VELOX_MAINTENANCE:-}" in
  maintenance:1|connected:0|connected:) ;;
  *) echo "API deployment mode mismatch" >&2; exit 1 ;;
esac
cargo run --quiet --release --locked --bin main -- check-hosting
echo 'VELOX API preflight passed'
