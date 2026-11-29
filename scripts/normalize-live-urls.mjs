#!/usr/bin/env node
/**
 * NORMALIZA URLs DE SESSÃO NO CATÁLOGO DA TV AO VIVO
 *
 *   node scripts/normalize-live-urls.mjs [--apply]
 *
 * Muitos canais foram importados com a URL de um `chunklist_w<id>.m3u8` — a
 * playlist de mídia de UMA sessão do Wowza/Streamlock. Essa URL carrega um
 * `w<id>` que o servidor emite por sessão: quando a sessão morre, o chunklist
 * passa a responder 403 e o canal para de tocar, mesmo com o master intacto.
 *
 * O master `playlist.m3u8` do MESMO diretório não tem sessão: ele emite um
 * chunklist novo a cada requisição. Trocar um pelo outro conserta o canal de
 * forma permanente, sem mudar de host nem de emissora.
 *
 * Só reescreve quando o master responde 200 com `#EXTM3U`. Se o master não
 * existir, a URL original é mantida.
 */
import { readFileSync, writeFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const ROOT = join(here, '..')
const CATALOG = join(ROOT, 'server', 'data', 'live-channels.json')
const APPLY = process.argv.includes('--apply')

const UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'

async function get(url, ua = UA) {
  const ctrl = new AbortController()
  const t = setTimeout(() => ctrl.abort(), 12_000)
  try {
    return await fetch(url, {
      signal: ctrl.signal,
      redirect: 'follow',
      headers: { 'User-Agent': ua, Accept: '*/*' },
    })
  } finally {
    clearTimeout(t)
  }
}

async function getAny(url) {
  try {
    return await get(url)
  } catch {
    return await get(url, 'Mozilla/5.0')
  }
}

/** `…/chunklist_w123.m3u8` → `…/playlist.m3u8` (mesmo diretório). */
function masterFor(url) {
  try {
    const u = new URL(url)
    if (!/chunklist_w\d+\.m3u8$/i.test(u.pathname)) return null
    u.pathname = u.pathname.replace(/chunklist_w\d+\.m3u8$/i, 'playlist.m3u8')
    u.search = ''
    return u.toString()
  } catch {
    return null
  }
}

const raw = JSON.parse(readFileSync(CATALOG, 'utf8'))
const list = Array.isArray(raw) ? raw : raw.channels || []

const targets = list.filter((c) => masterFor(c.url))
console.log(`${targets.length} canais com URL de sessão (chunklist_w…).\n`)

let fixed = 0
let kept = 0
const changes = []

let i = 0
async function worker() {
  while (i < targets.length) {
    const c = targets[i++]
    const master = masterFor(c.url)
    let ok = false
    try {
      const res = await getAny(master)
      if (res.ok) {
        const text = await res.text()
        ok = text.includes('#EXTM3U')
      }
    } catch {
      ok = false
    }
    if (ok) {
      changes.push({ id: c.id, name: c.name, from: c.url, to: master })
      c.url = master
      c.source = `${c.source || 'catálogo'} · master normalizado`
      fixed++
      console.log(`OK  ${c.name.padEnd(30)} → playlist.m3u8`)
    } else {
      kept++
      console.log(`--  ${c.name.padEnd(30)} master indisponível, mantido`)
    }
  }
}
await Promise.all(Array.from({ length: 6 }, worker))

console.log(`\n${fixed} normalizados, ${kept} mantidos.`)

if (APPLY) {
  const payload = Array.isArray(raw)
    ? list
    : { ...raw, normalizedAt: new Date().toISOString(), channels: list }
  writeFileSync(CATALOG, JSON.stringify(payload, null, 1))
  writeFileSync(
    join(ROOT, 'qa', 'live-normalize-report.json'),
    JSON.stringify({ generatedAt: new Date().toISOString(), fixed, kept, changes }, null, 1),
  )
  console.log('Catálogo atualizado.')
}
