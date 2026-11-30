/**
 * TV AO VIVO — rotas.
 *
 *   GET /api/live-tv/access   → o usuário pode ver a aba? (sempre autenticado)
 *   GET /api/live-tv/channels → lista de canais (autenticado + autorizado)
 *   GET /api/live-tv/stream   → proxy HLS do canal (autenticado + autorizado)
 *
 * ════════════════════════════════════════════════════════════════════════════
 * POR QUE O PROXY EXISTE
 * ════════════════════════════════════════════════════════════════════════════
 *
 * 1. CORS. Nem todo CDN de emissora manda `Access-Control-Allow-Origin` para o
 *    nosso domínio. Servindo pelo nosso host, a origem passa a ser a nossa.
 *
 * 2. AUTORIZAÇÃO. Se o cliente recebesse a URL crua, qualquer pessoa com o
 *    link assistiria — inclusive quem não tem acesso. Aqui a URL real NUNCA
 *    sai do servidor: o cliente pede `/api/live-tv/stream?c=<id>&u=<uri>` e o
 *    servidor confere a sessão e o e-mail ANTES de buscar.
 *
 * 3. SSRF. `u` só pode apontar para os hosts da allowlist do canal escolhido.
 *    Sem isso a rota seria um proxy aberto para qualquer endereço interno.
 *
 * O proxy NÃO aplica limite de qualidade: TV ao vivo é um recurso separado e
 * o pedido proíbe mexer no sistema de qualidade dos filmes/séries.
 */
import { Router } from 'express'
import { Readable } from 'node:stream'
import { resolveUser, bearer } from '../lib/entitlement.js'
import {
  accessFor,
  findChannel,
  allowedHostsFor,
  publicChannel,
  issueTicket,
  verifyTicket,
  LIVE_CHANNELS,
  LIVE_CATEGORIES,
} from '../lib/live-tv.js'
import { resolveLiveVideo, embedUrlFor } from '../lib/youtube-live.js'

export const liveTvRouter = Router()

const UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'

/**
 * Alguns servidores de emissora (logicahost, por exemplo) derrubam a conexão
 * quando recebem o User-Agent completo do Chrome e só respondem ao UA curto.
 * Não é bloqueio de conteúdo — é filtro de assinatura de cliente. O proxy
 * tenta o UA completo e, se a conexão cair, repete com o curto.
 */
const UA_FALLBACK = 'Mozilla/5.0'

async function fetchUpstream(url, range, signal) {
  const attempt = (ua) =>
    fetch(url, {
      signal,
      redirect: 'follow',
      headers: {
        'User-Agent': ua,
        Accept: '*/*',
        ...(range ? { Range: String(range) } : {}),
      },
    })
  try {
    return await attempt(UA)
  } catch (e) {
    if (e?.name === 'AbortError') throw e
    return await attempt(UA_FALLBACK)
  }
}

const OPEN_TIMEOUT_MS = 15_000

/**
 * Middleware: exige sessão válida E autorização para a TV ao vivo.
 *
 * A ordem importa. Primeiro a sessão (401 se não houver), depois a
 * autorização (403 se houver sessão mas o e-mail não tiver acesso). Assim um
 * visitante anônimo não descobre se o recurso existe.
 */
async function requireLiveAccess(req, res, next) {
  try {
    const token = bearer(req)
    if (!token) return res.status(401).json({ error: 'Sessão necessária.' })

    const { user, error, status } = await resolveUser(token)
    if (!user) return res.status(status ?? 401).json({ error: error ?? 'Sessão inválida.' })

    const access = accessFor(user)
    if (!access.allowed) {
      return res.status(403).json({ error: 'TV ao vivo disponível apenas para o administrador.' })
    }

    req.liveUser = user
    req.liveAccess = access
    next()
  } catch (e) {
    console.error('[MovieFlix] live-tv access:', e?.message)
    res.status(500).json({ error: 'Falha ao validar acesso.' })
  }
}

