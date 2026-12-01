#!/usr/bin/env node
/**
 * IMPORTADOR DO CATÁLOGO BRASILEIRO DE TV AO VIVO
 *
 *   node scripts/import-live-br.mjs [--limit N] [--out caminho] [--concurrency N]
 *
 * ══════════════════════════════════════════════════════════════════════════
 * POR QUE ESTE SCRIPT EXISTE (e não é o import-live-channels.mjs)
 * ══════════════════════════════════════════════════════════════════════════
 *
 * O importador antigo puxava `us.m3u`, `pt.m3u`, `ar.m3u`, `mx.m3u` e as
 * categorias globais do iptv-org. Resultado medido no catálogo em produção:
 *
 *     total 469 · Brasil 130 · internacionais 339
 *
 * Ou seja: 72% do catálogo era estrangeiro. O pedido é explícito — "não quero
 * canais estrangeiros para aumentar artificialmente a quantidade". Um catálogo
 * com 339 canais dos EUA não é uma TV brasileira; é um número.
 *
 * Este script usa SOMENTE fontes brasileiras:
 *
 *   1. iptv-org API `streams.json` filtrado pelos canais com country === 'BR'
 *      (401 streams na medição de 30/11/2026);
 *   2. iptv-org `countries/br.m3u` (402 entradas);
 *   3. Free-TV `playlist_brazil.m3u8` (11 entradas);
 *   4. os canais BR que já estão no catálogo atual (para não perder nada que
 *      já funcionava).
 *
 * ══════════════════════════════════════════════════════════════════════════
 * A VALIDAÇÃO É A PARTE QUE IMPORTA
 * ══════════════════════════════════════════════════════════════════════════
 *
 * HTTP 200 não é reprodução. Um 200 com HTML de erro, um manifesto vazio ou um
 * segmento de 33 bytes passam por "respondeu". Aqui cada canal é testado pelo
 * MESMO caminho que o player usa — o proxy `/api/live-tv/stream/index.m3u8` —
 * e só entra no catálogo se:
 *
 *   • o manifesto for 200 e contiver `#EXTM3U`;
 *   • a variante (quando master) for 200 e contiver `#EXTM3U`;
 *   • o primeiro segmento for 200/206 com mais de 1 KB de bytes.
 *
 * É o teste que separa "está na lista" de "abre na TV".
 */
import { writeFileSync, readFileSync, mkdirSync, existsSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { createHmac } from 'node:crypto'

const here = dirname(fileURLToPath(import.meta.url))
const ROOT = join(here, '..')

const args = process.argv.slice(2)
const argOf = (name, def) => {
  const i = args.indexOf(name)
  return i >= 0 ? args[i + 1] : def
}
const LIMIT = Number(argOf('--limit', 0))
const OUT = argOf('--out', join(ROOT, 'server', 'data', 'live-channels.json'))
const CONCURRENCY = Number(argOf('--concurrency', 8))
const BASE = argOf('--base', 'http://127.0.0.1:3999')
const SECRET = process.env.LIVE_TV_TICKET_SECRET || 'testsecret123'

const UA =
  'Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36'

/* ── Fontes brasileiras ─────────────────────────────────────────────────── */

const BR_PLAYLISTS = [
  { id: 'iptv-org-br', url: 'https://iptv-org.github.io/iptv/countries/br.m3u' },
  { id: 'free-tv-br', url: 'https://raw.githubusercontent.com/Free-TV/IPTV/master/playlists/playlist_brazil.m3u8' },
]

async function get(url, timeoutMs = 25000) {
  const ctrl = new AbortController()
  const t = setTimeout(() => ctrl.abort(), timeoutMs)
  try {
    return await fetch(url, {
      signal: ctrl.signal,
      redirect: 'follow',
      headers: { 'User-Agent': UA, Accept: '*/*' },
    })
  } finally {
    clearTimeout(t)
  }
}

/** Nome do canal: o que vem depois da ÚLTIMA aspa (atributos podem ter vírgula). */
function parseM3U(text, sourceId) {
  const out = []
  const lines = text.split(/\r?\n/)
  for (let i = 0; i < lines.length; i++) {
    if (!lines[i].startsWith('#EXTINF')) continue
    const hdr = lines[i]
    const lastQuote = hdr.lastIndexOf('"')
    const commaAt = hdr.indexOf(',', lastQuote + 1)
    const name = commaAt >= 0 ? hdr.slice(commaAt + 1).trim() : ''
    const logo = /tvg-logo="([^"]*)"/.exec(hdr)?.[1] || ''
    const group = /group-title="([^"]*)"/.exec(hdr)?.[1] || ''
    const tvgId = /tvg-id="([^"]*)"/.exec(hdr)?.[1] || ''
    let j = i + 1
    while (j < lines.length && (!lines[j].trim() || lines[j].startsWith('#'))) j++
    if (j < lines.length) {
      out.push({ name, url: lines[j].trim(), logo, group, tvgId, source: sourceId })
      i = j
    }
  }
  return out
}

