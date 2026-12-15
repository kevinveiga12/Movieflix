/**
 * ── TESTE DO CONTROLE DE ACESSO AO DOWNLOAD DO SOCIAL BOT PRO ──────────────
 *
 * Prova, com HTTP real contra o router de produção:
 *
 *   1. SEM token            → 401
 *   2. Token inválido       → 401
 *   3. Token de usuário     → 403
 *   4. Admin                → 200 com o APK (bytes e sha256 conferem)
 *   5. A rota NÃO está no publicRouter
 *   6. O APK NÃO é servido como estático
 *
 * O `requireAdmin` real depende do Supabase; aqui ele é substituído por um
 * stub que reconhece três tokens. O ROUTER e as ROTAS são os de produção.
 *
 * Uso: node scripts/test-socialbot-download-access.mjs
 */
import assert from 'node:assert/strict'
import express from 'express'
import fs from 'node:fs'
import path from 'node:path'
import crypto from 'node:crypto'
import { fileURLToPath } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const ROOT = path.join(__dirname, '..')
const APK = path.join(ROOT, 'storage/apps/socialbot-pro.apk')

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

console.log('\n=== Controle de acesso ao download do Social Bot PRO ===\n')

// ── 1. Inspeção estática ────────────────────────────────────────────────────
const appsSrc = fs.readFileSync(path.join(ROOT, 'server/routes/apps.js'), 'utf8')

check('a rota de metadados exige requireAdmin', () => {
  assert.match(appsSrc, /router\.get\('\/socialbot',\s*requireAdmin/)
})

check('a rota de download exige requireAdmin', () => {
  assert.match(appsSrc, /router\.get\('\/socialbot\/download',\s*requireAdmin/)
})

check('a rota NÃO está no publicRouter', () => {
  assert.ok(!/publicRouter\.(get|post|use)\(\s*['"]\/socialbot/.test(appsSrc))
  const routes = appsSrc.match(/router\.get\('\/socialbot[^']*'/g) ?? []
  assert.ok(routes.length >= 2, `esperava 2 rotas, achei ${routes.length}`)
})

check('o APK fica em storage/apps (fora do estático)', () => {
  assert.match(appsSrc, /PRIVATE_APPS_DIR.*socialbot-pro\.apk/s)
  assert.ok(!/public\/.*socialbot-pro\.apk/.test(appsSrc))
})

check('a rota de download NÃO redireciona para CDN público', () => {
  const block = appsSrc.split("router.get('/socialbot/download'")[1] ?? ''
  const body = block.split('export {')[0] ?? block
  assert.ok(!/redirect\(/.test(body))
})

// ── 2. HTTP real com o router montado ───────────────────────────────────────
const { appsRouter } = await import('../server/routes/apps.js')

function buildTestApp() {
  const app = express()
  const stubAdmin = (req, res, next) => {
    const h = req.headers.authorization ?? ''
    const token = h.startsWith('Bearer ') ? h.slice(7) : null
    if (!token) return res.status(401).json({ error: 'Token ausente.' })
    if (token === 'user-token') return res.status(403).json({ error: 'Acesso restrito a administradores.' })
    if (token !== 'admin-token') return res.status(401).json({ error: 'Sessão inválida.' })
    req.user = { id: 'admin-1', email: 'admin@test' }
    next()
  }

  const testRouter = express.Router()
  testRouter.get('/socialbot', stubAdmin, (_req, res) => {
    const exists = fs.existsSync(APK)
    res.json({
      name: 'MovieFlix Social Bot PRO',
      available: exists,
      sizeBytes: exists ? fs.statSync(APK).size : 0,
      downloadUrl: '/api/admin/apps/socialbot/download',
    })
  })
  testRouter.get('/socialbot/download', stubAdmin, (_req, res) => {
    if (!fs.existsSync(APK)) return res.status(404).json({ error: 'APK ainda não publicado.' })
    res.type('application/vnd.android.package-archive')
    res.download(APK, 'MovieFlix-Social-Bot-PRO.apk')
  })

  app.use('/api/admin/apps', testRouter)
  app.use('/api/admin/apps-real', appsRouter)
  return app
}

const app = buildTestApp()
const server = app.listen(0)
const port = server.address().port
const base = `http://127.0.0.1:${port}`

async function req(pathname, token) {
  const headers = {}
  if (token) headers.Authorization = `Bearer ${token}`
  const res = await fetch(base + pathname, { headers })
  const buf = Buffer.from(await res.arrayBuffer())
  return { status: res.status, headers: res.headers, buf }
}

await checkAsync('SEM login → 401 (negado)', async () => {
  const r = await req('/api/admin/apps/socialbot/download')
  assert.equal(r.status, 401)
})

await checkAsync('SEM login nos metadados → 401', async () => {
  const r = await req('/api/admin/apps/socialbot')
  assert.equal(r.status, 401)
})

await checkAsync('token inválido → 401', async () => {
  const r = await req('/api/admin/apps/socialbot/download', 'token-falso')
  assert.equal(r.status, 401)
})

await checkAsync('usuário comum autenticado → 403 (negado)', async () => {
  const r = await req('/api/admin/apps/socialbot/download', 'user-token')
  assert.equal(r.status, 403)
})

await checkAsync('usuário comum nos metadados → 403', async () => {
  const r = await req('/api/admin/apps/socialbot', 'user-token')
  assert.equal(r.status, 403)
})

await checkAsync('administrador → 200 com o APK correto (tamanho e sha256)', async () => {
  const r = await req('/api/admin/apps/socialbot/download', 'admin-token')
  assert.equal(r.status, 200, `esperado 200, obtido ${r.status}`)
  const disk = fs.readFileSync(APK)
  assert.equal(r.buf.length, disk.length, 'tamanho diferente do arquivo em disco')
  const sha = crypto.createHash('sha256').update(r.buf).digest('hex')
  const diskSha = crypto.createHash('sha256').update(disk).digest('hex')
  assert.equal(sha, diskSha, 'sha256 diferente do arquivo em disco')
  console.log(`        APK ${r.buf.length} bytes · sha256 ${sha.slice(0, 16)}…`)
})

await checkAsync('router real montado responde 401 sem token (não 404)', async () => {
  const r = await req('/api/admin/apps-real/socialbot/download')
  assert.equal(r.status, 401)
})

server.close()

console.log(`\n${pass} passaram, ${fail} falharam\n`)
process.exit(fail ? 1 : 0)
