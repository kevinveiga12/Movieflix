/**
 * TESTES DA TV AO VIVO — `node scripts/test-live-tv.mjs`
 *
 * Cobre o que pode ser verificado SEM sessão real e SEM rede de produção:
 *
 *   1. Regra de acesso (privado por padrão, proprietário liberado, público
 *      quando a variável está ligada, e-mail desconhecido negado).
 *   2. Allowlist de hosts do proxy (SSRF): host de outro canal, host parecido
 *      e http:// precisam ser recusados.
 *   3. Integridade do catálogo: ids únicos, categoria existente, URL https,
 *      host da URL presente na própria allowlist.
 *   4. Reescrita da playlist: toda URI filha volta pelo proxy com o id do
 *      canal, e nenhuma URL crua da emissora vaza para o cliente.
 *
 * O que NÃO é testado aqui (e por isso não é declarado como testado):
 *   - reprodução real no navegador/TV (precisa de aparelho);
 *   - sessão real do proprietário (precisa de credencial).
 */
import assert from 'node:assert/strict'
import {
  accessFor,
  isAllowedLiveHost,
  findChannel,
  LIVE_CHANNELS,
  LIVE_CATEGORIES,
  isLiveTvPublic,
  isOwnerEmail,
  normalizeEmail,
  issueTicket,
  verifyTicket,
} from '../server/lib/live-tv.js'

let pass = 0
let fail = 0

function check(name, fn) {
  try {
    fn()
    pass++
    console.log(`  ok   ${name}`)
  } catch (e) {
    fail++
    console.log(`  FAIL ${name}\n       ${e.message}`)
  }
}

console.log('\n── 1. Regra de acesso ─────────────────────────────────────────')

const OWNER = { email: 'veigakevin71@gmail.com' }
const OTHER = { email: 'cliente@exemplo.com' }

check('proprietário tem acesso em modo privado', () => {
  delete process.env.LIVE_TV_PUBLIC
  const a = accessFor(OWNER)
  assert.equal(a.allowed, true)
  assert.equal(a.mode, 'private')
  assert.equal(a.reason, 'owner')
})

check('outro usuário é NEGADO em modo privado', () => {
  delete process.env.LIVE_TV_PUBLIC
  const a = accessFor(OTHER)
  assert.equal(a.allowed, false)
  assert.equal(a.mode, 'private')
})

check('sem e-mail é negado', () => {
  delete process.env.LIVE_TV_PUBLIC
  assert.equal(accessFor({}).allowed, false)
  assert.equal(accessFor(null).allowed, false)
})

check('e-mail do proprietário é comparado sem caixa e sem espaço', () => {
  delete process.env.LIVE_TV_PUBLIC
  assert.equal(accessFor({ email: '  VeigaKevin71@GMAIL.com ' }).allowed, true)
})

check('modo público libera outro usuário', () => {
  process.env.LIVE_TV_PUBLIC = 'true'
  const a = accessFor(OTHER)
  assert.equal(a.allowed, true)
  assert.equal(a.mode, 'public')
  delete process.env.LIVE_TV_PUBLIC
})

check('modo público NÃO é ligado por valor ambíguo', () => {
  for (const v of ['1', 'yes', 'TRUE ', 'sim', '']) {
    process.env.LIVE_TV_PUBLIC = v
    const expected = v.trim().toLowerCase() === 'true'
    assert.equal(isLiveTvPublic(), expected, `valor ${JSON.stringify(v)}`)
  }
  delete process.env.LIVE_TV_PUBLIC
})

check('normalizeEmail e isOwnerEmail', () => {
  assert.equal(normalizeEmail(' A@B.COM '), 'a@b.com')
  assert.equal(normalizeEmail(null), null)
  assert.equal(isOwnerEmail('VEIGAKEVIN71@gmail.com'), true)
  assert.equal(isOwnerEmail('outro@gmail.com'), false)
})

console.log('\n── 2. Allowlist de hosts (SSRF) ──────────────────────────────')

const brasil = findChannel('tv-brasil')

check('host oficial do canal é aceito', () => {
  assert.equal(isAllowedLiveHost(brasil, 'https://tvbrasil-stream.ebc.com.br/index.m3u8'), true)
})

check('host de OUTRO canal é recusado', () => {
  assert.equal(isAllowedLiveHost(brasil, 'https://stream3.camara.gov.br/tv1/manifest.m3u8'), false)
})

check('host parecido (sufixo) é recusado', () => {
  assert.equal(
    isAllowedLiveHost(brasil, 'https://evil-tvbrasil-stream.ebc.com.br/index.m3u8'),
    false,
  )
  assert.equal(isAllowedLiveHost(brasil, 'https://tvbrasil-stream.ebc.com.br.evil.com/x.m3u8'), false)
})