/** Canais brasileiros da API do iptv-org (streams + metadados do canal). */
async function fromIptvOrgApi() {
  const [chRes, stRes] = await Promise.all([
    get('https://iptv-org.github.io/api/channels.json', 40000),
    get('https://iptv-org.github.io/api/streams.json', 40000),
  ])
  if (!chRes.ok || !stRes.ok) return []
  const channels = await chRes.json()
  const streams = await stRes.json()

  const brById = new Map(channels.filter((c) => c.country === 'BR').map((c) => [c.id, c]))
  const out = []
  for (const s of streams) {
    const ch = brById.get(s.channel)
    if (!ch) continue
    out.push({
      name: s.title || ch.name,
      url: s.url,
      logo: ch.logo || '',
      group: (ch.categories || []).join(','),
      tvgId: ch.id,
      source: 'iptv-org-api (canal brasileiro)',
      quality: s.quality || '',
    })
  }
  return out
}

/* ── Categorização ──────────────────────────────────────────────────────── */

const CATEGORY_RULES = [
  { code: 'noticias', label: 'Notícias', keys: ['news', 'noticia', 'notícia', 'jornal', 'cnn', 'bandnews', 'record news', 'sbt news', 'globonews', 'jovem pan'] },
  { code: 'esportes', label: 'Esportes', keys: ['sport', 'esporte', 'futebol', 'football', 'soccer', 'espn', 'sportv', 'premiere', 'caze', 'cazé', 'combate', 'nba', 'nfl'] },
  { code: 'infantis', label: 'Infantil', keys: ['kids', 'infantil', 'cartoon', 'discovery kids', 'gloob', 'gloobinho', 'boomerang', 'nick', 'disney', 'baby', 'turma', 'galinha'] },
  { code: 'musica', label: 'Música', keys: ['music', 'música', 'mtv', 'bis', 'multishow', 'clipe', 'rock', 'sertanejo', 'gospel music'] },
  { code: 'documentarios', label: 'Documentários', keys: ['documentary', 'documentário', 'doc', 'discovery', 'history', 'natgeo', 'national geographic', 'animal planet', 'curta'] },
  { code: 'filmes', label: 'Filmes', keys: ['movie', 'filme', 'cinema', 'telecine', 'megapix', 'hbo', 'tnt', 'space', 'universal', 'paramount', 'sony', 'warner', 'axn', 'studio'] },
  { code: 'series', label: 'Séries', keys: ['series', 'série', 'seriado', 'novela'] },
  { code: 'religiosos', label: 'Religiosos', keys: ['religio', 'religião', 'gospel', 'igreja', 'church', 'catolic', 'evangel', 'aparecida', 'canção nova', 'cancao nova', 'rede vida', 'rit', 'santuário', 'deus'] },
  { code: 'educacao', label: 'Educação e cultura', keys: ['educa', 'education', 'cultura', 'culture', 'universi', 'escola', 'academ', 'instituto', 'fundação', 'fundacao', 'sesc', 'futura'] },
  { code: 'abertos', label: 'TV aberta', keys: ['globo', 'sbt', 'record', 'band', 'redetv', 'rede tv', 'tv brasil', 'camara', 'câmara', 'senado', 'canal gov', 'justiça', 'justica', 'assembleia'] },
]

function categorize(name, group) {
  const hay = `${name} ${group}`.toLowerCase()
  for (const rule of CATEGORY_RULES) {
    if (rule.keys.some((k) => hay.includes(k))) return rule.code
  }
  return 'variedades'
}

const CATEGORY_LABEL = {
  abertos: 'Canais abertos',
  noticias: 'Notícias',
  esportes: 'Esportes',
  filmes: 'Filmes',
  series: 'Séries',
  entretenimento: 'Entretenimento',
  documentarios: 'Documentários',
  musica: 'Música',
  infantis: 'Infantil',
  religiosos: 'Religiosos',
  educacao: 'Educação e cultura',
  variedades: 'Variedades',
}

/* ── Validação pelo proxy (o caminho real do player) ────────────────────── */

