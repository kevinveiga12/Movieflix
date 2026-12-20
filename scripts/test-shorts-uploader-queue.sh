#!/usr/bin/env bash
# Teste da fila de publicacao do MovieFlix Shorts Auto (JVM, sem Android).
set -euo pipefail

KOTLINC="${KOTLINC:-kotlinc}"
if ! command -v "$KOTLINC" >/dev/null 2>&1; then
  echo "kotlinc nao encontrado. Defina KOTLINC=/caminho/para/kotlinc" >&2
  exit 1
fi

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$ROOT/shorts-uploader/android/app/src/main/java/run/velixir/shortsuploader"
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT

echo "Compilando a fila..."
"$KOTLINC" \
  "$SRC/data/Models.kt" \
  "$SRC/publish/PublishQueue.kt" \
  "$ROOT/scripts/test-shorts-uploader-queue.kt" \
  -include-runtime -d "$OUT/queue-test.jar" 2>&1 | grep -v "^warning:" || true

echo "Executando..."
java -jar "$OUT/queue-test.jar"
