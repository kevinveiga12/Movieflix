#!/usr/bin/env node
/**
 * TESTE — LIMITE DE QUALIDADE DE VÍDEO POR PLANO
 *
 * Verifica a REGRA em si (não a UI): o mapa plano→teto, o filtro do manifesto
 * mestre e a assinatura das URLs do proxy. É o que garante que o limite é
 * APLICADO, e não só exibido.
 *
 * Roda sem rede e sem banco: importa os módulos puros do servidor.
 *
 *   node scripts/test-video-quality.mjs
 *
 * Sai com código 1 se qualquer asserção falhar.
 */
import {
  PLAN_MAX_HEIGHT,
  qualityForAccess,
  maxHeightForPlan,
  normalizePlanCode,
  filterMasterPlaylist,
  signStreamParams,
  verifyStreamSig,
  signedStreamUrl,
  selectVariantForPlan,
  qualityLabelForHeight,
} from '../server/lib/video-quality.js'

let pass = 0
let fail = 0
const failures = []

function ok(name, cond, detail = '') {
  if (cond) {
    pass++
    console.log(`  ✓ ${name}`)
  } else {
    fail++
    failures.push(`${name}${detail ? ` — ${detail}` : ''}`)
    console.log(`  ✗ ${name}${detail ? ` — ${detail}` : ''}`)
  }
}

function eq(name, actual, expected) {
  ok(name, actual === expected, `esperado ${JSON.stringify(expected)}, veio ${JSON.stringify(actual)}`)
}

/* ── 1. MAPA PLANO → TETO ─────────────────────────────────────────────────── */
console.log('\n1. Mapa plano → teto de resolução')
eq('Básico = 720p', PLAN_MAX_HEIGHT.basico, 720)
eq('Médio = 1080p', PLAN_MAX_HEIGHT.standard, 1080)
eq('Premium = 4K', PLAN_MAX_HEIGHT.premium, 2160)

eq('normalizePlanCode("basico")', normalizePlanCode('basico'), 'basico')
eq('normalizePlanCode("simple")', normalizePlanCode('simple'), 'basico')
eq('normalizePlanCode("standard")', normalizePlanCode('standard'), 'standard')
eq('normalizePlanCode("medio")', normalizePlanCode('medio'), 'standard')
eq('normalizePlanCode("premium")', normalizePlanCode('premium'), 'premium')
eq('normalizePlanCode("4k")', normalizePlanCode('4k'), 'premium')
eq('normalizePlanCode("")', normalizePlanCode(''), null)

eq('maxHeightForPlan("basico")', maxHeightForPlan('basico'), 720)
eq('maxHeightForPlan("standard")', maxHeightForPlan('standard'), 1080)
eq('maxHeightForPlan("premium")', maxHeightForPlan('premium'), 2160)
eq('maxHeightForPlan(desconhecido) cai no piso', maxHeightForPlan('xyz'), 720)

/* ── 2. qualityForAccess ──────────────────────────────────────────────────── */
console.log('\n2. qualityForAccess — o bloco que o player recebe')

const basico = qualityForAccess({ reason: 'plan', plan: { code: 'basico' } })
eq('Básico max_height', basico.max_height, 720)
eq('Básico label', basico.label, '720p')
eq('Básico capped', basico.capped, true)
eq('Básico plan_name', basico.plan_name, 'Básico')

const medio = qualityForAccess({ reason: 'plan', plan: { code: 'standard' } })
eq('Médio max_height', medio.max_height, 1080)
eq('Médio label', medio.label, '1080p')
eq('Médio capped', medio.capped, true)

const premium = qualityForAccess({ reason: 'plan', plan: { code: 'premium' } })
eq('Premium max_height', premium.max_height, 2160)
eq('Premium label', premium.label, '4K')
eq('Premium capped (4K é o teto da plataforma)', premium.capped, false)

const trial = qualityForAccess({ reason: 'trial', plan: null })
eq('Mês grátis cai no piso 720p', trial.max_height, 720)
eq('Mês grátis capped', trial.capped, true)

const admin = qualityForAccess({ reason: 'admin', plan: null })
eq('Admin recebe o teto 4K', admin.max_height, 2160)
eq('Admin não é limitado', admin.capped, false)

/* ── 3. FILTRO DO MANIFESTO MESTRE ────────────────────────────────────────── */
console.log('\n3. Filtro do manifesto mestre — a aplicação REAL')

