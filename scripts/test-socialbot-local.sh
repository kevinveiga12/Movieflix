#!/usr/bin/env bash
# ─────────────────────────────────────────────────────────────────────────────
# Testes headless da lógica PURA do modo INSTAGRAM LOCAL do Social Bot PRO.
#
# Compila local/LocalLogic.kt com kotlinc e roda os testes em JVM. Não precisa
# de Android SDK, emulador nem aparelho.
#
#   bash scripts/test-socialbot-local.sh
#
# Sai com código 1 se algum teste falhar — é o que o CI usa.
# ─────────────────────────────────────────────────────────────────────────────
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SRC="$ROOT/socialbot-pro/android/app/src/main/java/run/velixir/socialbotpro/local/LocalLogic.kt"
SRC2="$ROOT/socialbot-pro/android/app/src/main/java/run/velixir/socialbotpro/local/LocalInsights.kt"
SRC3="$ROOT/socialbot-pro/android/app/src/main/java/run/velixir/socialbotpro/local/AutomationEngine.kt"
SRC4="$ROOT/socialbot-pro/android/app/src/main/java/run/velixir/socialbotpro/v3/V3Models.kt"
TEST="$ROOT/scripts/socialbot-local-tests/LocalLogicTest.kt"
TEST2="$ROOT/scripts/socialbot-local-tests/V3ModelsTest.kt"
SRC5="$ROOT/socialbot-pro/android/app/src/main/java/run/velixir/socialbotpro/v3/InstagramUrlPolicy.kt"
TEST3="$ROOT/scripts/socialbot-local-tests/InstagramUrlPolicyTest.kt"
OUT="${TMPDIR:-/tmp}/movieflix-socialbot-local-tests"

KOTLINC="${KOTLINC:-kotlinc}"
if ! command -v "$KOTLINC" >/dev/null 2>&1; then
  if [ -x /opt/kotlinc/kotlinc/bin/kotlinc ]; then
    KOTLINC=/opt/kotlinc/kotlinc/bin/kotlinc
  else
    echo "kotlinc não encontrado. Instale o compilador Kotlin ou defina KOTLINC=." >&2
    exit 2
  fi
fi

echo "kotlinc: $($KOTLINC -version 2>&1 | head -1)"
rm -rf "$OUT" && mkdir -p "$OUT"

echo "Compilando…"
"$KOTLINC" "$SRC" "$SRC2" "$SRC3" "$TEST" -include-runtime -d "$OUT/tests.jar" 2>&1 | grep -v '^warning:' || true
"$KOTLINC" "$SRC4" "$TEST2" -include-runtime -d "$OUT/v3tests.jar" 2>&1 | grep -v '^warning:' || true
"$KOTLINC" "$SRC5" "$TEST3" -include-runtime -d "$OUT/urltests.jar" 2>&1 | grep -v '^warning:' || true

if [ ! -f "$OUT/tests.jar" ]; then
  echo "FALHOU: a compilação não gerou o jar." >&2
  exit 1
fi

echo "Executando…"
java -jar "$OUT/tests.jar"
echo "== Social Bot PRO 3.0 =="
java -jar "$OUT/v3tests.jar"
echo "== Social Bot PRO 3.0.1 — URL policy =="
java -jar "$OUT/urltests.jar"
