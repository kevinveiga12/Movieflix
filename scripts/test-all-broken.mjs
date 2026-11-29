/**
 * Testa TODOS os canais que antes quebravam (segmento em host diferente do
 * manifesto) pelo proxy local. Antes da correção: 403 host_not_allowed.
 */
import { createHmac } from 'node:crypto'
import { readFileSync } from 'node:fs'

const BASE = 'http://127.0.0.1:3999'
const SECRET = 'testsecret123'
const bad = JSON.parse(readFileSync('/workspace/host-mismatch.json', 'utf8'))

function ticket(id) {
  const exp = Math.floor(Date.now() / 1000) + 3600
  const p = `${id}.${exp}`
  return `${p}.${createHmac('sha256', SECRET).update(p).digest('base64url')}`
}
const px = (id, uri, t) => {
  const q = new URLSearchParams({ c: id, t })
  if (uri) q.set('u', uri)
  return `${BASE}/api/live-tv/stream?${q}`
}
function firstVariant(text, base) {
  const L = text.split('\n').map((l) => l.trim())
  for (let i = 0; i < L.length; i++)
    if (L[i].startsWith('#EXT-X-STREAM-INF'))
      for (let j = i + 1; j < L.length; j++)
        if (L[j] && !L[j].startsWith('#')) return new URL(L[j], base).toString()
  return null
}
function firstSeg(text, base) {
  for (const r of text.split('\n')) {
    const l = r.trim()
    if (l && !l.startsWith('#')) return new URL(l, base).toString()
  }
  return null
}

let ok = 0, fail = 0
const failures = []
const CONC = 6
let i = 0
async function worker() {
  while (i < bad.length) {
    const c = bad[i++]
    const t = ticket(c.id)
    try {
      let res = await fetch(px(c.id, null, t), { signal: AbortSignal.timeout(25000) })
      if (!res.ok) throw new Error(`manifesto ${res.status}`)
      let text = await res.text()
      let base = px(c.id, null, t)
      const v = firstVariant(text, base)
      if (v) {
        const r2 = await fetch(v, { signal: AbortSignal.timeout(25000) })
        if (!r2.ok) throw new Error(`variante ${r2.status}`)
        text = await r2.text()
        base = v
      }
      const seg = firstSeg(text, base)
      if (!seg) throw new Error('sem segmento')
      const sr = await fetch(seg, { headers: { Range: 'bytes=0-65535' }, signal: AbortSignal.timeout(25000) })
      if (!sr.ok && sr.status !== 206) throw new Error(`segmento ${sr.status}`)
      const n = (await sr.arrayBuffer()).byteLength
      if (n < 1000) throw new Error(`segmento ${n}B`)
      ok++
    } catch (e) {
      fail++
      failures.push({ id: c.id, name: c.name, err: String(e.message || e).slice(0, 70) })
    }
  }
}
await Promise.all(Array.from({ length: CONC }, worker))
console.log(`\n=== ${ok} OK / ${fail} falharam (de ${bad.length} que antes davam 403) ===`)
failures.forEach((f) => console.log(`  ${f.id.padEnd(24)} ${f.err}`))
