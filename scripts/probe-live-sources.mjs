/**
 * Sonda de FONTES candidatas da TV ao vivo.
 *
 * Diferente de `probe-live.mjs` (que sonda o catálogo já publicado), este
 * script recebe uma lista de candidatos — várias URLs por canal — e decide
 * qual delas realmente reproduz.
 *
 * O que ele NÃO faz: aceitar HTTP 200 como prova. Um manifesto pode responder
 * 200 e o primeiro segmento dar 404 (aconteceu com a TV Cultura no catálogo
 * antigo). Aqui a aprovação exige:
 *
 *   1. manifesto 2xx com `#EXTM3U`;
 *   2. se for master, a primeira variante também 2xx;
 *   3. o primeiro segmento entrega bytes de mídia de verdade;
 *   4. os bytes começam com 0x47 (MPEG-TS) ou `ftyp`/`styp`/`moof` (fMP4).
 *
 * Uso:
 *   node scripts/probe-live-sources.mjs --in candidatos.json --out resultado.json
 *
 * Formato de entrada: [{ "id": "...", "name": "...", "urls": ["...", "..."] }]
 */
import { readFileSync, writeFileSync } from 'node:fs'

const UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'

const args = process.argv.slice(2)
const argOf = (flag, fallback) => {
  const i = args.indexOf(flag)
  return i >= 0 ? args[i + 1] : fallback
}
const IN = argOf('--in', 'candidatos.json')
const OUT = argOf('--out', 'resultado.json')
const TIMEOUT = Number(argOf('--timeout', '9000'))
const CONCURRENCY = Number(argOf('--concurrency', '6'))

/**
 * `fetch` com prazo ABSOLUTO.
 *
 * O AbortController sozinho não basta: em alguns CDNs a conexão abre, o
 * cabeçalho chega e o corpo trava — o abort dispara, mas o `await res.text()`
 * já está pendurado num stream que não fecha. Por isso a corrida contra um
 * timer que rejeita de qualquer forma.
 */
function withDeadline(promise, ms, label) {
  let timer
  const timeout = new Promise((_, reject) => {
    timer = setTimeout(() => reject(new Error(`timeout ${label}`)), ms)
  })
  return Promise.race([promise, timeout]).finally(() => clearTimeout(timer))
}

async function get(url, range) {
  /*
    PRAZO RÍGIDO NO SOCKET, NÃO SÓ NO PROMISE.

    `AbortController` + `Promise.race` não bastam: um host morto (IP que não
    responde SYN) deixa o socket pendurado e o processo Node nunca termina,
    mesmo depois de a corrida rejeitar. `AbortSignal.timeout` aborta a
    requisição de verdade, e o `finally` cancela o corpo se ele existir.
  */
  const signal = AbortSignal.timeout(TIMEOUT)
  const res = await fetch(url, {
    signal,
    redirect: 'follow',
    headers: {
      'User-Agent': UA,
      Accept: '*/*',
      ...(range ? { Range: range } : {}),
    },
  })
  return res
}

async function readText(res) {
  return withDeadline(res.text(), TIMEOUT, 'body')
}

async function readBytes(res) {
  const buf = await withDeadline(res.arrayBuffer(), TIMEOUT, 'segment')
  return new Uint8Array(buf)
}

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

/** Assinatura de mídia real nos primeiros bytes. */
function mediaKind(bytes) {
  if (bytes.length < 8) return null
  if (bytes[0] === 0x47) return 'mpeg-ts'
  const tag = String.fromCharCode(...bytes.slice(4, 8))
  if (tag === 'ftyp' || tag === 'styp' || tag === 'moof') return 'fmp4'
  // Alguns CDNs embrulham o TS num contêiner; 0x47 aparece no offset 0 ou 188.
  if (bytes[188] === 0x47) return 'mpeg-ts'
  return null
}

async function probeUrl(url) {
  const out = { url, state: 'erro', detail: '', bytes: 0, kind: null, ms: 0 }
  const t0 = Date.now()
  try {
    let res = await get(url)
    if (!res.ok) {
      out.state = `http_${res.status}`
      out.detail = `manifesto HTTP ${res.status}`
      return out
    }
    let text = await readText(res)
    if (!text.includes('#EXTM3U')) {
      out.state = 'nao_hls'
      out.detail = `resposta não é playlist (${text.slice(0, 40).replace(/\s+/g, ' ')})`
      return out
    }

    let mediaUrl = url
    const variant = firstVariant(text, url)
    if (variant) {
      mediaUrl = variant
      res = await get(variant)
      if (!res.ok) {
        out.state = `variante_http_${res.status}`
        out.detail = `variante HTTP ${res.status}`
        return out
      }
      text = await readText(res)
    }

    const seg = firstSegment(text, mediaUrl)
    if (!seg) {
      out.state = 'sem_segmento'
      out.detail = 'playlist sem URI de segmento'
      return out
    }

    const sres = await get(seg, 'bytes=0-131071')
    if (!sres.ok && sres.status !== 206) {
      out.state = `segmento_http_${sres.status}`
      out.detail = `segmento HTTP ${sres.status}`
      return out
    }
    const bytes = await readBytes(sres)
    out.bytes = bytes.length
    out.kind = mediaKind(bytes)
    if (bytes.length < 2000) {
      out.state = 'segmento_vazio'
      out.detail = `segmento com ${bytes.length} bytes`
      return out
    }
    if (!out.kind) {
      out.state = 'sem_midia'
      out.detail = `${bytes.length} bytes sem assinatura TS/fMP4`
      return out
    }
    out.state = 'ok'
    out.detail = `${bytes.length} B ${out.kind}`
  } catch (e) {
    out.state = 'erro'
    out.detail = String(e?.message || e).slice(0, 90)
  } finally {
    out.ms = Date.now() - t0
  }
  return out
}

const input = JSON.parse(readFileSync(IN, 'utf8'))
const results = []
let cursor = 0

async function worker() {
  while (cursor < input.length) {
    const idx = cursor++
    const ch = input[idx]
    const attempts = []
    for (const url of ch.urls) {
      const r = await probeUrl(url)
      attempts.push(r)
      if (r.state === 'ok') break // primeira que reproduz vence
    }
    const winner = attempts.find((a) => a.state === 'ok') || null
    const rec = {
      id: ch.id,
      name: ch.name,
      category: ch.category,
      winner: winner ? winner.url : null,
      kind: winner ? winner.kind : null,
      bytes: winner ? winner.bytes : 0,
      attempts,
    }
    results[idx] = rec
    const tag = winner ? 'OK ' : 'ERR'
    console.log(
      `${tag} ${String(ch.name).padEnd(26)} ${winner ? winner.detail : attempts.map((a) => a.state).join(',')}`,
    )
  }
}

console.log(`Sondando ${input.length} canais (${input.reduce((n, c) => n + c.urls.length, 0)} URLs)…\n`)
await Promise.all(Array.from({ length: CONCURRENCY }, worker))

const ok = results.filter((r) => r.winner)
console.log(`\n=== RESUMO ===`)
console.log(`canais com fonte reproduzindo: ${ok.length}/${results.length}`)
console.log(`URLs testadas: ${results.reduce((n, r) => n + r.attempts.length, 0)}`)
writeFileSync(OUT, JSON.stringify(results, null, 1))
console.log(`JSON salvo em ${OUT}`)
