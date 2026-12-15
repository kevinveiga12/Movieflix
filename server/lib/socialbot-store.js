import fs from 'node:fs/promises'
import path from 'node:path'
import crypto from 'node:crypto'
import { fileURLToPath } from 'node:url'

/**
 * ── ARMAZENAMENTO DE CONTAS DO MOVIEFLIX SOCIAL BOT PRO ─────────────────────
 *
 * Login PRÓPRIO do aplicativo Android (usuário + senha), independente do
 * Instagram e do Supabase. Segue o mesmo padrão dos outros stores do projeto:
 * um JSON em `MOVIEFLIX_DATA_DIR` (ou `server/data/`), sem criar tabela nova.
 *
 * ── SENHAS ──────────────────────────────────────────────────────────────────
 * Nunca em texto puro. Cada senha é guardada como
 *   scrypt$<N>$<r>$<p>$<saltHex>$<hashHex>
 * com salt aleatório de 16 bytes e hash de 64 bytes. A verificação usa
 * `timingSafeEqual` para não vazar informação por tempo de resposta.
 *
 * ── SESSÕES ─────────────────────────────────────────────────────────────────
 * O token entregue ao app é aleatório (32 bytes). O que fica em disco é apenas
 * o SHA-256 dele — quem ler o arquivo não consegue usar a sessão. Expira em 30
 * dias; logout remove a entrada.
 *
 * ── PROVISIONAMENTO ─────────────────────────────────────────────────────────
 * NÃO existe senha padrão no código. A conta administrativa inicial vem de
 * `SOCIALBOT_ADMIN_USER` + `SOCIALBOT_ADMIN_PASSWORD_HASH` (gerado por
 * `scripts/socialbot-hash.mjs`). Sem essas variáveis e sem usuário no arquivo,
 * o login responde 503 "não provisionado".
 */

const __dirname = path.dirname(fileURLToPath(import.meta.url))

const DATA_DIR = process.env.MOVIEFLIX_DATA_DIR
  ? path.resolve(process.env.MOVIEFLIX_DATA_DIR)
  : path.join(__dirname, '..', 'data')

const FILE = path.join(DATA_DIR, 'socialbot.json')

const EMPTY = { users: {}, sessions: {}, updatedAt: null }

const SESSION_TTL_MS = 30 * 24 * 60 * 60 * 1000

/** Fila de escrita: uma operação por vez dentro do processo. */
let writeChain = Promise.resolve()
function serialize(fn) {
  const next = writeChain.then(fn, fn)
  writeChain = next.catch(() => {})
  return next
}

async function readRaw() {
  try {
    const raw = await fs.readFile(FILE, 'utf8')
    const parsed = JSON.parse(raw)
    return {
      ...EMPTY,
      ...parsed,
      users: { ...(parsed.users ?? {}) },
      sessions: { ...(parsed.sessions ?? {}) },
    }
  } catch {
    return { ...EMPTY, users: {}, sessions: {} }
  }
}

async function writeRaw(data) {
  await fs.mkdir(DATA_DIR, { recursive: true })
  const tmp = `${FILE}.${process.pid}.tmp`
  await fs.writeFile(tmp, JSON.stringify({ ...data, updatedAt: new Date().toISOString() }, null, 2))
  await fs.rename(tmp, FILE)
}

// ── Hash de senha ────────────────────────────────────────────────────────────

const SCRYPT_N = 16384
const SCRYPT_R = 8
const SCRYPT_P = 1
const KEY_LEN = 64

export function hashPassword(password) {
  const salt = crypto.randomBytes(16)
  const hash = crypto.scryptSync(String(password), salt, KEY_LEN, {
    N: SCRYPT_N,
    r: SCRYPT_R,
    p: SCRYPT_P,
  })
  return `scrypt$${SCRYPT_N}$${SCRYPT_R}$${SCRYPT_P}$${salt.toString('hex')}$${hash.toString('hex')}`
}

export function verifyPassword(password, stored) {
  try {
    const parts = String(stored ?? '').split('$')
    if (parts.length !== 6 || parts[0] !== 'scrypt') return false
    const N = Number(parts[1])
    const r = Number(parts[2])
    const p = Number(parts[3])
    const salt = Buffer.from(parts[4], 'hex')
    const expected = Buffer.from(parts[5], 'hex')
    if (!salt.length || !expected.length) return false
    const actual = crypto.scryptSync(String(password), salt, expected.length, { N, r, p })
    return actual.length === expected.length && crypto.timingSafeEqual(actual, expected)
  } catch {
    return false
  }
}

// ── Usuários ─────────────────────────────────────────────────────────────────

function normalizeUser(username) {
  return String(username ?? '').trim().toLowerCase()
}

/**
 * Garante que a conta administrativa inicial exista, a partir das variáveis de
 * ambiente. Idempotente: se o usuário já existe no arquivo, não sobrescreve a
 * senha (uma troca feita pelo painel não pode ser desfeita por um restart).
 */
