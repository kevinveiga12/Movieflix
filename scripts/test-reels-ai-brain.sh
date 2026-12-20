#!/usr/bin/env bash
# Teste do cerebro e da fila do Reels IA (JVM, sem Android).
set -euo pipefail

KOTLINC="${KOTLINC:-kotlinc}"
if ! command -v "$KOTLINC" >/dev/null 2>&1; then
  echo "kotlinc nao encontrado. Defina KOTLINC=/caminho/para/kotlinc" >&2
  exit 1
fi

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$ROOT/reels-ai/android/app/src/main/java/run/velixir/reelsai"
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT

echo "Compilando o cerebro e a fila..."
"$KOTLINC" \
  "$SRC/data/Models.kt" \
  "$SRC/brain/ScreenBrain.kt" \
  "$SRC/brain/AiBrain.kt" \
  "$ROOT/scripts/test-reels-ai-brain.kt" \
  -include-runtime -d "$OUT/brain-test.jar" 2>&1 | grep -v "^warning:" || true

echo "Executando..."
java -jar "$OUT/brain-test.jar"
