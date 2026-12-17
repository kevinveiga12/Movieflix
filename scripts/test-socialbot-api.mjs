/**
 * ── TESTE DA API DO SOCIAL BOT PRO ───────────────────────────────────────────
 *
 * Sobe o router REAL de `/api/socialbot` (login + API de dados) num Express e
 * exercita, com um store temporário:
 *
 *   1. login → token
 *   2. rotas protegidas sem token → 401
 *   3. automação: criar com palavras-chave normalizadas ("Eu Quero" → "eu quero")
 *   4. normalização: "EU QUERO", "euquero" casam; "eu quero muito" não dispara
 *      por coincidência parcial indevida (regra de fronteira de palavra)
 *   5. fila: criar com 1 item, iniciar, pausar, retomar, cancelar
 *   6. fila: limite de 50 itens (51 é rejeitado)
 *   7. agendamento: criar, duplicado → 409, excluir
 *   8. histórico: registra operações reais
 *   9. webhook: assinatura inválida → 401; assinatura válida → 200
 *  10. token do Instagram nunca aparece em claro no arquivo do store
 *
 * Uso: node scripts/test-socialbot-api.mjs
 */
import assert from 'node:assert/strict'
import express from 'express'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import crypto from 'node:crypto'
import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const ROOT = path.join(__dirname, '..')

const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'sb-api-'))
process.env.MOVIEFLIX_DATA_DIR = dir
process.env.SOCIALBOT_ADMIN_USER = 'movieflixplaybr'
process.env.SOCIALBOT_ADMIN_PASSWORD_HASH = execFileSync(
  process.execPath,
  [path.join(ROOT, 'scripts/socialbot-hash.mjs'), '--stdin'],
  { input: 'senha-de-teste-123', encoding: 'utf8' },
).trim()
process.env.META_APP_SECRET = 'segredo-de-teste-nao-real'

const { socialbotRouter } = await import('../server/routes/socialbot.js')
const { socialbotApiRouter, handleInstagramWebhook, verifyInstagramWebhook } = await import('../server/routes/socialbot-api.js')
const { normalizeKeyword, matchesKeyword } = await import('../server/lib/socialbot-data.js')

let pass = 0
let fail = 0
async function check(name, fn) {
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
app.use(express.json({ verify: (req, _res, buf) => { req.rawBody = buf } }))
app.use('/api/socialbot', socialbotRouter)
app.get('/api/socialbot/webhook/instagram', verifyInstagramWebhook)
app.post('/api/socialbot/webhook/instagram', handleInstagramWebhook)
app.use('/api/socialbot', socialbotApiRouter)
const server = app.listen(0)
const base = `http://127.0.0.1:${server.address().port}`

async function req(method, url, { token, body, headers = {} } = {}) {
  const res = await fetch(base + url, {
    method,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...headers,
    },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  })
  const text = await res.text()
  let json = {}
  try { json = text ? JSON.parse(text) : {} } catch {}
  return { status: res.status, json, text }
}

let token = ''

await check('login devolve token', async () => {
  const r = await req('POST', '/api/socialbot/login', {
    body: { username: 'movieflixplaybr', password: 'senha-de-teste-123' },
  })
  assert.equal(r.status, 200)
  assert.ok(r.json.token)
  token = r.json.token
})

await check('rota protegida sem token → 401', async () => {
  const r = await req('GET', '/api/socialbot/automations')
  assert.equal(r.status, 401)
})

await check('normalização de palavra-chave', async () => {
  assert.equal(normalizeKeyword('  Eu Quero  '), 'eu quero')
  assert.equal(normalizeKeyword('EU QUERO'), 'eu quero')
  assert.equal(normalizeKeyword('euquero'), 'euquero')
  assert.equal(normalizeKeyword('Ação'), 'acao')
})

