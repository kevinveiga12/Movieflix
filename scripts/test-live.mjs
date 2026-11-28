#!/usr/bin/env node
/**
 * TESTES DO MÓDULO DE TV AO VIVO
 *
 *   node scripts/test-live.mjs
 *
 * Roda no CI antes do build. Não precisa de rede: usa o catálogo versionado e
 * sobe o router num servidor efêmero para exercitar as rotas de verdade.
 *
 * O que ele protege, e por quê:
 *
 *  1. O catálogo tem mais de 200 canais e mais de 100 brasileiros. É a meta do
 *     projeto — se uma importação ruim derrubar o número, o CI falha.
 *  2. Todo canal tem id único, nome, categoria válida e URL http(s).
 *  3. O proxy NUNCA aceita URL do cliente: `/seg/:id?u=<outra origem>` dá 403.
 *     Este é o teste que impede o proxy de virar SSRF.
 *  4. Canal inexistente dá 404, não 500.
 *  5. O filtro por categoria e a busca funcionam no servidor.
 *  6. O JSON devolvido ao app NÃO contém a URL de origem.
 */
import { createServer } from 'node:http'
import { readFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const ROOT = join(here, '..')

let pass = 0
let fail = 0
const failures = []

function check(name, cond, detail = '') {
  if (cond) {
    pass++
    console.log(`  ✓ ${name}`)
  } else {
    fail++
    failures.push(`${name}${detail ? ` — ${detail}` : ''}`)
    console.log(`  ✗ ${name}${detail ? ` — ${detail}` : ''}`)
  }
}

// ── 1. Catálogo ──────────────────────────────────────────────────────────────
console.log('\nCatálogo')

const raw = JSON.parse(readFileSync(join(ROOT, 'server', 'data', 'live-channels.json'), 'utf8'))
const channels = Array.isArray(raw) ? raw : raw.channels || []

check('catálogo tem mais de 200 canais', channels.length > 200, `${channels.length}`)
const br = channels.filter((c) => c.country === 'BR')
check('mais de 100 canais brasileiros', br.length > 100, `${br.length}`)

const ids = new Set()
let dupIds = 0
let badUrl = 0
let noName = 0
const VALID_CATS = new Set([
  'Brasil', 'Esportes', 'Futebol', 'Notícias', 'Filmes', 'Séries',
  'Infantil', 'Documentários', 'Música', 'Variedades',
])
let badCat = 0

for (const c of channels) {
  if (ids.has(c.id)) dupIds++
  ids.add(c.id)
  if (!/^https?:\/\//i.test(c.url || '')) badUrl++
  if (!c.name || !c.name.trim()) noName++
  if (!VALID_CATS.has(c.category)) badCat++
}

check('ids são únicos', dupIds === 0, `${dupIds} duplicados`)
check('todas as URLs são http(s)', badUrl === 0, `${badUrl} inválidas`)
check('todos os canais têm nome', noName === 0, `${noName} sem nome`)
check('todas as categorias são válidas', badCat === 0, `${badCat} inválidas`)

// ── 2. Rotas ─────────────────────────────────────────────────────────────────
console.log('\nRotas')

const { liveRouter } = await import(join(ROOT, 'server', 'routes', 'live.js'))
const express = (await import('express')).default

// App Express mínimo: só o router, sem o resto do app (sem banco, sem sessão).
// Precisa ser Express de verdade — o router usa `req.query`, que o Express
// popula; um http.createServer cru deixaria `req.query` indefinido.
const app = express()
app.use('/api', liveRouter)
const server = createServer(app)

await new Promise((r) => server.listen(0, '127.0.0.1', r))
const port = server.address().port
const base = `http://127.0.0.1:${port}/api`

async function get(path) {
  const r = await fetch(base + path)
  const text = await r.text()
  let json = null
  try {
    json = JSON.parse(text)
  } catch {
    /* não é JSON */
  }
  return { status: r.status, text, json }
}

try {
  const cats = await get('/live/categories')
  check('/live/categories responde 200', cats.status === 200)
  check('traz as 13 categorias pedidas', (cats.json?.categories || []).length === 13, `${cats.json?.categories?.length}`)
  check('inclui "Canais abertos"', (cats.json?.categories || []).includes('Canais abertos'))
  check('inclui "Internacionais"', (cats.json?.categories || []).includes('Internacionais'))

  const all = await get('/live/channels?limit=5')
  check('/live/channels responde 200', all.status === 200)
  check('respeita o limit', (all.json?.items || []).length === 5, `${all.json?.items?.length}`)
  check('informa o total', (all.json?.total || 0) > 200, `${all.json?.total}`)

  // O app não pode receber a URL de origem.
  const first = all.json?.items?.[0] || {}
  check('o item NÃO expõe a URL de origem', first.url === undefined)
  check('o item expõe id, nome e categoria', !!first.id && !!first.name && !!first.category)

  const brList = await get('/live/channels?category=Brasil&limit=3')
  check('filtro por categoria funciona', (brList.json?.items || []).every((c) => c.category === 'Brasil'))

  // "sbt" e não "globo": a Globo não distribui sinal aberto gratuito, então
  // não existe no catálogo — e o teste não pode exigir um canal que não há.
  const search = await get('/live/channels?q=sbt&limit=5')
  check('busca por nome funciona', (search.json?.items || []).length > 0, `${search.json?.items?.length}`)
  // A busca casa nome, categoria e tvg-id — então o resultado pode incluir um
  // canal cujo NOME não tem "sbt" mas cujo tvg-id tem. O que se exige é que
  // pelo menos um resultado case pelo nome.
  check(
    'busca encontra o canal pelo nome',
    (search.json?.items || []).some((c) => c.name.toLowerCase().includes('sbt')),
  )

  const intl = await get('/live/channels?category=Internacionais&limit=3')
  check('"Internacionais" exclui brasileiros', (intl.json?.items || []).every((c) => c.country !== 'BR'))

  // ── Segurança do proxy ──
  const ssrf = await get('/live/seg/adesso-tv?u=http://169.254.169.254/latest/meta-data/')
  check('proxy recusa origem estranha (403)', ssrf.status === 403, `status ${ssrf.status}`)

  const ssrf2 = await get('/live/seg/adesso-tv?u=https://evil.example.com/x.ts')
  check('proxy recusa host externo (403)', ssrf2.status === 403, `status ${ssrf2.status}`)

  const noU = await get('/live/seg/adesso-tv')
  check('proxy exige o parâmetro u (400)', noU.status === 400, `status ${noU.status}`)

  const missing = await get('/live/hls/canal-que-nao-existe')
  check('canal inexistente dá 404', missing.status === 404, `status ${missing.status}`)

  const missingSeg = await get('/live/seg/canal-que-nao-existe?u=https://x.com/a.ts')
  check('segmento de canal inexistente dá 404', missingSeg.status === 404, `status ${missingSeg.status}`)

  const stats = await get('/live/stats')
  check('/live/stats responde 200', stats.status === 200)
  check('stats informa total e por categoria', (stats.json?.total || 0) > 200 && !!stats.json?.byCategory)
} finally {
  server.close()
}

// ── Resultado ────────────────────────────────────────────────────────────────
console.log(`\n${pass} passaram, ${fail} falharam`)
if (fail > 0) {
  console.log('\nFalhas:')
  for (const f of failures) console.log(`  - ${f}`)
  process.exit(1)
}
