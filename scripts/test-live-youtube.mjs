/**
 * Teste dos canais com transmissão OFICIAL no YouTube.
 *
 * ── O QUE ESTE TESTE PROVA ──────────────────────────────────────────────────
 *
 *  1. Todo canal `kind: 'youtube'` tem um handle oficial válido.
 *  2. O resolvedor (`resolveLiveVideo`) devolve um ID de vídeo REAL para os
 *     canais que estão ao vivo agora — e confirma `isLiveNow`.
 *  3. O embed montado aponta para o domínio oficial do YouTube
 *     (`youtube-nocookie.com/embed/<id>`), nunca para um host arbitrário.
 *  4. Um handle inexistente NÃO vira "ao vivo" — devolve `live: false`.
 *
 * ── O QUE ELE NÃO FAZ ───────────────────────────────────────────────────────
 *
 * Não baixa, não reencoda e não faz proxy do vídeo. Não extrai `hlsManifestUrl`
 * nem contorna DRM. Só confirma que o embed oficial é resolvível — que é o que
 * o player usa.
 *
 * Uso: node scripts/test-live-youtube.mjs
 */
import { allLiveChannels } from '../server/lib/live-tv.js'
import { resolveLiveVideo, embedUrlFor, clearYoutubeCache } from '../server/lib/youtube-live.js'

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

const yt = allLiveChannels().filter((c) => c.kind === 'youtube')

console.log('\nCatálogo — canais YouTube')
check('há canais com transmissão oficial no YouTube', yt.length >= 6, `${yt.length}`)
check(
  'todo canal youtube tem handle oficial válido',
  yt.every((c) => /^@[\w.-]+$/.test(c.youtubeHandle || '')),
)
check(
  'todo canal youtube é reproduzível (playable)',
  yt.every((c) => c.playable !== false),
)
check(
  'todo canal youtube tem logo https',
  yt.every((c) => /^https:\/\//i.test(c.logo || '')),
)

console.log('\nResolvedor — embed oficial')
clearYoutubeCache()

let liveCount = 0
for (const c of yt) {
  const r = await resolveLiveVideo(c.youtubeHandle)
  if (r.live && r.videoId) {
    liveCount++
    const url = embedUrlFor(r.videoId)
    const okHost = url.startsWith('https://www.youtube-nocookie.com/embed/')
    const okId = url.includes(r.videoId)
    console.log(`    ✓ ${c.name.padEnd(18)} ao vivo — ${r.videoId}`)
    check(`  ${c.name}: embed no domínio oficial`, okHost && okId, url)
  } else {
    console.log(`    · ${c.name.padEnd(18)} fora do ar agora (id=${r.videoId || '-'})`)
  }
}

check('pelo menos 1 canal ao vivo agora', liveCount >= 1, `${liveCount}/${yt.length}`)

console.log('\nCasos negativos')
const bogus = await resolveLiveVideo('@canal-que-nao-existe-xyz-123')
check('handle inexistente não vira "ao vivo"', bogus.live === false && !bogus.videoId)
check('embedUrlFor(null) devolve string vazia', embedUrlFor(null) === '')

console.log(`\n${pass} passaram, ${fail} falharam`)
if (fail > 0) {
  console.log('\nFalhas:')
  for (const f of failures) console.log(`  - ${f}`)
  process.exit(1)
}
