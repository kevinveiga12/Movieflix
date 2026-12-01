#!/usr/bin/env node
/**
 * TESTE REAL — as fontes abertas (Blender / Internet Archive) reproduzem?
 *
 * ══════════════════════════════════════════════════════════════════════════
 * O QUE ESTE TESTE PROVA (e o que ele NÃO prova)
 * ──────────────────────────────────────────────────────────────────────────
 *
 * PROVA:
 *   1. O título abertos existe no catálogo público servido pela API.
 *   2. A URL de reprodução é classificada como MODO DIRETO — ou seja, o
 *      player usa <video> nativo, não iframe.
 *   3. O arquivo decodifica de verdade: ffprobe abre o stream, lê o codec,
 *      as dimensões e a duração. Isso é reprodução, não HTTP 200.
 *   4. A resolução informada ao cliente corresponde à MEDIDA.
 *   5. O container é compatível com <video> de navegador (mp4 / webm).
 *
 * NÃO PROVA:
 *   • Que o vídeo aparece na tela de um aparelho físico. Não há aparelho.
 *   • Que o player do navegador decodifica o codec em todos os dispositivos
 *     (um Android antigo sem vp8, por exemplo).
 *
 * Uso: node scripts/testar-fontes-abertas.mjs [baseUrl]
 */
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'

const execFileAsync = promisify(execFile)
const BASE = process.argv[2] || 'http://localhost:8099'
const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'

/** Containers que o <video> de navegador toca. MKV fica de fora de propósito. */
const CONTAINERS_OK = /\.(mp4|m4v|mov|webm|ogv)(\?|#|$)/i

let pass = 0
let fail = 0

function ok(nome, extra = '') {
  pass++
  console.log(`  ✓ ${nome}${extra ? ' — ' + extra : ''}`)
}
function bad(nome, motivo) {
  fail++
  console.log(`  ✗ ${nome} — ${motivo}`)
}

async function ffprobe(url) {
  try {
    const { stdout } = await execFileAsync(
      'ffprobe',
      ['-v', 'error', '-select_streams', 'v:0',
       '-show_entries', 'stream=codec_name,width,height:format=duration,format_name',
       '-of', 'default=nw=1', '-rw_timeout', '25000000', '-user_agent', UA, url],
      { timeout: 90000, maxBuffer: 1 << 20 },
    )
    const t = String(stdout)
    const g = (k) => (new RegExp(`^${k}=(.*)$`, 'm').exec(t)?.[1] ?? '').trim()
    return {
      ok: true,
      codec: g('codec_name'),
      width: Number(g('width')),
      height: Number(g('height')),
      duration: Math.round(Number(g('duration')) || 0),
      container: g('format_name'),
    }
  } catch (e) {
    return { ok: false, reason: String(e?.message ?? e).slice(0, 70) }
  }
}

/** Rótulo esperado — mesma regra do servidor (largura primeiro). */
function label(h, w) {
  if (w >= 3800) return '4K'
  if (w >= 2500) return '1440p'
  if (w >= 1900) return '1080p'
  if (w >= 1200) return '720p'
  if (w >= 800) return '480p'
  if (w >= 600) return '360p'
  return `${h}p`
}

async function buscar(termo) {
  const r = await fetch(`${BASE}/api/catalog/movies?q=${encodeURIComponent(termo)}&limit=10`)
  if (!r.ok) throw new Error(`catálogo HTTP ${r.status}`)
  const d = await r.json()
  const items = d.items ?? d.movies ?? d.results ?? []
  return items.filter((m) => String(m.id ?? '').startsWith('open-'))
}

console.log('═'.repeat(76))
console.log(`TESTE DE REPRODUÇÃO — fontes abertas (${BASE})`)
console.log('═'.repeat(76))

const ALVOS = [
  { termo: 'sintel', id: 'open-sintel', titulo: 'Sintel', completo: true },
  { termo: 'tears', id: 'open-tears-of-steel', titulo: 'Tears of Steel', completo: true },
  { termo: 'buck', id: 'open-big-buck-bunny', titulo: 'Big Buck Bunny', completo: false },
]

for (const alvo of ALVOS) {
  console.log(`\n▸ ${alvo.titulo}`)

  let achados
  try {
    achados = await buscar(alvo.termo)
  } catch (e) {
    bad('catálogo responde', e.message)
    continue
  }

  const item = achados.find((m) => m.id === alvo.id)
  if (!item) {
    bad('presente no catálogo público', 'não encontrado na API')
    continue
  }
  ok('presente no catálogo público')

  const url = String(item.video_url ?? '')
  if (!url) {
    bad('tem URL de reprodução', 'video_url vazia')
    continue
  }

  // 2) modo direto → <video> nativo
  if (!CONTAINERS_OK.test(url)) {
    bad('classificado como modo direto', `container não suportado: ${url.slice(0, 60)}`)
    continue
  }
  ok('classificado como modo direto', url.includes('.webm') ? 'webm' : 'mp4/mov')

  // 3) decodifica de verdade
  const m = await ffprobe(url)
  if (!m.ok) {
    bad('decodifica (ffprobe)', m.reason)
    continue
  }
  ok('decodifica (ffprobe)', `${m.codec} ${m.width}x${m.height} ${m.duration}s [${m.container}]`)

  // 4) resolução informada == medida
  const esperado = label(m.height, m.width)
  if (String(item.quality) !== esperado) {
    bad('qualidade informada corresponde à medida', `API diz "${item.quality}", medido "${esperado}"`)
  } else {
    ok('qualidade informada corresponde à medida', esperado)
  }

  // 5) é filme, não clipe
  if (alvo.completo && m.duration < 300) {
    bad('é a obra completa', `só ${m.duration}s`)
  } else if (alvo.completo) {
    ok('é a obra completa', `${Math.floor(m.duration / 60)}min ${m.duration % 60}s`)
  }

  // 6) paisagem
  if (m.width <= m.height) bad('é paisagem', `${m.width}x${m.height}`)
  else ok('é paisagem')
}

console.log('\n' + '─'.repeat(76))
console.log(`PASSOU: ${pass}   FALHOU: ${fail}`)
process.exit(fail === 0 ? 0 : 1)
