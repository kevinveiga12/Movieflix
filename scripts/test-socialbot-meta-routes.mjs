#!/usr/bin/env node
/**
 * Testes de rota da integração Meta do Social Bot PRO (Express em memória).
 * Usa fetch mockado — não fala com a Meta e não usa credenciais reais.
 *
 *   node scripts/test-socialbot-meta-routes.mjs
 */
import assert from 'node:assert/strict'
import http from 'node:http'

let express
try {
  express = (await import('express')).default
} catch {
  console.log('express não instalado neste ambiente — testes de rota pulados (rode `npm ci` para executá-los).')
  process.exit(0)
}

process.env.META_APP_ID = '1646084620598586'
process.env.META_APP_SECRET = 'test-secret-not-real'
process.env.META_WEBHOOK_VERIFY_TOKEN = 'test-verify-token'
process.env.PUBLIC_BASE_URL = 'https://example.test'
process.env.SOCIALBOT_DATA_DIR = `/tmp/socialbot-meta-test-${process.pid}`
process.env.MOVIEFLIX_DATA_DIR = `/tmp/socialbot-meta-test-${process.pid}`

const { socialbotMetaRouter } = await import('../server/routes/socialbot-meta.js')

const app = express()
app.use(express.json({ verify: (req, _res, buf) => { req.rawBody = buf } }))
app.use('/api/socialbot', socialbotMetaRouter)

const realFetch = globalThis.fetch
const server = http.createServer(app)
await new Promise((r) => server.listen(0, '127.0.0.1', r))
const base = `http://127.0.0.1:${server.address().port}`

let passed = 0
let failed = 0
async function test(name, fn) {
  try {
    await fn()
    passed++
    console.log(`  ok  ${name}`)
  } catch (e) {
    failed++
    console.log(`FAIL  ${name}\n      ${e?.message ?? e}`)
  }
}

async function get(path) {
  const res = await realFetch(base + path, { redirect: 'manual' })
  return { status: res.status, text: await res.text(), headers: res.headers }
}
async function post(path, body) {
  const res = await realFetch(base + path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body ?? {}),
  })
  const text = await res.text()
  let json = {}
  try { json = JSON.parse(text) } catch {}
  return { status: res.status, text, json }
}

await test('config pública responde sem segredo', async () => {
  const r = await get('/api/socialbot/instagram/config')
  assert.equal(r.status, 200)
  const j = JSON.parse(r.text)
  assert.equal(j.appId, '1646084620598586')
  assert.equal(j.redirectUri, 'https://example.test/api/socialbot/instagram/oauth/callback')
  assert.ok(!r.text.includes('test-secret-not-real'))
})

await test('authorize redireciona ao diálogo oficial com state assinado', async () => {
  const r = await get('/api/socialbot/instagram/oauth/authorize?state=app-state-1234567890abcdef')
  assert.equal(r.status, 302)
  const loc = new URL(r.headers.get('location'))
  assert.equal(loc.hostname, 'www.facebook.com')
  assert.equal(loc.searchParams.get('client_id'), '1646084620598586')
  assert.equal(loc.searchParams.get('redirect_uri'), 'https://example.test/api/socialbot/instagram/oauth/callback')
  assert.ok(loc.searchParams.get('state').includes('.'))
})

await test('authorize sem state é recusado', async () => {
  const r = await get('/api/socialbot/instagram/oauth/authorize')
  assert.equal(r.status, 400)
})

await test('callback com access_denied mostra cancelamento', async () => {
  const r = await get('/api/socialbot/instagram/oauth/callback?error=access_denied')
  assert.equal(r.status, 400)
  assert.match(r.text, /cancelada/i)
})

await test('callback com state inválido é recusado', async () => {
  const r = await get('/api/socialbot/instagram/oauth/callback?code=abc12345678&state=forged.state')
  assert.equal(r.status, 400)
  assert.match(r.text, /não corresponde|inválida/i)
})