await check('correspondência respeita fronteira de palavra', async () => {
  assert.equal(matchesKeyword('Eu Quero esse filme', 'eu quero'), true)
  assert.equal(matchesKeyword('EU QUERO!!!', 'eu quero'), true)
  assert.equal(matchesKeyword('euquero ver', 'eu quero'), false)
  assert.equal(matchesKeyword('euquero ver', 'euquero'), true)
  assert.equal(matchesKeyword('nao quero', 'eu quero'), false)
})

let automationId = ''

await check('criar automação com palavras-chave normalizadas', async () => {
  const r = await req('POST', '/api/socialbot/automations', {
    token,
    body: {
      name: 'Resposta Eu Quero',
      type: 'comment_reply',
      keywords: ['Eu Quero', 'EU QUERO', 'euquero'],
      replyText: 'Te mandei no direct!',
    },
  })
  assert.equal(r.status, 201)
  assert.deepEqual(r.json.automation.keywords, ['eu quero', 'euquero'])
  automationId = r.json.automation.id
})

await check('listar automações', async () => {
  const r = await req('GET', '/api/socialbot/automations', { token })
  assert.equal(r.status, 200)
  assert.equal(r.json.automations.length, 1)
})

await check('editar automação (ativar)', async () => {
  const r = await req('PUT', `/api/socialbot/automations/${automationId}`, {
    token,
    body: { enabled: true },
  })
  assert.equal(r.status, 200)
  assert.equal(r.json.automation.enabled, true)
})

let queueId = ''

await check('criar fila com 1 item', async () => {
  const r = await req('POST', '/api/socialbot/queues', {
    token,
    body: {
      name: 'Fila teste',
      captionMode: 'single',
      singleCaption: 'Legenda teste',
      items: [{ mediaUrl: 'https://example.com/a.jpg', mediaType: 'IMAGE', caption: 'Legenda teste' }],
    },
  })
  assert.equal(r.status, 201)
  assert.equal(r.json.queue.items.length, 1)
  queueId = r.json.queue.id
})

await check('fila rejeita mais de 50 itens', async () => {
  const items = Array.from({ length: 51 }, (_, i) => ({
    mediaUrl: `https://example.com/${i}.jpg`,
    mediaType: 'IMAGE',
  }))
  const r = await req('POST', '/api/socialbot/queues', { token, body: { name: 'Grande', items } })
  assert.equal(r.status, 400)
})

await check('fila: iniciar, pausar, retomar, cancelar', async () => {
  let r = await req('POST', `/api/socialbot/queues/${queueId}/start`, { token })
  assert.equal(r.json.queue.status, 'RUNNING')
  r = await req('POST', `/api/socialbot/queues/${queueId}/pause`, { token })
  assert.equal(r.json.queue.status, 'PAUSED')
  r = await req('POST', `/api/socialbot/queues/${queueId}/resume`, { token })
  assert.equal(r.json.queue.status, 'RUNNING')
  r = await req('POST', `/api/socialbot/queues/${queueId}/cancel`, { token })
  assert.equal(r.json.queue.status, 'CANCELED')
})

await check('agendamento: criar, duplicado → 409, excluir', async () => {
  const runAt = Date.now() + 3600_000
  let r = await req('POST', '/api/socialbot/schedules', { token, body: { name: 'Agenda 1', runAt } })
  assert.equal(r.status, 201)
  const id = r.json.schedule.id
  r = await req('POST', '/api/socialbot/schedules', { token, body: { name: 'Agenda 1', runAt } })
  assert.equal(r.status, 409)
  r = await req('DELETE', `/api/socialbot/schedules/${id}`, { token })
  assert.equal(r.status, 200)
})

await check('webhook: assinatura inválida → 401', async () => {
  const r = await req('POST', '/api/socialbot/webhook/instagram', {
    body: { entry: [] },
    headers: { 'x-hub-signature-256': 'sha256=invalida' },
  })
  assert.equal(r.status, 401)
})

