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
 * Extrai o videoId do vídeo AO VIVO de uma página /live do YouTube.
 *
 * ── POR QUE NÃO BASTA PEGAR O PRIMEIRO `"videoId"` ──────────────────────────
 *
 * A página /live de um canal ao vivo traz dezenas de `"videoId"` — a maioria
 * é da barra lateral de "relacionados", não do player. Pegar o primeiro
 * devolvia o vídeo errado (e o `isLiveNow` do vídeo errado dava `false`),
 * fazendo um canal 24h como a TV Senado aparecer como "fora do ar".
 *
 * A fonte confiável é o `entityKey` do contador de espectadores do próprio
 * player: `"entityKey":"Egt<base64>"`, cujo base64 decodifica para
 * `\x12\x0b<videoId>...`. É o vídeo que está tocando naquela página.
 *
 * Ordem de preferência:
 *   1. `entityKey` (o vídeo do player) — mais confiável.
 *   2. `"videoDetails":{"videoId":"…"}` — o player do watch page.
 *   3. `"videoId":"…"` junto de `"isLive":true` — heurística de reserva.
 */
function extractVideoId(html) {
  if (!html) return null

  // 1. entityKey → base64 → videoId
  const keys = html.match(/"entityKey":"(Egt[A-Za-z0-9_-]+)"/g) || []
  for (const raw of keys) {
    const b64 = raw.slice('"entityKey":"'.length, -1)
    try {
      const decoded = Buffer.from(b64, 'base64').toString('latin1')
      const m = decoded.match(/[A-Za-z0-9_-]{11}/)
      if (m) return m[0]
    } catch {
      /* segue para a próxima */
    }
  }

  // 2. videoDetails do player
  const details = html.match(/"videoDetails":\{"videoId":"([A-Za-z0-9_-]{11})"/)
  if (details) return details[1]

  // 3. videoId junto de isLive:true
  const liveMatch = html.match(/"videoId":"([A-Za-z0-9_-]{11})"[^}]{0,400}?"isLive":true/)
  if (liveMatch) return liveMatch[1]

  return null
}

/**
 * Confirma, na página do vídeo, que ele está AO VIVO agora.
 *
 * Sem isso, um vídeo gravado (não-live) seria apresentado como canal ao vivo —
 * exatamente o tipo de mentira que o pedido proíbe.
 *
 * A watch page marca a transmissão com `"isLive":true` (e, em alguns layouts,
 * `"isLiveNow":true`). Aceitamos qualquer um dos dois; exigir só `isLiveNow`
 * fazia canais 24h legítimos aparecerem como "fora do ar".
 */
async function isLiveNow(videoId) {
  const info = await liveInfo(videoId)
  return info.live
}

/**
 * Confirma que o vídeo está ao vivo E devolve o título real da transmissão.
 *
 * O título é o que a emissora está exibindo agora ("Jornal da Band", "SBT
 * Brasil"). É o dado mais próximo de "programa atual" que existe sem uma API
 * de EPG — e é REAL, lido da página do vídeo, não inventado. Quando não dá
 * para extrair, devolve string vazia e a interface simplesmente não mostra a
 * linha, em vez de exibir um programa fictício.
 */
async function liveInfo(videoId) {
  const ctrl = new AbortController()
  const t = setTimeout(() => ctrl.abort(), TIMEOUT_MS)
  try {
    const res = await fetch(`https://www.youtube.com/watch?v=${videoId}`, {
      signal: ctrl.signal,
      headers: { 'User-Agent': UA, 'Accept-Language': 'pt-BR,pt;q=0.9' },
    })
    if (!res.ok) return { live: false, title: '' }
    const html = await res.text()
    const live = /"isLiveNow":true/.test(html) || /"isLive":true/.test(html)
    // Título: `"title":"…"` dentro de videoDetails é o título do vídeo.
    let title = ''
    const m = html.match(/"videoDetails":\{[^}]*?"title":"((?:[^"\\]|\\.)*)"/)
    if (m) {
      try {
        title = JSON.parse(`"${m[1]}"`)
      } catch {
        title = m[1]
      }
    }
    return { live, title: title.slice(0, 120) }
  } catch {
    return { live: false, title: '' }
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
  if (!handle) return { videoId: null, live: false, title: '' }

  const key = handle.replace(/^@/, '').toLowerCase()
  const hit = cache.get(key)
  if (hit && Date.now() - hit.checkedAt < TTL_MS) {
    return { videoId: hit.videoId, live: hit.live, title: hit.title || '' }
  }

  const ctrl = new AbortController()
  const t = setTimeout(() => ctrl.abort(), TIMEOUT_MS)
  let videoId = null
  let live = false
  let title = ''
  try {
    const res = await fetch(`https://www.youtube.com/${handle}/live`, {
      signal: ctrl.signal,
      redirect: 'follow',
      headers: { 'User-Agent': UA, 'Accept-Language': 'pt-BR,pt;q=0.9' },
    })
    if (res.ok) {
      const html = await res.text()
      videoId = extractVideoId(html)
      if (videoId) {
        const info = await liveInfo(videoId)
        live = info.live
        title = info.title
      }
    }
  } catch {
    // rede/timeout: devolve o último valor conhecido, se houver
    if (hit) return { videoId: hit.videoId, live: hit.live, title: hit.title || '' }
  } finally {
    clearTimeout(t)
  }

  cache.set(key, { videoId, live, title, checkedAt: Date.now() })
  return { videoId, live, title }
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
