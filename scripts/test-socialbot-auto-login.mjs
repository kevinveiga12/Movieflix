/**
 * ── TESTE DO LOGIN AUTOMÁTICO DO INSTAGRAM (Social Bot PRO 1.2.3) ─────────────
 *
 * Valida estaticamente o fluxo Kotlin do app Android (o sandbox não tem Android
 * SDK, então o teste lê o código-fonte, como `test-socialbot-ui-fixes.mjs`):
 *
 *   1. após o login próprio, `ensureInstagramConnected()` é chamado;
 *   2. se já existe conta conectada, NÃO abre o OAuth de novo;
 *   3. se o token expirou, tenta renovar antes de pedir autorização;
 *   4. se não há conta, abre o OAuth oficial uma única vez por sessão;
 *   5. o retorno OAuth (deep link) troca o ticket, valida o state e salva a conta;
 *   6. erro/cancelamento do OAuth vira mensagem com "Tentar novamente";
 *   7. a senha do MovieFlix nunca é enviada ao Instagram.
 *
 * Isto é um teste automatizado de código-fonte. NÃO é um teste real contra a
 * Meta: a autorização de verdade só pode ser validada no aparelho, depois que o
 * app Meta tiver o produto Login do Facebook ativo (ver docs/socialbot-1.2.3-relatorio.md).
 *
 * Uso: node scripts/test-socialbot-auto-login.mjs
 */
import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const ROOT = path.join(__dirname, '..')
const SRC = path.join(ROOT, 'socialbot-pro/android/app/src/main/java/run/velixir/socialbotpro')

const vm = fs.readFileSync(path.join(SRC, 'AppViewModel.kt'), 'utf8')
const activity = fs.readFileSync(path.join(SRC, 'MainActivity.kt'), 'utf8')
const root = fs.readFileSync(path.join(SRC, 'ui/AppRoot.kt'), 'utf8')
const auth = fs.readFileSync(path.join(SRC, 'auth/SocialBotAuth.kt'), 'utf8')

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

console.log('\n=== Login automático do Instagram (Social Bot PRO 1.2.3) ===\n')

check('login próprio chama ensureInstagramConnected()', () => {
  const loginBlock = vm.slice(vm.indexOf('fun login('), vm.indexOf('fun logout('))
  assert.match(loginBlock, /ensureInstagramConnected\(\)/)
})

check('ensureInstagramConnected roda uma única vez por sessão', () => {
  assert.match(vm, /private var autoConnectTried = false/)
  const fn = vm.slice(vm.indexOf('fun ensureInstagramConnected()'), vm.indexOf('fun reportOAuthError('))
  assert.match(fn, /if \(autoConnectTried\) return/)
  assert.match(fn, /autoConnectTried = true/)
})

check('conta já conectada não abre o OAuth novamente', () => {
  const fn = vm.slice(vm.indexOf('fun ensureInstagramConnected()'), vm.indexOf('fun reportOAuthError('))
  // o caminho de conta existente retorna antes de startInstagramOAuth()
  const accIdx = fn.indexOf('SocialBotApi.getAccount')
  const retIdx = fn.indexOf('return@launch', accIdx)
  const oauthIdx = fn.indexOf('startInstagramOAuth()', accIdx)
  assert.ok(accIdx > -1 && retIdx > -1, 'deve consultar a conta e retornar')
  assert.ok(oauthIdx > retIdx, 'startInstagramOAuth só deve ocorrer depois do retorno')
})

check('token expirado tenta refresh antes de pedir nova autorização', () => {
  const fn = vm.slice(vm.indexOf('fun ensureInstagramConnected()'), vm.indexOf('fun reportOAuthError('))
  assert.match(fn, /tokenStatus == "expired"/)
  assert.match(fn, /SocialBotApi\.refreshToken/)
})

check('sem conta conectada inicia o OAuth oficial', () => {
  const fn = vm.slice(vm.indexOf('fun ensureInstagramConnected()'), vm.indexOf('fun reportOAuthError('))
  assert.match(fn, /startInstagramOAuth\(\)/)
})

check('OAuth usa o endpoint do servidor com client=socialbotpro', () => {
  assert.match(vm, /\/api\/instagram\/authorize\?state=\$state&client=socialbotpro/)
})

check('state do OAuth é gerado e salvo antes de abrir o navegador', () => {
  const fn = vm.slice(vm.indexOf('fun startInstagramOAuth()'), vm.indexOf('// ── Automações remotas'))
  assert.match(fn, /newOAuthState\(\)/)
  assert.match(fn, /savePendingOAuthState\(ctx, state\)/)
})

check('retorno OAuth valida o state antes de trocar o ticket', () => {
  const fn = activity.slice(activity.indexOf('private fun handleOAuthIntent'), activity.length)
  const stateIdx = fn.indexOf('consumePendingOAuthState')
  const claimIdx = fn.indexOf('claimOAuth')
  assert.ok(stateIdx > -1 && claimIdx > -1, 'deve validar state e trocar ticket')
  assert.ok(stateIdx < claimIdx, 'state deve ser validado antes do claim')
})

check('retorno OAuth salva a conta e atualiza o painel', () => {
  const fn = activity.slice(activity.indexOf('private fun handleOAuthIntent'), activity.length)
  assert.match(fn, /SocialBotApi\.connectAccount/)
  assert.match(fn, /vm\.refreshAccount\(\)/)
})

check('cancelamento/erro do OAuth mostra mensagem com Tentar novamente', () => {
  assert.match(activity, /access_denied/)
  assert.match(activity, /vm\.reportOAuthError/)
  assert.match(root, /Tentar novamente/)
  assert.match(root, /vm\.retryInstagramOAuth\(\)/)
})

check('senha do MovieFlix nunca é enviada ao Instagram', () => {
  assert.doesNotMatch(vm, /instagram\.com.*password|password.*instagram\.com/i)
  assert.doesNotMatch(activity, /password/i)
})

check('logout limpa o estado do OAuth e permite novo login automático', () => {
  const fn = vm.slice(vm.indexOf('fun logout()'), vm.indexOf('// ── Importação de seguidores'))
  assert.match(fn, /autoConnectTried = false/)
  assert.match(fn, /_oauthError\.value = null/)
})

console.log(`\n${pass} passaram, ${fail} falharam\n`)
process.exit(fail === 0 ? 0 : 1)
