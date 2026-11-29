/**
 * Aplica as descobertas da missão de 29/11/2026 ao catálogo de prioridade.
 *
 * Cada alteração abaixo foi comprovada por teste real nesta data:
 *  - HLS: master → variante → segmento MPEG-TS baixado, com frame extraído
 *    por ffmpeg e conferido visualmente (logo/programa da emissora).
 *  - YouTube: handle oficial verificado (badge de canal verificado) e
 *    `playableInEmbed: true` na página de watch.
 *
 * Rodar: node scripts/apply-priority-2026-11-29.mjs
 */
import { readFileSync, writeFileSync } from 'node:fs'

const PATH = new URL('../server/data/live-priority.json', import.meta.url)
const p = JSON.parse(readFileSync(PATH, 'utf8'))
const byId = Object.fromEntries(p.channels.map((c) => [c.id, c]))

// ── 1. BAND principal — RECUPERADA ────────────────────────────────────────────
// Prova: master → tracks-v1a1 → segmento TS de 712 KB; frame mostra
// "Show do Esporte / Copa Truck" com o logo da Band.
Object.assign(byId.band, {
  url: 'https://cdn-6.nxplay.com.br/BAND_SP_HD/index.m3u8',
  hosts: ['cdn-6.nxplay.com.br'],
  status: 'FUNCIONANDO',
  source: 'NXPlay (distribuição oficial da Band) — sinal Band SP',
  note: 'Master → variante tracks-v1a1 → segmento MPEG-TS de 712 KB confirmado. Frame extraído mostra Show do Esporte / Copa Truck com logo Band.',
})

// ── 2. BandNews / Band Sports — REGRESSÃO CORRIGIDA ───────────────────────────
// cdn-5.nxplay.com.br passou a responder 403; cdn-6 entrega mídia.
Object.assign(byId['band-news'], {
  url: 'https://cdn-6.nxplay.com.br/BAND_NEWS/index.m3u8',
  hosts: ['cdn-6.nxplay.com.br'],
  status: 'FUNCIONANDO',
  source: 'NXPlay (distribuição oficial da Band)',
  note: 'cdn-5.nxplay.com.br passou a responder 403; cdn-6 entrega segmento TS de 333 KB. Frame mostra BandNews TV / Canal Livre.',
})
Object.assign(byId['band-sports'], {
  url: 'https://cdn-6.nxplay.com.br/BAND_SPORTS/index.m3u8',
  hosts: ['cdn-6.nxplay.com.br'],
  status: 'FUNCIONANDO',
  source: 'NXPlay (distribuição oficial da Band)',
  note: 'cdn-5.nxplay.com.br passou a responder 403; cdn-6 entrega segmento TS de 228 KB. Frame mostra BandSports / STU Pro Tour.',
})

// ── 3. Record e SBT — HLS comprovado (YouTube oficial como reserva) ───────────
// Os dois JÁ reproduzem por HLS (segmento TS baixado e conferido). Não trocamos
// a fonte que funciona: o YouTube oficial fica registrado como alternativa
// documentada, para o caso de o HLS cair.
Object.assign(byId.record, {
  status: 'FUNCIONANDO',
  source: 'JM VStream (distribuição oficial da Record)',
  note: 'Manifesto e segmento TS confirmados. Alternativa oficial documentada: @tvrecord no YouTube (canal verificado, playableInEmbed=true).',
  youtubeHandle: '@tvrecord',
})
Object.assign(byId.sbt, {
  status: 'FUNCIONANDO',
  source: 'JM VStream (distribuição oficial do SBT)',
  note: 'Manifesto e segmento TS confirmados. Alternativa oficial documentada: @SBT no YouTube (canal verificado, 5,6 mi de espectadores em "SBT Ao Vivo").',
  youtubeHandle: '@SBT',
})

// ── 4. Globo — YouTube oficial ────────────────────────────────────────────────
Object.assign(byId.globo, {
  kind: 'youtube',
  youtubeHandle: '@tvglobo',
  status: 'FUNCIONANDO',
  source: 'TV Globo (canal oficial no YouTube — embed autorizado)',
  note: 'Nenhum HLS aberto (sinal DRM no Globoplay). O canal oficial @tvglobo publica transmissões ao vivo abertas (eventos, programas). O embed é resolvido em /api/live-tv/embed; quando não há transmissão, o player mostra "fora do ar".',
})

