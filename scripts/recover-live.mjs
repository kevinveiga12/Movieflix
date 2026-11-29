#!/usr/bin/env node
/**
 * RECUPERAÇÃO DE CANAIS DA TV AO VIVO
 *
 *   node scripts/recover-live.mjs [--only id1,id2] [--limit N] [--out caminho]
 *                                 [--apply] [--concurrency N]
 *
 * O que faz, por canal:
 *
 *   1. SONDA a URL atual de verdade: manifesto → variante → PRIMEIRO SEGMENTO,
 *      conferindo bytes de vídeo (0x47 de MPEG-TS, `ftyp`/`styp`/`moof` de fMP4).
 *      HTTP 200 com HTML de erro NÃO conta como funcionando.
 *
 *   2. Se falhar, tenta CANDIDATOS derivados da própria URL, sem inventar host:
 *        - o master `playlist.m3u8` do mesmo diretório/smil (o caso mais comum:
 *          a URL guardada é um `chunklist_w…_b…m3u8?nimblesessionid=…` cuja
 *          sessão expira; o master emite uma nova a cada requisição);
 *        - `index.m3u8` / `master.m3u8` do mesmo diretório;
 *        - para URLs `…/smil:xxx.smil/chunklist…`, o `…/smil:xxx.smil/playlist.m3u8`.
 *      Todos ficam no MESMO host da URL original — nada de host novo.
 *
 *   3. Se ainda falhar, consulta o catálogo público do iptv-org (API) pelo
 *      `tvg-id` e pelo nome normalizado, e testa os streams que ele indica.
 *      Só aceita o que reproduz de verdade.
 *
 *   4. Classifica o canal num status VERDADEIRO:
 *        FUNCIONANDO                  — a URL original reproduz
 *        FONTE ALTERNATIVA            — outra URL reproduz (registra qual)
 *        TEMPORARIAMENTE INDISPONÍVEL — host respondeu, mas sem vídeo agora
 *        SEM FONTE COMPATÍVEL         — nada reproduziu
 *        REQUER APLICATIVO OU ASSINATURA OFICIAL — emissora sem HLS aberto
 *
 *   5. Com `--apply`, grava `server/data/live-channels.json` com a melhor URL
 *      encontrada, preservando `source`, `verifiedAt` e o histórico do teste.
 *      Nunca duplica canal: a chave é o `id`.
 *
 * Nada aqui contorna DRM, quebra autenticação ou usa playlist pirata: só
 * testa endpoints HLS públicos e abertos.
 */
import { readFileSync, writeFileSync, existsSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const ROOT = join(here, '..')
const CATALOG = join(ROOT, 'server', 'data', 'live-channels.json')

const UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'

const args = process.argv.slice(2)
const argVal = (name, def) => {
  const i = args.indexOf(name)
  return i >= 0 ? args[i + 1] : def
}
const ONLY = argVal('--only', null)
const LIMIT = Number(argVal('--limit', '0')) || Infinity
const OUT = argVal('--out', join(ROOT, 'qa', 'live-recovery-report.json'))
const APPLY = args.includes('--apply')
const CONCURRENCY = Number(argVal('--concurrency', '8')) || 8
const TIMEOUT = 12_000

/* ───────────────────────────── HTTP ───────────────────────────── */

async function get(url, { range, ua } = {}) {
  const ctrl = new AbortController()
  const t = setTimeout(() => ctrl.abort(), TIMEOUT)
  try {
    return await fetch(url, {
      signal: ctrl.signal,
      redirect: 'follow',
      headers: {
        'User-Agent': ua || UA,
        Accept: '*/*',
        ...(range ? { Range: range } : {}),
      },
    })
  } finally {
    clearTimeout(t)
  }
}

/**
 * Alguns servidores (logicahost, por exemplo) derrubam a conexão quando veem
 * o User-Agent completo do Chrome e só respondem ao UA curto. Não é bloqueio
 * de conteúdo: é filtro de assinatura de cliente. Tentamos os dois.
 */
const UA_FALLBACK = 'Mozilla/5.0'

async function getAny(url, opts = {}) {
  try {
    return await get(url, opts)
  } catch (e) {
    if (opts.ua) throw e
    return await get(url, { ...opts, ua: UA_FALLBACK })
  }
}

/* ──────────────────────── HLS helpers ─────────────────────────── */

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
  for (const raw of text.split('\n')) {
    const l = raw.trim()
    if (!l || l.startsWith('#')) continue
    try {
      return new URL(l, base).toString()
    } catch {
      return null
    }
  }
  return null
}

