/**
 * Teste de ponta a ponta do proxy da TV ao vivo para os canais RECUPERADOS.
 *
 * Percorre o caminho real do player (manifesto → variante → segmento) por
 * /api/live-tv/stream, com ticket assinado, e confere que veio vídeo de
 * verdade. Cobre os canais que estavam quebrados antes da recuperação.
 *
 * Uso: node scripts/test-live-recovered.mjs [--base http://127.0.0.1:3999]
 */
import { createHmac } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const ROOT = join(here, '..')

const args = process.argv.slice(2)
const baseArg = args.indexOf('--base')
const BASE = baseArg >= 0 ? args[baseArg + 1] : 'http://127.0.0.1:3999'
const SECRET = process.env.LIVE_TV_TICKET_SECRET || 'testsecret123'

const report = JSON.parse(readFileSync(join(ROOT, 'qa', 'live-recovery-report.json'), 'utf8'))
const recovered = report.channels.filter(
  (c) => c.status === 'FONTE ALTERNATIVA' || c.status === 'FUNCIONANDO',
)

function ticket(channelId) {
  const exp = Math.floor(Date.now() / 1000) + 3600
  const payload = `${channelId}.${exp}`
  const mac = createHmac('sha256', SECRET).update(payload).digest('base64url')
  return `${payload}.${mac}`
}

function proxied(channelId, uri, t) {
  const qs = new URLSearchParams({ c: channelId, t })
  if (uri) qs.set('u', uri)
  return `${BASE}/api/live-tv/stream?${qs.toString()}`
}

function firstVariant(text, base) {
  const lines = text.split('\n').map((l) => l.trim())
  for (let i = 0; i < lines.length; i++) {
    if (lines[i].startsWith('#EXT-X-STREAM-INF')) {
      for (let j = i + 1; j < lines.length; j++) {
        if (lines[j] && !lines[j].startsWith('#')) return resolve(lines[j], base)
      }
    }
  }
  return null
}

/**
 * O proxy reescreve as URIs filhas para `/api/live-tv/stream/...`. Essas são
 * relativas ao NOSSO host, não ao CDN — resolvê-las contra o CDN daria 404.
 * Aqui devolvemos a URL absoluta no host do proxy quando for o caso.
 */
function resolve(uri, cdnBase) {
  if (uri.startsWith('/api/')) return `${BASE}${uri}`
  return new URL(uri, cdnBase).toString()
}

function segments(text, base) {
  return text
    .split('\n')
    .map((l) => l.trim())
    .filter((l) => l && !l.startsWith('#'))
    .map((l) => resolve(l, base))
}

function looksLikeVideo(buf) {
  if (!buf || buf.byteLength < 188) return false
  const b = new Uint8Array(buf)
  if (b[0] === 0x47) return true
  const tag = String.fromCharCode(b[4], b[5], b[6], b[7])
  return tag === 'ftyp' || tag === 'styp' || tag === 'moof'
}

/**
 * O servidor local limita /api a 240 req/min. Um canal consome ~3 requisições,
 * então uma varredura de 466 canais estoura o limite e recebe 429 — que NÃO é
 * falha de canal. Aqui esperamos e repetimos, para o resultado medir o canal e
 * não o rate-limit.
 */
async function get(url, headers = {}) {
  for (let attempt = 0; attempt < 6; attempt++) {
    const res = await fetch(url, { headers })
    if (res.status !== 429) return res
    const retryAfter = Number(res.headers.get('retry-after')) || 5
    await new Promise((r) => setTimeout(r, retryAfter * 1000))
  }
  return fetch(url, { headers })
}

async function check(channel) {
  const t = ticket(channel.id)
  const out = { id: channel.id, name: channel.name, ok: false, detail: '' }
  try {
    let res = await get(proxied(channel.id, null, t))
    if (!res.ok) {
      out.detail = `manifesto ${res.status}`
      return out
    }
    let text = await res.text()
    let mediaUrl = channel.chosenUrl || channel.originalUrl

    const variant = firstVariant(text, mediaUrl)
    if (variant) {
      const vres = await get(variant)
      if (!vres.ok) {
        out.detail = `variante ${vres.status}`
        return out
      }
      text = await vres.text()
      mediaUrl = variant
    }

    const segs = segments(text, mediaUrl)
    for (const seg of [segs[0], segs[segs.length - 1]].filter(Boolean)) {
      const sres = await get(seg, { Range: 'bytes=0-65535' })
      if (!sres.ok && sres.status !== 206) continue
      const buf = await sres.arrayBuffer()
      if (!looksLikeVideo(buf)) continue
      out.ok = true
      out.detail = `${buf.byteLength} B de vídeo`
      return out
    }
    out.detail = 'sem segmento de vídeo'
  } catch (e) {
    out.detail = String(e?.message || e).slice(0, 80)
  }
  return out
}

const only = args.indexOf('--only')
const list = only >= 0 ? recovered.filter((c) => args[only + 1].split(',').includes(c.id)) : recovered

console.log(`Testando ${list.length} canais pelo proxy…\n`)
const results = []
let i = 0
async function worker() {
  while (i < list.length) {
    const c = list[i++]
    const r = await check(c)
    results.push(r)
    console.log(`${r.ok ? 'PASS' : 'FAIL'} ${r.name.padEnd(34)} ${r.detail}`)
  }
}
await Promise.all(Array.from({ length: 3 }, worker))

const pass = results.filter((r) => r.ok).length
console.log(`\n=== ${pass} passaram, ${results.length - pass} falharam ===`)
if (pass !== results.length) process.exitCode = 1
