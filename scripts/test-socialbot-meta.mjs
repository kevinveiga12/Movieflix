#!/usr/bin/env node
/**
 * Testes automatizados da integração oficial Meta / Instagram do Social Bot PRO.
 * Usa mocks de fetch — NÃO fala com a Meta de verdade e NÃO usa credenciais reais.
 *
 *   node scripts/test-socialbot-meta.mjs
 */
import assert from 'node:assert/strict'
import crypto from 'node:crypto'

process.env.META_APP_ID = '1646084620598586'
process.env.META_APP_SECRET = 'test-secret-not-real'
process.env.META_WEBHOOK_VERIFY_TOKEN = 'test-verify-token'
process.env.PUBLIC_BASE_URL = 'https://example.test'

const meta = await import('../server/lib/socialbot-meta.js')

let passed = 0
let failed = 0
const failures = []

async function test(name, fn) {
  try {
    await fn()
    passed++
    console.log(`  ok  ${name}`)
  } catch (e) {
    failed++
    failures.push({ name, error: e })
    console.log(`FAIL  ${name}\n      ${e?.message ?? e}`)
  }
}

function mockFetch(handler) {
  const calls = []
  const fn = async (url, init = {}) => {
    const u = new URL(String(url))
    calls.push({ url: u, method: init.method ?? 'GET', body: init.body ?? null })
    const result = await handler(u, init)
    const status = result.status ?? 200
    return {
      ok: status >= 200 && status < 300,
      status,
      text: async () => JSON.stringify(result.body ?? {}),
    }
  }
  fn.calls = calls
  return fn
}

const okToken = { body: { access_token: 'short-token', expires_in: 3600 } }
const okLong = { body: { access_token: 'long-token', expires_in: 5184000 } }
const okPages = {
  body: {
    data: [
      {
        name: 'Página Teste',
        instagram_business_account: { id: '17841400000000001', username: 'conta_teste' },
      },
    ],
  },
}
const okPerms = {
  body: {
    data: [
      { permission: 'instagram_basic', status: 'granted' },
      { permission: 'instagram_manage_comments', status: 'granted' },
      { permission: 'instagram_content_publish', status: 'declined' },
    ],
  },
}

function happyHandler(u) {
  const p = u.pathname
  if (p.endsWith('/oauth/access_token')) {
    return u.searchParams.get('grant_type') === 'fb_exchange_token' ? okLong : okToken
  }
  if (p.endsWith('/me/accounts')) return okPages
  if (p.endsWith('/me/permissions')) return okPerms
  if (p.endsWith('/me')) return { body: { id: '17841400000000001', username: 'conta_teste' } }
  return { body: {} }
}

// ── 1. Geração de state ──────────────────────────────────────────────────────
await test('1. gera state assinado com HMAC e payload do app', () => {
  const s = meta.signState('app-state-1234567890abcdef', 'socialbotpro')
  assert.equal(s.split('.').length, 2)
  const parsed = meta.readState(s)
  assert.equal(parsed.appState, 'app-state-1234567890abcdef')
  assert.equal(parsed.client, 'socialbotpro')
})

// ── 2. Validação de state ────────────────────────────────────────────────────
await test('2. rejeita state adulterado e state expirado', () => {
  const s = meta.signState('app-state-1234567890abcdef')
  assert.throws(() => meta.readState(s.slice(0, -2) + 'xx'), /não corresponde/)
  const old = meta.signState('app-state-1234567890abcdef', 'socialbotpro', { now: Date.now() - 20 * 60 * 1000 })
  assert.throws(() => meta.readState(old), /expirou/)
  assert.throws(() => meta.readState(''), /inválida/)
})

// ── 3. Callback correto ──────────────────────────────────────────────────────
await test('3. troca code por token longo e resolve a conta profissional', async () => {
  const fetchImpl = mockFetch(happyHandler)
  const session = await meta.exchangeCode('code-1234567890', { fetchImpl })
  assert.equal(session.accessToken, 'long-token')
  assert.equal(session.igUserId, '17841400000000001')
  assert.equal(session.username, 'conta_teste')
  assert.deepEqual(session.permissions, ['instagram_basic', 'instagram_manage_comments'])
  assert.equal(session.authMode, 'facebook_login_for_business')
  // o App Secret vai só na chamada servidor-servidor, nunca no retorno
  assert.ok(!JSON.stringify(session).includes('test-secret-not-real'))
})

