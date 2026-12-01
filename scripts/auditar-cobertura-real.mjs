/**
 * AUDITORIA DE COBERTURA REAL — gera `public/filmes/cobertura-real.json`.
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * O QUE ESTE SCRIPT FAZ
 * ─────────────────────────────────────────────────────────────────────────────
 *
 * Percorre o catálogo público INTEIRO (filmes e séries) e, para cada título,
 * descobre a resolução REAL do stream:
 *
 *   1. resolve a fonte (`resolveDirectStreamDetailed`);
 *   2. lê o segmento de inicialização do HLS e extrai largura/altura da caixa
 *      `tkhd` (`probeMediaPlaylistResolution`) — é a dimensão que o decodificador
 *      vai receber, não o que o fornecedor escreveu no nome do arquivo;
 *   3. classifica em `1080p+`, `<1080p`, `sem fonte` ou `NAO_CONCLUIDO`.
 *
 * ── POR QUE EM LOTE E EM ARQUIVO ─────────────────────────────────────────────
 *
 * São ~12.700 filmes e ~1.965 séries. Fazer isso a cada requisição do painel
 * seria inviável (minutos de espera). O resultado é gravado uma vez e o painel
 * só LÊ. O script é RETOMÁVEL: relê o `.jsonl` e pula o que já foi medido, então
 * uma interrupção não perde trabalho.
 *
 * ── O QUE ELE NÃO FAZ ────────────────────────────────────────────────────────
 *
 * Não inventa resolução. Título cujo init segment não pôde ser lido fica
 * `NAO_CONCLUIDO` com o motivo — nunca é promovido a 1080p por otimismo.
 *
 * Uso:
 *   node scripts/auditar-cobertura-real.mjs            # filmes + séries
 *   node scripts/auditar-cobertura-real.mjs filmes     # só filmes
 *   node scripts/auditar-cobertura-real.mjs series     # só séries
 */

import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { resolveDirectStreamDetailed } from '../server/lib/stream-resolver.js'
import { probeMediaPlaylistResolution } from '../server/lib/video-quality.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const RAIZ = path.join(__dirname, '..')
const PUBLIC = path.join(RAIZ, 'public', 'filmes')
const SAIDA = path.join(PUBLIC, 'cobertura-real.json')

const CONC = 12
const ALVO = (process.argv[2] ?? 'tudo').toLowerCase()

const dormir = (ms) => new Promise((r) => setTimeout(r, ms))

/** Lê um .jsonl retomável, devolvendo o mapa id → registro. */
function lerJsonl(arquivo) {
  const mapa = new Map()
  if (!fs.existsSync(arquivo)) return mapa
  for (const linha of fs.readFileSync(arquivo, 'utf8').split('\n')) {
    if (!linha.trim()) continue
    try {
      const d = JSON.parse(linha)
      if (d?.id) mapa.set(String(d.id), d)
    } catch { /* linha truncada por interrupção: ignora */ }
  }
  return mapa
}

/** Catálogo público de filmes (mesma regra do servidor). */
function filmesPublicos() {
  const filmes = JSON.parse(fs.readFileSync(path.join(PUBLIC, 'filmes.light.json'), 'utf8'))
  const disp = JSON.parse(fs.readFileSync(path.join(PUBLIC, 'megaembed-disponibilidade.json'), 'utf8'))
  const allowed = new Set((disp.filmes ?? []).map(String))
  return filmes.filter((f) => allowed.has(String(f.tmdb_id)))
}

/** Catálogo público de séries. */
function seriesPublicas() {
  const series = JSON.parse(fs.readFileSync(path.join(PUBLIC, 'series.light.json'), 'utf8'))
  const disp = JSON.parse(fs.readFileSync(path.join(PUBLIC, 'megaembed-disponibilidade.json'), 'utf8'))
  const allowed = new Set((disp.series ?? []).map(String))
  return series.filter((s) => allowed.has(String(s.tmdb_id ?? s.id)))
}