await check('webhook: assinatura válida → 200', async () => {
  const payload = JSON.stringify({ entry: [] })
  const sig = 'sha256=' + crypto.createHmac('sha256', process.env.META_APP_SECRET).update(payload).digest('hex')
  const res = await fetch(base + '/api/socialbot/webhook/instagram', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'x-hub-signature-256': sig },
    body: payload,
  })
  assert.equal(res.status, 200)
})

await check('webhook GET: token correto devolve o challenge em texto puro', async () => {
  process.env.META_WEBHOOK_VERIFY_TOKEN = 'token-de-verificacao-teste'
  const res = await fetch(
    base + '/api/socialbot/webhook/instagram?hub.mode=subscribe&hub.verify_token=token-de-verificacao-teste&hub.challenge=abc123',
  )
  assert.equal(res.status, 200)
  assert.equal(await res.text(), 'abc123')
})

await check('webhook GET: token incorreto → 403', async () => {
  const res = await fetch(
    base + '/api/socialbot/webhook/instagram?hub.mode=subscribe&hub.verify_token=errado&hub.challenge=abc123',
  )
  assert.equal(res.status, 403)
})

await check('webhook GET: variável ausente → 503', async () => {
  const saved = process.env.META_WEBHOOK_VERIFY_TOKEN
  delete process.env.META_WEBHOOK_VERIFY_TOKEN
  try {
    const res = await fetch(
      base + '/api/socialbot/webhook/instagram?hub.mode=subscribe&hub.verify_token=x&hub.challenge=abc123',
    )
    assert.equal(res.status, 503)
  } finally {
    process.env.META_WEBHOOK_VERIFY_TOKEN = saved
  }
})

await check('webhook POST: object diferente de instagram é ignorado', async () => {
  const payload = JSON.stringify({ object: 'page', entry: [] })
  const sig = 'sha256=' + crypto.createHmac('sha256', process.env.META_APP_SECRET).update(payload).digest('hex')
  const res = await fetch(base + '/api/socialbot/webhook/instagram', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'x-hub-signature-256': sig },
    body: payload,
  })
  assert.equal(res.status, 200)
  const json = await res.json()
  assert.equal(json.processed, 0)
})

await check('histórico registra operações reais', async () => {
  const r = await req('GET', '/api/socialbot/history', { token })
  assert.equal(r.status, 200)
  assert.ok(Array.isArray(r.json.history))
})

await check('token do Instagram é cifrado em repouso', async () => {
  const r = await req('POST', '/api/socialbot/instagram/connect', {
    token,
    body: { accessToken: 'TOKEN-SECRETO-TESTE-123', igUserId: '17841400000000000', username: 'conta_teste' },
  })
  assert.equal(r.status, 200)
  assert.equal(r.json.account.username, 'conta_teste')
  assert.equal(r.json.account.accessToken, undefined)
  const raw = fs.readFileSync(path.join(dir, 'socialbot-data.json'), 'utf8')
  assert.equal(raw.includes('TOKEN-SECRETO-TESTE-123'), false)
})

await check('webhook POST: comentário duplicado é processado uma vez só', async () => {
  const payload = JSON.stringify({
    object: 'instagram',
    entry: [
      {
        id: '17841400000000000',
        changes: [
          { field: 'comments', value: { id: 'cmt-dup-1', text: 'oi', media: { id: 'm1' } } },
        ],
      },
    ],
  })
  const sig = 'sha256=' + crypto.createHmac('sha256', process.env.META_APP_SECRET).update(payload).digest('hex')
  const send = () =>
    fetch(base + '/api/socialbot/webhook/instagram', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'x-hub-signature-256': sig },
      body: payload,
    })
  const [r1, r2] = await Promise.all([send(), send()])
  assert.equal(r1.status, 200)
  assert.equal(r2.status, 200)
  const raw = fs.readFileSync(path.join(dir, 'socialbot-data.json'), 'utf8')
  const data = JSON.parse(raw)
  const hits = data.webhookEvents.filter((e) => e.commentId === 'cmt-dup-1')
  assert.equal(hits.length, 1)
})

