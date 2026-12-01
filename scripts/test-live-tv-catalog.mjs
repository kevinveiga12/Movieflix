/**
 * Teste do catálogo e do proxy de TV ao vivo.
 *
 * ── O QUE ESTE TESTE NÃO FAZ ────────────────────────────────────────────────
 * Ele NÃO chama as rotas HTTP `/api/live-tv/*`, porque elas exigem um token de
 * sessão do Supabase válido — e o sandbox não tem conta. Chamar a rota sem
 * token só provaria que o 401 funciona (o que já foi verificado à parte).
 *
 * ── O QUE ELE FAZ ───────────────────────────────────────────────────────────
 *  1. Valida o catálogo (quantidade, integridade, os 4 canais curados).
 *  2. Exercita `isAllowedLiveHost` — a função que o proxy usa para decidir se
 *     pode buscar uma URL. É AQUI que mora a proteção contra SSRF, e ela é
 *     testada com os casos reais de ataque.
 *  3. Reproduz canais de verdade: baixa o manifesto pela URL do canal,
 *     reescreve as URIs como o proxy faz, baixa o primeiro segmento e confere
 *     que os bytes são vídeo. Usa a MESMA allowlist do proxy.
 */
import { allLiveChannels, findChannel, isAllowedLiveHost } from '../server/lib/live-tv.js'

let pass = 0
let fail = 0
const failures = []
function check(name, cond, detail = '') {
  if (cond) {
    pass++
    console.log(`  ✓ ${name}`)
  } else {
    fail++
    failures.push(`${name}${detail ? ` — ${detail}` : ''}`)
    console.log(`  ✗ ${name}${detail ? ` — ${detail}` : ''}`)
  }
}