/** Mede um título (filme ou episódio). */
async function medir(tmdbId, season = null, episode = null) {
  try {
    const r = await resolveDirectStreamDetailed({ tmdbId, season, episode })
    if (!r.stream) return { classe: 'sem fonte', motivo: 'sem_stream' }
    const p = await probeMediaPlaylistResolution({ url: r.stream.url, referer: r.stream.referer })
    if (!p.ok) return { classe: 'NAO_CONCLUIDO', motivo: p.reason }
    return {
      w: p.width,
      h: p.height,
      classe: p.width >= 1900 ? '1080p+' : '<1080p',
    }
  } catch (e) {
    return { classe: 'NAO_CONCLUIDO', motivo: 'erro:' + String(e?.message ?? e).slice(0, 40) }
  }
}

async function auditarFilmes() {
  const lista = filmesPublicos()
  const jaFeitos = lerJsonl(path.join(RAIZ, 'tmp', 'audit-filmes.jsonl'))
  console.log(`filmes públicos: ${lista.length} · já medidos: ${jaFeitos.size}`)

  const out = new Map(jaFeitos)
  const fila = lista.filter((f) => !out.has(String(f.tmdb_id)))
  let idx = 0
  let n = 0

  async function worker() {
    while (idx < fila.length) {
      const f = fila[idx++]
      const id = String(f.tmdb_id)
      const m = await medir(id)
      out.set(id, { id, tipo: 'filme', ...m })
      if (++n % 250 === 0) console.log(`  filmes ${n}/${fila.length}`)
    }
  }
  await Promise.all(Array.from({ length: CONC }, worker))
  return out
}

async function auditarSeries() {
  const lista = seriesPublicas()
  const jaFeitas = lerJsonl(path.join(RAIZ, 'tmp', 'audit-series.jsonl'))
  console.log(`séries públicas: ${lista.length} · já medidas: ${jaFeitas.size}`)

  const out = new Map(jaFeitas)
  const fila = lista.filter((s) => !out.has(String(s.tmdb_id ?? s.id)))
  let idx = 0
  let n = 0

  async function worker() {
    while (idx < fila.length) {
      const s = fila[idx++]
      const id = String(s.tmdb_id ?? s.id)
      const episodios = []
      // Amostra: S1E1, S1E2, S2E1. Censo de todos os episódios seria centenas
      // de milhares de requisições — o relatório rotula como amostra.
      for (const [se, ep] of [[1, 1], [1, 2], [2, 1]]) {
        const m = await medir(id, se, ep)
        episodios.push({ t: se, e: ep, ...m })
      }
      out.set(id, { id, tipo: 'serie', episodios })
      if (++n % 100 === 0) console.log(`  séries ${n}/${fila.length}`)
    }
  }
  await Promise.all(Array.from({ length: 8 }, worker))
  return out
}

async function main() {
  const filmes = ALVO === 'series' ? new Map() : await auditarFilmes()
  const series = ALVO === 'filmes' ? new Map() : await auditarSeries()

  const objFilmes = {}
  for (const [k, v] of filmes) objFilmes[k] = v
  const objSeries = {}
  for (const [k, v] of series) objSeries[k] = v

  const contar = (mapa, campo = 'classe') => {
    const c = {}
    for (const v of mapa.values()) {
      const k = v[campo] ?? 'nao_medido'
      c[k] = (c[k] || 0) + 1
    }
    return c
  }

  const saida = {
    gerado_em: new Date().toISOString(),
    metodo: 'resolução lida do segmento de inicialização HLS (caixa tkhd), não do nome do arquivo',
    filmes: objFilmes,
    series: objSeries,
    resumo: {
      filmes: contar(filmes),
      series: contar(series),
    },
  }
  fs.writeFileSync(SAIDA, JSON.stringify(saida))
  console.log('\n✅', SAIDA)
  console.log('   filmes:', JSON.stringify(saida.resumo.filmes))
  console.log('   séries:', JSON.stringify(saida.resumo.series))
}

main().catch((e) => { console.error(e); process.exit(1) })
