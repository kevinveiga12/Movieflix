import fs from 'node:fs/promises'
import path from 'node:path'
import crypto from 'node:crypto'
import { fileURLToPath } from 'node:url'

/**
 * ── DADOS DO MOVIEFLIX SOCIAL BOT PRO ────────────────────────────────────────
 *
 * Um JSON por conta do Social Bot em `MOVIEFLIX_DATA_DIR` (ou `server/data/`),
 * no mesmo padrão do `socialbot-store.js`. Guarda o que o app precisa para
 * operar de verdade:
 *
 *   accounts      → conta do Instagram conectada (token cifrado em repouso)
 *   automations   → automações com palavras-chave normalizadas
 *   queues        → filas de publicação (até 50 mídias) e seus itens
 *   schedules     → agendamentos com estados
 *   history       → histórico de operações reais
 *   webhookEvents → comentários recebidos pelo webhook oficial da Meta
 *
 * O token do Instagram é cifrado com AES-256-GCM usando uma chave derivada de
 * `SOCIALBOT_TOKEN_KEY` (ou do App Secret, se a variável não existir). O valor
 * em claro nunca é gravado em disco nem devolvido em listagens.
 */

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const DATA_DIR = process.env.MOVIEFLIX_DATA_DIR
  ? path.resolve(process.env.MOVIEFLIX_DATA_DIR)
  : path.join(__dirname, '..', 'data')

const FILE = path.join(DATA_DIR, 'socialbot-data.json')

const EMPTY = {
  accounts: {},
  automations: {},
  queues: {},
  schedules: {},
  history: [],
  webhookEvents: [],
  automationRuns: {},
  updatedAt: null,
}

let writeChain = Promise.resolve()
function serialize(fn) {
  const next = writeChain.then(fn, fn)
  writeChain = next.catch(() => {})
  return next
}

async function readRaw() {
  try {
    const parsed = JSON.parse(await fs.readFile(FILE, 'utf8'))
    return {
      ...EMPTY,
      ...parsed,
      accounts: { ...(parsed.accounts ?? {}) },
      automations: { ...(parsed.automations ?? {}) },
      queues: { ...(parsed.queues ?? {}) },
      schedules: { ...(parsed.schedules ?? {}) },
      history: Array.isArray(parsed.history) ? parsed.history : [],
      webhookEvents: Array.isArray(parsed.webhookEvents) ? parsed.webhookEvents : [],
      automationRuns: { ...(parsed.automationRuns ?? {}) },
    }
  } catch {
    return {
      ...EMPTY,
      accounts: {},
      automations: {},
      queues: {},
      schedules: {},
      history: [],
      webhookEvents: [],
      automationRuns: {},
    }
  }
}

async function writeRaw(data) {
  await fs.mkdir(DATA_DIR, { recursive: true })
  const tmp = `${FILE}.${process.pid}.tmp`
  await fs.writeFile(tmp, JSON.stringify({ ...data, updatedAt: new Date().toISOString() }, null, 2))
  await fs.rename(tmp, FILE)
}

export async function mutate(fn) {
  return serialize(async () => {
    const data = await readRaw()
    const result = await fn(data)
    await writeRaw(data)
    return result
  })
}

export async function readData() {
  return readRaw()
}

// ── Cifra do token ───────────────────────────────────────────────────────────

function tokenKey() {
  const material =
    (process.env.SOCIALBOT_TOKEN_KEY ?? '').trim() ||
    (process.env.META_APP_SECRET ?? '').trim() ||
    (process.env.INSTAGRAM_APP_SECRET ?? '').trim() ||
    'movieflix-socialbot-local-key'
  return crypto.createHash('sha256').update(material).digest()
}

export function encryptToken(token) {
  if (!token) return null
  const iv = crypto.randomBytes(12)
  const cipher = crypto.createCipheriv('aes-256-gcm', tokenKey(), iv)
  const enc = Buffer.concat([cipher.update(String(token), 'utf8'), cipher.final()])
  const tag = cipher.getAuthTag()
  return `v1:${iv.toString('base64url')}:${tag.toString('base64url')}:${enc.toString('base64url')}`
}

export function decryptToken(blob) {
  if (!blob) return null
  try {
    const [v, ivB, tagB, encB] = String(blob).split(':')
    if (v !== 'v1') return null
    const decipher = crypto.createDecipheriv('aes-256-gcm', tokenKey(), Buffer.from(ivB, 'base64url'))
    decipher.setAuthTag(Buffer.from(tagB, 'base64url'))
    return Buffer.concat([decipher.update(Buffer.from(encB, 'base64url')), decipher.final()]).toString('utf8')
  } catch {
    return null
  }
}

// ── Helpers ──────────────────────────────────────────────────────────────────

export function newId(prefix = 'id') {
  return `${prefix}_${crypto.randomBytes(8).toString('hex')}`
}

export function nowIso() {
  return new Date().toISOString()
}