/** Bytes de vídeo de verdade? MPEG-TS (0x47) ou fMP4 (ftyp/styp/moof). */
function looksLikeVideo(buf) {
  if (!buf || buf.byteLength < 188) return false
  const b = new Uint8Array(buf)
  if (b[0] === 0x47) return true
  const tag = String.fromCharCode(b[4], b[5], b[6], b[7])
  return tag === 'ftyp' || tag === 'styp' || tag === 'moof'
}

/**
 * Sonda uma URL HLS de ponta a ponta.
 * Devolve { ok, state, detail, manifestStatus, segmentStatus, segmentBytes, ms }
 */
async function probeUrl(url) {
  const out = {
    ok: false,
    state: 'erro_conexao',
    detail: '',
    manifestStatus: null,
    segmentStatus: null,
    segmentBytes: 0,
    ms: 0,
  }
  const t0 = Date.now()
  try {
    let res = await getAny(url)
    out.manifestStatus = res.status
    /*
      Um 403 isolado costuma ser rajada/geo, não bloqueio real. Uma segunda
      tentativa depois de uma pausa curta evita marcar canal bom como morto.
    */
    if (res.status === 403 || res.status === 429) {
      await new Promise((r) => setTimeout(r, 2500))
      res = await getAny(url)
      out.manifestStatus = res.status
    }
    if (!res.ok) {
      out.state =
        res.status === 404
          ? 'fonte_invalida'
          : res.status === 403 || res.status === 401
            ? 'acesso_nao_autorizado'
            : 'temporariamente_indisponivel'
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

    let mediaUrl = res.url || url
    const variant = firstVariant(text, mediaUrl)
    if (variant) {
      mediaUrl = variant
      res = await getAny(variant)
      if (!res.ok) {
        out.state = 'temporariamente_indisponivel'
        out.detail = `variante HTTP ${res.status}`
        out.ms = Date.now() - t0
        return out
      }
      text = await res.text()
      mediaUrl = res.url || variant
    }

    const seg = firstSegment(text, mediaUrl)
    if (!seg) {
      out.state = 'formato_incompativel'
      out.detail = 'playlist sem segmento'
      out.ms = Date.now() - t0
      return out
    }

    /*
      ALGUNS CDNs (wisestream, por exemplo) devolvem uma playlist com
      segmentos que já saíram da janela: o primeiro dá 404 e o último é o que
      existe. Tentamos o primeiro, depois o ÚLTIMO da lista.
    */
    const segs = text
      .split('\n')
      .map((l) => l.trim())
      .filter((l) => l && !l.startsWith('#'))
      .map((l) => {
        try {
          return new URL(l, mediaUrl).toString()
        } catch {
          return null
        }
      })
      .filter(Boolean)

    const tries = [segs[0], segs[segs.length - 1]].filter(Boolean)
    let lastStatus = null
    for (const candidate of tries) {
      const sres = await getAny(candidate, { range: 'bytes=0-65535' })
      lastStatus = sres.status
      out.segmentStatus = sres.status
      if (!sres.ok && sres.status !== 206) continue
      const buf = await sres.arrayBuffer()
      out.segmentBytes = buf.byteLength
      if (!looksLikeVideo(buf)) continue
      out.ok = true
      out.state = 'funcionando'
      out.detail = `${buf.byteLength} B de vídeo no segmento`
      out.ms = Date.now() - t0
      return out
    }

    out.state = 'temporariamente_indisponivel'
    out.detail = `segmento HTTP ${lastStatus}`
    out.ms = Date.now() - t0
    return out
  } catch (e) {
    out.state = e?.name === 'AbortError' ? 'temporariamente_indisponivel' : 'erro_conexao'
    out.detail = e?.name === 'AbortError' ? 'timeout' : String(e?.message || e).slice(0, 120)
  }
  out.ms = Date.now() - t0
  return out
}

/* ─────────────────── candidatos derivados da URL ──────────────── */

/**
 * URLs alternativas no MESMO host, derivadas do caminho atual.
 * A ordem importa: master primeiro (é o que emite sessão nova).
 */
function candidateUrls(url) {
  const out = []
  let p
  try {
    p = new URL(url)
  } catch {
    return out
  }
  const origin = p.origin
  const path = p.pathname

  // …/smil:canal.smil/chunklist_w…m3u8  →  …/smil:canal.smil/playlist.m3u8
  const smil = path.match(/^(.*\/smil:[^/]+\.smil)\//)
  if (smil) {
    out.push(`${origin}${smil[1]}/playlist.m3u8`)
    out.push(`${origin}${smil[1]}/index.m3u8`)
  }

  const dir = path.replace(/\/[^/]*$/, '/')
  out.push(`${origin}${dir}playlist.m3u8`)
  out.push(`${origin}${dir}index.m3u8`)
  out.push(`${origin}${dir}master.m3u8`)

  // Remove a query (sessão expirada) mantendo o caminho.
  if (p.search) out.push(`${origin}${path}`)

  return [...new Set(out)].filter((u) => u !== url)
}

/* ───────────────────── catálogo público iptv-org ──────────────── */

let iptvIndex = null
async function loadIptvIndex() {
  if (iptvIndex) return iptvIndex
  iptvIndex = { byId: new Map(), byName: new Map() }
  const feeds = [
    'https://iptv-org.github.io/iptv/countries/br.m3u',
    'https://iptv-org.github.io/iptv/countries/pt.m3u',
    'https://iptv-org.github.io/iptv/countries/us.m3u',
  ]
  for (const feed of feeds) {
    try {
      const res = await get(feed)
      if (!res.ok) continue
      const text = await res.text()
      const lines = text.split('\n')
      let meta = null
      for (const raw of lines) {
        const line = raw.trim()
        if (line.startsWith('#EXTINF')) {
          const id = (line.match(/tvg-id="([^"]*)"/) || [])[1] || ''
          const name = (line.split(',').pop() || '').trim()
          meta = { id, name }
        } else if (line && !line.startsWith('#') && meta) {
          if (meta.id) {
            if (!iptvIndex.byId.has(meta.id)) iptvIndex.byId.set(meta.id, [])
            iptvIndex.byId.get(meta.id).push(line)
          }
          const key = normName(meta.name)
          if (key) {
            if (!iptvIndex.byName.has(key)) iptvIndex.byName.set(key, [])
            iptvIndex.byName.get(key).push(line)
          }
          meta = null
        }
      }
    } catch {
      /* feed indisponível: seguimos com os outros */
    }
  }
  return iptvIndex
}

function normName(s) {
  return String(s || '')
    .toLowerCase()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/\([^)]*\)/g, '')
    .replace(/\b(hd|sd|fhd|uhd|4k|720p|1080p|br|brasil|brazil)\b/g, '')
    .replace(/[^a-z0-9]+/g, ' ')
    .trim()
}

