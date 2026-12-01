#!/usr/bin/env node
/**
 * SONDAGEM — onde estão os itens em 1080p/4K no Internet Archive?
 *
 * Não presume. Pega amostras de cada coleção, escolhe o melhor arquivo de
 * cada item e roda `ffprobe` para medir a altura REAL. O objetivo é descobrir
 * empiricamente qual coleção rende mais Full HD / 4K, antes de importar em
 * massa.
 *
 * Uso: node scripts/sondar-resolucao-archive.mjs [amostras_por_colecao]
 */
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'

const execFileAsync = promisify(execFile)
const UA = 'MovieFlix/1.0 (catalogo licenciado)'
const AMOSTRA = Number(process.argv[2]) || 8

const COLECOES = ['opensource_movies', 'moviesandfilms', 'feature_films', 'classic_tv', 'prelinger']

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
      ['-v', 'error', '-select_streams', 'v:0', '-show_entries', 'stream=codec_name,width,height',
       '-of', 'csv=p=0', '-rw_timeout', '15000000', url],
      { timeout: 50000, maxBuffer: 1 << 20 },
    )
    const [codec, w, h] = String(stdout).trim().split('\n')[0].split(',')
    if (codec && Number(w) > 0 && Number(h) > 0) return { ok: true, codec, width: +w, height: +h }
    return { ok: false }
  } catch {
    return { ok: false }
  }
}

function melhorArquivo(files) {
  const rank = { 'h.264 ia': 100, 'h.264': 90, 'mpeg4': 70, '512kb mpeg4': 40, 'ogg video': 20,
                 'matroska': 85, 'webm': 60, 'h.264 hd': 95 }
  let melhor = null
  for (const f of files ?? []) {
    const nome = String(f.name ?? '')
    if (!/\.(mp4|m4v|webm|ogv|mkv)$/i.test(nome)) continue
    const p = rank[String(f.format ?? '').toLowerCase()]
    if (!p) continue
    const alt = Number(f.height) || 0
    const cand = { nome, p, alt, size: Number(f.size) || 0 }
    if (!melhor || cand.p > melhor.p || (cand.p === melhor.p && cand.alt > melhor.alt)) melhor = cand
  }
  return melhor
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
    console.log(`${col}: busca falhou — ${e.message}`)
    continue
  }

  const alturas = []
  let medidos = 0
  for (const doc of docs) {
    let meta
    try { meta = await fetchJson(`https://archive.org/metadata/${encodeURIComponent(doc.identifier)}`, 25000) }
    catch { continue }
    const arq = melhorArquivo(meta.files)
    if (!arq) continue
    const url = `https://archive.org/download/${encodeURIComponent(doc.identifier)}/${encodeURIComponent(arq.nome)}`
    const m = await medir(url)
    if (!m.ok) continue
    medidos++
    alturas.push(m.height)
  }

  alturas.sort((a, b) => b - a)
  const max = alturas[0] ?? 0
  const hd = alturas.filter((h) => h >= 1080).length
  console.log(
    `${col.padEnd(18)} amostra=${docs.length} medidos=${medidos} max=${max}p ` +
    `>=1080p=${hd} alturas=[${alturas.slice(0, 8).join(',')}]`,
  )
}