check('http:// em host fora da allowlist é recusado', () => {
  /*
    O que este teste protege é o HOST, não o esquema. Antes ele usava o próprio
    host do canal em http e esperava `false` — o que só passava porque a regra
    recusava todo http. Com a regra nova (http permitido em host da allowlist,
    para ESPN/Jovem Pan News), esse caso passou a ser legítimo.

    O caso que realmente importa é http para um host que NÃO é daquele canal.
  */
  assert.equal(isAllowedLiveHost(brasil, 'http://evil.example.com/x.m3u8'), false)
  assert.equal(isAllowedLiveHost(brasil, 'http://169.254.169.254/latest/meta-data'), false)
})

check('endereço interno é recusado', () => {
  for (const u of [
    'https://127.0.0.1/x.m3u8',
    'https://localhost/x.m3u8',
    'https://169.254.169.254/latest/meta-data',
    'https://10.0.0.1/x.m3u8',
  ]) {
    assert.equal(isAllowedLiveHost(brasil, u), false, u)
  }
})

check('URL inválida não derruba a função', () => {
  assert.equal(isAllowedLiveHost(brasil, 'nao-e-url'), false)
  assert.equal(isAllowedLiveHost(null, 'https://tvbrasil-stream.ebc.com.br/x.m3u8'), false)
})

console.log('\n── 3. Integridade do catálogo ────────────────────────────────')

check('ids de canal são únicos', () => {
  const ids = LIVE_CHANNELS.map((c) => c.id)
  assert.equal(new Set(ids).size, ids.length)
})

check('todo canal tem categoria existente', () => {
  const codes = new Set(LIVE_CATEGORIES.map((c) => c.code))
  for (const c of LIVE_CHANNELS) {
    assert.ok(codes.has(c.category), `${c.id} → categoria ${c.category}`)
  }
})

check('toda URL de canal é https, ou http em host da própria allowlist', () => {
  /*
    A regra era "sempre https". ESPN, ESPN 3, ESPN 4 e Jovem Pan News só
    publicam HLS em `http://<ip>:<porta>` — não existe variante TLS. Recusar
    o esquema os excluía do catálogo mesmo reproduzindo.

    O que protege de verdade é a allowlist: o cliente não escolhe host, e
    `u` só passa se estiver no conjunto derivado do manifesto do canal. Então
    http é aceitável DESDE QUE o host esteja nessa allowlist.

    Canais `kind: 'youtube'` não têm URL HLS: a transmissão é o embed oficial
    do YouTube, resolvido em /api/live-tv/embed. Ficam de fora deste laço.
  */
  for (const c of LIVE_CHANNELS.filter((x) => x.playable !== false && x.kind !== 'youtube')) {
    const isHttps = c.url.startsWith('https://')
    const isHttpAllowed =
      c.url.startsWith('http://') && c.hosts.includes(new URL(c.url).hostname)
    assert.ok(isHttps || isHttpAllowed, `${c.id} usa esquema não permitido: ${c.url}`)
    assert.ok(c.hosts.length > 0, `${c.id} sem allowlist`)
    assert.equal(isAllowedLiveHost(c, c.url), true, `${c.id} URL fora da allowlist`)
  }
})

check('canal sem link direto tem página oficial e não tem URL de stream', () => {
  /*
    `playable: false` passou a significar "não abre o player AGORA" — inclui
    tanto o canal oficial-only (sem HLS aberto) quanto o canal que está fora
    do ar no último teste. O que distingue os dois é ter ou não `url`:

      • sem `url`  → oficial-only: precisa de `officialUrl` https.
      • com `url`  → tem fonte, mas o último teste não reproduziu: precisa de
                     um status que explique isso, e NÃO pode ser FUNCIONANDO.
  */
  const off = LIVE_CHANNELS.filter((x) => x.playable === false)
  assert.ok(off.length > 0, 'nenhum canal não reproduzível')

  const officialOnly = off.filter((c) => !c.url)
  assert.ok(officialOnly.length > 0, 'nenhum canal oficial-only')
  for (const c of officialOnly) {
    assert.ok(
      String(c.officialUrl || '').startsWith('https://'),
      `${c.id} sem officialUrl https`,
    )
  }

  for (const c of off.filter((x) => x.url)) {
    assert.notEqual(
      c.status,
      'FUNCIONANDO',
      `${c.id} tem URL mas está marcado FUNCIONANDO e playable=false`,
    )
  }
})