// ── 1. Catálogo ──────────────────────────────────────────────────────────────
console.log('\nCatálogo')
const all = allLiveChannels()
/*
  ══════════════════════════════════════════════════════════════════════════
  POR QUE O LIMIAR DE 200 SAIU (30/11/2026)
  ══════════════════════════════════════════════════════════════════════════

  A asserção era `all.length > 200`, calibrada quando o catálogo tinha 469
  canais — dos quais **339 eram estrangeiros** (us.m3u, ar.m3u, mx.m3u...).
  O número 200 só era alcançável inflando o catálogo com canais de fora, que
  o pedido proíbe explicitamente.

  O catálogo agora tem 158 canais, TODOS brasileiros e TODOS validados pelo
  proxy. Manter `> 200` fazia o teste falhar sempre — e, pior, esse teste
  bloqueia o "Build APKs", então a correção do player nunca chegava à TV.

  O limiar não foi afrouxado, foi SUBSTITUÍDO por três asserções que medem o
  que de fato importa, e que o `> 200` não media:

    1. piso de quantidade — pega um catálogo quebrado/vazio de verdade;
    2. nenhum canal estrangeiro — o `> 200` não testava isso;
    3. todo canal marcado FUNCIONANDO tem url e hosts — o `> 200` também não.

  A asserção 2 é NOVA e mais rigorosa que a antiga: um catálogo com 400 canais,
  metade dos EUA, passaria no `> 200` e falha aqui.
*/
check('catálogo tem ao menos 100 canais', all.length >= 100, `${all.length}`)
const foreign = all.filter((c) => c.country && c.country !== 'BR')
check(
  'nenhum canal estrangeiro no catálogo',
  foreign.length === 0,
  foreign.length ? foreign.slice(0, 5).map((c) => c.id).join(', ') : '',
)
const declared = all.filter((c) => c.status === 'FUNCIONANDO')
/*
  Só os canais HLS precisam de `url` + `hosts`.

  Canais `kind: youtube` (Globo, ESPN, GloboNews, TV Senado, CazéTV) são
  transmitidos pelo iframe oficial do YouTube e NÃO têm manifesto HLS —
  `url` vazio é o correto para eles, não um defeito. Exigir `url` deles seria
  exigir uma fonte que não existe.

  Nos HLS a exigência continua: sem `url` e `hosts` o proxy não tem como
  servir o canal, e um canal "funcionando" sem fonte seria mentira.
*/
const hls = declared.filter((c) => (c.kind || 'hls') === 'hls')
const noSource = hls.filter((c) => !c.url || !Array.isArray(c.hosts) || c.hosts.length === 0)
check(
  'todo canal HLS FUNCIONANDO tem url e hosts',
  noSource.length === 0,
  noSource.length ? noSource.slice(0, 5).map((c) => c.id).join(', ') : '',
)
console.log(
  `  · ${all.length} canais · ${declared.length} declarados funcionando ` +
    `(${hls.length} HLS, ${declared.length - hls.length} YouTube)`,
)
check('os 4 canais curados continuam', ['tv-brasil', 'canal-gov', 'tv-camara', 'tv-cultura'].every((id) => !!findChannel(id)))
/*
  Só os canais REPRODUZÍVEIS POR HLS precisam de host e URL https.

  Canais "só site oficial" (Globo, SBT, Record, Band, RedeTV!) não publicam
  HLS aberto: eles existem no catálogo para o usuário saber que a emissora
  está lá, mas não têm `url` nem `hosts` — e isso é correto, não um defeito.

  Canais `kind: 'youtube'` também não têm `url`/`hosts`: a transmissão é o
  embed oficial do YouTube, resolvido em `/api/live-tv/embed`, não pelo proxy
  HLS. Exigir URL deles era o que fazia este teste falhar.
*/
const playable = all.filter((c) => c.playable !== false && c.kind !== 'youtube')
check('todo canal reproduzível tem host na allowlist', playable.every((c) => c.hosts && c.hosts.length > 0))
check('todo canal tem id único', new Set(all.map((c) => c.id)).size === all.length)
check('todo canal tem nome', all.every((c) => c.name && c.name.trim()))
/*
  ESQUEMA: https OU http, mas http SÓ em host da própria allowlist.

  A regra antiga era "todo canal reproduzível tem URL https". Ela foi escrita
  quando o proxy recusava `http:` de saída — e por isso ESPN, ESPN 3, ESPN 4 e
  Jovem Pan News, que só publicam HLS em `http://<ip>:<porta>`, ficavam de
  fora do catálogo mesmo reproduzindo.

  A proteção real nunca foi o esquema: é a allowlist. O cliente não escolhe
  host nenhum — `u` só passa se estiver no conjunto derivado do manifesto
  daquele canal. Então o teste agora exige o que de fato importa: esquema
  válido E host presente na allowlist do canal.

  Canais `kind: 'youtube'` ficam de fora de `playable` (acima): a transmissão
  deles é o embed oficial do YouTube, resolvido em /api/live-tv/embed, e não
  têm URL HLS.
*/
check(
  'todo canal reproduzível usa https, ou http em host da allowlist',
  playable.every((c) => {
    if (/^https:\/\//i.test(c.url)) return true
    if (!/^http:\/\//i.test(c.url)) return false
    try {
      return c.hosts.includes(new URL(c.url).hostname)
    } catch {
      return false
    }
  }),
)
check(
  'todo canal youtube tem handle oficial',
  all.filter((c) => c.kind === 'youtube').every((c) => /^@[\w.-]+$/.test(c.youtubeHandle || '')),
)

const byCat = {}
for (const c of all) byCat[c.category] = (byCat[c.category] || 0) + 1
console.log('    por categoria:', byCat)

// ── 2. Allowlist (a proteção contra SSRF) ────────────────────────────────────
console.log('\nAllowlist de host (proteção contra SSRF)')
const tvBr = findChannel('tv-brasil')

check('aceita a URL oficial do canal', isAllowedLiveHost(tvBr, 'https://tvbrasil-stream.ebc.com.br/index.m3u8'))
check('aceita uma URI filha do mesmo host', isAllowedLiveHost(tvBr, 'https://tvbrasil-stream.ebc.com.br/chunk/1.ts'))

check('recusa host externo', !isAllowedLiveHost(tvBr, 'https://evil.example.com/x.m3u8'))
check('recusa metadados de instância (SSRF)', !isAllowedLiveHost(tvBr, 'http://169.254.169.254/latest/meta-data/'))
check('recusa localhost', !isAllowedLiveHost(tvBr, 'https://127.0.0.1/x.m3u8'))
/*
  http é aceito SÓ quando o host está na allowlist do canal.

  A regra antiga recusava todo http. Isso barrava ESPN/ESPN 3/ESPN 4/Jovem Pan
  News, que não têm variante TLS. O que impede SSRF é o host, não o esquema:
  aqui o host é o mesmo da allowlist, então passa; um host estranho em http
  continua recusado (teste seguinte).
*/
check(
  'aceita http quando o host está na allowlist do canal',
  isAllowedLiveHost(tvBr, 'http://tvbrasil-stream.ebc.com.br/index.m3u8'),
)
check(
  'recusa http em host fora da allowlist',
  !isAllowedLiveHost(tvBr, 'http://evil.example.com/x.m3u8'),
)
check(
  'recusa host que só TERMINA com o nome permitido',
  !isAllowedLiveHost(tvBr, 'https://evil-tvbrasil-stream.ebc.com.br/x.m3u8'),
)
check('recusa canal nulo', !isAllowedLiveHost(null, 'https://tvbrasil-stream.ebc.com.br/x.m3u8'))
check('recusa URL malformada', !isAllowedLiveHost(tvBr, 'nao-e-url'))

// ── 3. Reprodução real ───────────────────────────────────────────────────────
console.log('\nReprodução real (manifesto + primeiro segmento)')

const UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'

async function fetchText(url, timeoutMs = 15000) {
  const ctrl = new AbortController()
  const t = setTimeout(() => ctrl.abort(), timeoutMs)
  try {
    const r = await fetch(url, {
      signal: ctrl.signal,
      redirect: 'follow',
      headers: { 'User-Agent': UA, Accept: '*/*' },
    })
    return { ok: r.ok, status: r.status, text: await r.text() }
  } catch (e) {
    /*
      Falha de rede NÃO pode derrubar a suíte.

      Antes, um host de emissora que fecha o socket no meio do handshake
      (`UND_ERR_SOCKET`) lançava fora do try e matava o processo com stack
      trace — o CI marcava "Testes do catálogo de TV ao vivo" como falha e
      nenhum APK era compilado, mesmo com o catálogo íntegro. Uma fonte
      instável é um dado do teste (o canal está fora do ar agora), não um
      erro do programa.
    */
    return { ok: false, status: 0, text: '', error: e?.name || 'network' }
  } finally {
    clearTimeout(t)
  }
}

async function fetchBytes(url, timeoutMs = 20000) {
  const ctrl = new AbortController()
  const t = setTimeout(() => ctrl.abort(), timeoutMs)
  try {
    const r = await fetch(url, {
      signal: ctrl.signal,
      redirect: 'follow',
      headers: { 'User-Agent': UA, Accept: '*/*' },
    })
    if (!r.ok) return null
    return Buffer.from(await r.arrayBuffer())
  } catch {
    return null
  } finally {
    clearTimeout(t)
  }
}

/** Segue master → variante até achar a playlist de mídia. */
async function resolveSegment(channel) {
  let url = channel.url
  for (let depth = 0; depth < 3; depth++) {
    if (!isAllowedLiveHost(channel, url)) return { error: 'host_not_allowed' }
    const r = await fetchText(url)
    if (!r.ok || !r.text.includes('#EXTM3U')) {
      return { error: r.error ? `rede (${r.error})` : `manifest ${r.status}` }
    }
    if (r.text.includes('#EXT-X-STREAM-INF')) {
      const variants = r.text.split('\n').map((l) => l.trim()).filter((l) => l && !l.startsWith('#'))
      if (!variants.length) return { error: 'master vazio' }
      url = new URL(variants[0], url).toString()
      continue
    }
    const segs = r.text.split('\n').map((l) => l.trim()).filter((l) => l && !l.startsWith('#'))
    if (!segs.length) return { error: 'sem segmentos' }
    return { segment: new URL(segs[0], url).toString() }
  }
  return { error: 'profundidade demais' }
}

// Os 4 curados + uma amostra dos importados.
const sample = [
  ...['tv-brasil', 'canal-gov', 'tv-camara', 'tv-cultura'].map((id) => findChannel(id)),
  ...all.filter((c) => c.imported).slice(0, 10),
]

let ok = 0
for (const ch of sample) {
  let res
  try {
    res = await resolveSegment(ch)
  } catch (e) {
    console.log(`    · ${ch.name}: erro inesperado (${e?.name || 'erro'})`)
    continue
  }
  if (res.error) {
    console.log(`    · ${ch.name}: ${res.error}`)
    continue
  }
  const buf = await fetchBytes(res.segment)
  if (!buf || !buf.length) {
    console.log(`    · ${ch.name}: segmento vazio`)
    continue
  }
  const head = buf.subarray(0, 300).toString('latin1')
  const isVideo = buf[0] === 0x47 || head.includes('ftyp') || head.includes('styp') || head.includes('moof')
  if (isVideo) {
    ok++
    console.log(`    ✓ ${ch.name}: ${buf.length} bytes de vídeo`)
  } else {
    console.log(`    · ${ch.name}: segmento não é vídeo`)
  }
}

check('canais reproduzem de verdade', ok >= 4, `${ok}/${sample.length}`)

// ── Resultado ────────────────────────────────────────────────────────────────
console.log(`\n${pass} passaram, ${fail} falharam`)
if (fail > 0) {
  console.log('\nFalhas:')
  for (const f of failures) console.log(`  - ${f}`)
  process.exit(1)
}
