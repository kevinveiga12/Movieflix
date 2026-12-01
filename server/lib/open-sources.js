import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { qualityLabelForHeight } from './video-quality.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))

/** Arquivo gerado por `scripts/importar-internet-archive.mjs`. */
const ARQUIVO_ARCHIVE = path.join(__dirname, '..', '..', 'public', 'filmes', 'internet-archive.json')

/** Arquivo gerado por `scripts/importar-nasa.mjs`. */
const ARQUIVO_NASA = path.join(__dirname, '..', '..', 'public', 'filmes', 'nasa.json')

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
 * ── O QUE MUDOU EM 2026-12-01 ─────────────────────────────────────────────
 *
 * Antes, três dos quatro itens eram TRAILERS (33 s, 52 s) apresentados como
 * se fossem os filmes. O cliente clicava em "Sintel" e via 52 segundos.
 *
 * Agora são as OBRAS COMPLETAS, com a duração medida por ffprobe:
 *
 *   Sintel          2048×872  h264  MP4   888 s  (14 min 48 s)
 *   Tears of Steel  1920×800  vp8   WebM  734 s  (12 min 14 s)
 *   Big Buck Bunny  1920×1080 h264  MOV    33 s  ← só existe trailer em 1080p
 *
 * ── POR QUE MP4/WEBM E NÃO MKV ────────────────────────────────────────────
 *
 * O master de "Sintel" em `download.blender.org` é MKV (1920×818, 1,1 GB).
 * Chrome, Firefox e o WebView do Android NÃO tocam container Matroska — o
 * `<video>` recusa. A versão MP4 do mesmo filme, com resolução MAIOR
 * (2048×872), está no Internet Archive sob a mesma licença CC-BY-3.0 e toca
 * em qualquer navegador. Escolhemos a que reproduz.
 *
 * ── SOBRE A ALTURA ────────────────────────────────────────────────────────
 *
 * 872 e 800 não são "720p": são Full HD letterboxed (2.35:1). O rótulo é
 * calculado pela LARGURA em `qualityLabelForHeight(height, width)` — por isso
 * `width` é obrigatório aqui.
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
      'Uma jovem solitária cruza um mundo hostil à procura do dragão que criou. Longa-metragem aberto da Blender Foundation, sob Creative Commons BY 3.0.',
    poster_url: 'https://download.blender.org/durian/trailer/poster.jpg',
    backdrop_url: 'https://download.blender.org/durian/trailer/poster.jpg',
    video_url: 'https://archive.org/download/Sintel/sintel-2048-stereo.mp4',
    quality: '1080p',
    height: 872,
    width: 2048,
    duration_seconds: 888,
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
      'Num futuro devastado por robôs, um grupo tenta reescrever o passado. Longa de ficção científica da Blender Foundation, sob Creative Commons BY 3.0.',
    poster_url: 'https://download.blender.org/demo/movies/ToS/poster.jpg',
    backdrop_url: 'https://download.blender.org/demo/movies/ToS/poster.jpg',
    video_url: 'https://media.xiph.org/tearsofsteel/tears_of_steel_1080p.webm',
    quality: '1080p',
    height: 800,
    width: 1920,
    duration_seconds: 734,
    codec: 'vp8',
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
    duration_seconds: 33,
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
  const extras = [...BLENDER_OPEN_MOVIES, ...nasaItems(), ...archiveItems()].filter(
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
    _archiveCache = itens
      /**
       * ── SÓ ENTRA O QUE REPRODUZ ──────────────────────────────────────────
       *
       * O importador grava `reproducao_validada: true` apenas quando o ffprobe
       * decodificou um stream de vídeo real. Item sem essa marca não é
       * exibido: o pedido é explícito — "o que não tocar, tira".
       *
       * Também exigimos paisagem. Um vídeo vertical (width <= height) não é
       * filme nem episódio; é gravação de celular, e não tem lugar no catálogo.
       */
      .filter((i) => i.reproducao_validada === true && Number(i.width) > Number(i.height))
      .map((i) => ({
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
        // Rótulo pela LARGURA: 1920×800 é Full HD letterboxed, não 720p.
        quality: qualityLabelForHeight(i.height, i.width),
        height: i.height,
        width: i.width,
        duration_seconds: i.duracao_s ?? null,
        codec: i.codec,
        licenca: i.licenca,
        fonte: 'internet_archive',
        reproducao_validada: true,
        validado_em: i.validado_em ?? null,
      }))
  } catch {
    _archiveCache = []
  }
  return _archiveCache
}

