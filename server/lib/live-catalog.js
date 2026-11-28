/**
 * CATÁLOGO DE TV AO VIVO
 *
 * O catálogo é um arquivo JSON gerado por `scripts/import-live-channels.mjs`.
 * Ele NÃO é editado à mão: o importador consulta as fontes, testa cada canal
 * (manifesto + primeiro segmento de vídeo) e grava só o que reproduz.
 *
 * Por que um arquivo e não uma tabela: o catálogo é somente-leitura em runtime
 * e muda por inteiro a cada importação. Um arquivo versionado dá rollback
 * trivial (git) e não exige migração. A atualização periódica troca o arquivo
 * e recarrega — sem recompilar o app.
 *
 * SEGURANÇA: o cliente NUNCA manda uma URL. Ele manda um `id`; o servidor
 * resolve a URL aqui. É isso que impede o proxy de virar SSRF.
 */
import { readFileSync, statSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, join } from 'node:path'

const here = dirname(fileURLToPath(import.meta.url))
const CATALOG_PATH = join(here, '..', 'data', 'live-channels.json')

/** Categorias na ordem em que a interface as mostra. */
export const LIVE_CATEGORIES = [
  'Todos',
  'Brasil',
  'Canais abertos',
  'Esportes',
  'Futebol',
  'Notícias',
  'Filmes',
  'Séries',
  'Infantil',
  'Documentários',
  'Música',
  'Variedades',
  'Internacionais',
]

let cache = null
let cacheMtime = 0
let byId = new Map()

function load() {
  let mtime = 0
  try {
    mtime = statSync(CATALOG_PATH).mtimeMs
  } catch {
    return { channels: [], generatedAt: null }
  }
  // Recarrega sozinho quando o arquivo muda (importação periódica).
  if (cache && mtime === cacheMtime) return cache

  const raw = JSON.parse(readFileSync(CATALOG_PATH, 'utf8'))
  const channels = Array.isArray(raw) ? raw : raw.channels || []
  cache = { channels, generatedAt: Array.isArray(raw) ? null : raw.generatedAt || null }
  cacheMtime = mtime
  byId = new Map(channels.map((c) => [c.id, c]))
  return cache
}

/** Todos os canais, sem filtro. */
export function allChannels() {
  return load().channels
}

/** Um canal pelo id, ou null. */
export function channelById(id) {
  load()
  return byId.get(String(id)) || null
}

/** Metadados do catálogo (quantidade, data de geração). */
export function catalogMeta() {
  const { channels, generatedAt } = load()
  const br = channels.filter((c) => c.country === 'BR').length
  return {
    total: channels.length,
    brazilian: br,
    international: channels.length - br,
    generatedAt,
  }
}

/**
 * Filtra por categoria e busca textual.
 *
 * "Canais abertos" e "Internacionais" não são categorias gravadas no arquivo —
 * são recortes. Gravar um canal em duas categorias no JSON faria a dedução
 * mentir quando o canal mudasse de país; derivar aqui mantém uma fonte só.
 */
export function filterChannels({ category = 'Todos', q = '', limit = 0, offset = 0 } = {}) {
  let list = allChannels()

  if (category && category !== 'Todos') {
    if (category === 'Internacionais') {
      list = list.filter((c) => c.country !== 'BR')
    } else if (category === 'Canais abertos') {
      // Abertos = brasileiros de sinal aberto. O importador marca `open: true`
      // quando o canal está na lista de emissoras abertas conhecidas.
      list = list.filter((c) => c.open === true)
    } else {
      list = list.filter((c) => c.category === category)
    }
  }

  const term = String(q || '').trim().toLowerCase()
  if (term) {
    list = list.filter(
      (c) =>
        c.name.toLowerCase().includes(term) ||
        (c.category || '').toLowerCase().includes(term) ||
        (c.tvgId || '').toLowerCase().includes(term),
    )
  }

  const total = list.length
  const start = Math.max(0, Number(offset) || 0)
  const end = limit > 0 ? start + Number(limit) : undefined
  return { total, items: list.slice(start, end) }
}

/** Contagem por categoria, para os chips da interface. */
export function categoryCounts() {
  const list = allChannels()
  const counts = { Todos: list.length }
  for (const c of list) counts[c.category] = (counts[c.category] || 0) + 1
  counts['Internacionais'] = list.filter((c) => c.country !== 'BR').length
  counts['Canais abertos'] = list.filter((c) => c.open === true).length
  return counts
}
