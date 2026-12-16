import { IgError } from './instagram.js'

/**
 * ── CLIENTE DA GRAPH API PARA O SOCIAL BOT PRO ───────────────────────────────
 *
 * Só endpoints oficiais da Meta. Cada chamada devolve o JSON ou lança um
 * `GraphError` com o código HTTP e o código de erro da Meta, para que o
 * histórico registre o motivo real da falha.
 *
 * Operações que a API oficial NÃO oferece (seguir/deixar de seguir, curtir
 * publicação, curtir Story, listar seguidores) não existem aqui de propósito:
 * o app oferece abertura manual do Instagram e registra a ação localmente.
 */

const GRAPH_VERSION = (process.env.META_GRAPH_VERSION ?? '').trim() || 'v21.0'
const GRAPH = `https://graph.facebook.com/${GRAPH_VERSION}`

export class GraphError extends Error {
  constructor(message, { httpStatus = 502, metaCode = null, metaSubcode = null } = {}) {
    super(message)
    this.httpStatus = httpStatus
    this.metaCode = metaCode
    this.metaSubcode = metaSubcode
  }
}

async function graphRequest(method, pathname, { params = {}, body = null, timeoutMs = 30_000 } = {}) {
  const url = new URL(`${GRAPH}${pathname}`)
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && v !== '') url.searchParams.set(k, String(v))
  }

  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), timeoutMs)
  let res
  try {
    const init = { method, signal: controller.signal }
    if (body) {
      init.headers = { 'Content-Type': 'application/x-www-form-urlencoded' }
      init.body = new URLSearchParams(
        Object.entries(body).filter(([, v]) => v !== undefined && v !== null),
      ).toString()
    }
    res = await fetch(url, init)
  } catch (e) {
    if (e?.name === 'AbortError') throw new GraphError('O Instagram demorou demais para responder.', { httpStatus: 504 })
    throw new GraphError('Não foi possível falar com o Instagram agora.', { httpStatus: 502 })
  } finally {
    clearTimeout(timer)
  }

  const text = await res.text()
  let json = {}
  try {
    json = text ? JSON.parse(text) : {}
  } catch {
    json = {}
  }

  if (!res.ok) {
    const err = json?.error ?? {}
    throw new GraphError(err.message || `HTTP ${res.status}`, {
      httpStatus: res.status,
      metaCode: err.code ?? null,
      metaSubcode: err.error_subcode ?? null,
    })
  }
  return json
}

/** Perfil da conta profissional do Instagram. */
export async function fetchProfile(igUserId, accessToken) {
  const json = await graphRequest('GET', `/${igUserId}`, {
    params: {
      fields: 'id,username,name,profile_picture_url,followers_count,follows_count,media_count',
      access_token: accessToken,
    },
  })
  return {
    id: String(json.id ?? igUserId),
    username: json.username ?? '',
    name: json.name ?? null,
    profilePictureUrl: json.profile_picture_url ?? null,
    followersCount: json.followers_count ?? null,
    followsCount: json.follows_count ?? null,
    mediaCount: json.media_count ?? null,
  }
}

/** Publicações reais da conta, com paginação por cursor. */
export async function fetchMedia(igUserId, accessToken, { limit = 12, after = null } = {}) {
  const json = await graphRequest('GET', `/${igUserId}/media`, {
    params: {
      fields:
        'id,caption,media_type,media_url,thumbnail_url,permalink,timestamp,like_count,comments_count',
      limit,
      after,
      access_token: accessToken,
    },
  })
  const items = (json.data ?? []).map((m) => ({
    id: String(m.id),
    caption: m.caption ?? null,
    mediaType: m.media_type ?? null,
    mediaUrl: m.media_url ?? null,
    thumbnailUrl: m.thumbnail_url ?? null,
    permalink: m.permalink ?? null,
    timestamp: m.timestamp ?? null,
    likeCount: m.like_count ?? null,
    commentsCount: m.comments_count ?? null,
  }))
  return {
    items,
    paging: {
      after: json.paging?.cursors?.after ?? null,
      next: json.paging?.next ?? null,
    },
  }
}

