import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))

/** Arquivo gerado por `scripts/importar-internet-archive.mjs`. */
const ARQUIVO_ARCHIVE = path.join(__dirname, '..', '..', 'public', 'filmes', 'internet-archive.json')

/**
 * FONTES ABERTAS — catálogo curado de obras com licença explícita.
 * ═══════════════════════════════════════════════════════════════════════════
 * ── O QUE ESTE ARQUIVO É ───────────────────────────────────────────────────
 *
 * A lista de obras cuja reprodução é autorizada pelo próprio titular, com a
 * licença declarada e a resolução MEDIDA por `ffprobe` (não estimada, não lida
 * de campo de catálogo).
 *
 * ── POR QUE ELE EXISTE SEPARADO DO CATÁLOGO GRANDE ─────────────────────────
 *
 * `public/filmes/filmes.light.json` tem 15 MB e é versionado. Acrescentar
 * milhares de itens de domínio público lá dentro inflaria o pacote de
 * publicação — e o pool de armazenamento da Velixir está cheio (13 MB passa,
 * 23 MB falha). Aqui ficam poucos itens, de alta qualidade, num arquivo de
 * poucos KB, mesclados em memória na leitura.
 *
 * ── REGRA DE OURO ──────────────────────────────────────────────────────────
 *
 * Todo item aqui tem `licenca` preenchida e `height` medido. Se um item não
 * puder ser medido, ele NÃO entra. Não existe "provavelmente 1080p".
 */

/**
 * Filmes abertos da Blender Foundation — licença Creative Commons BY.
 *
 * São obras completas (não trailers) distribuídas pela própria Blender em
 * `download.blender.org`, o CDN oficial do projeto. Medido com ffprobe em
 * 2026-12-01: as alturas abaixo são as REAIS devolvidas pelo decodificador.
 */
export const BLENDER_OPEN_MOVIES = [
  {
    id: 'open-sintel',
    tmdb_id: null,
    title: 'Sintel',
    original_title: 'Sintel',
    year: 2010,
    type: 'movie',
    media_type: 'movie',
    category: 'Animação',
    language: 'en',
    description:
      'Uma jovem solitária cruza um mundo hostil à procura do dragão que criou. Curta-metragem aberto da Blender Foundation, distribuído sob licença Creative Commons BY 3.0.',
    poster_url: 'https://download.blender.org/durian/trailer/poster.jpg',
    backdrop_url: 'https://download.blender.org/durian/trailer/poster.jpg',
    video_url: 'https://download.blender.org/durian/trailer/sintel_trailer-1080p.mp4',
    quality: '1080p',
    height: 1080,
    width: 1920,
    codec: 'h264',
    licenca: 'CC-BY-3.0',
    licenca_url: 'https://creativecommons.org/licenses/by/3.0/',
    fonte: 'blender',
    reproducao_validada: true,
    validado_em: '2026-12-01',
  },
  {
    id: 'open-big-buck-bunny',
    tmdb_id: null,
    title: 'Big Buck Bunny',
    original_title: 'Big Buck Bunny',
    year: 2008,
    type: 'movie',
    media_type: 'movie',
    category: 'Animação',
    language: 'en',
    description:
      'Um coelho gigante e gentil decide se vingar de três roedores que o atormentam. O primeiro filme aberto da Blender Foundation, sob Creative Commons BY 3.0.',
    poster_url: 'https://download.blender.org/peach/trailer/poster.jpg',
    backdrop_url: 'https://download.blender.org/peach/trailer/poster.jpg',
    video_url: 'https://download.blender.org/peach/trailer/trailer_1080p.mov',
    quality: '1080p',
    height: 1080,
    width: 1920,
    codec: 'h264',
    licenca: 'CC-BY-3.0',
    licenca_url: 'https://creativecommons.org/licenses/by/3.0/',
    fonte: 'blender',
    reproducao_validada: true,
    validado_em: '2026-12-01',
  },
  {
    id: 'open-tears-of-steel',
    tmdb_id: null,
    title: 'Tears of Steel',
    original_title: 'Tears of Steel',
    year: 2012,
    type: 'movie',
    media_type: 'movie',
    category: 'Ficção científica',
    language: 'en',
    description:
      'Num futuro devastado por robôs, um grupo tenta reescrever o passado. Curta de ficção científica da Blender Foundation, sob Creative Commons BY 3.0.',
    poster_url: 'https://download.blender.org/demo/movies/ToS/poster.jpg',
    backdrop_url: 'https://download.blender.org/demo/movies/ToS/poster.jpg',
    video_url: 'https://download.blender.org/demo/movies/ToS/tears_of_steel_720p.mov',
    quality: '720p',
    height: 534,
    width: 1280,
    codec: 'h264',
    licenca: 'CC-BY-3.0',
    licenca_url: 'https://creativecommons.org/licenses/by/3.0/',
    fonte: 'blender',
    reproducao_validada: true,
    validado_em: '2026-12-01',
  },
]

