#!/usr/bin/env node
/**
 * MEDIÇÃO FINAL — candidatos a fonte aberta em alta resolução.
 *
 * Cada linha aqui foi descoberta listando o diretório real do CDN (não
 * adivinhando nome de arquivo). Este script mede codec, dimensões e duração
 * com ffprobe e imprime o resultado — é a evidência que vai para o relatório.
 *
 * Uso: node scripts/medir-candidatos-hd.mjs
 */
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'

const execFileAsync = promisify(execFile)
const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'

const CANDIDATOS = [
  // ── Blender Foundation — obras completas (CC-BY) ──────────────────────
  { id: 'sintel', titulo: 'Sintel', ano: 2010, lic: 'CC-BY-3.0',
    url: 'https://download.blender.org/durian/movies/Sintel.2010.1080p.mkv' },
  { id: 'tears-of-steel', titulo: 'Tears of Steel', ano: 2012, lic: 'CC-BY-3.0',
    url: 'https://media.xiph.org/tearsofsteel/tears_of_steel_1080p.webm' },
  { id: 'elephants-dream', titulo: 'Elephants Dream', ano: 2006, lic: 'CC-BY-2.5',
    url: 'https://download.blender.org/ED/elephantsdream-1024-h264-st-aac.mov' },
  { id: 'big-buck-bunny', titulo: 'Big Buck Bunny', ano: 2008, lic: 'CC-BY-3.0',
    url: 'https://download.blender.org/peach/trailer/trailer_1080p.mov' },
  // ── Trailers 1080p (curtos, mas Full HD real) ─────────────────────────
  { id: 'sintel-trailer', titulo: 'Sintel — Trailer', ano: 2010, lic: 'CC-BY-3.0',
    url: 'https://download.blender.org/durian/trailer/sintel_trailer-1080p.mp4' },
]

async function medir(url) {
  try {
    const { stdout } = await execFileAsync(
      'ffprobe',
      ['-v', 'error', '-select_streams', 'v:0',
       '-show_entries', 'stream=codec_name,width,height:format=duration,size',
       '-of', 'default=nw=1', '-rw_timeout', '25000000', '-user_agent', UA, url],
      { timeout: 90000, maxBuffer: 1 << 20 },
    )
    const t = String(stdout)
    const g = (k) => (new RegExp(`^${k}=(.*)$`, 'm').exec(t)?.[1] ?? '').trim()
    const w = Number(g('width'))
    const h = Number(g('height'))
    const codec = g('codec_name')
    if (!codec || !w || !h) return { ok: false, reason: 'sem_stream_de_video' }
    return {
      ok: true, codec, width: w, height: h,
      duration: Math.round(Number(g('duration')) || 0),
      size: Number(g('size')) || 0,
    }
  } catch (e) {
    return { ok: false, reason: String(e?.message ?? e).slice(0, 60) }
  }
}

function rotulo(h) {
  if (h >= 2160) return '2160p'
  if (h >= 1440) return '1440p'
  if (h >= 1080) return '1080p'
  if (h >= 720) return '720p'
  if (h >= 480) return '480p'
  return 'SD'
}

const aprovados = []
console.log('═'.repeat(78))
console.log('MEDIÇÃO REAL — ffprobe direto na URL')
console.log('═'.repeat(78))

for (const c of CANDIDATOS) {
  const m = await medir(c.url)
  if (!m.ok) {
    console.log(`✗ ${c.titulo.padEnd(24)} FALHOU (${m.reason})`)
    continue
  }
  const paisagem = m.width > m.height
  const ok = m.height >= 720 && paisagem
  console.log(
    `${ok ? '✓' : '✗'} ${c.titulo.padEnd(24)} ${String(m.width).padStart(4)}x${String(m.height).padEnd(4)} ` +
    `${rotulo(m.height).padEnd(6)} ${m.codec.padEnd(6)} ${String(m.duration).padStart(5)}s ` +
    `${(m.size / 1048576).toFixed(0).padStart(5)}MB ${paisagem ? '' : 'VERTICAL'}`,
  )
  if (ok) {
    aprovados.push({
      id: `open-${c.id}`,
      titulo: c.titulo,
      ano: c.ano,
      licenca: c.lic,
      url: c.url,
      codec: m.codec,
      width: m.width,
      height: m.height,
      duracao_s: m.duration,
      bytes: m.size,
      qualidade: rotulo(m.height),
    })
  }
}

console.log('─'.repeat(78))
const por = {}
for (const a of aprovados) por[a.qualidade] = (por[a.qualidade] || 0) + 1
console.log(`aprovados: ${aprovados.length} de ${CANDIDATOS.length} — ${JSON.stringify(por)}`)
console.log(JSON.stringify(aprovados, null, 2))
