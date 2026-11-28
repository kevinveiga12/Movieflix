#!/usr/bin/env node
/**
 * IMPORTADOR DO CATÁLOGO DE TV AO VIVO
 *
 *   node scripts/import-live-channels.mjs [--limit N] [--out caminho]
 *
 * O que ele faz, em ordem:
 *
 *   1. Baixa as playlists de cada fonte declarada em SOURCES.
 *   2. Extrai os canais (nome, logo, grupo, tvg-id, URL).
 *   3. Deduplica por URL e depois por nome normalizado.
 *   4. TESTA cada canal de verdade: baixa o manifesto, resolve a variante
 *      quando é master, baixa o PRIMEIRO SEGMENTO e confere que os bytes são
 *      vídeo (0x47 de MPEG-TS, ou `ftyp`/`styp`/`moof` de fMP4).
 *      HTTP 200 não basta — um 200 com HTML de erro passaria.
 *   5. Categoriza, marca brasileiros e canais abertos.
 *   6. Grava o JSON que o servidor lê.
 *
 * Adicionar uma fonte nova = acrescentar um objeto em SOURCES. Nada mais.
 */
import { writeFileSync, mkdirSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const ROOT = join(here, '..')

const UA =
  'Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36'

/**
 * Fontes. `kind: 'm3u'` = playlist direta; `kind: 'page'` = página HTML de
 * onde extraímos os links .m3u8.
 */
const SOURCES = [
  { id: 'iptv-org-br', kind: 'm3u', url: 'https://iptv-org.github.io/iptv/countries/br.m3u', country: 'BR' },
  { id: 'iptv-org-us', kind: 'm3u', url: 'https://iptv-org.github.io/iptv/countries/us.m3u' },
  { id: 'iptv-org-pt', kind: 'm3u', url: 'https://iptv-org.github.io/iptv/countries/pt.m3u' },
  { id: 'iptv-org-ar', kind: 'm3u', url: 'https://iptv-org.github.io/iptv/countries/ar.m3u' },
  { id: 'iptv-org-mx', kind: 'm3u', url: 'https://iptv-org.github.io/iptv/countries/mx.m3u' },
  { id: 'iptv-org-sports', kind: 'm3u', url: 'https://iptv-org.github.io/iptv/categories/sports.m3u' },
  { id: 'iptv-org-news', kind: 'm3u', url: 'https://iptv-org.github.io/iptv/categories/news.m3u' },
  { id: 'iptv-org-movies', kind: 'm3u', url: 'https://iptv-org.github.io/iptv/categories/movies.m3u' },
  { id: 'iptv-org-kids', kind: 'm3u', url: 'https://iptv-org.github.io/iptv/categories/kids.m3u' },
  { id: 'iptv-org-music', kind: 'm3u', url: 'https://iptv-org.github.io/iptv/categories/music.m3u' },
  { id: 'iptv-org-doc', kind: 'm3u', url: 'https://iptv-org.github.io/iptv/categories/documentary.m3u' },
  {
    id: 'free-tv-br',
    kind: 'm3u',
    url: 'https://raw.githubusercontent.com/Free-TV/IPTV/master/playlists/playlist_brazil.m3u8',
    country: 'BR',
  },
  { id: 'm3u8-player', kind: 'page', url: 'https://m3u8-player.net/pt-BR/free-brazil-iptv-playlist/', country: 'BR' },
]

const OPEN_BR = [
  'globo', 'sbt', 'record', 'band', 'redetv', 'tv brasil', 'tv cultura', 'cultura',
  'camara', 'câmara', 'senado', 'canal gov', 'futura', 'tv escola', 'educacao',
]

const BR_HINTS = [
  'globo', 'sbt', 'record', 'band', 'redetv', 'tv brasil', 'tv cultura', 'camara',
  'câmara', 'senado', 'canal gov', 'futura', 'uol', 'jovem pan', 'cnn brasil',
  'bandnews', 'globonews', 'espn', 'sportv', 'premiere', 'cartoon', 'discovery',
  'history', 'national geographic', 'axn', 'warner', 'universal', 'comedy central',
  'paramount', 'sony', 'mtv', 'multishow', 'gnt', 'megapix', 'telecine', 'space',
  'tnt', 'band sports', 'off', 'fish tv', 'canal rural', 'agro', 'shoptime',
  'aparecida', 'canção nova', 'rede vida', 'gospel', 'rit', 'caze', 'cazé',
  'loading', 'woohoo', 'bis', 'music box', 'play tv', 'brasil', 'brazil',
]

async function get(url, timeoutMs = 20000) {
  const ctrl = new AbortController()
  const t = setTimeout(() => ctrl.abort(), timeoutMs)
  try {
    const r = await fetch(url, {
      signal: ctrl.signal,
      redirect: 'follow',
      headers: { 'User-Agent': UA, Accept: '*/*' },
    })
    return r
  } finally {
    clearTimeout(t)
  }
}

function parseM3U(text, sourceId, country) {
  const out = []
  const lines = text.split(/\r?\n/)
  for (let i = 0; i < lines.length; i++) {
    if (!lines[i].startsWith('#EXTINF')) continue
    const hdr = lines[i]
    /*
      O NOME É O QUE VEM DEPOIS DA ÚLTIMA ASPAS, não depois da primeira vírgula.

      Alguns provedores põem um User-Agent inteiro dentro de um atributo
      entre aspas, e ele contém vírgulas:

        #EXTINF:-1 tvg-logo="..." http-user-agent="Mozilla/5.0 (Linux; Android 13)
        AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Safari/537.36"
        group-title="Kids",Nickelodeon (Brazil)

      Cortar na primeira vírgula devolvia
      `like Gecko) Chrome/149.0.0.0 Safari/537.36" group-title="Kids",Nickelodeon`
      como nome do canal — 126 canais ficaram assim na primeira importação.
      A última aspas fecha todos os atributos; o nome começa na vírgula
      seguinte.
    */
    const lastQuote = hdr.lastIndexOf('"')
    const commaAt = hdr.indexOf(',', lastQuote + 1)
    const name = commaAt >= 0 ? hdr.slice(commaAt + 1).trim() : ''
    const logo = /tvg-logo="([^"]*)"/.exec(hdr)?.[1] || ''
    const group = /group-title="([^"]*)"/.exec(hdr)?.[1] || ''
    const tvgId = /tvg-id="([^"]*)"/.exec(hdr)?.[1] || ''
    let j = i + 1
    while (j < lines.length && (!lines[j].trim() || lines[j].startsWith('#'))) j++
    if (j < lines.length) {
      out.push({ name, url: lines[j].trim(), logo, group, tvgId, source: sourceId, country })
      i = j
    }
  }
  return out
}

