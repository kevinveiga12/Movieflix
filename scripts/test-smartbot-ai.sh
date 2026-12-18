#!/usr/bin/env bash
# Testes JVM da lógica pura do Smart Bot AI Instagram (sem Android SDK).
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SRC="$ROOT/smartbot-ai/android/app/src/main/java/run/velixir/smartbotai/engine"
TEST="$ROOT/scripts/smartbot-ai-tests/SmartVisionTest.kt"
OUT="${TMPDIR:-/tmp}/smartbot-ai-tests"
KOTLINC="${KOTLINC:-kotlinc}"
if ! command -v "$KOTLINC" >/dev/null 2>&1; then
  if [ -x /opt/kotlinc/kotlinc/bin/kotlinc ]; then KOTLINC=/opt/kotlinc/kotlinc/bin/kotlinc
  else echo "kotlinc não encontrado." >&2; exit 2; fi
fi
rm -rf "$OUT" && mkdir -p "$OUT"
"$KOTLINC" "$SRC/SmartVision.kt" "$SRC/SmartReply.kt" "$TEST" -include-runtime -d "$OUT/tests.jar" 2>&1 | grep -v '^warning:' || true
[ -f "$OUT/tests.jar" ] || { echo "FALHOU: compilação não gerou jar." >&2; exit 1; }
java -jar "$OUT/tests.jar"