export async function ensureBootstrapUser() {
  const envUser = normalizeUser(process.env.SOCIALBOT_ADMIN_USER)
  const envHash = String(process.env.SOCIALBOT_ADMIN_PASSWORD_HASH ?? '').trim()
  if (!envUser || !envHash) return false

  return serialize(async () => {
    const data = await readRaw()
    if (data.users[envUser]) return true
    data.users[envUser] = {
      username: envUser,
      passwordHash: envHash,
      role: 'admin',
      createdAt: new Date().toISOString(),
      updatedAt: new Date().toISOString(),
    }
    await writeRaw(data)
    return true
  })
}

export async function hasAnyUser() {
  const data = await readRaw()
  return Object.keys(data.users).length > 0
}

export async function setUserPassword(username, password, role = 'admin') {
  const user = normalizeUser(username)
  if (!user) throw new Error('Usuário vazio.')
  if (String(password ?? '').length < 8) {
    throw new Error('A senha precisa ter pelo menos 8 caracteres.')
  }
  const passwordHash = hashPassword(password)
  return serialize(async () => {
    const data = await readRaw()
    const now = new Date().toISOString()
    const existing = data.users[user]
    data.users[user] = {
      username: user,
      passwordHash,
      role: existing?.role ?? role,
      createdAt: existing?.createdAt ?? now,
      updatedAt: now,
    }
    // Trocar a senha invalida todas as sessões daquele usuário.
    for (const [k, s] of Object.entries(data.sessions)) {
      if (s.username === user) delete data.sessions[k]
    }
    await writeRaw(data)
    return { username: user, role: data.users[user].role, updatedAt: now }
  })
}

/**
 * Provisiona o acesso administrativo pelo painel.
 *
 * Faz o mesmo que `setUserPassword`, mas devolve também o hash gerado — o
 * chamador precisa dele para gravar `SOCIALBOT_ADMIN_PASSWORD_HASH` na
 * configuração de ambiente da Velixir (fonte persistente). O hash é o mesmo
 * formato scrypt de `scripts/socialbot-hash.mjs`; a senha em texto puro NUNCA
 * é devolvida nem gravada.
 */
export async function provisionAdminAccess(username, password) {
  const user = normalizeUser(username)
  if (!user) throw new Error('Informe o usuário administrativo.')
  if (!/^[a-z0-9._-]{3,64}$/.test(user)) {
    throw new Error('Usuário inválido: use 3 a 64 caracteres (letras, números, ponto, hífen ou sublinhado).')
  }
  if (String(password ?? '').length < 8) {
    throw new Error('A senha precisa ter pelo menos 8 caracteres.')
  }
  const passwordHash = hashPassword(password)
  const result = await serialize(async () => {
    const data = await readRaw()
    const now = new Date().toISOString()
    const existing = data.users[user]
    data.users[user] = {
      username: user,
      passwordHash,
      role: existing?.role ?? 'admin',
      createdAt: existing?.createdAt ?? now,
      updatedAt: now,
    }
    // Trocar a senha invalida todas as sessões daquele usuário.
    for (const [k, s] of Object.entries(data.sessions)) {
      if (s.username === user) delete data.sessions[k]
    }
    await writeRaw(data)
    return { username: user, role: data.users[user].role, updatedAt: now }
  })
  return { ...result, passwordHash }
}

export async function listUsers() {
  const data = await readRaw()
  return Object.values(data.users).map((u) => ({
    username: u.username,
    role: u.role,
    createdAt: u.createdAt,
    updatedAt: u.updatedAt,
  }))
}

// ── Sessões ──────────────────────────────────────────────────────────────────

function tokenHash(token) {
  return crypto.createHash('sha256').update(String(token)).digest('hex')
}

export async function authenticate(username, password) {
  const user = normalizeUser(username)
  const data = await readRaw()
  const record = data.users[user]
  // Mesmo sem usuário, gastamos um scrypt para não diferenciar por tempo.
  if (!record) {
    verifyPassword(password, hashPassword('dummy-password-for-timing'))
    return null
  }
  if (!verifyPassword(password, record.passwordHash)) return null
  return { username: record.username, role: record.role }
}

export async function createSession(username) {
  const token = crypto.randomBytes(32).toString('hex')
  const now = Date.now()
  return serialize(async () => {
    const data = await readRaw()
    // Limpa sessões vencidas antes de gravar.
    for (const [k, s] of Object.entries(data.sessions)) {
      if (!s.expiresAt || s.expiresAt < now) delete data.sessions[k]
    }
    data.sessions[tokenHash(token)] = {
      username: normalizeUser(username),
      createdAt: now,
      expiresAt: now + SESSION_TTL_MS,
    }
    await writeRaw(data)
    return { token, expiresAt: now + SESSION_TTL_MS }
  })
}

export async function resolveSession(token) {
  if (!token) return null
  const data = await readRaw()
  const s = data.sessions[tokenHash(token)]
  if (!s) return null
  if (!s.expiresAt || s.expiresAt < Date.now()) return null
  const user = data.users[s.username]
  if (!user) return null
  return { username: user.username, role: user.role, expiresAt: s.expiresAt }
}

export async function destroySession(token) {
  if (!token) return
  return serialize(async () => {
    const data = await readRaw()
    delete data.sessions[tokenHash(token)]
    await writeRaw(data)
  })
}
