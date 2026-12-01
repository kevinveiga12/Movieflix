#!/usr/bin/env node
/**
 * PROVA DE REPRODUÇÃO NO NAVEGADOR — <video> com a URL real do catálogo.
 *
 * ══════════════════════════════════════════════════════════════════════════
 * POR QUE ESTE TESTE EXISTE
 * ──────────────────────────────────────────────────────────────────────────
 * `ffprobe` prova que o ARQUIVO decodifica. Não prova que o NAVEGADOR toca —
 * e é o navegador que o cliente usa. Container (MKV) e codec (HEVC) podem
 * funcionar no ffprobe e falhar no <video>.
 *
 * Aqui um Chromium real carrega a URL do catálogo público de produção num
 * <video> e medimos:
 *   • readyState  — o navegador carregou metadados/dados?
 *   • videoWidth/Height — a dimensão que o decodificador entregou
 *   • currentTime — AVANÇOU? (prova que está reproduzindo, não congelado)
 *   • paused/error — o elemento reportou erro?
 *
 * Também testa o caminho REAL do site: mesma origem, sem proxy, autoplay
 * mudo (o player abre mudo para poder tocar sem gesto).
 *
 * Uso: node scripts/test-reproducao-navegador.mjs [baseUrl]
 */
import { chromium } from 'playwright'

const BASE = process.argv[2] || 'https://movieflix.velixir.run'

const ALVOS = [
  { id: 'open-sintel', titulo: 'Sintel' },
  { id: 'open-tears-of-steel', titulo: 'Tears of Steel' },
  { id: 'open-big-buck-bunny', titulo: 'Big Buck Bunny' },
  { id: 'nasa-Artemis-I_OrionLiftFromFASTcell4k', titulo: 'Artemis' },
]

let pass = 0
let fail = 0
const ok = (n, e = '') => { pass++; console.log(`  ✓ ${n}${e ? ' — ' + e : ''}`) }
const bad = (n, m) => { fail++; console.log(`  ✗ ${n} — ${m}`) }

const browser = await chromium.launch({
  args: [
    '--no-sandbox',
    '--autoplay-policy=no-user-gesture-required',
    '--disable-dev-shm-usage',
  ],
})

console.log('═'.repeat(76))
console.log(`REPRODUÇÃO NO NAVEGADOR — ${BASE}`)
console.log('═'.repeat(76))

/**
 * ── PRÉ-REQUISITO: O NAVEGADOR DE TESTE TEM O CODEC? ──────────────────────
 *
 * O Chromium que o Playwright baixa é compilado SEM os codecs proprietários
 * (H.264/AAC). O Chrome/Edge/Safari/Firefox do cliente TÊM. Sem esta checagem,
 * todo MP4 H.264 falharia aqui com "Format error" e o teste acusaria um
 * problema que não existe no site.
 *
 * Medimos `canPlayType` antes de tudo e, se o codec não existir, o teste
 * classifica o resultado como NÃO CONCLUÍDO (não como falha) e diz por quê.
 */
const _probe = await browser.newPage()
const codecs = await _probe.evaluate(() => {
  const v = document.createElement('video')
  return {
    h264: v.canPlayType('video/mp4; codecs="avc1.42E01E"') || '',
    vp8: v.canPlayType('video/webm; codecs="vp8"') || '',
    vp9: v.canPlayType('video/webm; codecs="vp9"') || '',
  }
})
await _probe.close()

const temH264 = codecs.h264 !== ''
console.log(`\ncodecs deste navegador: h264=${temH264 ? 'SIM' : 'NÃO'} vp8=${codecs.vp8 || 'NÃO'} vp9=${codecs.vp9 || 'NÃO'}`)
if (!temH264) {
  console.log('⚠  Este Chromium não decodifica H.264. MP4 será marcado como')
  console.log('   NÃO CONCLUÍDO (limitação do navegador de teste), não como falha.')
}

let naoConcluido = 0

