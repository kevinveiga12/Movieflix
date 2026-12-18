/**
 * ── TESTE DO FLUXO DE CONEXÃO DO INSTAGRAM (Social Bot PRO 3.1.1) ────────────
 *
 * Valida estaticamente o fluxo Kotlin do app Android (o sandbox não tem Android
 * SDK, então o teste lê o código-fonte, como `test-socialbot-ui-fixes.mjs`):
 *
 *   1. após o login próprio, a conta é reconsultada no backend;
 *   2. `ensureInstagramConnected()` apenas atualiza o estado — NÃO abre o OAuth
 *      sozinho (o Instagram Local não usa OAuth da Meta);
 *   3. o botão "Conectar Instagram" abre o fluxo EXCLUSIVO do Social Bot PRO
 *      (`/api/socialbot/instagram/oauth/authorize?state=…`);
 *   4. o state é gerado e salvo antes de abrir o navegador;
 *   5. o retorno OAuth (deep link) valida o state antes de trocar o ticket;
 *   6. o retorno troca o ticket, salva a conta e atualiza o painel;
 *   7. erro/cancelamento do OAuth vira mensagem com "Tentar novamente";
 *   8. a senha do MovieFlix nunca é enviada ao Instagram.
 *
 * Isto é um teste automatizado de código-fonte. NÃO é um teste real contra a
 * Meta: a autorização de verdade só pode ser validada no aparelho.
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
const metaApi = fs.readFileSync(path.join(SRC, 'data/SocialBotMetaApi.kt'), 'utf8')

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

console.log('\n=== Fluxo de conexão do Instagram (Social Bot PRO 3.1.1) ===\n')

check('login próprio reconsulta a conta no backend', () => {
  const loginBlock = vm.slice(vm.indexOf('fun login('), vm.indexOf('fun logout('))
  assert.match(loginBlock, /refreshAccount\(\)/)
})

check('ensureInstagramConnected apenas atualiza o estado (não abre OAuth sozinho)', () => {
  const fn = vm.slice(vm.indexOf('fun ensureInstagramConnected()'), vm.indexOf('fun reportOAuthError('))
  assert.match(fn, /refreshAccount\(\)/)
  assert.doesNotMatch(fn, /startInstagramOAuth\(\)/)
})

check('OAuth usa a rota exclusiva do Social Bot PRO', () => {
  assert.match(metaApi, /\/api\/socialbot\/instagram\/oauth\/authorize\?state=\$state/)
  assert.doesNotMatch(metaApi, /\/api\/instagram\/authorize/)
})

check('state do OAuth é gerado e salvo antes de abrir o navegador', () => {
  const fn = vm.slice(vm.indexOf('fun startInstagramOAuth()'), vm.indexOf('// ── Automações remotas'))
  assert.match(fn, /newOAuthState\(\)/)
  assert.match(fn, /savePendingOAuthState\(ctx, state\)/)
  assert.match(fn, /SocialBotMetaApi\.authorizeUrl\(state\)/)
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
  assert.match(fn, /SocialBotMetaApi\.connectAccount/)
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

check('logout limpa o estado do OAuth e permite novo login', () => {
  const fn = vm.slice(vm.indexOf('fun logout()'), vm.indexOf('// ── Importação de seguidores'))
  assert.match(fn, /autoConnectTried = false/)
  assert.match(fn, /_oauthError\.value = null/)
})

console.log(`\n${pass} passaram, ${fail} falharam\n`)
process.exit(fail === 0 ? 0 : 1)