/** Testa reprodução real: manifesto → variante → primeiro segmento. */
async function probe(ch) {
  if (!/^https?:\/\//i.test(ch.url)) return { ...ch, status: 'bad-url' }
  let url = ch.url
  try {
    let r = await get(url, 12000)
    if (!r.ok) return { ...ch, status: `http-${r.status}` }
    let text = await r.text()
    if (!text.includes('#EXTM3U')) return { ...ch, status: 'no-manifest' }

    if (text.includes('#EXT-X-STREAM-INF')) {
      const variants = text.split(/\r?\n/).map((l) => l.trim()).filter((l) => l && !l.startsWith('#'))
      if (!variants.length) return { ...ch, status: 'master-empty' }
      url = new URL(variants[0], url).toString()
      r = await get(url, 12000)
      if (!r.ok) return { ...ch, status: 'variant-fail' }
      text = await r.text()
      if (!text.includes('#EXTM3U')) return { ...ch, status: 'variant-fail' }
    }

    const segs = text.split(/\r?\n/).map((l) => l.trim()).filter((l) => l && !l.startsWith('#'))
    if (!segs.length) return { ...ch, status: 'no-segments' }
    const segUrl = new URL(segs[0], url).toString()

    const sr = await get(segUrl, 15000)
    if (!sr.ok) return { ...ch, status: 'segment-fail' }
    const buf = Buffer.from(await sr.arrayBuffer())
    if (!buf.length) return { ...ch, status: 'segment-empty' }

    const isTs = buf[0] === 0x47
    const head = buf.subarray(0, 300).toString('latin1')
    const isMp4 = head.includes('ftyp') || head.includes('styp') || head.includes('moof')
    if (!isTs && !isMp4) return { ...ch, status: 'segment-not-video' }

    return { ...ch, status: 'OK', playUrl: url, bytes: buf.length }
  } catch {
    return { ...ch, status: 'error' }
  }
}

function normName(n) {
  return n
    .normalize('NFKD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/\([^)]*\)/g, '')
    .replace(/\[[^\]]*\]/g, '')
    .replace(/\b(hd|sd|fhd|uhd|4k|1080p|720p|480p|360p|240p)\b/gi, '')
    .replace(/[^a-z0-9]+/gi, ' ')
    .trim()
    .toLowerCase()
}

function cleanName(n) {
  return n
    .replace(/\s*\([^)]*(?:p|HD|SD|4K|Geo|Not 24)[^)]*\)/gi, '')
    .replace(/\s*\[[^\]]*\]/g, '')
    .trim()
}