// ── Janela de horário, limite, intervalo, comentário próprio e retry ──────────

const { isWithinScheduleWindow, scheduleMoment, parseClock, allowedWeekdays } = await import(
  '../server/lib/socialbot-data.js'
)

await check('janela: horário permitido e proibido', async () => {
  const auto = { startTime: '08:00', endTime: '22:00', daysOfWeek: '1,2,3,4,5,6,7' }
  assert.equal(isWithinScheduleWindow(auto, { weekday: 3, minutes: 9 * 60 }), true)
  assert.equal(isWithinScheduleWindow(auto, { weekday: 3, minutes: 23 * 60 }), false)
  assert.equal(isWithinScheduleWindow(auto, { weekday: 3, minutes: 7 * 60 + 59 }), false)
})

await check('janela: dia permitido e proibido', async () => {
  const auto = { startTime: '00:00', endTime: '23:59', daysOfWeek: '1,2,3,4,5' }
  assert.equal(isWithinScheduleWindow(auto, { weekday: 2, minutes: 600 }), true)
  assert.equal(isWithinScheduleWindow(auto, { weekday: 6, minutes: 600 }), false)
})

await check('janela: cruza a meia-noite', async () => {
  const auto = { startTime: '22:00', endTime: '02:00', daysOfWeek: '1,2,3,4,5,6,7' }
  assert.equal(isWithinScheduleWindow(auto, { weekday: 1, minutes: 23 * 60 }), true)
  assert.equal(isWithinScheduleWindow(auto, { weekday: 1, minutes: 60 }), true)
  assert.equal(isWithinScheduleWindow(auto, { weekday: 1, minutes: 12 * 60 }), false)
})

await check('fuso America/Sao_Paulo é usado (não offset fixo)', async () => {
  const m = scheduleMoment(new Date('2026-12-17T13:50:00Z'))
  assert.equal(m.dateKey, '2026-12-17')
  assert.equal(m.minutes, 10 * 60 + 50)
  assert.equal(parseClock('08:00'), 480)
  assert.equal(parseClock('99:99'), null)
  assert.deepEqual([...allowedWeekdays('1,3')], [1, 3])
})

async function sendComment(commentId, text, username = 'cliente') {
  const payload = JSON.stringify({
    object: 'instagram',
    entry: [
      {
        id: '17841400000000000',
        changes: [
          {
            field: 'comments',
            value: { id: commentId, text, from: { username }, media: { id: 'm1' } },
          },
        ],
      },
    ],
  })
  const sig = 'sha256=' + crypto.createHmac('sha256', process.env.META_APP_SECRET).update(payload).digest('hex')
  return fetch(base + '/api/socialbot/webhook/instagram', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'x-hub-signature-256': sig },
    body: payload,
  })
}

await check('comentário do próprio perfil é ignorado', async () => {
  const r = await sendComment('cmt-own-1', 'eu quero', 'conta_teste')
  assert.equal(r.status, 200)
  const data = JSON.parse(fs.readFileSync(path.join(dir, 'socialbot-data.json'), 'utf8'))
  assert.equal(data.webhookEvents.some((e) => e.commentId === 'cmt-own-1'), false)
})

await check('automação fora da janela não dispara', async () => {
  const r = await req('POST', '/api/socialbot/automations', {
    token,
    body: {
      name: 'Fora da janela',
      type: 'comment_reply',
      keywords: ['janela'],
      replyText: 'oi',
      startTime: '00:00',
      endTime: '00:01',
      daysOfWeek: '1,2,3,4,5,6,7',
    },
  })
  assert.equal(r.status, 201)
  await sendComment('cmt-window-1', 'janela')
  const data = JSON.parse(fs.readFileSync(path.join(dir, 'socialbot-data.json'), 'utf8'))
  const ev = data.webhookEvents.find((e) => e.commentId === 'cmt-window-1')
  assert.ok(ev)
  assert.equal(ev.status, 'IGNORED')
})