await test('callback válido devolve deep link com ticket de uso único', async () => {
  const { signState } = await import('../server/lib/socialbot-meta.js')
  const state = signState('app-state-1234567890abcdef')
  globalThis.fetch = async (url) => {
    const u = new URL(String(url))
    let body = {}
    if (u.pathname.endsWith('/oauth/access_token')) {
      body = u.searchParams.get('grant_type') === 'fb_exchange_token'
        ? { access_token: 'long-token', expires_in: 5184000 }
        : { access_token: 'short-token', expires_in: 3600 }
    } else if (u.pathname.endsWith('/me/accounts')) {
      body = { data: [{ name: 'P', instagram_business_account: { id: '17841400000000001', username: 'conta_teste' } }] }
    } else if (u.pathname.endsWith('/me/permissions')) {
      body = { data: [{ permission: 'instagram_basic', status: 'granted' }] }
    }
    return { ok: true, status: 200, text: async () => JSON.stringify(body) }
  }
  try {
    const r = await get(`/api/socialbot/instagram/oauth/callback?code=code-1234567890&state=${encodeURIComponent(state)}`)
    assert.equal(r.status, 200)
    assert.match(r.text, /run\.velixir\.socialbotpro:\/\/oauth\?ticket=/)
    assert.ok(!r.text.includes('long-token'))
    const m = r.text.match(/ticket=([A-Za-z0-9_-]+)/)
    assert.ok(m)
    const ticket = m[1]
    const claim = await post('/api/socialbot/instagram/oauth/claim', { ticket, state: 'app-state-1234567890abcdef' })
    assert.equal(claim.status, 200, JSON.stringify(claim.json))
    assert.equal(claim.json.accessToken, 'long-token', JSON.stringify(claim.json))
    const again = await post('/api/socialbot/instagram/oauth/claim', { ticket, state: 'app-state-1234567890abcdef' })
    assert.equal(again.status, 400)
  } finally {
    globalThis.fetch = realFetch
  }
})

await test('webhook challenge válido responde o challenge', async () => {
  const r = await get('/api/socialbot/instagram/webhook?hub.mode=subscribe&hub.verify_token=test-verify-token&hub.challenge=xyz')
  assert.equal(r.status, 200)
  assert.equal(r.text, 'xyz')
})

await test('webhook challenge com token errado é 403', async () => {
  const r = await get('/api/socialbot/instagram/webhook?hub.mode=subscribe&hub.verify_token=errado&hub.challenge=xyz')
  assert.equal(r.status, 403)
})

await test('webhook POST sem assinatura é 401', async () => {
  const r = await post('/api/socialbot/instagram/webhook', { object: 'instagram', entry: [] })
  assert.equal(r.status, 401)
})

await test('rotas /meta exigem sessão do Social Bot', async () => {
  const r = await get('/api/socialbot/meta/account')
  assert.equal(r.status, 401)
})

await test('desautorização com signed_request inválido é 400', async () => {
  const r = await post('/api/socialbot/instagram/deauthorize', { signed_request: 'bad.sig' })
  assert.equal(r.status, 400)
})

await test('versão da Graph API é suportada (não v21 expirada)', async () => {
  const r = await get('/api/socialbot/instagram/config')
  const j = JSON.parse(r.text)
  assert.notEqual(j.graphVersion, 'v21.0')
  assert.match(j.graphVersion, /^v\d+\.\d+$/)
})

await test('escopo de insights é solicitado e tem descrição', async () => {
  const r = await get('/api/socialbot/instagram/config')
  const j = JSON.parse(r.text)
  assert.ok(j.scopes.includes('instagram_manage_insights'))
  const meta = await import('../server/lib/socialbot-meta.js')
  assert.ok(meta.PERMISSION_FEATURES.instagram_manage_insights)
})

await test('conta conectada pertence ao usuário que conectou (isolamento)', async () => {
  const store = await import('../server/lib/socialbot-store.js')
  await store.setUserPassword('alice', 'senha-alice-123', 'admin')
  await store.setUserPassword('bob', 'senha-bob-1234', 'admin')
  const sa = await store.createSession('alice')
  const sb = await store.createSession('bob')
  const auth = (t) => ({ Authorization: `Bearer ${t}`, 'Content-Type': 'application/json' })
  const connect = await realFetch(base + '/api/socialbot/meta/account/connect', {
    method: 'POST',
    headers: auth(sa.token),
    body: JSON.stringify({ accessToken: 'tok-alice', igUserId: '111', username: 'alice_ig' }),
  })
  assert.equal(connect.status, 200)
  const aliceAcc = await realFetch(base + '/api/socialbot/meta/account', { headers: auth(sa.token) })
  const aliceJson = await aliceAcc.json()
  assert.equal(aliceJson.account.username, 'alice_ig')
  const bobAcc = await realFetch(base + '/api/socialbot/meta/account', { headers: auth(sb.token) })
  const bobJson = await bobAcc.json()
  assert.equal(bobJson.account, null, 'bob não pode ver a conta de alice')
  // bob desconectando não pode apagar a conta de alice
  await realFetch(base + '/api/socialbot/meta/account/disconnect', { method: 'POST', headers: auth(sb.token) })
  const aliceAgain = await realFetch(base + '/api/socialbot/meta/account', { headers: auth(sa.token) })
  const againJson = await aliceAgain.json()
  assert.equal(againJson.account.username, 'alice_ig')
})

server.close()
console.log(`\n${passed} passed, ${failed} failed`)
if (failed > 0) process.exit(1)
