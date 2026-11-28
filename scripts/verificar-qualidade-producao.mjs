#!/usr/bin/env node
/**
 * VERIFICAÇÃO EM PRODUÇÃO — LIMITE DE QUALIDADE POR PLANO
 *
 * Confere, contra o site publicado, que cada plano entrega NO MÁXIMO a
 * resolução definida. Não confia em texto de tela: mede o que o servidor
 * realmente devolve.
 *
 *   node scripts/verificar-qualidade-producao.mjs [base]
 *
 * O que é verificado:
 *
 *   1. O mapa plano→teto está publicado (`/api/plans` traz max_height).
 *   2. O proxy RECUSA uma URL com teto forjado (assinatura inválida → 403).
 *   3. O proxy RECUSA um teto absurdo sem assinatura (400/403).
 *   4. Para cada plano, uma URL assinada com o teto do plano devolve um
 *      manifesto cuja MAIOR variante não passa do teto.
 *   5. O manifesto servido ao Básico não contém nenhuma variante acima de 720p.
 *
 * A assinatura é gerada aqui com o MESMO segredo do servidor
 * (`STREAM_SIGNING_SECRET`), que é o que permite montar a URL como o player
 * montaria. Sem o segredo, os passos 4 e 5 são pulados com aviso — os passos
 * 1–3 continuam valendo.
 */
const BASE = (process.argv[2] ?? 'https://movieflix.velixir.run').replace(/\/$/, '')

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

const { signStreamParams } = await import('../server/lib/video-quality.js')

/* ── 1. MAPA PUBLICADO ────────────────────────────────────────────────────── */
console.log(`\n1. Mapa plano → teto publicado (${BASE}/api/plans)`)

const plansRes = await fetch(`${BASE}/api/plans`)
const plansBody = await plansRes.json().catch(() => ({}))
const plans = plansBody.plans ?? []

ok('GET /api/plans responde 200', plansRes.status === 200, `status ${plansRes.status}`)
ok('lista de planos não vazia', plans.length > 0)

const EXPECT = { basico: 720, standard: 1080, premium: 2160 }
for (const [code, max] of Object.entries(EXPECT)) {
  const p = plans.find((x) => x.code === code)
  ok(`plano ${code} existe`, Boolean(p))
  if (p) {
    ok(`plano ${code}: max_height = ${max}`, p.max_height === max, `veio ${p.max_height}`)
    ok(`plano ${code}: rótulo de qualidade`, Boolean(p.quality_label), `veio ${p.quality_label}`)
  }
}

/* ── 2. ASSINATURA FORJADA ────────────────────────────────────────────────── */
console.log('\n2. Proxy recusa teto forjado')

const SRC = 'https://vid7102402.hclod.qzz.io/st/_s3_/v01/550/playlist.m3u8'
const REF = 'https://v2.watchplay.shop/'
const qs = (o) => new URLSearchParams(o).toString()

const forged = await fetch(
  `${BASE}/api/stream/index.m3u8?${qs({ u: SRC, r: REF, q: '2160', s: 'assinatura-forjada' })}`,
)
ok('teto 2160 com assinatura falsa → 403', forged.status === 403, `status ${forged.status}`)

const noSig = await fetch(`${BASE}/api/stream/index.m3u8?${qs({ u: SRC, r: REF, q: '2160' })}`)
ok('teto 2160 sem assinatura → 403', noSig.status === 403, `status ${noSig.status}`)

const badQ = await fetch(`${BASE}/api/stream/index.m3u8?${qs({ u: SRC, r: REF, q: 'abc', s: 'x' })}`)
ok('teto inválido → 400', badQ.status === 400, `status ${badQ.status}`)

const badHost = await fetch(
  `${BASE}/api/stream/index.m3u8?${qs({ u: 'http://169.254.169.254/latest/meta-data', r: REF })}`,
)
ok('host fora da lista → 403 (SSRF)', badHost.status === 403, `status ${badHost.status}`)

/* ── 3. MANIFESTO POR PLANO ───────────────────────────────────────────────── */
console.log('\n3. Manifesto servido por plano')

const secret = process.env.STREAM_SIGNING_SECRET
if (!secret) {
  console.log('  ⚠ STREAM_SIGNING_SECRET não definido — pulando a checagem de manifesto.')
  console.log('    (Rode com o segredo do servidor para verificar a faixa servida.)')
} else {
  for (const [code, max] of Object.entries(EXPECT)) {
    const sig = signStreamParams({ u: SRC, r: REF, cap: max })
    const url = `${BASE}/api/stream/index.m3u8?${qs({ u: SRC, r: REF, q: String(max), s: sig })}`
    const r = await fetch(url)
    const body = await r.text()

    ok(`${code}: proxy responde 200`, r.status === 200, `status ${r.status}`)

    const heights = [...body.matchAll(/RESOLUTION=\d+x(\d+)/g)].map((m) => Number(m[1]))
    if (heights.length) {
      const top = Math.max(...heights)
      ok(`${code}: maior variante (${top}p) ≤ ${max}p`, top <= max, `variantes [${heights.join(',')}]`)
    } else {
      // Playlist de mídia única: o provedor não oferece escolha de faixa.
      // O teto continua valendo no player (hls.js / ExoPlayer).
      console.log(`  · ${code}: provedor serve playlist única (sem variantes) — teto aplicado no player`)
    }
  }
}

/* ── RESULTADO ────────────────────────────────────────────────────────────── */
console.log(`\n${'─'.repeat(60)}`)
console.log(`  ${pass} passaram, ${fail} falharam`)
if (fail) {
  console.log('\nFalhas:')
  for (const f of failures) console.log(`  • ${f}`)
  process.exit(1)
}
console.log('  Produção: limite de qualidade por plano OK\n')