function ticket(channelId) {
  const exp = Math.floor(Date.now() / 1000) + 3600
  const payload = `${channelId}.${exp}`
  return `${payload}.${createHmac('sha256', SECRET).update(payload).digest('base64url')}`
}

function firstVariant(text, base) {
  const lines = text.split('\n').map((l) => l.trim())
  for (let i = 0; i < lines.length; i++) {
    if (lines[i].startsWith('#EXT-X-STREAM-INF')) {
      for (let j = i + 1; j < lines.length; j++) {
        if (lines[j] && !lines[j].startsWith('#')) {
          try {
            return new URL(lines[j], base).toString()
          } catch {
            return null
          }
        }
      }
    }
  }
  return null
}

function firstSegment(text, base) {
  for (const l of text.split('\n')) {
    const x = l.trim()
    if (x && !x.startsWith('#')) {
      try {
        return new URL(x, base).toString()
      } catch {
        return null
      }
    }
  }
  return null
}

/**
 * Testa um canal pelo proxy. Devolve `{ ok, detail, bytes }`.
 *
 * O canal precisa JÁ existir no catálogo do servidor para o proxy aceitá-lo
 * (a allowlist é por canal). Por isso o fluxo é: grava um catálogo provisório
 * com todos os candidatos, reinicia o servidor, e só então valida.
 */
async function probeViaProxy(id) {
  const t = ticket(id)
  try {
    let r = await fetch(`${BASE}/api/live-tv/stream/index.m3u8?c=${id}&t=${t}`, {
      signal: AbortSignal.timeout(15000),
    })
    if (!r.ok) return { ok: false, detail: `manifest ${r.status}` }
    let text = await r.text()
    if (!text.includes('#EXTM3U')) return { ok: false, detail: 'manifest sem #EXTM3U' }

    const variant = firstVariant(text, r.url)
    if (variant) {
      const vr = await fetch(variant, { signal: AbortSignal.timeout(15000) })
      if (!vr.ok) return { ok: false, detail: `variant ${vr.status}` }
      text = await vr.text()
      if (!text.includes('#EXTM3U')) return { ok: false, detail: 'variant sem #EXTM3U' }
      r = vr
    }

    const seg = firstSegment(text, r.url)
    if (!seg) return { ok: false, detail: 'sem segmento' }

    const sr = await fetch(seg, { signal: AbortSignal.timeout(15000) })
    const buf = Buffer.from(await sr.arrayBuffer())
    if (!sr.ok) return { ok: false, detail: `seg ${sr.status}` }
    if (buf.length < 1024) return { ok: false, detail: `seg ${buf.length}B` }
    return { ok: true, detail: `${buf.length}B`, bytes: buf.length }
  } catch (e) {
    return { ok: false, detail: e.name }
  }
}

/* ── Utilidades ─────────────────────────────────────────────────────────── */

const normName = (s) =>
  String(s || '')
    .toLowerCase()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/\b(hd|sd|fhd|uhd|4k|1080p|720p|480p|360p|backup|alternativo|opcao \d+)\b/g, '')
    .replace(/[^a-z0-9]+/g, ' ')
    .trim()

const cleanName = (s) =>
  String(s || '')
    .replace(/\s*\((?:[A-Z]{2}|Brazil|Brasil)\)\s*$/i, '')
    .replace(/\s+/g, ' ')
    .trim()

function slug(name) {
  return normName(name).replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '').slice(0, 60) || 'canal'
}

/** Executa `fn` sobre `items` com concorrência limitada. */
async function mapLimit(items, limit, fn) {
  const out = new Array(items.length)
  let next = 0
  const workers = Array.from({ length: Math.min(limit, items.length) }, async () => {
    while (true) {
      const i = next++
      if (i >= items.length) return
      out[i] = await fn(items[i], i)
    }
  })
  await Promise.all(workers)
  return out
}

/* ── Principal ──────────────────────────────────────────────────────────── */

