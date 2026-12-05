#!/usr/bin/env bash
# ── TESTE DA FILA DE PUBLICAÇÃO (JVM, sem Android) ───────────────────────────
#
# Compila `PublishQueue.kt` + `Models.kt` com kotlinc e roda as asserções.
# Nenhum Android, nenhuma rede: a regra da fila é Kotlin puro de propósito.
#
# Se `KOTLINC` não estiver definido, procura no PATH.
set -euo pipefail

KOTLINC="${KOTLINC:-kotlinc}"
if ! command -v "$KOTLINC" >/dev/null 2>&1; then
  echo "kotlinc não encontrado. Defina KOTLINC=/caminho/para/kotlinc" >&2
  exit 1
fi

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$ROOT/instagram-publisher/android/app/src/main/java/run/velixir/igpublisher"
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT

echo "Compilando a fila…"
"$KOTLINC" \
  "$SRC/data/Models.kt" \
  "$SRC/publish/PublishQueue.kt" \
  "$ROOT/scripts/test-instagram-queue.kt" \
  -include-runtime -d "$OUT/queue-test.jar" 2>&1 | grep -v "^warning:" || true

echo "Executando…"
java -jar "$OUT/queue-test.jar"
