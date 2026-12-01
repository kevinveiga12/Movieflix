#!/usr/bin/env node
/**
 * DIAGNÓSTICO — o "Format error" é do ARQUIVO ou do NAVEGADOR DE TESTE?
 *
 * ══════════════════════════════════════════════════════════════════════════
 * O PROBLEMA
 * ──────────────────────────────────────────────────────────────────────────
 * O Chromium que o Playwright baixa é compilado do código-fonte do Chromium
 * SEM os codecs proprietários (H.264/AAC). O Chrome real que o cliente usa
 * TEM esses codecs, por licença da Cisco/Google.
 *
 * Então "Format error" num MP4 H.264 pode significar duas coisas muito
 * diferentes:
 *   (a) o arquivo está quebrado  → problema nosso, tem de sair do catálogo
 *   (b) o navegador de teste não tem o codec → problema do teste, não do site
 *
 * Este script separa as duas, com três medições independentes:
 *
 *   1. canPlayType('video/mp4; codecs="avc1.42E01E"') — o motor declara o
 *      codec? Se devolve '', o navegador NÃO decodifica H.264, e nenhum MP4
 *      vai tocar aqui, por melhor que esteja o arquivo.
 *   2. O mesmo MP4 sem `crossorigin` — descarta a hipótese de CORS.
 *   3. Um MP4 H.264 de referência pública (W3C) — se ELE também falhar, a
 *      culpa é do navegador, não do nosso catálogo.
 *
 * Uso: node scripts/diagnostico-codec.mjs
 */
import { chromium } from 'playwright'

const REFERENCIA = 'https://interactive-examples.mdn.mozilla.net/media/cc0-videos/flower.mp4'

const browser = await chromium.launch({ args: ['--no-sandbox', '--disable-dev-shm-usage'] })
const page = await browser.newPage()

console.log('═'.repeat(76))
console.log('DIAGNÓSTICO DE CODEC — este navegador decodifica H.264?')
console.log('═'.repeat(76))

const caps = await page.evaluate(() => {
  const v = document.createElement('video')
  const t = (m) => v.canPlayType(m) || '(vazio)'
  return {
    h264: t('video/mp4; codecs="avc1.42E01E"'),
    h264_high: t('video/mp4; codecs="avc1.64001F"'),
    mp4_generic: t('video/mp4'),
    vp8: t('video/webm; codecs="vp8"'),
    vp9: t('video/webm; codecs="vp9"'),
    aac: t('audio/mp4; codecs="mp4a.40.2"'),
    userAgent: navigator.userAgent,
  }
})

console.log('\n▸ Declaração do motor (canPlayType)')
for (const [k, v] of Object.entries(caps)) {
  if (k === 'userAgent') continue
  const marca = v === '(vazio)' ? '✗ NÃO' : '✓ SIM'
  console.log(`  ${marca.padEnd(7)} ${k.padEnd(14)} ${v}`)
}
console.log(`\n  UA: ${caps.userAgent}`)

const semH264 = caps.h264 === '(vazio)' && caps.h264_high === '(vazio)' && caps.mp4_generic === '(vazio)'

async function tentar(url, crossorigin) {
  const p = await browser.newPage()
  await p.setContent(`<!doctype html><video id="v" muted playsinline ${crossorigin ? 'crossorigin="anonymous"' : ''}></video>`)
  const r = await p.evaluate(async ({ src, co }) => {
    const v = document.getElementById('v')
    if (co) v.crossOrigin = 'anonymous'
    v.src = src
    return await new Promise((res) => {
      const t = setTimeout(() => res({ ev: 'timeout' }), 20000)
      v.addEventListener('loadedmetadata', () => { clearTimeout(t); res({ ev: 'ok', w: v.videoWidth, h: v.videoHeight }) }, { once: true })
      v.addEventListener('error', () => { clearTimeout(t); res({ ev: 'error', code: v.error?.code, msg: v.error?.message }) }, { once: true })
    })
  }, { src: url, co: crossorigin })
  await p.close()
  return r
}

console.log('\n▸ Teste 2 — nosso MP4 sem attribute crossorigin (CORS pode ser a causa?)')
const semCors = await tentar('https://archive.org/download/Sintel/sintel-2048-stereo.mp4', false)
console.log(`  ${semCors.ev === 'ok' ? '✓ toca' : '✗'} ${JSON.stringify(semCors)}`)

console.log('\n▸ Teste 3 — MP4 H.264 de REFERÊNCIA (não é nosso)')
const ref = await tentar(REFERENCIA, false)
console.log(`  ${ref.ev === 'ok' ? '✓ toca' : '✗'} ${JSON.stringify(ref)}`)

console.log('\n' + '─'.repeat(76))
if (semH264 && ref.ev !== 'ok') {
  console.log('CONCLUSÃO: este navegador NÃO decodifica H.264 — nem o arquivo de')
  console.log('referência do MDN toca. O "Format error" nos MP4 é limitação do')
  console.log('Chromium de teste (sem codecs proprietários), não do catálogo.')
  console.log('O Chrome/Edge/Safari/Firefox do cliente TÊM H.264.')
} else if (!semH264 && ref.ev === 'ok' && semCors.ev !== 'ok') {
  console.log('CONCLUSÃO: o navegador decodifica H.264 (a referência toca), mas o')
  console.log('NOSSO arquivo falha. É problema do arquivo/entrega — investigar.')
} else {
  console.log('CONCLUSÃO: ver os três resultados acima.')
}
await browser.close()