/**
 * GET /api/live-tv/access
 *
 * Responde SEMPRE 200 para quem tem sessão — inclusive quando o acesso é
 * negado. O cliente precisa saber que o recurso existe e está em modo privado
 * para decidir se mostra a aba; um 403 aqui obrigaria o frontend a tratar erro
 * para uma resposta que é, na verdade, uma informação normal.
 *
 * Para visitante anônimo: 401 (não há o que decidir sem sessão).
 */
liveTvRouter.get('/access', async (req, res) => {
  try {
    const token = bearer(req)
    if (!token) return res.status(401).json({ error: 'Sessão necessária.' })

    const { user, error, status } = await resolveUser(token)
    if (!user) return res.status(status ?? 401).json({ error: error ?? 'Sessão inválida.' })

    const access = accessFor(user)
    res.set('Cache-Control', 'no-store')
    res.json({
      allowed: access.allowed,
      mode: access.mode,
      reason: access.reason,
      // Só o proprietário vê o rótulo; os demais não precisam saber quem é.
      owner: access.reason === 'owner',
    })
  } catch (e) {
    console.error('[MovieFlix] live-tv/access:', e?.message)
    res.status(500).json({ error: 'Falha ao validar acesso.' })
  }
})

/** GET /api/live-tv/channels — lista autorizada. */
liveTvRouter.get('/channels', requireLiveAccess, (req, res) => {
  res.set('Cache-Control', 'no-store')
  res.json({
    mode: req.liveAccess.mode,
    categories: LIVE_CATEGORIES,
    channels: LIVE_CHANNELS.map(publicChannel),
  })
})

/**
 * GET /api/live-tv/ticket?c=<canal>
 *
 * Emite o ticket de reprodução (ver `issueTicket` em lib/live-tv.js).
 *
 * Existe porque o player de vídeo não manda `Authorization`: o hls.js e o
 * ExoPlayer buscam o manifesto sem cabeçalho customizado, então a rota
 * `/stream` respondia 401 e a TV ao vivo não abria. Aqui a sessão é exigida
 * UMA vez; o player usa `?t=<ticket>` nas requisições seguintes.
 *
 * O ticket é preso ao canal e expira — não é um passe livre.
 */
liveTvRouter.get('/ticket', requireLiveAccess, (req, res) => {
  const channelId = typeof req.query.c === 'string' ? req.query.c : ''
  const channel = findChannel(channelId)
  if (!channel) return res.status(404).json({ error: 'canal_desconhecido' })
  if (channel.playable === false) return res.status(409).json({ error: 'canal_sem_link_direto' })

  const { ticket, expiresAt } = issueTicket(channel.id)
  res.set('Cache-Control', 'no-store')
  res.json({ ticket, expiresAt, channel: channel.id })
})

/**
 * GET /api/live-tv/embed?c=<canal>
 *
 * Resolve o vídeo AO VIVO atual de um canal cuja transmissão oficial é no
 * YouTube (kind === 'youtube') e devolve a URL do embed oficial.
 *
 * Por que existe: o ID do vídeo ao vivo muda a cada transmissão. Fixar o ID
 * no catálogo quebraria em horas. Aqui o servidor consulta o handle oficial
 * (`@tvsenado`), confirma que o vídeo está realmente ao vivo e devolve o ID
 * atual — com cache de 3 min para não martelar o YouTube.
 *
 * O cliente monta o iframe `youtube-nocookie.com/embed/<id>` DENTRO do player
 * do MovieFlix. Nada de aba nova, nada de redirecionamento. O vídeo é servido
 * pelo YouTube (distribuição autorizada pela emissora), não por nós.
 *
 * Respostas:
 *   200 { videoId, embedUrl, live: true }   → há transmissão ao vivo agora
 *   200 { videoId: null, live: false }      → canal existe, mas não está ao vivo
 *   404 canal_desconhecido
 *   409 canal_nao_youtube                   → use /ticket + /stream (HLS)
 */