async function main() {
  console.log('coletando fontes brasileiras…')

  const collected = []

  // 1. API do iptv-org (só canais BR)
  try {
    const api = await fromIptvOrgApi()
    console.log(`  iptv-org-api: ${api.length} streams brasileiros`)
    collected.push(...api)
  } catch (e) {
    console.log(`  iptv-org-api: falhou (${e.message})`)
  }

  // 2. Playlists brasileiras
  for (const src of BR_PLAYLISTS) {
    try {
      const r = await get(src.url)
      if (!r.ok) {
        console.log(`  ${src.id}: HTTP ${r.status} — ignorada`)
        continue
      }
      const list = parseM3U(await r.text(), src.id)
      console.log(`  ${src.id}: ${list.length} entradas`)
      collected.push(...list)
    } catch (e) {
      console.log(`  ${src.id}: falhou (${e.message})`)
    }
  }

  // 3. Canais BR que já estão no catálogo (não perder o que funciona)
  if (existsSync(OUT)) {
    try {
      const prev = JSON.parse(readFileSync(OUT, 'utf8'))
      const list = Array.isArray(prev) ? prev : prev.channels || []
      const br = list.filter((c) => c.country === 'BR' && c.url)
      console.log(`  catálogo atual: ${br.length} canais BR preservados`)
      collected.push(
        ...br.map((c) => ({
          name: c.name,
          url: c.url,
          logo: c.logo || '',
          group: c.category || '',
          tvgId: c.tvgId || '',
          source: c.source || 'catálogo anterior',
        })),
      )
    } catch {
      /* catálogo ilegível: seguimos só com as fontes */
    }
  }

  // Dedupe por URL e por nome normalizado
  const byUrl = new Map()
  for (const c of collected) {
    if (!c.url || !/^https?:\/\//i.test(c.url)) continue
    const k = c.url.trim()
    if (!byUrl.has(k)) byUrl.set(k, c)
  }
  const byName = new Map()
  for (const c of byUrl.values()) {
    const k = normName(c.name)
    if (!k) continue
    const prev = byName.get(k)
    // Prefere a entrada com logo (a interface fica melhor) e nome mais curto.
    if (!prev || (!prev.logo && c.logo)) byName.set(k, c)
  }
  let candidates = [...byName.values()]
  console.log(`\ncandidatos após dedupe: ${candidates.length}`)

  if (LIMIT > 0) candidates = candidates.slice(0, LIMIT)

  // Monta o catálogo provisório (o proxy exige que o canal exista)
  const seenIds = new Set()
  const provisional = candidates.map((c) => {
    let id = slug(c.name)
    let n = 2
    while (seenIds.has(id)) id = `${slug(c.name)}-${n++}`
    seenIds.add(id)
    const category = categorize(c.name, c.group)
    return {
      id,
      name: cleanName(c.name) || 'Canal',
      url: c.url,
      logo: c.logo || '',
      category: CATEGORY_LABEL[category] || 'Variedades',
      categoryCode: category,
      country: 'BR',
      source: c.source,
      tvgId: c.tvgId || '',
      status: 'PENDENTE',
    }
  })

  mkdirSync(dirname(OUT), { recursive: true })
  writeFileSync(OUT, JSON.stringify({ generatedAt: new Date().toISOString(), channels: provisional }, null, 1), 'utf8')
  console.log(`catálogo provisório gravado (${provisional.length}) — reinicie o servidor e rode de novo com --validate`)

  if (!args.includes('--validate')) return

  // ── Validação pelo proxy ───────────────────────────────────────────────
  console.log(`\nvalidando ${provisional.length} canais pelo proxy (${CONCURRENCY} por vez)…`)
  let done = 0
  const results = await mapLimit(provisional, CONCURRENCY, async (c) => {
    const r = await probeViaProxy(c.id)
    done++
    if (done % 25 === 0) console.log(`  …${done}/${provisional.length}`)
    return { ...c, ...r }
  })

  const working = results.filter((r) => r.ok)
  const failed = results.filter((r) => !r.ok)
  console.log(`\nreproduzem: ${working.length} · falharam: ${failed.length}`)

  const channels = working.map((c) => ({
    id: c.id,
    name: c.name,
    url: c.url,
    logo: c.logo,
    category: c.category,
    country: 'BR',
    open: c.categoryCode === 'abertos',
    source: c.source,
    tvgId: c.tvgId,
    verifiedAt: new Date().toISOString(),
    kind: 'hls',
    status: 'FUNCIONANDO',
    lastProbe: { status: 'FUNCIONANDO', detail: c.detail, at: new Date().toISOString() },
  }))

  writeFileSync(OUT, JSON.stringify({ generatedAt: new Date().toISOString(), channels }, null, 1), 'utf8')

  const byCat = {}
  for (const c of channels) byCat[c.category] = (byCat[c.category] || 0) + 1
  console.log(`\ngravado: ${OUT}`)
  console.log(`  total ${channels.length} canais brasileiros funcionando`)
  console.log('  por categoria:', byCat)
  if (failed.length) {
    console.log('\n  falharam (não entraram no catálogo):')
    for (const f of failed.slice(0, 40)) console.log(`    ${f.id.padEnd(30)} ${f.detail}`)
  }
}

main().catch((e) => {
  console.error(e)
  process.exit(1)
})
