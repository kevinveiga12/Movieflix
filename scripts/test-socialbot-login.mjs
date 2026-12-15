/**
 * ── TESTE DO LOGIN DO MOVIEFLIX SOCIAL BOT PRO ─────────────────────────────
 *
 * Sobe o router REAL de `/api/socialbot` num servidor Express e exercita:
 *
 *   1. login com credenciais corretas → 200 + token
 *   2. /me com o token → 200 com o usuário
 *   3. senha incorreta → 401
 *   4. usuário inexistente → 401
 *   5. /me sem token → 401
 *   6. /me com token inválido → 401
 *   7. logout → 204 e o token deixa de valer
 *   8. redefinir a senha invalida as sessões antigas
 *   9. senha curta é rejeitada
 *  10. senha em texto puro nunca aparece no arquivo do store
 *
 * Uso: node scripts/test-socialbot-login.mjs
 */
import assert from 'node:assert/strict'
import express from 'express'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const ROOT = path.join(__dirname, '..')

const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'sb-login-'))
process.env.MOVIEFLIX_DATA_DIR = dir
process.env.SOCIALBOT_ADMIN_USER = 'movieflixplaybr'
process.env.SOCIALBOT_ADMIN_PASSWORD_HASH = execFileSync(
  process.execPath,
  [path.join(ROOT, 'scripts/socialbot-hash.mjs'), '--stdin'],
  { input: 'senha-de-teste-123', encoding: 'utf8' },
).trim()

const { socialbotRouter } = await import('../server/routes/socialbot.js')
const store = await import('../server/lib/socialbot-store.js')

let pass = 0
let fail = 0
async function checkAsync(name, fn) {
  try {
    await fn()
    console.log(`  OK    ${name}`)
    pass++
  } catch (e) {
    console.log(`  FALHA ${name} — ${e.message}`)
    fail++
  }
}

const app = express()
app.use(express.json())
app.use('/api/socialbot', socialbotRouter)
const server = app.listen(0)
const base = `http://127.0.0.1:${server.address().port}`

async function req(method, pathname, { token, body } = {}) {
  const headers = {}
  if (token) headers.Authorization = `Bearer ${token}`
  if (body) headers['Content-Type'] = 'application/json'
  const res = await fetch(base + pathname, {
    method,
    headers,
    body: body ? JSON.stringify(body) : undefined,
  })
  const text = await res.text()
  let json = null
  try { json = text ? JSON.parse(text) : null } catch { /* não-JSON */ }
  return { status: res.status, json, text }
}

console.log('\n=== Login do MovieFlix Social Bot PRO ===\n')

let token = null

await checkAsync('login com credenciais corretas → 200 + token', async () => {
  const r = await req('POST', '/api/socialbot/login', {
    body: { username: 'movieflixplaybr', password: 'senha-de-teste-123' },
  })
  assert.equal(r.status, 200, `esperado 200, obtido ${r.status}: ${r.text}`)
  assert.ok(r.json?.token, 'resposta sem token')
  assert.equal(r.json.user.username, 'movieflixplaybr')
  token = r.json.token
})

await checkAsync('/me com o token → 200 com o usuário', async () => {
  const r = await req('GET', '/api/socialbot/me', { token })
  assert.equal(r.status, 200)
  assert.equal(r.json.user.username, 'movieflixplaybr')
})

await checkAsync('senha incorreta → 401', async () => {
  const r = await req('POST', '/api/socialbot/login', {
    body: { username: 'movieflixplaybr', password: 'senha-errada-xyz' },
  })
  assert.equal(r.status, 401)
})

await checkAsync('usuário inexistente → 401', async () => {
  const r = await req('POST', '/api/socialbot/login', {
    body: { username: 'nao-existe', password: 'senha-de-teste-123' },
  })
  assert.equal(r.status, 401)
})

await checkAsync('/me sem token → 401', async () => {
  const r = await req('GET', '/api/socialbot/me')
  assert.equal(r.status, 401)
})

await checkAsync('/me com token inválido → 401', async () => {
  const r = await req('GET', '/api/socialbot/me', { token: 'token-invalido' })
  assert.equal(r.status, 401)
})

await checkAsync('logout → 204 e o token deixa de valer', async () => {
  const r = await req('POST', '/api/socialbot/logout', { token })
  assert.equal(r.status, 204)
  const me = await req('GET', '/api/socialbot/me', { token })
  assert.equal(me.status, 401, 'token continuou válido depois do logout')
})

await checkAsync('redefinir a senha invalida as sessões antigas', async () => {
  const login = await req('POST', '/api/socialbot/login', {
    body: { username: 'movieflixplaybr', password: 'senha-de-teste-123' },
  })
  assert.equal(login.status, 200)
  const oldToken = login.json.token

  await store.setUserPassword('movieflixplaybr', 'nova-senha-456')

  const me = await req('GET', '/api/socialbot/me', { token: oldToken })
  assert.equal(me.status, 401, 'sessão antiga continuou válida após troca de senha')

  const novo = await req('POST', '/api/socialbot/login', {
    body: { username: 'movieflixplaybr', password: 'nova-senha-456' },
  })
  assert.equal(novo.status, 200, 'login com a senha nova falhou')
})

await checkAsync('senha curta é rejeitada', async () => {
  await assert.rejects(
    () => store.setUserPassword('movieflixplaybr', 'curta'),
    /pelo menos 8/,
  )
})

await checkAsync('senha em texto puro nunca aparece no arquivo do store', async () => {
  const raw = fs.readFileSync(path.join(dir, 'socialbot.json'), 'utf8')
  assert.ok(!raw.includes('senha-de-teste-123'), 'senha antiga em texto puro no store')
  assert.ok(!raw.includes('nova-senha-456'), 'senha nova em texto puro no store')
  assert.match(raw, /scrypt\$16384\$8\$1\$/, 'hash scrypt ausente no store')
})

server.close()
fs.rmSync(dir, { recursive: true, force: true })

console.log(`\n${pass} passaram, ${fail} falharam\n`)
process.exit(fail ? 1 : 0)