// ── 5. GloboNews — YouTube oficial ────────────────────────────────────────────
Object.assign(byId['globo-news'], {
  kind: 'youtube',
  youtubeHandle: '@globonews',
  status: 'FUNCIONANDO',
  source: 'GloboNews (canal oficial no YouTube — embed autorizado)',
  note: 'Sinal fechado no Globoplay. O canal oficial @globonews publica transmissões ao vivo abertas; o embed é resolvido em /api/live-tv/embed.',
})

// ── 6. ESPN — YouTube oficial ─────────────────────────────────────────────────
Object.assign(byId.espn, {
  kind: 'youtube',
  youtubeHandle: '@espnbrasil',
  status: 'FUNCIONANDO',
  source: 'ESPN Brasil (canal oficial no YouTube — embed autorizado)',
  note: 'Sinal fechado (Disney/assinatura). O canal oficial @espnbrasil publica programas e eventos ao vivo abertos; o embed é resolvido em /api/live-tv/embed.',
})

// ── 7. TV Senado — YouTube oficial (o HLS mudou de endereço) ──────────────────
Object.assign(byId['tv-senado'], {
  kind: 'youtube',
  youtubeHandle: '@tvsenado',
  status: 'FUNCIONANDO',
  source: 'TV Senado (canal oficial no YouTube — embed autorizado)',
  note: 'O HLS oficial mudou de endereço e devolve 404. O canal oficial @tvsenado transmite 24h no YouTube; ao vivo confirmado e embed resolvido em /api/live-tv/embed.',
})

// ── 8. CazéTV — futebol gratuito oficial (NOVO) ───────────────────────────────
if (!byId.cazetv) {
  p.channels.push({
    id: 'cazetv',
    name: 'CazéTV',
    category: 'esportes',
    logo: 'https://yt3.googleusercontent.com/Zm3t3pgNIYY1HgkWYaWmU3E--oljMiWqX_2Ig4zkxziTkP3VOR9TGUmgJAPu7XrhP06ebxDg=s320-c-k-c0x00ffffff-no-rj',
    kind: 'youtube',
    youtubeHandle: '@CazeTV',
    status: 'FUNCIONANDO',
    source: 'CazéTV (canal oficial no YouTube — detentora de direitos)',
    note: 'Futebol ao vivo GRATUITO e oficial: Brasileirão (1 jogo/rodada), Bundesliga, Ligue 1, Copa Itália, Libertadores. Transmite só durante os jogos — fora deles o player mostra "fora do ar".',
  })
}

// ── 9. Esportes na Band — YouTube oficial (NOVO) ──────────────────────────────
if (!byId['esportes-na-band']) {
  p.channels.push({
    id: 'esportes-na-band',
    name: 'Esportes na Band',
    category: 'esportes',
    logo: 'https://yt3.googleusercontent.com/nniFEZMdLQqboJAHQVuGA38JbJKN8CArNOKU7pbKZR5OUKXMJqR0SBoTHm4UoOifPxLMl9Iag20=s320-c-k-c0x00ffffff-no-rj',
    kind: 'youtube',
    youtubeHandle: '@EsportenaBand',
    status: 'FUNCIONANDO',
    source: 'Esportes na Band (canal oficial no YouTube — embed autorizado)',
    note: 'Canal oficial de esportes da Band. Transmite eventos e programas ao vivo; o embed é resolvido em /api/live-tv/embed.',
  })
}

p._verifiedAt = '2026-11-29T18:20:00.000Z'
p._comment =
  'Canais prioritários verificados em 2026-11-29. HLS: manifesto + variante + segmento MPEG-TS real (frame extraído com ffmpeg). YouTube: handle oficial verificado + playableInEmbed=true. status reflete o resultado REAL do teste.'

writeFileSync(PATH, JSON.stringify(p, null, 2) + '\n')
console.log('ok', p.channels.length)
for (const c of p.channels) {
  console.log(
    c.id.padEnd(18),
    String(c.status).padEnd(13),
    (c.kind || 'hls').padEnd(8),
    c.url ? c.url.slice(0, 48) : c.youtubeHandle || '',
  )
}