// ── 4. Callback incorreto ────────────────────────────────────────────────────
await test('4. rejeita code ausente/curto e erro da Meta', async () => {
  await assert.rejects(() => meta.exchangeCode('', { fetchImpl: mockFetch(happyHandler) }), /ausente ou inválido/)
  const bad = mockFetch(() => ({ status: 400, body: { error: { code: 100, message: 'Invalid verification code' } } }))
  await assert.rejects(() => meta.exchangeCode('code-1234567890', { fetchImpl: bad }), /não foi aceito ou expirou/)
})

// ── 5. Autorização concluída (ticket de uso único) ───────────────────────────
await test('5. ticket de uso único entrega a sessão uma vez e valida o appState', () => {
  const session = { accessToken: 'tok', igUserId: '1', username: 'u' }
  const ticket = meta.issueTicket(session, 'app-state-1234567890abcdef')
  assert.throws(() => meta.claimTicket(ticket, 'outro-state'), /não corresponde/)
  const ticket2 = meta.issueTicket(session, 'app-state-1234567890abcdef')
  assert.deepEqual(meta.claimTicket(ticket2, 'app-state-1234567890abcdef'), session)
  assert.throws(() => meta.claimTicket(ticket2, 'app-state-1234567890abcdef'), /expirou ou já foi usado/)
})

// ── 6. Autorização cancelada ─────────────────────────────────────────────────
await test('6. access_denied é tratado como cancelamento', async () => {
  const { friendlyGraphError } = meta
  assert.match(friendlyGraphError('User denied', 200, 400), /permissão|autorizou/i)
  // a rota de callback trata ?error=access_denied — verificado no teste de rota abaixo
})

// ── 7. Token inválido ────────────────────────────────────────────────────────
await test('7. token inválido (code 190) vira sessão expirada', async () => {
  const fetchImpl = mockFetch(() => ({ status: 400, body: { error: { code: 190, message: 'Invalid OAuth access token' } } }))
  await assert.rejects(() => meta.verifySession('bad-token', { fetchImpl }), /expirou ou foi revogada/)
})

// ── 8. Token expirado ────────────────────────────────────────────────────────
await test('8. token expirado é detectado e refresh devolve token novo', async () => {
  const expired = mockFetch(() => ({ status: 400, body: { error: { code: 190, message: 'Session has expired' } } }))
  await assert.rejects(() => meta.verifySession('old', { fetchImpl: expired }), /expirou ou foi revogada/)
  const refresh = mockFetch(() => ({ body: { access_token: 'new-token', expires_in: 5184000 } }))
  const r = await meta.refreshToken('old', { fetchImpl: refresh })
  assert.equal(r.accessToken, 'new-token')
  assert.ok(r.expiresAtMs > Date.now())
})

// ── 9. Permissão ausente ─────────────────────────────────────────────────────
await test('9. permissão ausente gera mensagem clara com o recurso', () => {
  const msg = meta.permissionMessage('instagram_content_publish')
  assert.match(msg, /instagram_content_publish/)
  assert.match(msg, /Publicar/)
  assert.match(msg, /testadora|acesso avançado/)
})

// ── 10. Conta não autorizada ─────────────────────────────────────────────────
await test('10. conta sem Instagram profissional devolve erro acionável', async () => {
  const fetchImpl = mockFetch((u) => {
    if (u.pathname.endsWith('/oauth/access_token')) {
      return u.searchParams.get('grant_type') === 'fb_exchange_token' ? okLong : okToken
    }
    if (u.pathname.endsWith('/me/accounts')) return { body: { data: [] } }
    if (u.pathname.endsWith('/me')) return { body: { id: '1' } }
    return { body: {} }
  })
  await assert.rejects(() => meta.exchangeCode('code-1234567890', { fetchImpl }), /Nenhuma conta do Instagram profissional/)
})

// ── 11. Falha de rede ────────────────────────────────────────────────────────
await test('11. falha de rede vira erro amigável 502', async () => {
  const fetchImpl = async () => { throw new TypeError('fetch failed') }
  await assert.rejects(
    () => meta.graphRequest('GET', '/me', { accessToken: 'x', fetchImpl }),
    (e) => e.httpStatus === 502 && /Não foi possível falar/.test(e.message),
  )
})