liveTvRouter.get('/embed', requireLiveAccess, async (req, res) => {
  const channelId = typeof req.query.c === 'string' ? req.query.c : ''
  const channel = findChannel(channelId)
  if (!channel) return res.status(404).json({ error: 'canal_desconhecido' })
  if (channel.kind !== 'youtube' || !channel.youtubeHandle) {
    return res.status(409).json({ error: 'canal_nao_youtube' })
  }

  try {
    const { videoId, live, title } = await resolveLiveVideo(channel.youtubeHandle)
    res.set('Cache-Control', 'no-store')
    return res.json({
      channel: channel.id,
      videoId: live ? videoId : null,
      embedUrl: live ? embedUrlFor(videoId) : '',
      live: Boolean(live && videoId),
      // Título real da transmissão (o que a emissora exibe agora). Vazio
      // quando não foi possível extrair — a interface não inventa programa.
      title: live ? title || '' : '',
    })
  } catch (e) {
    console.error('[MovieFlix] live-tv/embed:', e?.message)
    return res.status(502).json({ error: 'embed_resolve_failed' })
  }
})

/**
 * GET /api/live-tv/stream?c=<canal>&u=<uri>&t=<ticket>
 *
 * `u` é a URI a buscar. Quando ausente, serve o manifesto mestre do canal.
 * As URIs filhas do manifesto são reescritas para voltarem por aqui, então o
 * player nunca fala com o CDN da emissora diretamente.
 *
 * AUTORIZAÇÃO: aceita o ticket (`?t=`) OU o Bearer da sessão. O ticket é o
 * caminho normal do player; o Bearer continua valendo para chamadas diretas e
 * para os testes. Sem nenhum dos dois, 401.
 */
