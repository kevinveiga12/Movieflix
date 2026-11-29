/**
 * TV AO VIVO — resolução de transmissões OFICIAIS no YouTube.
 *
 * ════════════════════════════════════════════════════════════════════════════
 * POR QUE ESTE MÓDULO EXISTE
 * ════════════════════════════════════════════════════════════════════════════
 *
 * Globo, Band, Record, SBT, CNN, Jovem Pan, TV Senado, Canal Gov e outras
 * emissoras NÃO publicam HLS aberto. O sinal delas existe apenas dentro do
 * player oficial — no Globoplay (DRM), no Band.com.br, no R7, etc. Extrair
 * esse sinal seria contornar proteção, e o pedido é explícito: não fazer isso.
 *
 * O que elas PUBLICAM de forma aberta e autorizada é a transmissão ao vivo no
 * canal oficial do YouTube. O YouTube oferece um player de embed oficial
 * (`youtube.com/embed/<id>`) que a própria emissora habilita para distribuição
 * pública. Reproduzir por esse embed é distribuição autorizada — não é relay
 * pirata, não é engenharia reversa, não contorna DRM.
 *
 * O problema: o ID do vídeo ao vivo MUDA a cada nova transmissão. Fixar um ID
 * no catálogo quebraria em horas. Então resolvemos o ID ATUAL a partir do
 * handle do canal (`@tvsenado`), com cache curto.
 *
 * ════════════════════════════════════════════════════════════════════════════
 * O QUE ESTE MÓDULO NÃO FAZ
 * ════════════════════════════════════════════════════════════════════════════
 *
 * - Não baixa, não reencoda e não faz proxy do vídeo do YouTube.
 * - Não extrai `hlsManifestUrl` nem contorna assinatura/DRM.
 * - Não usa relays IPTV privados.
 *
 * O cliente recebe apenas o ID do vídeo e monta o iframe oficial do YouTube.
 * A reprodução acontece DENTRO do MovieFlix (iframe no nosso player), sem
 * abrir aba nova e sem sair do app.
 */

const UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'

/** Cache por handle: { videoId, checkedAt }. TTL curto — live muda de ID. */
const cache = new Map()
const TTL_MS = 3 * 60 * 1000 // 3 minutos
const TIMEOUT_MS = 8_000

/**
 * Extrai o primeiro videoId de uma página /live do YouTube.
 *
 * A página de um canal ao vivo traz `"videoId":"XXXXXXXXXXX"` no JSON inicial.
 * Se o canal não estiver ao vivo, a página redireciona para a home do canal e
 * não há `videoId` de live — devolvemos null.
 */
function extractVideoId(html) {
  if (!html) return null
  // Preferimos o videoId que aparece junto de isLive/isLiveNow, quando houver.
  const liveMatch = html.match(/"videoId":"([A-Za-z0-9_-]{11})"[^}]{0,400}?"isLive":true/)
  if (liveMatch) return liveMatch[1]
  const any = html.match(/"videoId":"([A-Za-z0-9_-]{11})"/)
  return any ? any[1] : null
}

/**
 * Confirma, na página do vídeo, que ele está AO VIVO agora.
 *
 * Sem isso, um vídeo gravado (não-live) seria apresentado como canal ao vivo —
 * exatamente o tipo de mentira que o pedido proíbe.
 */
async function isLiveNow(videoId) {
  const ctrl = new AbortController()
  const t = setTimeout(() => ctrl.abort(), TIMEOUT_MS)
  try {
    const res = await fetch(`https://www.youtube.com/watch?v=${videoId}`, {
      signal: ctrl.signal,
      headers: { 'User-Agent': UA, 'Accept-Language': 'pt-BR,pt;q=0.9' },
    })
    if (!res.ok) return false
    const html = await res.text()
    return /"isLiveNow":true/.test(html) || /"isLive":true/.test(html)
  } catch {
    return false
  } finally {
    clearTimeout(t)
  }
}

/**
 * Resolve o vídeo ao vivo atual de um handle (`@tvsenado`).
 *
 * Devolve `{ videoId, live }`:
 *   - `{ videoId, live: true }`  → há transmissão ao vivo agora
 *   - `{ videoId: null, live: false }` → canal existe mas não está ao vivo
 *
 * Cache de 3 min evita bater no YouTube a cada requisição do player.
 */
export async function resolveLiveVideo(handle) {
  if (!handle) return { videoId: null, live: false }

  const key = handle.replace(/^@/, '').toLowerCase()
  const hit = cache.get(key)
  if (hit && Date.now() - hit.checkedAt < TTL_MS) {
    return { videoId: hit.videoId, live: hit.live }
  }

  const ctrl = new AbortController()
  const t = setTimeout(() => ctrl.abort(), TIMEOUT_MS)
  let videoId = null
  let live = false
  try {
    const res = await fetch(`https://www.youtube.com/${handle}/live`, {
      signal: ctrl.signal,
      redirect: 'follow',
      headers: { 'User-Agent': UA, 'Accept-Language': 'pt-BR,pt;q=0.9' },
    })
    if (res.ok) {
      const html = await res.text()
      videoId = extractVideoId(html)
      if (videoId) live = await isLiveNow(videoId)
    }
  } catch {
    // rede/timeout: devolve o último valor conhecido, se houver
    if (hit) return { videoId: hit.videoId, live: hit.live }
  } finally {
    clearTimeout(t)
  }

  cache.set(key, { videoId, live, checkedAt: Date.now() })
  return { videoId, live }
}

/** Limpa o cache (usado nos testes). */
export function clearYoutubeCache() {
  cache.clear()
}

/** URL do embed oficial (privacy-enhanced, sem cookies de rastreio). */
export function embedUrlFor(videoId) {
  if (!videoId) return ''
  const qs = new URLSearchParams({
    autoplay: '1',
    playsinline: '1',
    rel: '0',
    modestbranding: '1',
  })
  return `https://www.youtube-nocookie.com/embed/${videoId}?${qs.toString()}`
}