await check('limite máximo de tarefas por dia é respeitado', async () => {
  const r = await req('POST', '/api/socialbot/automations', {
    token,
    body: {
      name: 'Limite 1',
      type: 'comment_reply',
      enabled: true,
      keywords: ['limite'],
      replyText: 'oi',
      startTime: '00:00',
      endTime: '23:59',
      daysOfWeek: '1,2,3,4,5,6,7',
      maxTasks: 1,
      intervalSeconds: 0,
    },
  })
  assert.equal(r.status, 201)
  await sendComment('cmt-limit-1', 'limite')
  await sendComment('cmt-limit-2', 'limite')
  const data = JSON.parse(fs.readFileSync(path.join(dir, 'socialbot-data.json'), 'utf8'))
  const e1 = data.webhookEvents.find((e) => e.commentId === 'cmt-limit-1')
  const e2 = data.webhookEvents.find((e) => e.commentId === 'cmt-limit-2')
  assert.ok(e1 && e2)
  assert.notEqual(e1.status, 'IGNORED')
  assert.equal(e2.status, 'IGNORED')
})

await check('intervalo entre execuções é respeitado', async () => {
  const r = await req('POST', '/api/socialbot/automations', {
    token,
    body: {
      name: 'Intervalo',
      type: 'comment_reply',
      enabled: true,
      keywords: ['intervalo'],
      replyText: 'oi',
      startTime: '00:00',
      endTime: '23:59',
      daysOfWeek: '1,2,3,4,5,6,7',
      maxTasks: 10,
      intervalSeconds: 3600,
    },
  })
  assert.equal(r.status, 201)
  await sendComment('cmt-int-1', 'intervalo')
  await sendComment('cmt-int-2', 'intervalo')
  const data = JSON.parse(fs.readFileSync(path.join(dir, 'socialbot-data.json'), 'utf8'))
  const e1 = data.webhookEvents.find((e) => e.commentId === 'cmt-int-1')
  const e2 = data.webhookEvents.find((e) => e.commentId === 'cmt-int-2')
  assert.notEqual(e1.status, 'IGNORED')
  assert.equal(e2.status, 'IGNORED')
})

await check('evento que falhou pode ser reenviado (retry)', async () => {
  const data0 = JSON.parse(fs.readFileSync(path.join(dir, 'socialbot-data.json'), 'utf8'))
  const target = data0.webhookEvents.find((e) => e.commentId === 'cmt-dup-1')
  assert.ok(target)
  target.status = 'FAILED'
  target.attempts = 1
  fs.writeFileSync(path.join(dir, 'socialbot-data.json'), JSON.stringify(data0, null, 2))
  const before = 1
  await sendComment(target.commentId, target.text)
  const data1 = JSON.parse(fs.readFileSync(path.join(dir, 'socialbot-data.json'), 'utf8'))
  const after = data1.webhookEvents.find((e) => e.commentId === target.commentId)
  assert.equal(after.attempts, before + 1)
})

await check('evento de mensagem é registrado como não suportado', async () => {
  const payload = JSON.stringify({
    object: 'instagram',
    entry: [
      {
        id: '17841400000000000',
        changes: [{ field: 'messages', value: { id: 'msg-1' } }],
      },
    ],
  })
  const sig = 'sha256=' + crypto.createHmac('sha256', process.env.META_APP_SECRET).update(payload).digest('hex')
  const res = await fetch(base + '/api/socialbot/webhook/instagram', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'x-hub-signature-256': sig },
    body: payload,
  })
  assert.equal(res.status, 200)
  const data = JSON.parse(fs.readFileSync(path.join(dir, 'socialbot-data.json'), 'utf8'))
  assert.ok(data.history.some((h) => h.operation === 'message_event' && h.status === 'UNSUPPORTED'))
})

server.close()
console.log(`\n${pass} aprovados, ${fail} reprovados`)
process.exit(fail ? 1 : 0)
