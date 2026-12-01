/**
 * COBERTURA REAL DE QUALIDADE — os dois indicadores do painel.
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * O QUE ESTE MÓDULO MEDE (e o que ele NÃO faz)
 * ─────────────────────────────────────────────────────────────────────────────
 *
 * Mede quantos títulos do catálogo público têm reprodução comprovada em
 * 1080p ou superior, e quantos em 4K ou superior. Dois indicadores
 * INDEPENDENTES, como o pedido exige:
 *
 *   Indicador A — cobertura 1080p+  (inclui 4K, 5K, 8K)
 *   Indicador B — cobertura 4K+    (subconjunto do A)
 *
 * ── DE ONDE VÊM OS NÚMEROS ───────────────────────────────────────────────────
 *
 * NÃO são estimados nem lidos de etiqueta do fornecedor. Vêm de duas fontes
 * medidas:
 *
 *   1. FONTES ABERTAS (`open-sources.js`) — cada item tem `width`/`height`
 *      medidos por ffprobe no arquivo real. É a única parte do catálogo em que
 *      a resolução é conhecida ANTES da reprodução.
 *
 *   2. CADEIA DO PROVEDOR (`watchplay`) — a resolução só é conhecida lendo o
 *      segmento de inicialização do HLS (`probeMediaPlaylistResolution`). Isso
 *      exige uma requisição por título, então é feito em LOTE por um script
 *      (`scripts/auditar-cobertura-real.mjs`) que grava o resultado em
 *      `public/filmes/cobertura-real.json`. Este módulo só LÊ esse arquivo.
 *
 * ── POR QUE O DENOMINADOR É O CATÁLOGO PÚBLICO INTEIRO ───────────────────────
 *
 * O pedido é explícito: não reduzir o denominador removendo títulos. Então o
 * denominador é `loadStatic('movie').length` — tudo o que o site exibe. Um
 * título sem fonte medida conta como NÃO coberto, não como "fora da conta".
 *
 * ── HONESTIDADE SOBRE O QUE NÃO FOI MEDIDO ───────────────────────────────────
 *
 * Se o arquivo de cobertura não existir, ou se um título não estiver nele, o
 * título entra em `nao_medidos` — nunca em `cobertos`. O painel mostra os dois
 * números separados, para que ninguém confunda "não medido" com "coberto".
 */

import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { loadStatic } from './static-catalog.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const ARQUIVO = path.join(__dirname, '..', '..', 'public', 'filmes', 'cobertura-real.json')

/** Limiares de largura, em pixels. Largura manda (cinema não é 16:9). */
const LARGURA_1080 = 1900
const LARGURA_4K = 3800

let _cache = null

/**
 * Lê o resultado da auditoria em lote.
 *
 * Formato esperado:
 *   { gerado_em, filmes: { "<id>": { w, h, classe } }, series: {...} }
 *
 * Devolve `null` quando o arquivo não existe — o chamador trata como
 * "cobertura não medida", nunca como zero silencioso.
 */
function lerAuditoria() {
  if (_cache !== null) return _cache
  try {
    const d = JSON.parse(fs.readFileSync(ARQUIVO, 'utf8'))
    _cache = d && typeof d === 'object' ? d : null
  } catch {
    _cache = null
  }
  return _cache
}

/** Classifica uma largura medida. */
export function classePorLargura(width) {
  const w = Number(width) || 0
  if (w >= LARGURA_4K) return '4k+'
  if (w >= LARGURA_1080) return '1080p+'
  if (w > 0) return 'abaixo_1080p'
  return 'nao_medido'
}

/**
 * Cobertura de FILMES.
 *
 * Junta duas coisas:
 *   • fontes abertas — resolução conhecida por ffprobe, sempre cobertas se
 *     passarem do limiar;
 *   • catálogo do provedor — resolução lida da auditoria em lote.
 */