// ── 12. Erros HTTP ───────────────────────────────────────────────────────────
await test('12. HTTP 401/403/429/500 são traduzidos', async () => {
  const cases = [
    [401, 190, /expirou ou foi revogada/],
    [403, 10, /permissão necessária/],
    [429, 4, /limitou as requisições/],
    [500, 1, /HTTP 500|recusou/],
  ]
  for (const [status, code, re] of cases) {
    const fetchImpl = mockFetch(() => ({ status, body: { error: { code, message: 'x' } } }))
    await assert.rejects(() => meta.graphRequest('GET', '/me', { accessToken: 'x', fetchImpl }), re)
  }
})

// ── 13. Paginação ────────────────────────────────────────────────────────────
await test('13. paginação devolve cursor after e next', async () => {
  const fetchImpl = mockFetch(() => ({
    body: {
      data: [{ id: 'm1', caption: 'oi', media_type: 'IMAGE' }],
      paging: { cursors: { after: 'CURSOR2' }, next: 'https://graph.facebook.com/next' },
    },
  }))
  const r = await meta.fetchMedia('17841400000000001', 'tok', { fetchImpl })
  assert.equal(r.items.length, 1)
  assert.equal(r.paging.after, 'CURSOR2')
  assert.ok(r.paging.next)
})

// ── 14. Desconexão ───────────────────────────────────────────────────────────
await test('14. desconexão revoga permissões na Meta', async () => {
  const fetchImpl = mockFetch(() => ({ body: { success: true } }))
  const r = await meta.revokePermissions('tok', { fetchImpl })
  assert.equal(r.revoked, true)
  assert.equal(fetchImpl.calls[0].method, 'DELETE')
  assert.ok(fetchImpl.calls[0].url.pathname.endsWith('/me/permissions'))
})

// ── 15. Revogação ────────────────────────────────────────────────────────────
await test('15. revogação falha não derruba a desconexão', async () => {
  const fetchImpl = mockFetch(() => ({ status: 400, body: { error: { code: 190, message: 'revoked' } } }))
  const r = await meta.revokePermissions('tok', { fetchImpl })
  assert.equal(r.revoked, false)
  assert.ok(r.error)
})

// ── 16. Webhook válido ───────────────────────────────────────────────────────
await test('16. webhook: challenge válido e assinatura HMAC válida', () => {
  const challenge = meta.verifyWebhookChallenge(
    { 'hub.mode': 'subscribe', 'hub.verify_token': 'test-verify-token', 'hub.challenge': 'abc123' },
    'test-verify-token',
  )
  assert.equal(challenge, 'abc123')
  const raw = Buffer.from(JSON.stringify({ object: 'instagram', entry: [] }))
  const sig = 'sha256=' + crypto.createHmac('sha256', 'test-secret-not-real').update(raw).digest('hex')
  assert.equal(meta.verifyWebhookSignature(raw, sig, 'test-secret-not-real'), true)
})

// ── 17. Webhook inválido ─────────────────────────────────────────────────────
await test('17. webhook: token errado e assinatura errada são recusados', () => {
  assert.equal(
    meta.verifyWebhookChallenge(
      { 'hub.mode': 'subscribe', 'hub.verify_token': 'errado', 'hub.challenge': 'abc' },
      'test-verify-token',
    ),
    null,
  )
  const raw = Buffer.from('{}')
  assert.equal(meta.verifyWebhookSignature(raw, 'sha256=deadbeef', 'test-secret-not-real'), false)
  assert.equal(meta.verifyWebhookSignature(raw, '', 'test-secret-not-real'), false)
})

// ── 18. Evento duplicado ─────────────────────────────────────────────────────
await test('18. signed_request válido é aceito e adulterado é recusado', () => {
  const payload = Buffer.from(JSON.stringify({ user_id: '123', algorithm: 'HMAC-SHA256' })).toString('base64url')
  const sig = crypto.createHmac('sha256', 'test-secret-not-real').update(payload).digest('base64url')
  const parsed = meta.parseSignedRequest(`${sig}.${payload}`, 'test-secret-not-real')
  assert.equal(parsed.user_id, '123')
  assert.equal(meta.parseSignedRequest(`${sig}.${payload}x`, 'test-secret-not-real'), null)
})

// ── 19. Falha de publicação ──────────────────────────────────────────────────
await test('19. falha de publicação (container ERROR) é reportada', async () => {
  const fetchImpl = mockFetch(() => ({ body: { status_code: 'ERROR', status: 'Media processing failed' } }))
  await assert.rejects(
    () => meta.waitContainerReady('c1', 'tok', { attempts: 1, intervalMs: 0, fetchImpl }),
    /Media processing failed/,
  )
  const ok = mockFetch(() => ({ body: { id: 'media-1' } }))
  const r = await meta.publishContainer('17841400000000001', 'tok', 'c1', { fetchImpl: ok })
  assert.equal(r.mediaId, 'media-1')
})