function isBrazilian(ch) {
  if (ch.country === 'BR') return true
  const n = ch.name.toLowerCase()
  if (n.includes('brazil') || n.includes('brasil')) return true
  return BR_HINTS.some((k) => n.includes(k))
}

function categorize(ch) {
  const g = (ch.group || '').toLowerCase()
  const n = ch.name.toLowerCase()
  if (/sport/.test(g) || /espn|sportv|premiere|sports|futebol|football|nba|nfl|ufc|combate/.test(n)) {
    if (/futebol|football|premiere|sportv|espn|combate|futbol/.test(n)) return 'Futebol'
    return 'Esportes'
  }
  if (/news|notic/.test(g) || /news|noticias|notícias|cnn|globonews|bandnews|jornal/.test(n)) return 'Notícias'
  if (/kid|anim/.test(g) || /kids|cartoon|gloob|disney|nick|boomerang|baby|infantil/.test(n)) return 'Infantil'
  if (/movie/.test(g) || /cinema|movie|film|telecine|megapix|hbo|star channel/.test(n)) return 'Filmes'
  if (/series/.test(g)) return 'Séries'
  if (/document/.test(g) || /discovery|history|national geographic|natgeo|document/.test(n)) return 'Documentários'
  if (/music/.test(g) || /music|mtv|kpop|radio|rádio/.test(n)) return 'Música'
  return 'Variedades'
}