/** Normaliza palavra-chave: minúsculas, sem acento, sem espaços extras. */
export function normalizeKeyword(value) {
  return String(value ?? '')
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replace(/\s+/g, ' ')
    .trim()
}

/** Normaliza texto de comentário para comparação. */
export function normalizeText(value) {
  return normalizeKeyword(value)
}

// ── Janela de horário das automações ──────────────────────────────────────────────

/** Fuso oficial da operação. */
export const SCHEDULE_TIMEZONE = 'America/Sao_Paulo'

const WEEKDAY_INDEX = { Mon: 1, Tue: 2, Wed: 3, Thu: 4, Fri: 5, Sat: 6, Sun: 7 }

/**
 * Instante corrente no fuso da operação.
 *
 * Usa Intl (base de fusos do Node) em vez de um deslocamento fixo: o Brasil já
 * teve horário de verão e um offset cravado erraria por uma hora na volta.
 */
export function scheduleMoment(date = new Date()) {
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone: SCHEDULE_TIMEZONE,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
    weekday: 'short',
  })
    .formatToParts(date)
    .reduce((acc, p) => {
      if (p.type !== 'literal') acc[p.type] = p.value
      return acc
    }, {})

  return {
    dateKey: `${parts.year}-${parts.month}-${parts.day}`,
    weekday: WEEKDAY_INDEX[parts.weekday] ?? 1,
    minutes: (Number(parts.hour) % 24) * 60 + Number(parts.minute),
  }
}

/** '08:00' → 480. Valor inválido devolve null. */
export function parseClock(value) {
  const m = /^(\d{1,2}):(\d{2})$/.exec(String(value ?? '').trim())
  if (!m) return null
  const h = Number(m[1])
  const min = Number(m[2])
  if (h > 23 || min > 59) return null
  return h * 60 + min
}

/** Dias permitidos ('1,2,3' → Set{1,2,3}). Ausente/inválido = todos os dias. */
export function allowedWeekdays(daysOfWeek) {
  const list = String(daysOfWeek ?? '')
    .split(',')
    .map((s) => Number(s.trim()))
    .filter((n) => Number.isInteger(n) && n >= 1 && n <= 7)
  return new Set(list.length ? list : [1, 2, 3, 4, 5, 6, 7])
}

/**
 * A automação pode rodar agora?
 *
 * Verifica o dia da semana e a janela de horário. Uma janela que cruza a
 * meia-noite (22:00 → 02:00) é aceita.
 */
export function isWithinScheduleWindow(auto, moment) {
  if (!allowedWeekdays(auto?.daysOfWeek).has(moment.weekday)) return false
  const start = parseClock(auto?.startTime)
  const end = parseClock(auto?.endTime)
  if (start === null || end === null) return true
  if (start === end) return true
  if (start < end) return moment.minutes >= start && moment.minutes < end
  return moment.minutes >= start || moment.minutes < end
}

/**
 * Verifica se o texto contém a palavra-chave respeitando a regra configurada.
 * `matchMode`: 'word' (padrão, exige fronteira de palavra) ou 'contains'.
 */
export function matchesKeyword(text, keyword, matchMode = 'word') {
  const t = normalizeText(text)
  const k = normalizeKeyword(keyword)
  if (!k) return false
  if (matchMode === 'contains') return t.includes(k)
  const escaped = k.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  const re = new RegExp(`(^|[^a-z0-9_])${escaped}($|[^a-z0-9_])`, 'i')
  return re.test(t)
}

export function publicAccount(account) {
  if (!account) return null
  return {
    id: account.id,
    igUserId: account.igUserId,
    username: account.username,
    name: account.name ?? null,
    profilePictureUrl: account.profilePictureUrl ?? null,
    followersCount: account.followersCount ?? null,
    followsCount: account.followsCount ?? null,
    mediaCount: account.mediaCount ?? null,
    connectedAt: account.connectedAt,
    expiresAt: account.expiresAt ?? 0,
    tokenStatus: account.tokenStatus ?? 'unknown',
    permissions: account.permissions ?? [],
    lastSyncAt: account.lastSyncAt ?? null,
    lastSyncError: account.lastSyncError ?? null,
    webhookSubscribed: account.webhookSubscribed === true,
    webhookError: account.webhookError ?? null,
    webhookSubscribedAt: account.webhookSubscribedAt ?? null,
  }
}

export function addHistory(data, entry) {
  const item = {
    id: newId('hist'),
    timestamp: nowIso(),
    account: entry.account ?? '',
    operation: entry.operation ?? 'unknown',
    result: entry.result ?? 'ERRO',
    status: entry.status ?? null,
    httpStatus: entry.httpStatus ?? null,
    metaCode: entry.metaCode ?? null,
    externalId: entry.externalId ?? null,
    error: entry.error ?? null,
    detail: entry.detail ?? null,
  }
  data.history.unshift(item)
  if (data.history.length > 2000) data.history.length = 2000
  return item
}