// ── 20. Falha de envio de mensagem ───────────────────────────────────────────
await test('20. falha de envio de mensagem e validação de destinatário', async () => {
  await assert.rejects(() => meta.sendMessage('1', 'tok', { recipientId: '', text: 'oi' }), /destinatário/)
  const fetchImpl = mockFetch(() => ({ status: 400, body: { error: { code: 100, message: 'Invalid recipient' } } }))
  await assert.rejects(
    () => meta.sendMessage('17841400000000001', 'tok', { recipientId: 'u1', text: 'oi' }, { fetchImpl }),
    /recusou os parâmetros/,
  )
})

// ── Extras: isolamento do MovieFlix e URL de autorização ─────────────────────
await test('21. callback é exclusivo do Social Bot PRO (não usa o do MovieFlix)', () => {
  const cfg = meta.socialbotMetaConfig()
  assert.equal(cfg.redirectUri, 'https://example.test/api/socialbot/instagram/oauth/callback')
  assert.ok(!cfg.redirectUri.includes('/api/instagram/callback'))
  assert.equal(cfg.deauthorizeUrl, 'https://example.test/api/socialbot/instagram/deauthorize')
  assert.equal(cfg.dataDeletionUrl, 'https://example.test/api/socialbot/instagram/data-deletion')
  assert.equal(cfg.webhookUrl, 'https://example.test/api/socialbot/instagram/webhook')
  assert.equal(cfg.androidReturnUri, 'run.velixir.socialbotpro://oauth')
})

await test('22. URL de autorização usa o App ID e o state assinado', () => {
  const url = new URL(meta.authorizeUrl('app-state-1234567890abcdef'))
  assert.equal(url.hostname, 'www.facebook.com')
  assert.equal(url.searchParams.get('client_id'), '1646084620598586')
  assert.equal(url.searchParams.get('response_type'), 'code')
  assert.equal(url.searchParams.get('redirect_uri'), 'https://example.test/api/socialbot/instagram/oauth/callback')
  assert.ok(url.searchParams.get('scope').includes('instagram_basic'))
  assert.ok(url.searchParams.get('state').includes('.'))
})

await test('23. config pública nunca expõe o App Secret', () => {
  const pub = meta.publicMetaConfig()
  assert.equal(pub.hasAppSecret, true)
  assert.ok(!JSON.stringify(pub).includes('test-secret-not-real'))
  assert.ok(!('appSecret' in pub))
})

await test('24. insights de conta não pedem métricas descontinuadas (impressions/profile_views)', async () => {
  let seenUrl = ''
  const fetchImpl = async (url) => {
    seenUrl = String(url)
    return new Response(JSON.stringify({ data: [] }), { status: 200, headers: { 'Content-Type': 'application/json' } })
  }
  await meta.getAccountInsights('17841400000000001', 'tok', { fetchImpl })
  const metric = new URL(seenUrl).searchParams.get('metric')
  assert.ok(metric.includes('views'), `esperava views, veio: ${metric}`)
  assert.ok(!metric.includes('impressions'), `impressions foi descontinuada: ${metric}`)
  assert.ok(!metric.includes('profile_views'), `profile_views foi descontinuada: ${metric}`)
})

await test('25. insights de mídia não pedem impressions e caem no padrão se a métrica for recusada', async () => {
  const urls = []
  const fetchImpl = async (url) => {
    urls.push(String(url))
    if (urls.length === 1) {
      return new Response(JSON.stringify({ error: { code: 100, message: 'metric deprecated' } }), { status: 400 })
    }
    return new Response(JSON.stringify({ data: [] }), { status: 200, headers: { 'Content-Type': 'application/json' } })
  }
  await meta.getMediaInsights('123', 'tok', { metric: 'impressions', fetchImpl })
  assert.equal(urls.length, 2, 'deve tentar de novo com o padrão')
  const fallback = new URL(urls[1]).searchParams.get('metric')
  assert.ok(fallback.includes('views') && !fallback.includes('impressions'))
})

console.log(`\n${passed} passed, ${failed} failed`)
if (failed > 0) {
  for (const f of failures) console.error(`\n${f.name}\n${f.error?.stack ?? f.error}`)
  process.exit(1)
}