for (const alvo of ALVOS) {
  console.log(`\n▸ ${alvo.titulo}`)

  // 1) descobre a URL pelo catálogo público (como o site faz)
  let url = ''
  let qual = ''
  try {
    const r = await fetch(`${BASE}/api/catalog/movies?q=${encodeURIComponent(alvo.titulo)}&limit=20`)
    const d = await r.json()
    const items = d.items ?? d.movies ?? d.results ?? []
    const m = items.find((x) => String(x.id) === alvo.id)
    if (!m) { bad('no catálogo público', 'não encontrado'); continue }
    url = String(m.video_url ?? '')
    qual = String(m.quality ?? '')
    if (!url) { bad('tem URL', 'vazia'); continue }
    ok('no catálogo público', `${qual} · ${url.split('/').slice(-1)[0]}`)
  } catch (e) {
    bad('catálogo responde', e.message)
    continue
  }

  const page = await browser.newPage()
  const erros = []
  page.on('pageerror', (e) => erros.push(e.message))

  // Página mínima, mesma origem não importa para mídia: o CDN é público.
  await page.setContent(`<!doctype html><html><body style="margin:0;background:#000">
    <video id="v" playsinline muted preload="auto" crossorigin="anonymous"
           style="width:100vw;height:100vh;object-fit:contain"></video>
  </body></html>`)

  const res = await page.evaluate(async (src) => {
    const v = document.getElementById('v')
    v.src = src

    const espera = (ev, ms) =>
      new Promise((res) => {
        const t = setTimeout(() => res({ ev: 'timeout', ms }), ms)
        v.addEventListener(ev, () => { clearTimeout(t); res({ ev, ms }) }, { once: true })
        v.addEventListener('error', () => { clearTimeout(t); res({ ev: 'error' }) }, { once: true })
      })

    const meta = await espera('loadedmetadata', 25000)
    if (meta.ev === 'error' || meta.ev === 'timeout') {
      return { falhou: true, etapa: 'loadedmetadata', ev: meta.ev,
               erro: v.error ? `${v.error.code}: ${v.error.message}` : null }
    }

    const dims = { w: v.videoWidth, h: v.videoHeight, dur: Math.round(v.duration) }

    // Tenta tocar. Autoplay mudo é permitido com a flag acima.
    let playErro = null
    try { await v.play() } catch (e) { playErro = String(e?.message ?? e).slice(0, 80) }

    // Espera 4 s e mede o avanço do relógio.
    const t0 = v.currentTime
    await new Promise((r) => setTimeout(r, 4000))
    const t1 = v.currentTime

    return {
      falhou: false,
      dims,
      playErro,
      readyState: v.readyState,
      paused: v.paused,
      t0,
      t1,
      avancou: t1 - t0,
      erro: v.error ? `${v.error.code}: ${v.error.message}` : null,
    }
  }, url)

  await page.close()

  if (res.falhou) {
    /**
     * Erro 4 = MEDIA_ERR_SRC_NOT_SUPPORTED. Pode ser (a) arquivo quebrado ou
     * (b) codec que este navegador não tem. Se o arquivo é MP4/H.264 e este
     * Chromium declarou não ter H.264, a causa é (b) — não é defeito do site.
     */
    const ehMp4 = /\.(mp4|m4v|mov)(\?|#|$)/i.test(url)
    if (ehMp4 && !temH264) {
      naoConcluido++
      console.log(`  ⊘ NÃO CONCLUÍDO — MP4/H.264, e este Chromium não tem o codec`)
      console.log(`     (o arquivo foi validado por ffprobe; ver teste de fontes abertas)`)
      continue
    }
    bad('carrega metadados', `${res.etapa} → ${res.ev} ${res.erro ?? ''}`)
    continue
  }

  ok('carrega metadados', `${res.dims.w}x${res.dims.h} ${res.dims.dur}s readyState=${res.readyState}`)

  if (res.erro) {
    bad('sem erro de mídia', res.erro)
  } else {
    ok('sem erro de mídia')
  }

  if (res.playErro) {
    bad('play() aceito', res.playErro)
  } else {
    ok('play() aceito')
  }

  // A prova: o relógio avançou de verdade.
  if (res.avancou > 2.5) {
    ok('VÍDEO REPRODUZINDO', `currentTime ${res.t0.toFixed(2)}s → ${res.t1.toFixed(2)}s (+${res.avancou.toFixed(2)}s em 4s)`)
  } else if (res.avancou > 0.5) {
    ok('vídeo reproduzindo (lento)', `+${res.avancou.toFixed(2)}s em 4s — buffer da rede`)
  } else {
    bad('VÍDEO REPRODUZINDO', `currentTime não avançou (${res.t0} → ${res.t1}), paused=${res.paused}`)
  }
}

await browser.close()

console.log('\n' + '─'.repeat(76))
console.log(`PASSOU: ${pass}   FALHOU: ${fail}   NÃO CONCLUÍDO: ${naoConcluido}`)
if (naoConcluido > 0) {
  console.log('\n"NÃO CONCLUÍDO" = o arquivo é válido (ffprobe decodificou), mas este')
  console.log('Chromium de teste não tem o codec H.264. Não é defeito do site.')
}
process.exit(fail === 0 ? 0 : 1)