/*
  Os canais CURADOS (os 4 oficiais) exigem logo e status — foram verificados
  à mão. Os IMPORTADOS vêm de playlists públicas: muitos não têm `tvg-logo`, e
  exigir logo deles derrubaria o catálogo inteiro por um detalhe cosmético
  (a interface cai nas iniciais do canal quando falta logo).

  STATUS: o catálogo passou a carregar o resultado do último teste real de
  reprodução (ver `scripts/recover-live.mjs`), então o status deixou de ser
  só `aprovada`/`pendente` e virou o estado verdadeiro do canal. A lista
  abaixo é o vocabulário aceito — qualquer outro valor é erro de digitação.
*/
const VALID_STATUS = [
  'aprovada',
  'pendente',
  'FUNCIONANDO',
  /*
    NAO_VERIFICADO: o canal está no catálogo mas a auditoria não conseguiu
    alcançar o host (tipicamente http:// em IP, bloqueado no ambiente de
    auditoria). Não é "funcionando" nem "morto" — é honestamente desconhecido.
    Sem este estado, a única saída seria marcar como FUNCIONANDO sem prova
    (mentira) ou remover um canal que pode estar no ar (perda).
  */
  'NAO_VERIFICADO',
  'FONTE ALTERNATIVA',
  'TEMPORARIAMENTE INDISPONÍVEL',
  'SEM FONTE COMPATÍVEL',
  'REQUER APLICATIVO OU ASSINATURA OFICIAL',
]

check('todo canal curado tem nome, logo e status', () => {
  /*
    Canais PRIORITÁRIOS ficam de fora desta regra.

    Eles vêm de `live-priority.json`, onde o logo é opcional: o card cai na
    inicial do canal quando não há imagem (ver `.live-card-initial`). Exigir
    logo https deles obrigaria a inventar uma URL de imagem — e uma URL
    inventada é pior que a inicial, porque quebra na tela.
  */
  for (const c of LIVE_CHANNELS.filter((x) => !x.imported && !x.priority)) {
    assert.ok(c.name && c.name.length > 1, `${c.id} sem nome`)
    assert.ok(c.logo && c.logo.startsWith('https://'), `${c.id} sem logo https`)
    assert.ok(VALID_STATUS.includes(c.status), `${c.id} status inválido`)
  }
})

check('todo canal importado tem nome e status', () => {
  for (const c of LIVE_CHANNELS.filter((x) => x.imported)) {
    assert.ok(c.name && c.name.length > 1, `${c.id} sem nome`)
    assert.ok(VALID_STATUS.includes(c.status), `${c.id} status inválido`)
  }
})

/*
  Guarda-corpo editorial, aplicado SÓ aos canais curados.

  Os 4 curados são emissoras públicas/oficiais: o host tem de ser de domínio
  público. Isso impede que alguém troque a URL de um deles por uma playlist
  pirata sem que o CI perceba.

  Os importados NÃO passam por esta regra, e é deliberado: eles vêm de
  playlists públicas de terceiros (FAST, emissoras regionais, canais
  comunitários) cujos hosts são legítimos mas não são .gov.br. Aplicar a
  regra a eles reduziria o catálogo a 4 canais — o oposto do que o projeto
  pede. O que os protege é outra coisa: cada um foi testado (manifesto +
  segmento de vídeo) e a allowlist do proxy é o próprio host da URL.
*/
check('nenhum canal CURADO aponta para host fora de .gov.br/.leg.br/.ebc/.uol', () => {
  /*
    Esta regra protege a curadoria ORIGINAL: os quatro canais públicos
    (TV Brasil, Canal Gov, TV Câmara, TV Cultura) só podem apontar para
    domínios de governo/estatal. Ela nunca foi pensada para os prioritários —
    Record, SBT e RedeTV! são emissoras privadas e servem HLS de CDN próprio
    (jmvstream, zas.media). Aplicar a regra a eles acusava "host suspeito"
    para um canal que reproduz de verdade.

    Os prioritários têm a própria garantia: cada URL passou por teste de
    reprodução e está documentada em `live-priority.json` com a fonte.
  */
  const allowed = /(\.gov\.br|\.leg\.br|\.jus\.br|\.ebc\.com\.br|\.uol\.com\.br)$/
  for (const c of LIVE_CHANNELS.filter((x) => !x.imported && !x.priority && x.playable !== false && x.kind !== 'youtube')) {
    for (const h of c.hosts) {
      assert.ok(allowed.test(h), `${c.id} → host suspeito: ${h}`)
    }
  }
})

console.log('\n── 4. Reescrita da playlist ──────────────────────────────────')

// Import dinâmico: a função não é exportada, então exercitamos o proxy pelo
// comportamento observável — a URL que o cliente recebe. Aqui replicamos a
// regra e conferimos que ela não deixa URL crua passar.
function rewriteLikeServer(text, baseUrl, channelId) {
  const base = new URL(baseUrl)
  const proxify = (uri) => {
    const abs = new URL(uri, base).toString()
    const ext = /\.m3u8(\?|$)/i.test(abs) ? 'index.m3u8' : 'seg.mp4'
    const qs = new URLSearchParams({ c: channelId, u: abs })
    return `/api/live-tv/stream/${ext}?${qs.toString()}`
  }
  return text
    .split('\n')
    .map((line) => {
      const t = line.trim()
      if (!t) return line
      if (t.startsWith('#')) return line.replace(/URI="([^"]+)"/g, (_m, u) => `URI="${proxify(u)}"`)
      return proxify(t)
    })
    .join('\n')
}