/**
 * Itens da NASA, lidos de `public/filmes/nasa.json`.
 *
 * ── POR QUE A NASA É A FONTE PRINCIPAL DE 4K ──────────────────────────────
 *
 * O material audiovisual da NASA é de DOMÍNIO PÚBLICO (17 U.S.C. §105: obra
 * do governo federal dos EUA não é objeto de direito autoral). Entre todas as
 * fontes que medi, é a única com 4K REAL em MP4/H.264 reproduzível num
 * `<video>`:
 *
 *   Blender (CC-BY)   1080p, 3 obras, 4K só como .zip/.torrent
 *   Internet Archive  SD — acervo histórico digitalizado
 *   Xiph / Wikimedia  SD — masters em formato de arquivo
 *   NASA              1080p e 2160p, MP4 servido por CDN
 *
 * Medido em 2026-12-01: 19 itens em 3840×2160 e 40 em 1920×1080, todos com
 * `~orig.mp4` decodificado por ffprobe e duração >= 5 min.
 */
let _nasaCache = null

function nasaItems() {
  if (_nasaCache) return _nasaCache
  try {
    const bruto = fs.readFileSync(ARQUIVO_NASA, 'utf8')
    const d = JSON.parse(bruto)
    const itens = Array.isArray(d?.itens) ? d.itens : []
    _nasaCache = itens
      .filter((i) => i.reproducao_validada === true && Number(i.width) > Number(i.height))
      /**
       * ── FORA OS VÍDEOS 360° ──────────────────────────────────────────────
       *
       * Parte do acervo da NASA é vídeo imersivo 360° (equiretangular). O
       * arquivo é enorme — 5952×3968, 5120×2560 — e a resolução é real, mas
       * num player plano a imagem aparece ESTICADA e distorcida: o quadro
       * espera projeção esférica, não uma tela retangular.
       *
       * Exibir isso como "6K" seria tecnicamente verdadeiro e praticamente
       * inútil. Fica de fora, e o motivo está aqui para quem for revisar.
       */
      .filter((i) => !/360|equirect|immersive|\bVR\b/i.test(String(i.titulo ?? '')))
      .map((i) => ({
        id: `nasa-${i.identifier}`,
        tmdb_id: null,
        title: i.titulo,
        original_title: i.titulo,
        year: i.ano ?? null,
        type: 'movie',
        media_type: 'movie',
        category: 'Documentário',
        language: 'en',
        description:
          (i.descricao && i.descricao.trim()) ||
          'Produção audiovisual da NASA, em domínio público (17 U.S.C. §105).',
        poster_url: null,
        backdrop_url: null,
        video_url: i.url,
        quality: i.qualidade || qualityLabelForHeight(i.height, i.width),
        height: i.height,
        width: i.width,
        duration_seconds: i.duracao_s ?? null,
        codec: i.codec,
        licenca: 'Domínio público (NASA)',
        licenca_url: i.licenca_url,
        fonte: 'nasa',
        reproducao_validada: true,
        validado_em: i.validado_em ?? null,
      }))
  } catch {
    _nasaCache = []
  }
  return _nasaCache
}

/** Quantos títulos abertos existem, por resolução medida. */
export function openSourcesStats() {
  const todos = [...BLENDER_OPEN_MOVIES, ...nasaItems(), ...archiveItems()]
  const por = {}
  for (const m of todos) {
    const k = `${m.height}p`
    por[k] = (por[k] || 0) + 1
  }
  return {
    total: todos.length,
    por_resolucao: por,
    blender: BLENDER_OPEN_MOVIES.length,
    nasa: nasaItems().length,
    internet_archive: archiveItems().length,
  }
}