/** Cria o container de mídia (etapa 1 da publicação). */
export async function createMediaContainer(igUserId, accessToken, payload) {
  const body = { access_token: accessToken }
  if (payload.mediaType === 'REELS') {
    body.media_type = 'REELS'
    body.video_url = payload.mediaUrl
    if (payload.caption) body.caption = payload.caption
  } else if (payload.mediaType === 'STORIES') {
    body.media_type = 'STORIES'
    if (payload.isVideo) body.video_url = payload.mediaUrl
    else body.image_url = payload.mediaUrl
  } else {
    if (payload.isVideo) {
      body.media_type = 'REELS'
      body.video_url = payload.mediaUrl
    } else {
      body.image_url = payload.mediaUrl
    }
    if (payload.caption) body.caption = payload.caption
  }
  const json = await graphRequest('POST', `/${igUserId}/media`, { body })
  return { containerId: String(json.id) }
}

/** Consulta o estado do container até ficar pronto (FINISHED) ou falhar. */
export async function waitContainerReady(containerId, accessToken, { attempts = 20, intervalMs = 3000 } = {}) {
  let last = null
  for (let i = 0; i < attempts; i++) {
    const json = await graphRequest('GET', `/${containerId}`, {
      params: { fields: 'status_code,status', access_token: accessToken },
    })
    last = json
    const code = json.status_code
    if (code === 'FINISHED' || code === 'PUBLISHED') return { ready: true, status: code }
    if (code === 'ERROR' || code === 'EXPIRED') {
      throw new GraphError(json.status || `Container ${code}`, { httpStatus: 400, metaCode: code })
    }
    await new Promise((r) => setTimeout(r, intervalMs))
  }
  return { ready: false, status: last?.status_code ?? 'IN_PROGRESS' }
}

/** Publica o container (etapa 2 — confirmação final). */
export async function publishContainer(igUserId, accessToken, containerId) {
  const json = await graphRequest('POST', `/${igUserId}/media_publish`, {
    body: { creation_id: containerId, access_token: accessToken },
  })
  return { mediaId: String(json.id) }
}

/** Responde publicamente a um comentário. */
export async function replyToComment(commentId, accessToken, message) {
  const json = await graphRequest('POST', `/${commentId}/replies`, {
    body: { message, access_token: accessToken },
  })
  return { replyId: String(json.id) }
}

/** Envia mensagem privada (somente quando a API permite e o destinatário é elegível). */
export async function sendPrivateReply(commentId, accessToken, message) {
  const json = await graphRequest('POST', `/${commentId}/private_replies`, {
    body: { message, access_token: accessToken },
  })
  return { messageId: String(json.id ?? '') }
}

/** Lista comentários de uma publicação (para leitura/verificação). */
export async function fetchComments(mediaId, accessToken, { limit = 25 } = {}) {
  const json = await graphRequest('GET', `/${mediaId}/comments`, {
    params: { fields: 'id,text,username,timestamp,like_count', limit, access_token: accessToken },
  })
  return (json.data ?? []).map((c) => ({
    id: String(c.id),
    text: c.text ?? '',
    username: c.username ?? null,
    timestamp: c.timestamp ?? null,
    likeCount: c.like_count ?? null,
  }))
}

/**
 * Assina o webhook de comentários da conta profissional (campo `comments`).
 *
 * Devolve `success: true` SOMENTE quando a Graph API confirma. Em falha, lança
 * GraphError para o chamador registrar o motivo real e permitir nova tentativa.
 */
export async function subscribeComments(igUserId, accessToken) {
  const json = await graphRequest('POST', `/${igUserId}/subscribed_apps`, {
    body: { subscribed_fields: 'comments', access_token: accessToken },
  })
  return { success: json.success === true }
}