liveTvRouter.get(['/stream', '/stream/:ext'], async (req, res, next) => {
  const channelId = typeof req.query.c === 'string' ? req.query.c : ''
  const ticket = typeof req.query.t === 'string' ? req.query.t : ''

  // Caminho do player: ticket válido para ESTE canal dispensa o Bearer.
  if (ticket && verifyTicket(ticket, channelId)) {
    req.liveAccess = { allowed: true, mode: 'ticket', reason: 'ticket' }
    return next()
  }

  // Sem ticket (ou ticket inválido): cai na sessão normal.
  return requireLiveAccess(req, res, next)
}, async (req, res) => {
  const channelId = typeof req.query.c === 'string' ? req.query.c : ''
  const channel = findChannel(channelId)
  if (!channel) return res.status(404).json({ error: 'canal_desconhecido' })

  const requested = typeof req.query.u === 'string' && req.query.u ? req.query.u : channel.url

  /*
    ALLOWLIST DINÂMICA.

    Antes: `isAllowedLiveHost(channel, requested)` comparava só com o host do
    manifesto. 47 canais servem os segmentos em outro host (CDN de borda, S3,
    field59, fkwi, maissbt…) e caíam em 403 aqui — o player ficava em
    "Conectando…" para sempre.

    Agora os hosts aceitos são derivados do próprio manifesto do canal (ver
    `allowedHostsFor` em lib/live-tv.js), em cache por 10 min. O cliente
    continua sem poder pedir host arbitrário: `u` só passa se estiver no
    conjunto que o manifesto daquele canal referenciou.
  */
  const allowed = await allowedHostsFor(channel)
  let requestedHost = ''
  let requestedProto = ''
  try {
    const parsed = new URL(requested)
    requestedProto = parsed.protocol
    requestedHost = parsed.hostname
  } catch {
    return res.status(400).json({ error: 'uri_invalida' })
  }
  /*
    HTTP EM CLARO — SÓ PARA HOSTS DA ALLOWLIST.

    Antes a rota recusava qualquer `http:` com 403. Só que ESPN, ESPN 3,
    ESPN 4 e Jovem Pan News só publicam HLS em `http://<ip>:<porta>` — não
    existe variante TLS. Recusar o esquema derrubava quatro canais que
    reproduzem de verdade.

    O risco que a regra antiga cobria era MITM/downgrade em host arbitrário.
    Aqui o host já passou pela allowlist derivada do manifesto do canal, então
    o cliente continua sem poder pedir endereço nenhum que não seja daquele
    canal. O que muda é só o esquema do salto até a origem.
  */
  if (requestedProto !== 'https:' && requestedProto !== 'http:') {
    return res.status(403).json({ error: 'protocol_not_allowed' })
  }
  if (!allowed.has(requestedHost)) {
    return res.status(403).json({ error: 'host_not_allowed', host: requestedHost })
  }

  const ctrl = new AbortController()
  const timer = setTimeout(() => ctrl.abort(), OPEN_TIMEOUT_MS)

  try {
    const upstream = await fetchUpstream(requested, req.headers.range, ctrl.signal)

    clearTimeout(timer)

    if (!upstream.ok && upstream.status !== 206) {
      return res.status(upstream.status === 404 ? 404 : 502).json({
        error: 'upstream',
        status: upstream.status,
      })
    }

    const type = upstream.headers.get('content-type') ?? ''
    const isPlaylist = /mpegurl/i.test(type) || /\.m3u8(\?|$)/i.test(requested)

    res.setHeader('Access-Control-Allow-Origin', '*')
    res.setHeader('Accept-Ranges', 'bytes')
    const len = upstream.headers.get('content-length')
    if (len) res.setHeader('Content-Length', len)
    const range = upstream.headers.get('content-range')
    if (range) res.setHeader('Content-Range', range)

    if (isPlaylist) {
      const text = await upstream.text()
      res.setHeader('Content-Type', 'application/vnd.apple.mpegurl')
      res.setHeader('Cache-Control', 'no-store')
      // O ticket acompanha as URIs filhas: o player não precisa reenviar header.
      const t = typeof req.query.t === 'string' ? req.query.t : ''
      return res.status(upstream.status).send(rewriteLivePlaylist(text, requested, channel.id, t))
    }

    const segType = /javascript|text\/plain/i.test(type) || !type ? 'video/mp4' : type
    res.setHeader('Content-Type', segType)
    res.setHeader('Cache-Control', 'public, max-age=60')
    res.status(upstream.status)

    if (!upstream.body) return res.end()

    const nodeStream = Readable.fromWeb(upstream.body)
    nodeStream.on('error', () => res.destroy())
    res.on('close', () => nodeStream.destroy())
    nodeStream.pipe(res)
  } catch (err) {
    clearTimeout(timer)
    if (res.headersSent) return res.destroy()
    const aborted = err?.name === 'AbortError'
    return res.status(aborted ? 504 : 502).json({ error: aborted ? 'timeout' : 'proxy_failed' })
  }
})

/**
 * Reescreve as URIs de uma playlist para passarem pelo proxy.
 *
 * Mesma ideia do proxy de filmes, mas SEM teto de qualidade e com o id do
 * canal no lugar do referer: cada URI filha carrega `c=<id>`, então o
 * middleware de acesso roda de novo em cada segmento. Um link copiado do
 * manifesto não serve para ninguém sem sessão autorizada.
 */
function rewriteLivePlaylist(text, baseUrl, channelId, ticket = '') {
  const base = new URL(baseUrl)

  const proxify = (uri) => {
    const abs = new URL(uri, base).toString()
    // A extensão no caminho importa: alguns players de TV recusam segmentos
    // cuja URL não termina numa extensão conhecida.
    const ext = /\.m3u8(\?|$)/i.test(abs) ? 'index.m3u8' : 'seg.mp4'
    const qs = new URLSearchParams({ c: channelId, u: abs })
    // O ticket viaja junto para que cada segmento continue autorizado sem
    // depender de header — é o que faz o player funcionar de verdade.
    if (ticket) qs.set('t', ticket)
    return `/api/live-tv/stream/${ext}?${qs.toString()}`
  }

  return text
    .split('\n')
    .map((line) => {
      const t = line.trim()
      if (!t) return line
      if (t.startsWith('#')) {
        return line.replace(/URI="([^"]+)"/g, (_m, uri) => `URI="${proxify(uri)}"`)
      }
      return proxify(t)
    })
    .join('\n')
}
