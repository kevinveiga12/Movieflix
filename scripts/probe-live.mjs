/**
 * Sonda de canais da TV ao vivo.
 *
 * Para cada canal: baixa o manifesto, resolve a primeira variante (se for
 * master), baixa o primeiro segmento e confere se veio bytes de verdade.
 *
 * Não marca como "funcionando" só porque o manifesto respondeu 200 — um
 * manifesto vazio ou um segmento 404 é canal quebrado.
 *
 * Uso: node scripts/probe-live.mjs [--limit N] [--only id1,id2] [--json out.json]
 */
import { readFileSync, writeFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const CATALOG = join(here, '..', 'server', 'data', 'live-channels.json')

const UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'

const args = process.argv.slice(2)
const limitArg = args.indexOf('--limit')
const LIMIT = limitArg >= 0 ? Number(args[limitArg + 1]) : Infinity
const onlyArg = args.indexOf('--only')
const ONLY = onlyArg >= 0 ? new Set(args[onlyArg + 1].split(',')) : null
const jsonArg = args.indexOf('--json')
const JSON_OUT = jsonArg >= 0 ? args[jsonArg + 1] : null

const TIMEOUT = 12_000

async function get(url, { range } = {}) {
  const ctrl = new AbortController()
  const t = setTimeout(() => ctrl.abort(), TIMEOUT)
  try {
    const res = await fetch(url, {
      signal: ctrl.signal,
      redirect: 'follow',
      headers: {
        'User-Agent': UA,
        Accept: '*/*',
        ...(range ? { Range: range } : {}),
      },
    })
    return res
  } finally {
    clearTimeout(t)
  }
}

/** Resolve a primeira variante de um master playlist. */
function firstVariant(text, base) {
  const lines = text.split('\n').map((l) => l.trim())
  for (let i = 0; i < lines.length; i++) {
    if (lines[i].startsWith('#EXT-X-STREAM-INF')) {
      for (let j = i + 1; j < lines.length; j++) {
        if (lines[j] && !lines[j].startsWith('#')) {
          return new URL(lines[j], base).toString()
        }
      }
    }
  }
  return null
}

/** Primeira URI de segmento (ou chave) de uma media playlist. */
function firstSegment(text, base) {
  const lines = text.split('\n').map((l) => l.trim())
  for (const l of lines) {
    if (!l || l.startsWith('#')) continue
    return new URL(l, base).toString()
  }
  return null
}

async function probe(channel) {
  const out = {
    id: channel.id,
    name: channel.name,
    category: channel.category,
    url: channel.url,
    state: 'erro_conexao',
    detail: '',
    manifestStatus: null,
    segmentStatus: null,
    segmentBytes: 0,
    ms: 0,
  }
  const t0 = Date.now()
  try {
    let res = await get(channel.url)
    out.manifestStatus = res.status
    if (!res.ok) {
      out.state = res.status === 404 ? 'fonte_invalida' : res.status === 403 ? 'acesso_nao_autorizado' : 'temporariamente_indisponivel'
      out.detail = `manifesto HTTP ${res.status}`
      out.ms = Date.now() - t0
      return out
    }
    let text = await res.text()
    if (!text.includes('#EXTM3U')) {
      out.state = 'formato_incompativel'
      out.detail = 'resposta não é playlist HLS'
      out.ms = Date.now() - t0
      return out
    }

    let mediaUrl = channel.url
    const variant = firstVariant(text, channel.url)
    if (variant) {
      mediaUrl = variant
      res = await get(variant)
      if (!res.ok) {
        out.state = 'temporariamente_indisponivel'
        out.detail = `variante HTTP ${res.status}`
        out.ms = Date.now() - t0
        return out
      }
      text = await res.text()
    }

    const seg = firstSegment(text, mediaUrl)
    if (!seg) {
      out.state = 'formato_incompativel'
      out.detail = 'playlist sem segmento'
      out.ms = Date.now() - t0
      return out
    }

    const sres = await get(seg, { range: 'bytes=0-65535' })
    out.segmentStatus = sres.status
    if (!sres.ok && sres.status !== 206) {
      out.state = 'temporariamente_indisponivel'
      out.detail = `segmento HTTP ${sres.status}`
      out.ms = Date.now() - t0
      return out
    }
    const buf = await sres.arrayBuffer()
    out.segmentBytes = buf.byteLength
    if (buf.byteLength < 1000) {
      out.state = 'temporariamente_indisponivel'
      out.detail = `segmento com ${buf.byteLength} bytes`
      out.ms = Date.now() - t0
      return out
    }
    out.state = 'funcionando'
    out.detail = `${buf.byteLength} bytes no 1º segmento`
  } catch (e) {
    out.state = e?.name === 'AbortError' ? 'temporariamente_indisponivel' : 'erro_conexao'
    out.detail = e?.name === 'AbortError' ? 'timeout' : String(e?.message || e).slice(0, 120)
  }
  out.ms = Date.now() - t0
  return out
}

const raw = JSON.parse(readFileSync(CATALOG, 'utf8'))
let list = Array.isArray(raw) ? raw : raw.channels || []
if (ONLY) list = list.filter((c) => ONLY.has(c.id))
list = list.slice(0, LIMIT)

console.log(`Sondando ${list.length} canais…\n`)

const results = []
const CONCURRENCY = 8
let i = 0
async function worker() {
  while (i < list.length) {
    const idx = i++
    const r = await probe(list[idx])
    results[idx] = r
    const icon = r.state === 'funcionando' ? 'OK ' : 'ERR'
    console.log(`${icon} ${r.name.padEnd(34)} ${r.state.padEnd(26)} ${r.detail}`)
  }
}
await Promise.all(Array.from({ length: CONCURRENCY }, worker))

const by = {}
for (const r of results) by[r.state] = (by[r.state] || 0) + 1
console.log('\n=== RESUMO ===')
console.log(by)
console.log('funcionando:', results.filter((r) => r.state === 'funcionando').length, '/', results.length)

if (JSON_OUT) {
  writeFileSync(JSON_OUT, JSON.stringify(results, null, 1))
  console.log('JSON salvo em', JSON_OUT)
}
