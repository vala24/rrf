#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
base=android/app/src/main/java/io/realism/lite
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$tmp" "$base/Crypto.java" "$base/Navigation.java" "$base/VaultEntry.java" android/crypto-test/CryptoTest.java
java -cp "$tmp" io.realism.lite.CryptoTest "${1:-$tmp/test-vault.rlv}"
