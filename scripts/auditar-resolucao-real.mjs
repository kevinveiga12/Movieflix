import fs from 'node:fs'
import { probeTitleQuality } from '../server/lib/quality-probe.js'

/**
 * AUDITORIA DE RESOLUÇÃO REAL — amostra do catálogo.
 *
 * Mede a resolução EFETIVA de uma amostra de títulos, lendo o manifesto/segmento
 * de inicialização da fonte (não o campo `quality` do catálogo, que é só "HD"
 * para todo mundo).
 *
 *   node scripts/auditar-resolucao-real.mjs [amostra]
 *
 * Não altera nada: só lê e conta.
 */

const N = Number(process.argv[2]) || 40

const f = JSON.parse(fs.readFileSync('./dist/filmes/filmes.light.json', 'utf8'))
const s = JSON.parse(fs.readFileSync('./dist/filmes/series.light.json', 'utf8'))
const arrF = Array.isArray(f) ? f : f.items || f.movies || []
const arrS = Array.isArray(s) ? s : s.items || s.series || []

// Amostra espaçada pelo catálogo inteiro (não só os primeiros).
function sample(arr, n) {
  if (arr.length <= n) return arr
  const step = Math.floor(arr.length / n)
  const out = []
  for (let i = 0; i < arr.length && out.length < n; i += step) out.push(arr[i])
  return out
}

const alvos = [
  ...sample(arrF, Math.ceil(N * 0.7)).map((t) => ({ tmdbId: t.tmdb_id, tipo: 'filme' })),
  ...sample(arrS, Math.floor(N * 0.3)).map((t) => ({ tmdbId: t.tmdb_id, tipo: 'serie', season: 1, episode: 1 })),
]

const contagem = {}
let verificados = 0
let naoVerificados = 0
const falhas = {}

for (const a of alvos) {
  const p = await probeTitleQuality(a)
  if (p.ok && p.maxHeight > 0) {
    verificados++
    const k = `${p.maxHeight}p`
    contagem[k] = (contagem[k] || 0) + 1
  } else {
    naoVerificados++
    const k = p.reason || 'desconhecido'
    falhas[k] = (falhas[k] || 0) + 1
  }
  process.stdout.write('.')
}

console.log('\n')
console.log('amostra:', alvos.length, '| verificados:', verificados, '| não verificados:', naoVerificados)
console.log('resoluções reais encontradas:', JSON.stringify(contagem))
console.log('motivos de não verificação:', JSON.stringify(falhas))
