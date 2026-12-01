import { resolveDirectStreamDetailed } from './stream-resolver.js'
import { probeMasterResolutions, probeMediaPlaylistResolution } from './video-quality.js'

/**
 * SONDAGEM DE QUALIDADE — compartilhada entre a sinopse e a autorização.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * POR QUE UM MÓDULO SÓ
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * Dois lugares precisam das variantes REAIS de um título:
 *
 *   • `routes/quality.js` — a sinopse ("QUALIDADE DO VÍDEO: 1080p");
 *   • `routes/access.js`  — o `/api/playback/authorize`, que informa ao player
 *     qual resolução será priorizada.
 *
 * Se cada um sondasse por conta própria, o mesmo título geraria duas
 * requisições ao CDN do provedor e os dois números poderiam divergir. Aqui há
 * UM cache, uma regra e um resultado.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * O QUE É CACHEADO
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * As VARIANTES (dado objetivo da fonte), não a escolha. A escolha depende do
 * plano do usuário e é recalculada a cada pedido — assim um upgrade aparece na
 * hora, sem esperar o cache expirar.
 *
 * TTL: 10 minutos. "Sem fonte" também é cacheado, mas com TTL curto (2 min),
 * porque a fonte pode voltar.
 */

const TTL_OK_MS = 10 * 60_000
const TTL_FAIL_MS = 2 * 60_000
const CACHE_CAP = 500

/** @type {Map<string, { at: number, ttl: number, value: object }>} */
const cache = new Map()

function cacheGet(key) {
  const hit = cache.get(key)
  if (!hit) return null
  if (Date.now() - hit.at > hit.ttl) {
    cache.delete(key)
    return null
  }
  return hit.value
}

function cacheSet(key, value, ttl) {
  if (cache.size >= CACHE_CAP) {
    const oldest = cache.keys().next().value
    if (oldest !== undefined) cache.delete(oldest)
  }
  cache.set(key, { at: Date.now(), ttl, value })
}

/**
 * Sonda as variantes reais de um título/episódio.
 *
 * Devolve SEMPRE um objeto:
 *   { ok, isMaster, variants: [{width,height,bandwidth}], maxHeight, reason }
 *
 * `ok: false` significa "não foi possível verificar" — nunca "não tem".
 */
export async function probeTitleQuality({ tmdbId, season = null, episode = null }) {
  const key = `${tmdbId}:${season ?? ''}:${episode ?? ''}`
  const cached = cacheGet(key)
  if (cached) return cached

  const r = await resolveDirectStreamDetailed({ tmdbId, season, episode }).catch(() => ({
    stream: null,
    reachable: false,
  }))

  if (!r?.stream?.url) {
    const value = {
      ok: false,
      isMaster: false,
      variants: [],
      maxHeight: 0,
      reason: r?.reachable ? 'no_source' : 'unreachable',
    }
    cacheSet(key, value, TTL_FAIL_MS)
    return value
  }

  const probe = await probeMasterResolutions({
    url: r.stream.url,
    referer: r.stream.referer,
    timeoutMs: 8000,
  })

  /**
   * PLAYLIST DE MÍDIA (uma variante só).
   *
   * Muitos provedores não entregam manifesto mestre — entregam uma playlist de
   * mídia, sem lista de resoluções. Nesse caso a resolução não está no
   * manifesto, mas está no segmento de inicialização MP4 (`tkhd`). Lemos dali,
   * que é a dimensão REAL do quadro.
   *
   * O resultado é normalizado como uma "variante única", para que a mesma
   * `selectVariantForPlan` decida — e o rótulo da sinopse saia do mesmo lugar.
   */
  let value
  if (probe.ok && !probe.isMaster) {
    const media = await probeMediaPlaylistResolution({
      url: r.stream.url,
      referer: r.stream.referer,
      timeoutMs: 8000,
    })
    if (media.ok && media.height > 0) {
      value = {
        ok: true,
        isMaster: true, // tratado como "há uma resolução conhecida"
        variants: [{ width: media.width, height: media.height, bandwidth: 0 }],
        maxHeight: media.height,
        reason: null,
        source: 'init_segment',
      }
    } else {
      value = {
        ok: false,
        isMaster: false,
        variants: [],
        maxHeight: 0,
        reason: media.reason ?? 'unverified',
      }
    }
  } else {
    value = {
      ok: probe.ok,
      isMaster: probe.isMaster,
      variants: probe.variants,
      maxHeight: probe.maxHeight,
      reason: probe.reason,
      source: probe.isMaster ? 'master_playlist' : null,
    }
  }

  cacheSet(key, value, value.ok ? TTL_OK_MS : TTL_FAIL_MS)
  return value
}

/** Limpa o cache (usado nos testes). */
export function clearQualityProbeCache() {
  cache.clear()
}