/* ───────────────────────── recuperação ────────────────────────── */

async function recover(channel) {
  const rec = {
    id: channel.id,
    name: channel.name,
    category: channel.category,
    country: channel.country || '',
    originalUrl: channel.url || '',
    status: 'SEM FONTE COMPATÍVEL',
    chosenUrl: '',
    via: '',
    attempts: [],
    ms: 0,
  }
  const t0 = Date.now()

  // Canal que a curadoria marcou como "só no app oficial" não tem URL.
  if (!channel.url) {
    rec.status = 'REQUER APLICATIVO OU ASSINATURA OFICIAL'
    rec.via = 'curadoria: sem HLS aberto'
    rec.ms = Date.now() - t0
    return rec
  }

  // 1. URL original
  const first = await probeUrl(channel.url)
  rec.attempts.push({ url: channel.url, ...first })
  if (first.ok) {
    rec.status = 'FUNCIONANDO'
    rec.chosenUrl = channel.url
    rec.via = 'url original'
    rec.ms = Date.now() - t0
    return rec
  }

  // 2. Candidatos no mesmo host
  for (const cand of candidateUrls(channel.url)) {
    const r = await probeUrl(cand)
    rec.attempts.push({ url: cand, ...r })
    if (r.ok) {
      rec.status = 'FONTE ALTERNATIVA'
      rec.chosenUrl = cand
      rec.via = 'master do mesmo host'
      rec.ms = Date.now() - t0
      return rec
    }
  }

  // 3. Catálogo público iptv-org (tvg-id, depois nome)
  try {
    const idx = await loadIptvIndex()
    const pool = []
    if (channel.tvgId && idx.byId.has(channel.tvgId)) pool.push(...idx.byId.get(channel.tvgId))
    const key = normName(channel.name)
    if (key && idx.byName.has(key)) pool.push(...idx.byName.get(key))
    for (const cand of [...new Set(pool)].slice(0, 4)) {
      if (cand === channel.url) continue
      const r = await probeUrl(cand)
      rec.attempts.push({ url: cand, ...r })
      if (r.ok) {
        rec.status = 'FONTE ALTERNATIVA'
        rec.chosenUrl = cand
        rec.via = 'catálogo público iptv-org'
        rec.ms = Date.now() - t0
        return rec
      }
    }
  } catch {
    /* índice indisponível: não é fatal */
  }

  // 4. Nada reproduziu — classifica pelo motivo mais informativo
  const states = rec.attempts.map((a) => a.state)
  /*
    Um 403 NÃO significa "só no app da emissora". Streamlock/Wowza e vários
    CDNs devolvem 403 para IP de datacenter, para rajada de requisições ou
    para sessão expirada — e o canal volta sozinho minutos depois. Só
    tratamos como "requer app oficial" quando o canal NUNCA reproduziu e
    nenhuma tentativa chegou a devolver um manifesto HLS válido. Se o
    manifesto existiu (ou o canal já estava funcionando), é indisponibilidade
    temporária, não ausência de fonte.
  */
  const sawManifest = rec.attempts.some(
    (a) => a.manifestStatus === 200 && a.state !== 'formato_incompativel',
  )
  const wasWorking = channel.status === 'FUNCIONANDO' || channel.lastProbe?.status === 'FUNCIONANDO'

  if (states.includes('acesso_nao_autorizado')) {
    rec.status =
      sawManifest || wasWorking ? 'TEMPORARIAMENTE INDISPONÍVEL' : 'REQUER APLICATIVO OU ASSINATURA OFICIAL'
  } else if (states.some((s) => s === 'temporariamente_indisponivel' || s === 'erro_conexao')) {
    rec.status = 'TEMPORARIAMENTE INDISPONÍVEL'
  } else {
    rec.status = 'SEM FONTE COMPATÍVEL'
  }
  rec.ms = Date.now() - t0
  return rec
}

