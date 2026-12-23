#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
cargo test --release
cargo build --release
echo "Готовый бинарник: target/release/realism-lite"