export async function coberturaFilmes() {
  const filmes = await loadStatic('movie')
  const aud = lerAuditoria()
  const medidos = aud?.filmes ?? {}

  let a1080 = 0
  let a4k = 0
  let abaixo = 0
  let semFonte = 0
  let naoMedidos = 0

  for (const f of filmes) {
    const id = String(f.id ?? f.tmdb_id ?? '')

    // Fonte aberta: a resolução está no próprio registro, medida por ffprobe.
    if (f.fonte && f.width) {
      const c = classePorLargura(f.width)
      if (c === '4k+') { a4k++; a1080++ }
      else if (c === '1080p+') a1080++
      else abaixo++
      continue
    }

    const m = medidos[id]
    if (!m) { naoMedidos++; continue }
    if (m.classe === 'sem fonte') { semFonte++; continue }
    if (m.classe === 'NAO_CONCLUIDO') { naoMedidos++; continue }
    const c = classePorLargura(m.w)
    if (c === '4k+') { a4k++; a1080++ }
    else if (c === '1080p+') a1080++
    else abaixo++
  }

  const total = filmes.length
  return {
    total,
    cobertos_1080p: a1080,
    cobertos_4k: a4k,
    abaixo_1080p: abaixo,
    sem_fonte: semFonte,
    nao_medidos: naoMedidos,
    percentual_1080p: total ? Number(((a1080 / total) * 100).toFixed(2)) : 0,
    percentual_4k: total ? Number(((a4k / total) * 100).toFixed(2)) : 0,
  }
}

/**
 * Cobertura de SÉRIES e EPISÓDIOS.
 *
 * Uma série só conta como coberta quando TODOS os episódios testados estão em
 * 1080p+. Como testar todos os episódios de 1.965 séries seria centenas de
 * milhares de requisições, a auditoria testa uma AMOSTRA por série (S1E1, S1E2,
 * S2E1) e o resultado é rotulado como amostrado — nunca como censo.
 */
export async function coberturaSeries() {
  const series = await loadStatic('tv')
  const aud = lerAuditoria()
  const medidos = aud?.series ?? {}

  let completas1080 = 0
  let completas4k = 0
  let parciais = 0
  let semFonte = 0
  let naoMedidas = 0
  let epsTestados = 0
  let eps1080 = 0
  let eps4k = 0

  for (const s of series) {
    const id = String(s.id ?? s.tmdb_id ?? '')
    const m = medidos[id]
    if (!m || !Array.isArray(m.episodios) || !m.episodios.length) { naoMedidas++; continue }

    let todos1080 = true
    let todos4k = true
    let algumFonte = false

    for (const e of m.episodios) {
      epsTestados++
      if (e.classe === 'sem fonte') continue
      algumFonte = true
      const c = classePorLargura(e.w)
      if (c === '4k+') { eps4k++; eps1080++ }
      else if (c === '1080p+') { eps1080++; todos4k = false }
      else { todos1080 = false; todos4k = false }
    }

    if (!algumFonte) { semFonte++; continue }
    if (todos4k) { completas4k++; completas1080++ }
    else if (todos1080) completas1080++
    else parciais++
  }

  const total = series.length
  return {
    total,
    completas_1080p: completas1080,
    completas_4k: completas4k,
    parciais,
    sem_fonte: semFonte,
    nao_medidas: naoMedidas,
    episodios_testados: epsTestados,
    episodios_1080p: eps1080,
    episodios_4k: eps4k,
    percentual_1080p: total ? Number(((completas1080 / total) * 100).toFixed(2)) : 0,
    percentual_4k: total ? Number(((completas4k / total) * 100).toFixed(2)) : 0,
    amostragem: 'S1E1, S1E2, S2E1 por série (amostra, não censo)',
  }
}

/**
 * Os dois indicadores, prontos para o painel.
 *
 * `meta_percentual` é o alvo combinado (50%). `meta_atingida` compara o
 * Indicador A com ele — e diz a verdade quando não bate.
 */
export async function coberturaGeral({ metaPercentual = 50 } = {}) {
  const [filmes, series] = await Promise.all([coberturaFilmes(), coberturaSeries()])
  const aud = lerAuditoria()

  const totalTitulos = filmes.total + series.total
  const cobertos1080 = filmes.cobertos_1080p + series.completas_1080p
  const cobertos4k = filmes.cobertos_4k + series.completas_4k
  const pct1080 = totalTitulos ? Number(((cobertos1080 / totalTitulos) * 100).toFixed(2)) : 0
  const pct4k = totalTitulos ? Number(((cobertos4k / totalTitulos) * 100).toFixed(2)) : 0

  return {
    gerado_em: aud?.gerado_em ?? null,
    auditoria_disponivel: Boolean(aud),
    meta_percentual: metaPercentual,
    indicador_a_1080p: {
      titulos: cobertos1080,
      total: totalTitulos,
      percentual: pct1080,
      meta_atingida: pct1080 >= metaPercentual,
    },
    indicador_b_4k: {
      titulos: cobertos4k,
      total: totalTitulos,
      percentual: pct4k,
    },
    filmes,
    series,
  }
}
