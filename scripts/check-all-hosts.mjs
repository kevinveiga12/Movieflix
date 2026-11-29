import fs from 'node:fs'
const cat = JSON.parse(fs.readFileSync('src_prod/server/data/live-channels.json', 'utf8'))
const list = Array.isArray(cat) ? cat : cat.channels
const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36'

function firstVariant(text, base) {
  const lines = text.split('\n').map((l) => l.trim())
  for (let i = 0; i < lines.length; i++) {
    if (lines[i].startsWith('#EXT-X-STREAM-INF')) {
      for (let j = i + 1; j < lines.length; j++) if (lines[j] && !lines[j].startsWith('#')) return new URL(lines[j], base).toString()
    }
  }
  return null
}
function uris(text, base) {
  const out = []
  for (const raw of text.split('\n')) {
    const l = raw.trim()
    if (!l) continue
    if (l.startsWith('#')) {
      const m = l.match(/URI="([^"]+)"/g) || []
      for (const x of m) { try { out.push(new URL(x.slice(5, -1), base).hostname) } catch {} }
      continue
    }
    try { out.push(new URL(l, base).hostname) } catch {}
  }
  return out
}

let mismatch = 0, ok = 0, failed = 0
const bad = []
const CONC = 10
let i = 0
async function worker() {
  while (i < list.length) {
    const c = list[i++]
    try {
      const res = await fetch(c.url, { headers: { 'User-Agent': UA }, signal: AbortSignal.timeout(10000) })
      if (!res.ok) { failed++; continue }
      let text = await res.text()
      let base = c.url
      const v = firstVariant(text, c.url)
      if (v) {
        const r2 = await fetch(v, { headers: { 'User-Agent': UA }, signal: AbortSignal.timeout(10000) })
        if (!r2.ok) { failed++; continue }
        text = await r2.text(); base = v
      }
      const chHost = new URL(c.url).hostname
      const hosts = new Set(uris(text, base))
      const extra = [...hosts].filter((h) => h !== chHost)
      if (extra.length) { mismatch++; bad.push({ id: c.id, name: c.name, chHost, extra }) }
      else ok++
    } catch { failed++ }
  }
}
await Promise.all(Array.from({ length: CONC }, worker))
console.log('segmentos no MESMO host:', ok)
console.log('segmentos em OUTRO host (quebram no proxy):', mismatch)
console.log('nao verificados:', failed)
console.log('\n--- exemplos que quebram ---')
bad.slice(0, 25).forEach((b) => console.log(b.id.padEnd(22), b.chHost, '->', b.extra.join(',')))
fs.writeFileSync('/workspace/host-mismatch.json', JSON.stringify(bad, null, 1))
