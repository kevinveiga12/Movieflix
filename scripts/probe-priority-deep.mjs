/**
 * Sondagem profunda dos canais prioritários — 30/11/2026 (v2).
 *
 * Correção sobre a v1: uma playlist pode ser MASTER (lista de variantes) ou
 * MÍDIA (lista de segmentos). A v1 tratava as duas como master, então numa
 * playlist de mídia ela pegava o primeiro .ts como se fosse "variante",
 * baixava binário e tentava parsear como texto — daí "Invalid URL".
 *
 * Agora: se a playlist tem #EXT-X-STREAM-INF é master (desce para a variante);
 * senão é mídia e o segmento é o ÚLTIMO da lista (borda ao vivo — o primeiro
 * já pode ter saído da janela e o CDN devolve 400/404).
 *
 * Rodar: node scripts/probe-priority-deep.mjs
 */
import { readFileSync, writeFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, join } from 'node:path'
import { resolveLiveVideo } from '../server/lib/youtube-live.js'

const here = dirname(fileURLToPath(import.meta.url))
const raw = JSON.parse(readFileSync(join(here, '..', 'server', 'data', 'live-priority.json'), 'utf8'))
const channels = raw.channels || raw

const UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'

const get = (url, range) =>
  fetch(url, {
    headers: { 'User-Agent': UA, ...(range ? { Range: range } : {}) },
    redirect: 'follow',
  })

const lines = (t) => t.split('\n').map((l) => l.trim()).filter(Boolean)
const uris = (t) => lines(t).filter((l) => !l.startsWith('#'))

/** Segue a cadeia e devolve { ok, bytes, kind, detail }. */
async function deepCheck(url) {
  try {
    const first = await get(url)
    if (!first.ok) return { ok: false, detail: `playlist HTTP ${first.status}` }
    let text = await first.text()
    if (!text.includes('#EXTM3U')) return { ok: false, detail: 'não é m3u8' }

    let base = url
    // Master → desce para a primeira variante.
    if (text.includes('#EXT-X-STREAM-INF')) {
      const v = uris(text)[0]
      if (!v) return { ok: false, detail: 'master sem variante' }
      base = new URL(v, url).toString()
      const vr = await get(base)
      if (!vr.ok) return { ok: false, detail: `variante HTTP ${vr.status}` }
      text = await vr.text()
    }

    // Playlist de mídia: último segmento = borda ao vivo.
    const segs = uris(text)
    if (!segs.length) return { ok: false, detail: 'sem segmento' }
    const segUrl = new URL(segs[segs.length - 1], base).toString()

    const seg = await get(segUrl, 'bytes=0-200000')
    if (!seg.ok) return { ok: false, detail: `segmento HTTP ${seg.status}` }
    const buf = Buffer.from(await seg.arrayBuffer())
    const isTs = buf[0] === 0x47
    const isFmp4 = buf.length > 8 && buf.slice(4, 8).toString('ascii') === 'ftyp'
    return {
      ok: buf.length > 1000,
      bytes: buf.length,
      kind: isTs ? 'MPEG-TS' : isFmp4 ? 'fMP4' : 'desconhecido',
      detail: `${buf.length} bytes, ${isTs ? 'TS' : isFmp4 ? 'fMP4' : '?'}`,
    }
  } catch (e) {
    return { ok: false, detail: e.message }
  }
}

let okCount = 0
let failCount = 0
const results = []

for (const c of channels) {
  if (c.kind === 'youtube') {
    let detail = ''
    let live = false
    try {
      const r = await resolveLiveVideo(c.youtubeHandle)
      live = Boolean(r && r.live)
      detail = live ? `AO VIVO (${r.videoId})` : 'fora do ar agora'
    } catch (e) {
      detail = `erro: ${e.message}`
    }
    results.push({ id: c.id, name: c.name, kind: 'youtube', status: c.status, live, detail })
    console.log(`  ${live ? '●' : '○'} ${c.name.padEnd(20)} [YouTube] ${detail}`)
    if (live) okCount++
    continue
  }
  if (!c.url) {
    results.push({ id: c.id, name: c.name, kind: 'none', status: c.status, detail: 'sem fonte' })
    console.log(`  ✗ ${c.name.padEnd(20)} [sem fonte] ${c.status}`)
    failCount++
    continue
  }
  const r = await deepCheck(c.url)
  results.push({ id: c.id, name: c.name, kind: 'hls', status: c.status, ok: r.ok, detail: r.detail })
  console.log(`  ${r.ok ? '✓' : '✗'} ${c.name.padEnd(20)} [HLS] ${r.detail}`)
  if (r.ok) okCount++
  else failCount++
}

console.log(`\n${okCount} reproduzindo, ${failCount} sem mídia`)
writeFileSync(join(here, '..', 'probe-priority-deep.json'), JSON.stringify(results, null, 2))