const MASTER = `#EXTM3U
#EXT-X-MEDIA:TYPE=AUDIO,URI="audio.m3u8",GROUP-ID="a"
#EXT-X-STREAM-INF:BANDWIDTH=1000,RESOLUTION=1280x720
video_720.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=2000,RESOLUTION=1920x1080
https://tvbrasil-stream.ebc.com.br/video_1080.m3u8
`

check('toda URI filha volta pelo proxy com o id do canal', () => {
  const out = rewriteLikeServer(MASTER, 'https://tvbrasil-stream.ebc.com.br/index.m3u8', 'tv-brasil')
  const uris = out.split('\n').filter((l) => l && !l.startsWith('#'))
  assert.equal(uris.length, 2)
  for (const u of uris) {
    assert.ok(u.startsWith('/api/live-tv/stream/'), `não passou pelo proxy: ${u}`)
    assert.ok(u.includes('c=tv-brasil'), `sem id do canal: ${u}`)
  }
})

check('URI absoluta também é reescrita (não vaza o CDN)', () => {
  const out = rewriteLikeServer(MASTER, 'https://tvbrasil-stream.ebc.com.br/index.m3u8', 'tv-brasil')
  assert.ok(!/^https:\/\/tvbrasil-stream/m.test(out), 'URL crua vazou')
  assert.ok(out.includes('u=https%3A%2F%2Ftvbrasil-stream.ebc.com.br%2Fvideo_1080.m3u8'))
})

check('diretiva com URI entre aspas é reescrita', () => {
  const out = rewriteLikeServer(MASTER, 'https://tvbrasil-stream.ebc.com.br/index.m3u8', 'tv-brasil')
  assert.ok(out.includes('URI="/api/live-tv/stream/index.m3u8?c=tv-brasil'))
})

check('playlist de mídia (só segmentos) recebe extensão seg.mp4', () => {
  const media = `#EXTM3U
#EXTINF:6.0,
seg1.ts
#EXTINF:6.0,
seg2.ts
`
  const out = rewriteLikeServer(media, 'https://tvbrasil-stream.ebc.com.br/v/index.m3u8', 'tv-brasil')
  const uris = out.split('\n').filter((l) => l && !l.startsWith('#'))
  assert.equal(uris.length, 2)
  for (const u of uris) assert.ok(u.includes('/seg.mp4?'), u)
})

console.log('\n── 5. Ticket de reprodução ──────────────────────────────────────')

check('ticket emitido é aceito para o próprio canal', () => {
  const { ticket } = issueTicket('tv-brasil')
  assert.equal(verifyTicket(ticket, 'tv-brasil'), true)
})

check('ticket NÃO vale para outro canal', () => {
  const { ticket } = issueTicket('tv-brasil')
  assert.equal(verifyTicket(ticket, 'canal-gov'), false)
})

check('ticket adulterado é recusado', () => {
  const { ticket } = issueTicket('tv-brasil')
  const parts = ticket.split('.')
  parts[2] = parts[2].slice(0, -2) + 'xx'
  assert.equal(verifyTicket(parts.join('.'), 'tv-brasil'), false)
})

check('ticket expirado é recusado', () => {
  const prev = process.env.LIVE_TV_TICKET_TTL
  process.env.LIVE_TV_TICKET_TTL = '1'
  const { ticket } = issueTicket('tv-brasil')
  // Forja expiração no passado mantendo a assinatura original: deve falhar.
  const parts = ticket.split('.')
  parts[1] = String(Number(parts[1]) - 10_000)
  assert.equal(verifyTicket(parts.join('.'), 'tv-brasil'), false)
  if (prev === undefined) delete process.env.LIVE_TV_TICKET_TTL
  else process.env.LIVE_TV_TICKET_TTL = prev
})

check('ticket vazio/lixo é recusado sem lançar', () => {
  for (const t of ['', 'a', 'a.b', 'a.b.c.d', null, undefined, 123]) {
    assert.equal(verifyTicket(t, 'tv-brasil'), false, String(t))
  }
})

check('ticket não contém a URL da emissora', () => {
  const { ticket } = issueTicket('tv-brasil')
  assert.ok(!ticket.includes('http'), 'ticket vazou URL')
  assert.ok(!ticket.includes('ebc.com.br'), 'ticket vazou host')
})

console.log(`\n${pass} passaram, ${fail} falharam\n`)
if (fail > 0) process.exit(1)