const MASTER = `#EXTM3U
#EXT-X-VERSION:3
#EXT-X-INDEPENDENT-SEGMENTS
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="pt",DEFAULT=YES,URI="audio/pt.m3u8"
#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=854x480,CODECS="avc1.4d401f,mp4a.40.2"
480/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720,CODECS="avc1.4d401f,mp4a.40.2"
720/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2"
1080/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=15000000,RESOLUTION=3840x2160,CODECS="hvc1.2.4.L153,mp4a.40.2"
2160/index.m3u8
`

// Básico (720): só a 720p deve sobrar.
const b = filterMasterPlaylist(MASTER, 720)
ok('Básico: filtro aplicado', b.applied === true)
eq('Básico: faixa servida = 720p', b.chosen.height, 720)
ok('Básico: manifesto NÃO contém 1080', !/1920x1080/.test(b.text))
ok('Básico: manifesto NÃO contém 4K', !/3840x2160/.test(b.text))
ok('Básico: manifesto NÃO contém 480 (é a melhor abaixo)', !/854x480/.test(b.text))
ok('Básico: mantém a faixa de áudio', /#EXT-X-MEDIA:TYPE=AUDIO/.test(b.text))
ok('Básico: mantém INDEPENDENT-SEGMENTS', /#EXT-X-INDEPENDENT-SEGMENTS/.test(b.text))
ok('Básico: URI da variante presente', /720\/index\.m3u8/.test(b.text))
eq('Básico: não marcado como capped', b.capped, false)

// Médio (1080): 1080p, sem 4K.
const m = filterMasterPlaylist(MASTER, 1080)
eq('Médio: faixa servida = 1080p', m.chosen.height, 1080)
ok('Médio: manifesto NÃO contém 4K', !/3840x2160/.test(m.text))
ok('Médio: manifesto contém 1080', /1920x1080/.test(m.text))

// Premium (2160): 4K liberado.
const p = filterMasterPlaylist(MASTER, 2160)
eq('Premium: faixa servida = 4K', p.chosen.height, 2160)
ok('Premium: manifesto contém 4K', /3840x2160/.test(p.text))

// Título sem a resolução do plano: melhor abaixo do limite.
const SEM_1080 = `#EXTM3U
#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=854x480
480/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720
720/index.m3u8
`
const s = filterMasterPlaylist(SEM_1080, 1080)
eq('Sem 1080: cai na melhor abaixo (720p)', s.chosen.height, 720)
ok('Sem 1080: não marcado como capped', s.capped === false)

// Título só com faixas ACIMA do plano: serve a MELHOR disponível.
//
// MUDANÇA DE REGRA (2026-12-01): antes servia a MENOR, e o resultado era o
// play travado/borrado quando o título não tinha faixa na preferência do plano.
// A resolução do plano é uma PREFERÊNCIA, não uma limitação — o play nunca pode
// ser bloqueado nem degradado por falta da resolução preferencial.
const SO_4K = `#EXTM3U
#EXT-X-STREAM-INF:BANDWIDTH=15000000,RESOLUTION=3840x2160
2160/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=8000000,RESOLUTION=2560x1440
1440/index.m3u8
`
const o = filterMasterPlaylist(SO_4K, 720)
eq('Só acima do plano: serve a MELHOR disponível (4K)', o.chosen.height, 2160)
eq('Só acima do plano: marcado como capped', o.capped, true)

// Playlist de MÍDIA (sem STREAM-INF) passa intacta.
const MEDIA = `#EXTM3U
#EXT-X-TARGETDURATION:6
#EXTINF:6.0,
seg0.js
#EXTINF:6.0,
seg1.js
#EXT-X-ENDLIST
`
const md = filterMasterPlaylist(MEDIA, 720)
eq('Playlist de mídia: não é filtrada', md.applied, false)
eq('Playlist de mídia: texto intacto', md.text, MEDIA)

/* ── 4. ASSINATURA DAS URLs ───────────────────────────────────────────────── */
console.log('\n4. Assinatura — impede trocar q=720 por q=2160')

const u = 'https://cdn.example.com/movie/master.m3u8'
const r = 'https://v2.watchplay.shop/'
const sig720 = signStreamParams({ u, r, cap: 720 })

ok('Assinatura 720 válida', verifyStreamSig({ u, r, cap: 720, sig: sig720 }))
ok('Assinatura 720 NÃO vale para 2160', !verifyStreamSig({ u, r, cap: 2160, sig: sig720 }))
ok('Assinatura 720 NÃO vale para outra URL', !verifyStreamSig({ u: u + 'x', r, cap: 720, sig: sig720 }))
ok('Assinatura 720 NÃO vale para outro referer', !verifyStreamSig({ u, r: 'https://evil.test/', cap: 720, sig: sig720 }))
ok('Sem assinatura é recusado', !verifyStreamSig({ u, r, cap: 720, sig: '' }))

const url = signedStreamUrl({ url: u, referer: r, maxHeight: 1080, kind: 'index.m3u8' })
ok('URL assinada tem caminho /api/stream/index.m3u8', url.startsWith('/api/stream/index.m3u8?'))
ok('URL assinada carrega q=1080', /[?&]q=1080(&|$)/.test(url))
ok('URL assinada carrega s=', /[?&]s=/.test(url))

/* ── 5. INTEGRAÇÃO: filtro + reescrita, como a rota faz ───────────────────── */
console.log('\n5. Integração — filtro + reescrita (o que a rota /api/stream faz)')

const { rewritePlaylist } = await import('../server/lib/stream-resolver.js')

const MASTER2 = `#EXTM3U
#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=854x480
480/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720
720/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
1080/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=15000000,RESOLUTION=3840x2160
2160/index.m3u8
`
const base = 'https://cdn.example.com/movie/master.m3u8'
const ref = 'https://v2.watchplay.shop/'

for (const [plan, cap, expect] of [
  ['Básico', 720, 720],
  ['Médio', 1080, 1080],
  ['Premium', 2160, 2160],
]) {
  const f = filterMasterPlaylist(MASTER2, cap)
  const out = rewritePlaylist(f.text, base, ref, cap)
  const heights = [...out.matchAll(/RESOLUTION=\d+x(\d+)/g)].map((m) => Number(m[1]))
  eq(`${plan}: só a faixa ${expect}p no manifesto final`, heights.join(','), String(expect))
  ok(`${plan}: URIs filhas carregam q=${cap}`, out.includes(`q=${cap}`))
  ok(`${plan}: URIs filhas carregam assinatura`, /[?&]s=/.test(out))
  ok(`${plan}: nenhuma URI crua do CDN`, !/^https:\/\/cdn\.example\.com/m.test(out))
}

// A assinatura das URIs filhas tem de ser válida para o MESMO teto.
const f720 = filterMasterPlaylist(MASTER2, 720)
const out720 = rewritePlaylist(f720.text, base, ref, 720)
const child = out720.split('\n').find((l) => l.startsWith('/api/stream/'))
const childUrl = new URL('http://x' + child)
ok(
  'URI filha: assinatura confere com o teto 720',
  verifyStreamSig({
    u: childUrl.searchParams.get('u'),
    r: childUrl.searchParams.get('r'),
    cap: Number(childUrl.searchParams.get('q')),
    sig: childUrl.searchParams.get('s'),
  }),
)

/* ── RESULTADO ────────────────────────────────────────────────────────────── */
/* ── 6. PREFERÊNCIA POR PLANO — Testes A, B e C ─────────────────────────── */
console.log('\n6. Preferência de qualidade por plano — Testes A, B e C')

const V_720_1080_4K = [
  { width: 1280, height: 720, bandwidth: 2500000 },
  { width: 1920, height: 1080, bandwidth: 5000000 },
  { width: 3840, height: 2160, bandwidth: 15000000 },
]
const V_720_1080 = [
  { width: 1280, height: 720, bandwidth: 2500000 },
  { width: 1920, height: 1080, bandwidth: 5000000 },
]
const V_720 = [{ width: 1280, height: 720, bandwidth: 2500000 }]

// Teste A — 720p + 1080p + 4K
eq('A · Básico → 720p', selectVariantForPlan(V_720_1080_4K, 'basico').height, 720)
eq('A · Médio → 1080p', selectVariantForPlan(V_720_1080_4K, 'standard').height, 1080)
eq('A · Premium → 4K', selectVariantForPlan(V_720_1080_4K, 'premium').height, 2160)

// Teste B — 720p + 1080p (sem 4K)
eq('B · Básico → 720p', selectVariantForPlan(V_720_1080, 'basico').height, 720)
eq('B · Médio → 1080p', selectVariantForPlan(V_720_1080, 'standard').height, 1080)
eq(
  'B · Premium → 1080p (melhor disponível, NÃO bloqueia)',
  selectVariantForPlan(V_720_1080, 'premium').height,
  1080,
)

// Teste C — só 720p
eq('C · Básico → 720p', selectVariantForPlan(V_720, 'basico').height, 720)
eq('C · Médio → 720p', selectVariantForPlan(V_720, 'standard').height, 720)
eq('C · Premium → 720p', selectVariantForPlan(V_720, 'premium').height, 720)

// Nunca bloqueia quando há variante com altura conhecida.
ok('Nunca bloqueia: sempre há escolha', selectVariantForPlan(V_720, 'premium') !== null)
eq('Sem variantes → null (não inventa)', selectVariantForPlan([], 'premium'), null)

// Rótulos da sinopse
eq('Rótulo 2160 → 4K', qualityLabelForHeight(2160), '4K')
eq('Rótulo 1080 → 1080p', qualityLabelForHeight(1080), '1080p')
eq('Rótulo 720 → 720p', qualityLabelForHeight(720), '720p')
eq('Rótulo 0 → não verificada', qualityLabelForHeight(0), 'Qualidade não verificada')

/* ── 7. PERÍODO GRATUITO — 7 dias, configurável ─────────────────────────── */
console.log('\n7. Período gratuito — padrão 7 dias, configurável')

const ftc = await import('../server/lib/free-trial-config.js')
eq('Padrão = 7 dias', ftc.DEFAULT_FREE_TRIAL_DAYS, 7)
eq('getFreeTrialDays() começa em 7', ftc.getFreeTrialDays(), 7)
eq('normalizeFreeTrialDays(7)', ftc.normalizeFreeTrialDays(7), 7)
eq('normalizeFreeTrialDays("14")', ftc.normalizeFreeTrialDays('14'), 14)
eq('normalizeFreeTrialDays(0) recusado', ftc.normalizeFreeTrialDays(0), null)
eq('normalizeFreeTrialDays(999) recusado', ftc.normalizeFreeTrialDays(999), null)
eq('normalizeFreeTrialDays("abc") recusado', ftc.normalizeFreeTrialDays('abc'), null)

/* ── 8. PARSER DO SEGMENTO DE INICIALIZAÇÃO (playlist de mídia) ─────────── */
console.log('\n8. Resolução real de playlist de mídia — caixa tkhd')

const { parseInitSegmentResolution } = await import('../server/lib/video-quality.js')

/**
 * Monta um init segment MP4 mínimo: ftyp + moov > trak > tkhd.
 * `tkhd` com width/height em ponto fixo 16.16 nos últimos 8 bytes.
 */
function buildInitSegment(width, height) {
  const tkhdBody = Buffer.alloc(84)
  tkhdBody.writeUInt32BE(width * 65536, 76)
  tkhdBody.writeUInt32BE(height * 65536, 80)
  const tkhd = Buffer.concat([
    Buffer.from([0, 0, 0, 0]),
    Buffer.from('tkhd', 'latin1'),
    tkhdBody,
  ])
  tkhd.writeUInt32BE(tkhd.length, 0)

  const trak = Buffer.concat([Buffer.from([0, 0, 0, 0]), Buffer.from('trak', 'latin1'), tkhd])
  trak.writeUInt32BE(trak.length, 0)

  const moov = Buffer.concat([Buffer.from([0, 0, 0, 0]), Buffer.from('moov', 'latin1'), trak])
  moov.writeUInt32BE(moov.length, 0)

  const ftyp = Buffer.concat([
    Buffer.from([0, 0, 0, 16]),
    Buffer.from('ftyp', 'latin1'),
    Buffer.from('isom', 'latin1'),
    Buffer.from([0, 0, 0, 0]),
  ])

  return Buffer.concat([ftyp, moov])
}

const init720 = parseInitSegmentResolution(buildInitSegment(1280, 720))
eq('tkhd 1280x720 → largura', init720?.width, 1280)
eq('tkhd 1280x720 → altura', init720?.height, 720)

const init4k = parseInitSegmentResolution(buildInitSegment(3840, 2160))
eq('tkhd 3840x2160 → altura', init4k?.height, 2160)
eq('tkhd 3840x2160 → rótulo 4K', qualityLabelForHeight(init4k?.height), '4K')

eq('buffer sem tkhd → null', parseInitSegmentResolution(Buffer.from('nao-e-mp4')), null)

/* ── RESULTADO ──────────────────────────────────────────────────────────── */
console.log(`\n${'─'.repeat(60)}`)
console.log(`  ${pass} passaram, ${fail} falharam`)
if (fail) {
  console.log('\nFalhas:')
  for (const f of failures) console.log(`  • ${f}`)
  process.exit(1)
}
console.log('  Limite de qualidade por plano: OK\n')
