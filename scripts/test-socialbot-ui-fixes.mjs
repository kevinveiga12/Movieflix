/**
 * ── TESTE DAS CORREÇÕES DE UI/ESTADO DO SOCIAL BOT PRO ──────────────────────
 *
 * O sandbox não tem Android SDK, então este teste valida estaticamente o código
 * Kotlin que foi corrigido (mesmo padrão de `test-socialbot-download-access.mjs`):
 *
 *   1. mensagem de feedback é marcada por tela (não vaza "Modelo salvo." para
 *      Seguidores/Dashboard);
 *   2. Dashboard não repete o estado ("Status: PARADO · Parado");
 *   3. BotService não grava "SUCESSO" demonstrativo no histórico sem automação.
 *
 * Uso: node scripts/test-socialbot-ui-fixes.mjs
 */
import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const ROOT = path.join(__dirname, '..')
const SRC = path.join(ROOT, 'socialbot-pro/android/app/src/main/java/run/velixir/socialbotpro')

const vm = fs.readFileSync(path.join(SRC, 'AppViewModel.kt'), 'utf8')
const screens = fs.readFileSync(path.join(SRC, 'ui/Screens.kt'), 'utf8')
const service = fs.readFileSync(path.join(SRC, 'service/BotService.kt'), 'utf8')

let pass = 0
let fail = 0
function check(name, fn) {
  try {
    fn()
    console.log(`  OK    ${name}`)
    pass++
  } catch (e) {
    console.log(`  FALHA ${name} — ${e.message}`)
    fail++
  }
}

console.log('\n=== Correções de UI/estado do Social Bot PRO ===\n')

check('ViewModel expõe messageTag e setMessage por tela', () => {
  assert.match(vm, /val messageTag: StateFlow<String\?>/)
  assert.match(vm, /private fun setMessage\(tag: String, text: String\)/)
})

check('"Modelo salvo." é marcado com a tag "messages"', () => {
  assert.match(vm, /setMessage\("messages", "Modelo salvo\."\)/)
  assert.doesNotMatch(vm, /_message\.value = "Modelo salvo\."/)
})

check('importação de seguidores usa a tag "followers"', () => {
  assert.match(vm, /setMessage\(\s*"followers",/)
})

check('Dashboard só mostra mensagem com tag "dashboard"', () => {
  assert.match(screens, /message != null && messageTag == "dashboard"/)
})

check('Seguidores só mostra mensagem com tag "followers"', () => {
  assert.match(screens, /message != null && messageTag == "followers"/)
})

check('Dashboard não repete o estado quando status == rótulo', () => {
  assert.match(screens, /detail\.equals\(stateLabel, ignoreCase = true\)/)
  assert.doesNotMatch(screens, /"Status: \$\{if \(paused\) "PAUSADO" else if \(running\) "EXECUTANDO" else "PARADO"\} · \$status"/)
})

check('BotService não grava SUCESSO demonstrativo no histórico', () => {
  assert.doesNotMatch(service, /result = "SUCESSO"/)
  assert.match(service, /Nenhuma automação ativa/)
})

console.log(`\n${pass} passaram, ${fail} falharam\n`)
process.exit(fail === 0 ? 0 : 1)