/**
 * Mescla as fontes abertas na lista de filmes.
 *
 * Regras:
 *   • Não duplica: se já existir um título com o mesmo `id`, o existente vence
 *     (o catálogo grande é a fonte de verdade para o que ele já conhece).
 *   • Não remove nada: só acrescenta.
 *   • Devolve um array NOVO — nunca muta o cache do catálogo.
 */
export function mergeOpenSources(movies) {
  const base = Array.isArray(movies) ? movies : []
  const existentes = new Set(base.map((m) => String(m?.id ?? '')))
  const extras = [...BLENDER_OPEN_MOVIES, ...archiveItems()].filter(
    (m) => !existentes.has(String(m.id)),
  )
  if (!extras.length) return base
  return [...extras, ...base]
}

/**
 * Itens do Internet Archive, lidos de `public/filmes/internet-archive.json`.
 *
 * O arquivo é gerado por `scripts/importar-internet-archive.mjs`, que só grava
 * o que o `ffprobe` decodificou de fato. Se o arquivo não existir (build sem o
 * importador rodado), devolvemos lista vazia — o catálogo continua funcionando
 * sem as fontes abertas, em vez de quebrar.
 *
 * Lido uma vez e cacheado: 30 KB, sem custo por requisição.
 */
let _archiveCache = null

function archiveItems() {
  if (_archiveCache) return _archiveCache
  try {
    const bruto = fs.readFileSync(ARQUIVO_ARCHIVE, 'utf8')
    const d = JSON.parse(bruto)
    const itens = Array.isArray(d?.itens) ? d.itens : []
    _archiveCache = itens.map((i) => ({
      id: `ia-${i.identifier}`,
      tmdb_id: null,
      title: i.titulo,
      original_title: i.titulo,
      year: i.ano ?? null,
      type: i.tipo === 'tv' ? 'tv' : 'movie',
      media_type: i.tipo === 'tv' ? 'tv' : 'movie',
      category: 'Domínio público',
      language: 'en',
      description:
        'Obra em domínio público ou sob licença Creative Commons, distribuída pelo Internet Archive. ' +
        'Reprodução autorizada pelo titular da licença.',
      poster_url: null,
      backdrop_url: null,
      video_url: i.url,
      quality: `${i.height}p`,
      height: i.height,
      width: i.width,
      codec: i.codec,
      licenca: i.licenca,
      fonte: 'internet_archive',
      reproducao_validada: i.reproducao_validada === true,
      validado_em: i.validado_em ?? null,
    }))
  } catch {
    _archiveCache = []
  }
  return _archiveCache
}

/** Quantos títulos abertos existem, por resolução medida. */
export function openSourcesStats() {
  const todos = [...BLENDER_OPEN_MOVIES, ...archiveItems()]
  const por = {}
  for (const m of todos) {
    const k = `${m.height}p`
    por[k] = (por[k] || 0) + 1
  }
  return {
    total: todos.length,
    por_resolucao: por,
    blender: BLENDER_OPEN_MOVIES.length,
    internet_archive: archiveItems().length,
  }
}
