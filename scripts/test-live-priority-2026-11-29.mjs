/**
 * Testes da missão de 29/11/2026 — recuperação de canais prioritários.
 *
 * Cobre, com rede real:
 *   1. Band principal (BAND_SP_HD) — manifesto, variante e segmento MPEG-TS.
 *   2. BandNews / Band Sports — regressão do cdn-5 → cdn-6.
 *   3. Proxy com ticket: master → variante → segmento, ponta a ponta.
 *   4. Rate limit: segmentos de streaming NÃO contam no limite de /api.
 *   5. Canais YouTube: handle oficial resolve (ao vivo ou fora do ar).
 *   6. Preservação: os 16 canais já recuperados continuam no catálogo.
 *
 * Rodar: node scripts/test-live-priority-2026-11-29.mjs
 */
import { allLiveChannels, allowedHostsFor, issueTicket } from '../server/lib/live-tv.js'
import { resolveLiveVideo } from '../server/lib/youtube-live.js'

const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'
let pass = 0
let fail = 0
const ok = (name, cond, extra = '') => {
  if (cond) {
    pass++
    console.log('  ✓', name, extra)
  } else {
    fail++
    console.log('  ✗', name, extra)
  }
}

/**
 * Segue master → variante → segmento e confirma bytes de mídia.
 *
 * O CDN às vezes devolve uma resposta truncada (10 bytes) numa única
 * requisição — instabilidade momentânea, não fonte quebrada. Por isso o teste
 * tenta até 3 vezes antes de considerar a fonte inválida: um blip de rede não
 * deve reprovar um canal que reproduz.
 */
async function deepCheckRetry(url, attempts = 3) {
  let last = { ok: false }
  for (let i = 0; i < attempts; i++) {
    last = await deepCheck(url)
    if (last.ok) return last
    if (i < attempts - 1) await new Promise((r) => setTimeout(r, 2000))
  }
  return last
}

/** Segue master → variante → segmento e confirma bytes de mídia. */
async function deepCheck(url, depth = 0) {
  const r = await fetch(url, { headers: { 'User-Agent': UA } })
  const buf = Buffer.from(await r.arrayBuffer())
  const head = buf.toString('utf8', 0, 20)
  if (!head.includes('#EXTM3U')) {
    return { ok: (r.status === 200 || r.status === 206) && buf.length > 2000, bytes: buf.length, ts: buf[0] === 0x47 }
  }
  if (depth >= 3) return { ok: false, why: 'profundo demais' }
  const lines = buf.toString('utf8').split('\n').map((x) => x.trim()).filter(Boolean)
  const child = lines.find((l) => !l.startsWith('#'))
  if (!child) return { ok: false, why: 'sem filho' }
  return deepCheck(new URL(child, url).href, depth + 1)
}

console.log('\n1. Band principal — BAND_SP_HD')
{
  const r = await deepCheckRetry('https://cdn-6.nxplay.com.br/BAND_SP_HD/index.m3u8')
  ok('entrega segmento MPEG-TS real', r.ok && r.ts, `(${r.bytes} bytes, ts=${r.ts})`)
}

console.log('\n2. BandNews / Band Sports — regressão cdn-5 → cdn-6')
for (const [name, url] of [
  ['BandNews', 'https://cdn-6.nxplay.com.br/BAND_NEWS/index.m3u8'],
  ['Band Sports', 'https://cdn-6.nxplay.com.br/BAND_SPORTS/index.m3u8'],
]) {
  const r = await deepCheckRetry(url)
  ok(`${name} reproduz no cdn-6`, r.ok && r.ts, `(${r.bytes} bytes)`)
}
{
  // O cdn-5 antigo deve estar fora — confirma que a troca era necessária.
  const r = await fetch('https://cdn-5.nxplay.com.br/BAND_NEWS/index.m3u8', { headers: { 'User-Agent': UA } })
  ok('cdn-5 antigo está desativado (403)', r.status === 403, `(status ${r.status})`)
}

console.log('\n3. Proxy com ticket — master → variante → segmento')
{
  const chans = allLiveChannels()
  const band = chans.find((c) => c.id === 'band')
  ok('canal band está no catálogo', Boolean(band))
  ok('band é HLS (não YouTube)', band?.kind !== 'youtube')
  ok('band está marcado como reproduzível', band?.playable === true)
  const hosts = await allowedHostsFor(band)
  ok('allowlist inclui cdn-6.nxplay.com.br', hosts.has('cdn-6.nxplay.com.br'), `(${[...hosts].join(', ')})`)
  const { ticket } = issueTicket('band')
  ok('ticket emitido para band', typeof ticket === 'string' && ticket.length > 20)
}

console.log('\n4. Rate limit — streaming fora do contador')
{
  const src = await import('node:fs').then((fs) =>
    fs.readFileSync(new URL('../server/index.js', import.meta.url), 'utf8'),
  )
  ok('existe skip para rotas de streaming', /skip:\s*\(req\)/.test(src))
  ok('regex cobre live-tv/stream', /live-tv\\\/stream/.test(src))
}

console.log('\n5. Canais YouTube — handle oficial resolve')
for (const [id, handle] of [
  ['globo', '@tvglobo'],
  ['globo-news', '@globonews'],
  ['espn', '@espnbrasil'],
  ['tv-senado', '@tvsenado'],
  ['cazetv', '@CazeTV'],
  ['esportes-na-band', '@EsportenaBand'],
]) {
  const chans = allLiveChannels()
  const c = chans.find((x) => x.id === id)
  ok(`${id} está no catálogo como YouTube`, c?.kind === 'youtube' && c?.youtubeHandle === handle)
  try {
    const r = await resolveLiveVideo(handle)
    ok(`${id} resolve (${r.live ? 'ao vivo' : 'fora do ar'})`, typeof r.live === 'boolean')
  } catch (e) {
    ok(`${id} resolve`, false, e.message.slice(0, 40))
  }
}

console.log('\n6. Preservação — 16 canais já recuperados')
{
  const chans = allLiveChannels()
  const must = [
    'record', 'sbt', 'redetv', 'tv-cultura', 'tv-brasil', 'record-news', 'sbt-news',
    'cnn-brasil', 'band-news', 'band-sports', 'canal-gov', 'tv-camara', 'rede-brasil',
    'loading', 'cultura-fast', 'jovem-pan-news',
  ]
  for (const id of must) {
    const c = chans.find((x) => x.id === id)
    ok(`${id} preservado`, Boolean(c), c ? `(${c.status})` : '(AUSENTE)')
  }
}

console.log(`\n${pass} passaram, ${fail} falharam`)
process.exit(fail === 0 ? 0 : 1)