/* ───────────────────────────── main ───────────────────────────── */

const raw = JSON.parse(readFileSync(CATALOG, 'utf8'))
let list = Array.isArray(raw) ? raw : raw.channels || []
if (ONLY) {
  const set = new Set(ONLY.split(','))
  list = list.filter((c) => set.has(c.id))
}
list = list.slice(0, LIMIT)

console.log(`Recuperando ${list.length} canais (concorrência ${CONCURRENCY})…\n`)

const results = new Array(list.length)
let cursor = 0
let done = 0
async function worker() {
  while (cursor < list.length) {
    const i = cursor++
    const r = await recover(list[i])
    results[i] = r
    done++
    const icon = r.status === 'FUNCIONANDO' ? 'OK ' : r.status === 'FONTE ALTERNATIVA' ? 'ALT' : 'ERR'
    console.log(
      `${String(done).padStart(3)}/${list.length} ${icon} ${r.name.padEnd(32)} ${r.status.padEnd(38)} ${r.via || r.attempts.at(-1)?.detail || ''}`,
    )
  }
}
await Promise.all(Array.from({ length: CONCURRENCY }, worker))

const summary = {}
for (const r of results) summary[r.status] = (summary[r.status] || 0) + 1

console.log('\n=== RESUMO ===')
for (const [k, v] of Object.entries(summary)) console.log(`${k.padEnd(40)} ${v}`)
console.log('total'.padEnd(40), results.length)

const report = {
  generatedAt: new Date().toISOString(),
  total: results.length,
  summary,
  channels: results,
}
writeFileSync(OUT, JSON.stringify(report, null, 1))
console.log('\nRelatório salvo em', OUT)

/* ─────────────────────────── aplicar ──────────────────────────── */

if (APPLY) {
  const byId = new Map(results.map((r) => [r.id, r]))
  let changed = 0
  const next = list.map((c) => {
    const r = byId.get(c.id)
    if (!r) return c
    const updated = { ...c }
    if (r.chosenUrl && r.chosenUrl !== c.url) {
      updated.url = r.chosenUrl
      updated.source = `${c.source || 'catálogo'} · recuperado (${r.via})`
      changed++
    }
    updated.status = r.status
    updated.verifiedAt = report.generatedAt
    updated.lastProbe = {
      status: r.status,
      via: r.via,
      detail: r.attempts.at(-1)?.detail || '',
      at: report.generatedAt,
    }
    return updated
  })

  // Preserva canais fora do recorte (--only/--limit) sem tocar neles.
  const touched = new Set(list.map((c) => c.id))
  const untouched = (Array.isArray(raw) ? raw : raw.channels || []).filter((c) => !touched.has(c.id))
  const finalList = [...next, ...untouched]

  const payload = Array.isArray(raw)
    ? finalList
    : { ...raw, generatedAt: raw.generatedAt, recoveredAt: report.generatedAt, channels: finalList }
  writeFileSync(CATALOG, JSON.stringify(payload, null, 1))
  console.log(`\nCatálogo atualizado: ${changed} URL(s) trocada(s), ${finalList.length} canais no total.`)
}