async function main() {
  const args = process.argv.slice(2)
  const limitArg = args.indexOf('--limit')
  const limit = limitArg >= 0 ? Number(args[limitArg + 1]) : 0
  const outArg = args.indexOf('--out')
  const outPath = outArg >= 0 ? args[outArg + 1] : join(ROOT, 'server', 'data', 'live-channels.json')

  const raw = []
  for (const src of SOURCES) {
    try {
      const r = await get(src.url, 30000)
      if (!r.ok) {
        console.log(`  ${src.id}: HTTP ${r.status} — ignorada`)
        continue
      }
      const body = await r.text()
      if (src.kind === 'm3u') {
        const got = parseM3U(body, src.id, src.country)
        raw.push(...got)
        console.log(`  ${src.id}: ${got.length} canais`)
      } else {
        const urls = [...new Set(body.match(/https?:\/\/[^"'\s<>]+\.m3u8?/g) || [])]
        for (const u of urls) raw.push({ name: '', url: u, logo: '', group: '', tvgId: '', source: src.id, country: src.country })
        console.log(`  ${src.id}: ${urls.length} links`)
      }
    } catch (e) {
      console.log(`  ${src.id}: falhou (${e.message})`)
    }
  }

  // Dedupe por URL
  const byUrl = new Map()
  for (const c of raw) if (!byUrl.has(c.url)) byUrl.set(c.url, c)
  let list = [...byUrl.values()]
  console.log(`\nbrutos: ${raw.length} · únicos por URL: ${list.length}`)

  if (limit > 0) list = list.slice(0, limit)

  // Teste de reprodução, com concorrência limitada
  console.log(`\ntestando reprodução de ${list.length} canais...`)
  const results = []
  const CONC = 24
  for (let i = 0; i < list.length; i += CONC) {
    const batch = list.slice(i, i + CONC)
    const done = await Promise.all(batch.map(probe))
    results.push(...done)
    if ((i + CONC) % 240 === 0 || i + CONC >= list.length) {
      const ok = results.filter((r) => r.status === 'OK').length
      console.log(`  ${Math.min(i + CONC, list.length)}/${list.length} · ok=${ok}`)
    }
  }

  const working = results.filter((r) => r.status === 'OK')
  console.log(`\nreproduzindo: ${working.length}`)

  /*
    SÓ HTTPS.

    O proxy do servidor (`isAllowedLiveHost`) exige `https:` — é uma decisão
    de segurança, não um detalhe: um manifesto em http pode ser alterado no
    caminho e apontar para qualquer host. Um canal http, portanto, NUNCA
    reproduziria no app; mantê-lo no catálogo só produziria card que não abre.
    Na primeira importação isso descartou 340 canais.
  */
  const httpsOnly = working.filter((c) => /^https:\/\//i.test(c.playUrl || c.url))
  console.log(`após exigir https: ${httpsOnly.length} (descartados ${working.length - httpsOnly.length})`)

  // Dedupe por nome normalizado, mantendo o de maior segmento
  const byName = new Map()
  for (const c of httpsOnly) {
    const k = normName(c.name) || c.url
    const prev = byName.get(k)
    if (!prev || (c.bytes || 0) > (prev.bytes || 0)) byName.set(k, c)
  }
  const final = [...byName.values()]
  console.log(`após dedupe por nome: ${final.length}`)

  const channels = final.map((c) => {
    const br = isBrazilian(c)
    let category = categorize(c)
    if (br && category === 'Variedades') category = 'Brasil'
    const n = c.name.toLowerCase()
    return {
      id: normName(c.name).replace(/[^a-z0-9]+/g, '-').slice(0, 60) || 'canal',
      name: cleanName(c.name) || 'Canal',
      url: c.playUrl || c.url,
      logo: c.logo || '',
      category,
      country: br ? 'BR' : 'INT',
      open: br && OPEN_BR.some((k) => n.includes(k)),
      source: c.source,
      tvgId: c.tvgId || '',
    }
  })

  // ids únicos
  const seen = new Set()
  for (const c of channels) {
    const base = c.id
    let i = 2
    while (seen.has(c.id)) c.id = `${base}-${i++}`
    seen.add(c.id)
  }

  const payload = { generatedAt: new Date().toISOString(), channels }
  mkdirSync(dirname(outPath), { recursive: true })
  writeFileSync(outPath, JSON.stringify(payload), 'utf8')

  const br = channels.filter((c) => c.country === 'BR').length
  console.log(`\ngravado: ${outPath}`)
  console.log(`  total ${channels.length} · Brasil ${br} · internacionais ${channels.length - br}`)
  const byCat = {}
  for (const c of channels) byCat[c.category] = (byCat[c.category] || 0) + 1
  console.log('  por categoria:', byCat)
}

main().catch((e) => {
  console.error(e)
  process.exit(1)
})
