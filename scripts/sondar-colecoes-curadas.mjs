#!/usr/bin/env node
/**
 * SONDAGEM POR COLEÇÃO CURADA — onde está 1080p+ com licença plausível?
 *
 * A varredura de `opensource_movies` acha 1080p, mas o acervo é caótico:
 * uploads de terceiros com "Creative Commons" marcado por engano, rip de
 * série comercial, live de stream. Não serve para um catálogo público.
 *
 * Aqui testamos coleções CURADAS (instituição/projeto que detém o material),
 * onde a licença declarada tem valor probatório maior.
 */
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'

const execFileAsync = promisify(execFile)
const UA = 'MovieFlix/1.0 (catalogo licenciado)'
const AMOSTRA = Number(process.argv[2]) || 8

const COLECOES = (
  process.argv[3] ??
  'artsandmusicvideos,nasa,machinima,computerchronicles,prelinger,classic_tv'
).split(',')

async function fetchJson(url, ms = 30000) {
  const c = new AbortController()
  const t = setTimeout(() => c.abort(), ms)
  try {
    const r = await fetch(url, { signal: c.signal, headers: { 'User-Agent': UA } })
    if (!r.ok) throw new Error(`HTTP ${r.status}`)
    return await r.json()
  } finally {
    clearTimeout(t)
  }
}

async function medir(url) {
  try {
    const { stdout } = await execFileAsync(
      'ffprobe',
      ['-v', 'error', '-select_streams', 'v:0',
       '-show_entries', 'stream=codec_name,width,height:format=duration',
       '-of', 'default=nw=1', '-rw_timeout', '15000000', url],
      { timeout: 50000, maxBuffer: 1 << 20 },
    )
    const t = String(stdout)
    const g = (k) => Number((new RegExp(`^${k}=(.*)$`, 'm').exec(t)?.[1] ?? '')) || 0
    const codec = (new RegExp('^codec_name=(.*)$', 'm').exec(t)?.[1] ?? '').trim()
    if (!codec || !g('width') || !g('height')) return { ok: false }
    return { ok: true, codec, width: g('width'), height: g('height'), duration: Math.round(g('duration')) }
  } catch {
    return { ok: false }
  }
}

const FORMATOS = { 'h.264 hd': 100, 'h.264 ia': 100, 'h.264': 95, matroska: 90, mpeg4: 70, webm: 60, '512kb mpeg4': 30, 'ogg video': 20 }
function melhor(files) {
  let m = null
  for (const f of files ?? []) {
    if (!/\.(mp4|m4v|webm|ogv|mkv)$/i.test(String(f.name ?? ''))) continue
    const p = FORMATOS[String(f.format ?? '').toLowerCase()]
    if (!p) continue
    const c = { nome: f.name, p, size: Number(f.size) || 0 }
    if (!m || c.p > m.p || (c.p === m.p && c.size > m.size)) m = c
  }
  return m
}

for (const col of COLECOES) {
  const q = encodeURIComponent(`collection:${col} AND mediatype:movies AND licenseurl:*creativecommons*`)
  let docs = []
  try {
    const d = await fetchJson(
      `https://archive.org/advancedsearch.php?q=${q}` +
      `&fl%5B%5D=identifier&sort%5B%5D=downloads+desc&rows=${AMOSTRA}&page=1&output=json`,
    )
    docs = d?.response?.docs ?? []
  } catch (e) {
    console.log(`${col.padEnd(20)} busca falhou: ${e.message}`)
    continue
  }

  const alturas = []
  const titulos = []
  for (const doc of docs) {
    let meta
    try { meta = await fetchJson(`https://archive.org/metadata/${encodeURIComponent(doc.identifier)}`, 25000) } catch { continue }
    const arq = melhor(meta.files)
    if (!arq) continue
    const url = `https://archive.org/download/${encodeURIComponent(doc.identifier)}/${encodeURIComponent(arq.nome)}`
    const m = await medir(url)
    if (!m.ok) continue
    alturas.push(m.height)
    if (m.height >= 1080 && m.duration >= 300 && m.width > m.height) {
      titulos.push(`${m.height}p ${m.width}x${m.height} ${m.duration}s ${String(meta.metadata?.title ?? doc.identifier).slice(0, 50)}`)
    }
  }
  alturas.sort((a, b) => b - a)
  const hd = alturas.filter((h) => h >= 1080).length
  console.log(
    `${col.padEnd(20)} amostra=${String(docs.length).padStart(2)} medidos=${String(alturas.length).padStart(2)} ` +
    `max=${alturas[0] ?? 0}p >=1080p=${hd}`,
  )
  for (const t of titulos.slice(0, 4)) console.log(`    ✓ ${t}`)
}
