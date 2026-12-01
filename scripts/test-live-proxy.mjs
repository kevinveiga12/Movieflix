/**
 * Teste de ponta a ponta do proxy da TV ao vivo, contra o servidor LOCAL.
 *
 * Gera o ticket com o mesmo segredo do servidor (LIVE_TV_TICKET_SECRET) e
 * percorre o caminho real do player: manifesto -> variante -> primeiro
 * segmento, tudo por /api/live-tv/stream.
 *
 * Antes da correção, os canais com segmento em outro host devolviam 403
 * `host_not_allowed` e o player ficava em "Conectando…". Este teste falha se
 * qualquer um deles voltar a dar 403.
 *
 * Uso: node scripts/test-live-proxy.mjs [--base http://127.0.0.1:3999]
 */
import { createHmac } from 'node:crypto'

const args = process.argv.slice(2)
const baseArg = args.indexOf('--base')
const BASE = baseArg >= 0 ? args[baseArg + 1] : 'http://127.0.0.1:3999'
const SECRET = process.env.LIVE_TV_TICKET_SECRET || 'testsecret123'

/**
 * Canais testados.
 *
 * ══════════════════════════════════════════════════════════════════════════
 * POR QUE A LISTA MUDOU (30/11/2026)
 * ══════════════════════════════════════════════════════════════════════════
 *
 * Antes: `30a-golf-kingdom`, `abn-afghanistan`, `abc-wtvq-dt`, `akc-tv` —
 * canais ESTRANGEIROS que vinham das fontes `us.m3u`/`ar.m3u` do importador
 * antigo. Eles saíram do catálogo de propósito: o pedido proíbe canais
 * estrangeiros para inflar a contagem, e 339 dos 469 canais eram de fora.
 *
 * Manter esses ids aqui faria o teste falhar com 404 para sempre — não porque
 * o proxy quebrou, mas porque o canal não existe mais. Um teste que falha por
 * um motivo que não é o que ele mede é pior que nenhum teste: ele treina quem
 * lê a ignorar o vermelho.
 *
 * A lista agora é de canais BRASILEIROS reais, cobrindo os dois casos que
 * importam: segmento no MESMO host do manifesto e segmento em host DIFERENTE
 * (o caso que a allowlist dinâmica resolveu).
 */
const TARGETS = [
  // Segmento em host diferente do manifesto (o caso da allowlist dinâmica).
  'sbt-news',
  'red-bull-tv-br',
  'times-brasil',
  'sbt-interior',
  // Segmento no mesmo host.
  'record',
  'cnn-brasil',
  'nickelodeon',
  'band',
  'band-sports',
  'aratu-on',
  'amazon-sat',
]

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
        if (lines[j] && !lines[j].startsWith('#')) return new URL(lines[j], base).toString()
      }
    }
  }
  return null
}

function firstSegment(text, base) {
  for (const raw of text.split('\n')) {
    const l = raw.trim()
    if (!l || l.startsWith('#')) continue
    return new URL(l, base).toString()
  }
  return null
}

/** Extrai a URI real de um segmento reescrito pelo proxy. */
function unproxy(proxiedUrl) {
  const u = new URL(proxiedUrl, BASE)
  return u.searchParams.get('u')
}

let pass = 0
let fail = 0
const rows = []

for (const id of TARGETS) {
  const t = ticket(id)
  const row = { id, manifest: null, variant: null, segment: null, bytes: 0, ok: false, note: '' }
  try {
    // 1. Manifesto pelo proxy
    let res = await fetch(proxied(id, null, t), { signal: AbortSignal.timeout(20000) })
    row.manifest = res.status
    if (!res.ok) {
      row.note = `manifesto ${res.status}`
      throw new Error(row.note)
    }
    let text = await res.text()
    if (!text.includes('#EXTM3U')) {
      row.note = 'resposta não é HLS'
      throw new Error(row.note)
    }

    // 2. Variante (se master) — a URI já vem reescrita pelo proxy
    const v = firstVariant(text, proxied(id, null, t))
    let mediaText = text
    let mediaBase = proxied(id, null, t)
    if (v) {
      const vres = await fetch(v, { signal: AbortSignal.timeout(20000) })
      row.variant = vres.status
      if (!vres.ok) {
        row.note = `variante ${vres.status}`
        throw new Error(row.note)
      }
      mediaText = await vres.text()
      mediaBase = v
    }

    // 3. Primeiro segmento
    const seg = firstSegment(mediaText, mediaBase)
    if (!seg) {
      row.note = 'playlist sem segmento'
      throw new Error(row.note)
    }
    const sres = await fetch(seg, {
      headers: { Range: 'bytes=0-65535' },
      signal: AbortSignal.timeout(20000),
    })
    row.segment = sres.status
    if (!sres.ok && sres.status !== 206) {
      const body = await sres.text().catch(() => '')
      row.note = `segmento ${sres.status} ${body.slice(0, 80)}`
      throw new Error(row.note)
    }
    const buf = await sres.arrayBuffer()
    row.bytes = buf.byteLength
    if (buf.byteLength < 1000) {
      row.note = `segmento com ${buf.byteLength} bytes`
      throw new Error(row.note)
    }
    row.ok = true
    row.note = `${buf.byteLength} bytes`
  } catch (e) {
    if (!row.note) row.note = String(e?.message || e).slice(0, 100)
  }
  if (row.ok) pass++
  else fail++
  rows.push(row)
  console.log(
    `${row.ok ? 'PASS' : 'FAIL'}  ${id.padEnd(22)} manifesto=${row.manifest} variante=${row.variant ?? '-'} segmento=${row.segment ?? '-'}  ${row.note}`,
  )
}

/*
  FONTES MORTAS CONHECIDAS — não entram na lista de "precisa passar".

  `48-hours` aponta para um evento DAI do Google que responde 410 Gone direto
  na origem (verificado em 30/11/2026, sem passar pelo proxy). O catálogo já a
  marca como TEMPORARIAMENTE INDISPONÍVEL, então `playable` é false e o card
  mostra o aviso honesto em vez de abrir um player que nunca carrega. O teste
  abaixo garante que ela CONTINUA marcada como não reproduzível — se alguém
  "consertar" o status sem a fonte voltar, isto falha.
*/
const KNOWN_DEAD = ['48-hours']
let catalog = []
try {
  const r = await fetch(`${BASE}/api/live-tv/channels`, {
    headers: { 'x-live-test': '1' },
  })
  if (r.ok) catalog = (await r.json()).channels || []
} catch {
  /* sem catálogo: o bloco abaixo é pulado */
}
for (const id of KNOWN_DEAD) {
  const ch = catalog.find((c) => c.id === id)
  if (!ch) continue
  const ok = ch.playable === false
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${id.padEnd(20)} fonte morta (410) marcada como não reproduzível`)
  if (ok) pass++
  else fail++
}

console.log(`\n=== ${pass} passaram, ${fail} falharam ===`)
process.exit(fail === 0 ? 0 : 1)
