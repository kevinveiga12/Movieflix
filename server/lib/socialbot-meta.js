import crypto from 'node:crypto'

/**
 * ── INTEGRAÇÃO OFICIAL META / INSTAGRAM — SOCIAL BOT PRO ─────────────────────
 *
 * Módulo INDEPENDENTE do OAuth do MovieFlix (`server/lib/instagram.js`).
 * O Social Bot PRO tem o seu próprio callback HTTPS:
 *
 *   https://<PUBLIC_BASE_URL>/api/socialbot/instagram/oauth/callback
 *
 * e o seu próprio retorno nativo:
 *
 *   run.velixir.socialbotpro://oauth
 *
 * Nada aqui reutiliza o callback `https://movieflix.velixir.run/api/instagram/callback`
 * nem altera as rotas `/api/instagram/*` do MovieFlix.
 *
 * ── MODALIDADE DE AUTENTICAÇÃO ───────────────────────────────────────────────
 * O app Meta "Instapublisher" (App ID 1646084620598586) está em modo
 * Desenvolvimento e tem os produtos "Login do Facebook para Empresas" e
 * "Instagram". A modalidade usada é **Facebook Login for Business** (diálogo
 * web `dialog/oauth` + token de usuário trocado no servidor), que é a que o
 * painel já tem configurada com URI de redirecionamento OAuth. O token SUAT
 * (System User Access Token) NÃO é usado como se fosse token OAuth de usuário.
 *
 * O App Secret e o Verify Token vivem SOMENTE em variável de ambiente do
 * servidor. Nunca vão para o APK, para o repositório, para logs ou para
 * respostas HTTP.
 */

const DEFAULT_APP_ID = '1646084620598586'
const DEFAULT_GRAPH_VERSION = 'v24.0'
const DEFAULT_BASE_URL = 'https://movieflix.velixir.run'

/** Escopos do Facebook Login for Business usados pelo Social Bot PRO. */
export const SOCIALBOT_SCOPES = [
  'instagram_basic',
  'instagram_manage_comments',
  'instagram_content_publish',
  'instagram_manage_messages',
  'instagram_manage_insights',
  'pages_show_list',
  'pages_read_engagement',
  'business_management',
]

/** Permissões que o app realmente usa, com o recurso que depende de cada uma. */
export const PERMISSION_FEATURES = {
  instagram_basic: 'Perfil, publicações e métricas básicas da conta',
  instagram_manage_comments: 'Ler e responder comentários; assinar webhook de comentários',
  instagram_content_publish: 'Publicar imagens, vídeos e Reels',
  instagram_manage_messages: 'Ler conversas e responder mensagens permitidas',
  instagram_manage_insights: 'Métricas da conta e das publicações (insights)',
  pages_show_list: 'Listar Páginas do Facebook vinculadas à conta',
  pages_read_engagement: 'Ler engajamento da Página vinculada',
  business_management: 'Acessar contas Business vinculadas',
}

export class MetaError extends Error {
  constructor(message, { httpStatus = 502, metaCode = null, metaSubcode = null, kind = 'graph' } = {}) {
    super(message)
    this.name = 'MetaError'
    this.httpStatus = httpStatus
    this.metaCode = metaCode
    this.metaSubcode = metaSubcode
    this.kind = kind
  }
}

function env(name) {
  return String(process.env[name] ?? '').trim()
}

/**
 * Configuração efetiva do Social Bot PRO.
 *
 * Precedência: variáveis `SOCIALBOT_META_*` primeiro; depois as variáveis
 * genéricas `META_*` (que a produção já usa); por último os padrões públicos.
 * O App Secret NUNCA tem valor padrão.
 */
export function socialbotMetaConfig() {
  const baseUrl = (env('PUBLIC_BASE_URL') || env('PRODUCTION_URL') || DEFAULT_BASE_URL).replace(/\/+$/, '')
  const appId = env('SOCIALBOT_META_APP_ID') || env('META_APP_ID') || DEFAULT_APP_ID
  const appSecret = env('SOCIALBOT_META_APP_SECRET') || env('META_APP_SECRET')
  const graphVersion = env('SOCIALBOT_META_GRAPH_VERSION') || env('META_GRAPH_VERSION') || DEFAULT_GRAPH_VERSION
  const redirectUri =
    env('SOCIALBOT_META_REDIRECT_URI') || `${baseUrl}/api/socialbot/instagram/oauth/callback`
  const webhookVerifyToken =
    env('SOCIALBOT_META_WEBHOOK_VERIFY_TOKEN') || env('META_WEBHOOK_VERIFY_TOKEN')
  const androidReturnUri = env('SOCIALBOT_ANDROID_RETURN_URI') || 'run.velixir.socialbotpro://oauth'
  const mode = env('SOCIALBOT_META_MODE') || 'development'

  return {
    appId,
    appSecret,
    graphVersion,
    baseUrl,
    redirectUri,
    deauthorizeUrl: `${baseUrl}/api/socialbot/instagram/deauthorize`,
    dataDeletionUrl: `${baseUrl}/api/socialbot/instagram/data-deletion`,
    webhookUrl: `${baseUrl}/api/socialbot/instagram/webhook`,
    webhookVerifyToken,
    androidReturnUri,
    mode,
    scopes: SOCIALBOT_SCOPES,
    authMode: 'facebook_login_for_business',
  }
}

/** O que pode ser exposto ao app/navegador — nunca inclui segredo. */
export function publicMetaConfig() {
  const c = socialbotMetaConfig()
  return {
    configured: Boolean(c.appId && c.appSecret),
    appId: c.appId || null,
    redirectUri: c.redirectUri,
    deauthorizeUrl: c.deauthorizeUrl,
    dataDeletionUrl: c.dataDeletionUrl,
    webhookUrl: c.webhookUrl,
    androidReturnUri: c.androidReturnUri,
    graphVersion: c.graphVersion,
    scopes: c.scopes,
    authMode: c.authMode,
    mode: c.mode,
    hasAppSecret: Boolean(c.appSecret),
    hasWebhookVerifyToken: Boolean(c.webhookVerifyToken),
  }
}

function graphBase() {
  return `https://graph.facebook.com/${socialbotMetaConfig().graphVersion}`
}

function jsonResponse(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

/**
 * Chamada à Graph API oficial.
 *
 * `fetchImpl` é injetável para os testes automatizados; em produção usa o
 * `fetch` global. Timeout de 30 s, sem retry automático em operações de
 * escrita (evita publicação/mensagem duplicada).
 */
export async function graphRequest(
  method,
  pathname,
  { params = {}, body = null, accessToken = null, timeoutMs = 30_000, fetchImpl = globalThis.fetch } = {},
) {
  const url = new URL(`${graphBase()}${pathname}`)
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && v !== '') url.searchParams.set(k, String(v))
  }
  if (accessToken) url.searchParams.set('access_token', accessToken)

  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), timeoutMs)
  let res
  try {
    const init = { method, signal: controller.signal }
    if (body) {
      init.headers = { 'Content-Type': 'application/x-www-form-urlencoded' }
      const form = new URLSearchParams()
      for (const [k, v] of Object.entries(body)) {
        if (v === undefined || v === null) continue
        form.set(k, typeof v === 'object' ? JSON.stringify(v) : String(v))
      }
      init.body = form.toString()
    }
    res = await fetchImpl(url, init)
  } catch (e) {
    if (e?.name === 'AbortError') {
      throw new MetaError('A API do Instagram demorou demais para responder.', { httpStatus: 504, kind: 'timeout' })
    }
    throw new MetaError('Não foi possível falar com a API do Instagram agora.', { httpStatus: 502, kind: 'network' })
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
    const code = err.code ?? null
    const subcode = err.error_subcode ?? null
    const message = friendlyGraphError(err.message, code, res.status)
    throw new MetaError(message, {
      httpStatus: res.status,
      metaCode: code,
      metaSubcode: subcode,
      kind: 'graph',
    })
  }
  return json
}

/** Traduz os erros mais comuns da Meta para uma mensagem acionável. */
export function friendlyGraphError(raw, code, httpStatus) {
  const m = String(raw || '')
  if (code === 190 || /access token.*(expired|invalid)|session has expired/i.test(m)) {
    return 'A autorização do Instagram expirou ou foi revogada. Reconecte a conta.'
  }
  if (code === 10 || code === 200 || /permission|scope/i.test(m) && /not (granted|approved)|does not have permission/i.test(m)) {
    return 'A conta não autorizou a permissão necessária. Reconecte e aceite todas as permissões pedidas.'
  }
  if (code === 4 || code === 17 || code === 32 || code === 613 || httpStatus === 429 || /rate limit|limit reached/i.test(m)) {
    return 'A Meta limitou as requisições agora. Aguarde alguns minutos e tente novamente.'
  }
  if (/Invalid verification code|code was invalid|code.*(expired|already been used)/i.test(m)) {
    return 'O código de autorização não foi aceito ou expirou. Tente conectar novamente.'
  }
  if (code === 100) {
    return `A Meta recusou os parâmetros da requisição${m ? `: ${m}` : '.'}`
  }
  if (code === 803) {
    return 'O objeto solicitado não existe ou não está acessível para esta conta.'
  }
  if (code === 368) {
    return 'A conta está temporariamente bloqueada pela Meta para esta ação.'
  }
  if (/redirect_uri/i.test(m)) {
    return 'A URL de retorno não está cadastrada no app Meta. Cadastre a URI de redirecionamento do Social Bot PRO.'
  }
  if (httpStatus >= 500) {
    return `A Meta está com instabilidade agora (HTTP ${httpStatus}). Tente novamente em instantes.`
  }
  return m || `A Meta recusou a operação (HTTP ${httpStatus}).`
}

// ── State assinado (CSRF) ────────────────────────────────────────────────────

/**
 * Assina o `state` com HMAC-SHA256 usando o App Secret. O payload carrega o
 * `appState` gerado pelo app, o `client` e o instante de emissão (`iat`).
 * Sem o segredo ninguém forja um state válido.
 */
export function signState(appState, client = 'socialbotpro', { now = Date.now() } = {}) {
  const { appSecret } = socialbotMetaConfig()
  if (!appSecret) throw new MetaError('O servidor está sem o App Secret do Meta.', { httpStatus: 503, kind: 'config' })
  const payload = Buffer.from(
    JSON.stringify({ s: String(appState), c: String(client || 'socialbotpro'), iat: now }),
    'utf8',
  ).toString('base64url')
  const mac = crypto.createHmac('sha256', appSecret).update(payload).digest('base64url')
  return `${payload}.${mac}`
}

/** Valida assinatura e idade do state. Devolve `{ appState, client, iat }`. */
export function readState(state, { now = Date.now(), maxAgeMs = 15 * 60 * 1000 } = {}) {
  const { appSecret } = socialbotMetaConfig()
  const raw = String(state ?? '')
  const dot = raw.lastIndexOf('.')
  if (dot <= 0 || !appSecret) {
    throw new MetaError('Resposta de autorização inválida (state ausente).', { httpStatus: 400, kind: 'state' })
  }
  const payload = raw.slice(0, dot)
  const given = raw.slice(dot + 1)
  const expected = crypto.createHmac('sha256', appSecret).update(payload).digest('base64url')
  const a = Buffer.from(given)
  const b = Buffer.from(expected)
  if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) {
    throw new MetaError('A resposta de autorização não corresponde a esta tentativa. Comece de novo.', {
      httpStatus: 400,
      kind: 'state',
    })
  }
  let parsed
  try {
    parsed = JSON.parse(Buffer.from(payload, 'base64url').toString('utf8'))
  } catch {
    throw new MetaError('State de autorização malformado.', { httpStatus: 400, kind: 'state' })
  }
  if (!parsed || typeof parsed.s !== 'string' || !parsed.s) {
    throw new MetaError('State de autorização malformado.', { httpStatus: 400, kind: 'state' })
  }
  const iat = Number(parsed.iat ?? 0)
  if (iat && (now - iat > maxAgeMs || iat - now > 5 * 60 * 1000)) {
    throw new MetaError('Esta tentativa de autorização expirou. Comece de novo.', { httpStatus: 400, kind: 'state' })
  }
  return {
    appState: parsed.s,
    client: typeof parsed.c === 'string' ? parsed.c : 'socialbotpro',
    iat,
  }
}

export function newOAuthState() {
  return crypto.randomBytes(24).toString('base64url')
}

/** URL do diálogo oficial do Facebook Login for Business. */
export function authorizeUrl(appState, { client = 'socialbotpro', redirectUri, fetchImpl } = {}) {
  const c = socialbotMetaConfig()
  if (!c.appId) {
    throw new MetaError('O App ID do Meta não está configurado no servidor.', { httpStatus: 503, kind: 'config' })
  }
  const url = new URL(`https://www.facebook.com/${c.graphVersion}/dialog/oauth`)
  url.searchParams.set('client_id', c.appId)
  url.searchParams.set('redirect_uri', redirectUri || c.redirectUri)
  url.searchParams.set('response_type', 'code')
  url.searchParams.set('scope', c.scopes.join(','))
  url.searchParams.set('state', signState(appState || newOAuthState(), client))
  return url.toString()
}

// ── Ticket de entrega ao app ─────────────────────────────────────────────────

const TICKET_TTL_MS = 2 * 60 * 1000
const MAX_TICKETS = 200
const tickets = new Map()

function pruneTickets(now = Date.now()) {
  for (const [key, value] of tickets) {
    if (value.expiresAt <= now) tickets.delete(key)
  }
  while (tickets.size > MAX_TICKETS) {
    const oldest = tickets.keys().next().value
    tickets.delete(oldest)
  }
}

export function issueTicket(session, appState) {
  pruneTickets()
  const ticket = crypto.randomBytes(32).toString('base64url')
  tickets.set(ticket, {
    session,
    appState: String(appState ?? ''),
    expiresAt: Date.now() + TICKET_TTL_MS,
  })
  return ticket
}

export function claimTicket(ticket, appState) {
  const key = String(ticket ?? '')
  const entry = tickets.get(key)
  if (!entry) {
    throw new MetaError('Este retorno de autorização expirou ou já foi usado. Conecte novamente.', {
      httpStatus: 400,
      kind: 'ticket',
    })
  }
  tickets.delete(key)
  if (entry.expiresAt <= Date.now()) {
    throw new MetaError('Este retorno de autorização expirou. Conecte novamente.', { httpStatus: 400, kind: 'ticket' })
  }
  if (entry.appState !== String(appState ?? '')) {
    throw new MetaError('A resposta do Instagram não corresponde a esta tentativa de login.', {
      httpStatus: 400,
      kind: 'ticket',
    })
  }
  return entry.session
}

// ── Troca de código e conta ──────────────────────────────────────────────────

async function findInstagramAccount(accessToken, { fetchImpl } = {}) {
  let pagesJson = null
  try {
    pagesJson = await graphRequest('GET', '/me/accounts', {
      params: { fields: 'name,instagram_business_account{id,username,profile_picture_url}' },
      accessToken,
      fetchImpl,
    })
  } catch {
    pagesJson = null
  }

  const list = pagesJson?.data
  if (Array.isArray(list)) {
    for (const page of list) {
      const ig = page?.instagram_business_account
      if (ig?.id) {
        let username = ig.username ?? page?.name ?? ''
        let picture = ig.profile_picture_url ?? null
        if (!username || !picture) {
          try {
            const detail = await graphRequest('GET', `/${ig.id}`, {
              params: { fields: 'username,profile_picture_url' },
              accessToken,
              fetchImpl,
            })
            username = detail?.username ?? username
            picture = detail?.profile_picture_url ?? picture
          } catch {
            /* segue com o que veio */
          }
        }
        return { id: String(ig.id), username, profilePictureUrl: picture }
      }
    }
  }

  try {
    const me = await graphRequest('GET', '/me', {
      params: { fields: 'id,username,account_type,profile_picture_url' },
      accessToken,
      fetchImpl,
    })
    if (me?.username && (me?.account_type || me?.profile_picture_url || me?.id)) {
      return {
        id: String(me.id),
        username: String(me.username),
        profilePictureUrl: me.profile_picture_url ?? null,
      }
    }
  } catch {
    /* cai na mensagem abaixo */
  }

  throw new MetaError(
    'Nenhuma conta do Instagram profissional foi encontrada neste login. ' +
      'A conta precisa ser Business ou Creator vinculada a uma Página do Facebook.',
    { httpStatus: 409, kind: 'account' },
  )
}

/** Lista as permissões concedidas/recusadas pelo usuário. */
export async function fetchPermissions(accessToken, { fetchImpl } = {}) {
  const json = await graphRequest('GET', '/me/permissions', { accessToken, fetchImpl })
  const all = (json.data ?? []).map((p) => ({
    permission: String(p.permission ?? ''),
    status: String(p.status ?? ''),
  }))
  return {
    all,
    granted: all.filter((p) => p.status === 'granted').map((p) => p.permission),
    declined: all.filter((p) => p.status !== 'granted').map((p) => p.permission),
  }
}

/**
 * Troca o `code` por token longo e resolve a conta profissional.
 * Tudo no servidor: o App Secret nunca sai daqui.
 */
export async function exchangeCode(code, { fetchImpl } = {}) {
  const c = socialbotMetaConfig()
  if (!c.appId) {
    throw new MetaError('O App ID do Meta não está configurado no servidor.', { httpStatus: 503, kind: 'config' })
  }
  if (!c.appSecret) {
    throw new MetaError('O servidor está sem o App Secret do Meta (META_APP_SECRET).', {
      httpStatus: 503,
      kind: 'config',
    })
  }
  if (!code || String(code).length < 8) {
    throw new MetaError('Código de autorização ausente ou inválido.', { httpStatus: 400, kind: 'oauth' })
  }

  const shortJson = await graphRequest('GET', '/oauth/access_token', {
    params: {
      client_id: c.appId,
      client_secret: c.appSecret,
      redirect_uri: c.redirectUri,
      code,
    },
    fetchImpl,
  })
  const shortToken = shortJson?.access_token
  if (!shortToken) throw new MetaError('A Meta não devolveu o token de acesso.', { httpStatus: 502, kind: 'oauth' })

  let accessToken = shortToken
  let expiresAtMs = 0
  try {
    const longJson = await graphRequest('GET', '/oauth/access_token', {
      params: {
        grant_type: 'fb_exchange_token',
        client_id: c.appId,
        client_secret: c.appSecret,
        fb_exchange_token: shortToken,
      },
      fetchImpl,
    })
    if (longJson?.access_token) {
      accessToken = longJson.access_token
      const expiresIn = Number(longJson.expires_in ?? 0)
      if (expiresIn > 0) expiresAtMs = Date.now() + expiresIn * 1000
    }
  } catch {
    /* segue com o token curto */
  }

  const account = await findInstagramAccount(accessToken, { fetchImpl })
  let permissions = { all: [], granted: [], declined: [] }
  try {
    permissions = await fetchPermissions(accessToken, { fetchImpl })
  } catch {
    /* permissões podem ser consultadas depois */
  }

  return {
    accessToken,
    igUserId: account.id,
    username: account.username,
    profilePictureUrl: account.profilePictureUrl ?? null,
    expiresAtMs,
    tokenType: expiresAtMs ? 'long_lived' : 'short_lived',
    obtainedAt: new Date().toISOString(),
    authMode: c.authMode,
    permissions: permissions.granted,
    permissionsDetail: permissions.all,
  }
}

export async function verifySession(accessToken, { fetchImpl } = {}) {
  if (!accessToken) throw new MetaError('Sessão ausente.', { httpStatus: 401, kind: 'auth' })
  try {
    const json = await graphRequest('GET', '/me', {
      params: { fields: 'id,username,profile_picture_url' },
      accessToken,
      fetchImpl,
    })
    if (!json?.id) throw new MetaError('A autorização expirou ou foi revogada.', { httpStatus: 401, kind: 'auth' })
    return {
      valid: true,
      id: String(json.id),
      username: json.username ?? '',
      profilePictureUrl: json.profile_picture_url ?? null,
    }
  } catch (e) {
    if (e instanceof MetaError && (e.metaCode === 190 || e.httpStatus === 401)) {
      throw new MetaError('A autorização expirou ou foi revogada. Reconecte a conta.', {
        httpStatus: 401,
        kind: 'auth',
      })
    }
    throw e
  }
}

export async function refreshToken(accessToken, { fetchImpl } = {}) {
  const c = socialbotMetaConfig()
  if (!c.appId || !c.appSecret) {
    throw new MetaError('Configuração do Meta incompleta no servidor.', { httpStatus: 503, kind: 'config' })
  }
  if (!accessToken) throw new MetaError('Sessão ausente.', { httpStatus: 401, kind: 'auth' })
  const json = await graphRequest('GET', '/oauth/access_token', {
    params: {
      grant_type: 'fb_exchange_token',
      client_id: c.appId,
      client_secret: c.appSecret,
      fb_exchange_token: accessToken,
    },
    fetchImpl,
  })
  const token = json?.access_token ?? accessToken
  const expiresIn = Number(json?.expires_in ?? 0)
  return {
    accessToken: token,
    expiresAtMs: expiresIn > 0 ? Date.now() + expiresIn * 1000 : 0,
  }
}

/** Revoga as permissões do app para o usuário (desconexão real). */
export async function revokePermissions(accessToken, { fetchImpl } = {}) {
  if (!accessToken) return { revoked: false }
  try {
    await graphRequest('DELETE', '/me/permissions', { accessToken, fetchImpl })
    return { revoked: true }
  } catch (e) {
    return { revoked: false, error: e instanceof Error ? e.message : 'Falha ao revogar.' }
  }
}

// ── Serviços de conta, mídia, comentários, mensagens, publicação e insights ──

export async function fetchProfile(igUserId, accessToken, { fetchImpl } = {}) {
  const json = await graphRequest('GET', `/${igUserId}`, {
    params: { fields: 'id,username,name,profile_picture_url,followers_count,follows_count,media_count' },
    accessToken,
    fetchImpl,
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

export async function fetchMedia(igUserId, accessToken, { limit = 12, after = null, fetchImpl } = {}) {
  const json = await graphRequest('GET', `/${igUserId}/media`, {
    params: {
      fields: 'id,caption,media_type,media_url,thumbnail_url,permalink,timestamp,like_count,comments_count',
      limit,
      after,
    },
    accessToken,
    fetchImpl,
  })
  return {
    items: (json.data ?? []).map((m) => ({
      id: String(m.id),
      caption: m.caption ?? null,
      mediaType: m.media_type ?? null,
      mediaUrl: m.media_url ?? null,
      thumbnailUrl: m.thumbnail_url ?? null,
      permalink: m.permalink ?? null,
      timestamp: m.timestamp ?? null,
      likeCount: m.like_count ?? null,
      commentsCount: m.comments_count ?? null,
    })),
    paging: {
      after: json.paging?.cursors?.after ?? null,
      next: json.paging?.next ?? null,
    },
  }
}

export async function fetchComments(mediaId, accessToken, { limit = 25, after = null, fetchImpl } = {}) {
  const json = await graphRequest('GET', `/${mediaId}/comments`, {
    params: {
      fields: 'id,text,username,timestamp,like_count,replies{id,text,username,timestamp}',
      limit,
      after,
    },
    accessToken,
    fetchImpl,
  })
  return {
    items: (json.data ?? []).map((c) => ({
      id: String(c.id),
      text: c.text ?? '',
      username: c.username ?? null,
      timestamp: c.timestamp ?? null,
      likeCount: c.like_count ?? null,
      replies: (c.replies?.data ?? []).map((r) => ({
        id: String(r.id),
        text: r.text ?? '',
        username: r.username ?? null,
        timestamp: r.timestamp ?? null,
      })),
    })),
    paging: {
      after: json.paging?.cursors?.after ?? null,
      next: json.paging?.next ?? null,
    },
  }
}

export async function replyToComment(commentId, accessToken, message, { fetchImpl } = {}) {
  const json = await graphRequest('POST', `/${commentId}/replies`, {
    body: { message },
    accessToken,
    fetchImpl,
  })
  return { replyId: String(json.id ?? '') }
}

export async function listConversations(igUserId, accessToken, { limit = 20, after = null, fetchImpl } = {}) {
  const json = await graphRequest('GET', `/${igUserId}/conversations`, {
    params: {
      platform: 'instagram',
      fields: 'id,participants,updated_time,link',
      limit,
      after,
    },
    accessToken,
    fetchImpl,
  })
  return {
    items: (json.data ?? []).map((c) => ({
      id: String(c.id),
      participants: (c.participants?.data ?? []).map((p) => ({
        id: String(p.id ?? ''),
        username: p.username ?? null,
        name: p.name ?? null,
      })),
      updatedTime: c.updated_time ?? null,
      link: c.link ?? null,
    })),
    paging: {
      after: json.paging?.cursors?.after ?? null,
      next: json.paging?.next ?? null,
    },
  }
}

export async function listMessages(conversationId, accessToken, { limit = 25, after = null, fetchImpl } = {}) {
  const json = await graphRequest('GET', `/${conversationId}/messages`, {
    params: {
      fields: 'id,created_time,from,to,message,attachments',
      limit,
      after,
    },
    accessToken,
    fetchImpl,
  })
  return {
    items: (json.data ?? []).map((m) => ({
      id: String(m.id),
      createdTime: m.created_time ?? null,
      from: m.from ? { id: String(m.from.id ?? ''), username: m.from.username ?? null } : null,
      to: (m.to?.data ?? []).map((t) => ({ id: String(t.id ?? ''), username: t.username ?? null })),
      message: m.message ?? null,
      attachments: m.attachments?.data ?? [],
    })),
    paging: {
      after: json.paging?.cursors?.after ?? null,
      next: json.paging?.next ?? null,
    },
  }
}

export async function sendMessage(igUserId, accessToken, { recipientId, text }, { fetchImpl } = {}) {
  if (!recipientId || !text) {
    throw new MetaError('Informe o destinatário e o texto da mensagem.', { httpStatus: 400, kind: 'validation' })
  }
  const json = await graphRequest('POST', `/${igUserId}/messages`, {
    body: {
      recipient: { id: String(recipientId) },
      message: { text: String(text) },
    },
    accessToken,
    fetchImpl,
  })
  return { messageId: String(json.message_id ?? json.id ?? '') }
}

export async function createMediaContainer(igUserId, accessToken, payload, { fetchImpl } = {}) {
  const body = {}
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
  const json = await graphRequest('POST', `/${igUserId}/media`, { body, accessToken, fetchImpl })
  return { containerId: String(json.id) }
}

export async function getContainerStatus(containerId, accessToken, { fetchImpl } = {}) {
  const json = await graphRequest('GET', `/${containerId}`, {
    params: { fields: 'status_code,status' },
    accessToken,
    fetchImpl,
  })
  return { statusCode: json.status_code ?? null, status: json.status ?? null }
}

export async function waitContainerReady(
  containerId,
  accessToken,
  { attempts = 20, intervalMs = 3000, fetchImpl } = {},
) {
  let last = null
  for (let i = 0; i < attempts; i++) {
    const json = await graphRequest('GET', `/${containerId}`, {
      params: { fields: 'status_code,status' },
      accessToken,
      fetchImpl,
    })
    last = json
    const code = json.status_code
    if (code === 'FINISHED' || code === 'PUBLISHED') return { ready: true, status: code }
    if (code === 'ERROR' || code === 'EXPIRED') {
      throw new MetaError(json.status || `Container ${code}`, { httpStatus: 400, metaCode: code, kind: 'publish' })
    }
    if (i < attempts - 1) await new Promise((r) => setTimeout(r, intervalMs))
  }
  return { ready: false, status: last?.status_code ?? 'IN_PROGRESS' }
}

export async function publishContainer(igUserId, accessToken, containerId, { fetchImpl } = {}) {
  const json = await graphRequest('POST', `/${igUserId}/media_publish`, {
    body: { creation_id: containerId },
    accessToken,
    fetchImpl,
  })
  return { mediaId: String(json.id) }
}

/**
 * Métricas padrão de conta. `impressions` e `profile_views` foram descontinuadas
 * pela Meta (erro em todas as versões desde 21/04/2025); `views` é a substituta.
 */
export const DEFAULT_ACCOUNT_METRICS = 'reach,views'
export const DEFAULT_MEDIA_METRICS = 'reach,views,likes,comments,shares,saved'

export async function getAccountInsights(
  igUserId,
  accessToken,
  { metric = DEFAULT_ACCOUNT_METRICS, period = 'day', fetchImpl } = {},
) {
  let json
  try {
    json = await graphRequest('GET', `/${igUserId}/insights`, {
      params: { metric, period },
      accessToken,
      fetchImpl,
    })
  } catch (e) {
    // Métrica pedida explicitamente pode ter sido descontinuada: cai no padrão.
    if (e instanceof MetaError && e.metaCode === 100 && metric !== DEFAULT_ACCOUNT_METRICS) {
      json = await graphRequest('GET', `/${igUserId}/insights`, {
        params: { metric: DEFAULT_ACCOUNT_METRICS, period },
        accessToken,
        fetchImpl,
      })
    } else {
      throw e
    }
  }
  return {
    data: (json.data ?? []).map((d) => ({
      name: d.name ?? null,
      period: d.period ?? null,
      values: d.values ?? [],
      totalValue: d.total_value ?? null,
    })),
  }
}

export async function getMediaInsights(
  mediaId,
  accessToken,
  { metric = DEFAULT_MEDIA_METRICS, fetchImpl } = {},
) {
  let json
  try {
    json = await graphRequest('GET', `/${mediaId}/insights`, {
      params: { metric },
      accessToken,
      fetchImpl,
    })
  } catch (e) {
    if (e instanceof MetaError && e.metaCode === 100 && metric !== DEFAULT_MEDIA_METRICS) {
      json = await graphRequest('GET', `/${mediaId}/insights`, {
        params: { metric: DEFAULT_MEDIA_METRICS },
        accessToken,
        fetchImpl,
      })
    } else {
      throw e
    }
  }
  return {
    data: (json.data ?? []).map((d) => ({
      name: d.name ?? null,
      period: d.period ?? null,
      values: d.values ?? [],
      totalValue: d.total_value ?? null,
    })),
  }
}

export async function subscribeWebhook(igUserId, accessToken, fields = 'comments,messages', { fetchImpl } = {}) {
  const json = await graphRequest('POST', `/${igUserId}/subscribed_apps`, {
    body: { subscribed_fields: fields },
    accessToken,
    fetchImpl,
  })
  return { success: json.success === true }
}

export async function getSubscribedApps(igUserId, accessToken, { fetchImpl } = {}) {
  const json = await graphRequest('GET', `/${igUserId}/subscribed_apps`, { accessToken, fetchImpl })
  return { data: json.data ?? [] }
}

// ── Webhook: assinatura, challenge e signed_request ──────────────────────────

export function verifyWebhookSignature(rawBody, signature, appSecret) {
  if (!appSecret || !signature) return false
  const expected = 'sha256=' + crypto.createHmac('sha256', appSecret).update(rawBody).digest('hex')
  const a = Buffer.from(String(signature))
  const b = Buffer.from(expected)
  return a.length === b.length && crypto.timingSafeEqual(a, b)
}

export function verifyWebhookChallenge(query, expectedToken) {
  const mode = String(query?.['hub.mode'] ?? '')
  const token = String(query?.['hub.verify_token'] ?? '')
  const challenge = String(query?.['hub.challenge'] ?? '')
  if (!expectedToken || mode !== 'subscribe') return null
  const a = crypto.createHash('sha256').update(token).digest()
  const b = crypto.createHash('sha256').update(expectedToken).digest()
  if (!crypto.timingSafeEqual(a, b)) return null
  return challenge
}

/** Valida o `signed_request` da Meta (desautorização / exclusão de dados). */
export function parseSignedRequest(signedRequest, appSecret) {
  if (!signedRequest || !appSecret) return null
  const [encodedSig, payload] = String(signedRequest).split('.')
  if (!encodedSig || !payload) return null
  const expected = crypto.createHmac('sha256', appSecret).update(payload).digest('base64url')
  const a = Buffer.from(encodedSig)
  const b = Buffer.from(expected)
  if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) return null
  try {
    return JSON.parse(Buffer.from(payload, 'base64url').toString('utf8'))
  } catch {
    return null
  }
}

/** Mensagem clara quando falta uma permissão. */
export function permissionMessage(permission) {
  const feature = PERMISSION_FEATURES[permission] ?? 'Este recurso'
  return (
    `A permissão "${permission}" não foi concedida. ${feature} depende dela. ` +
    'Em modo de desenvolvimento, a conta precisa ter papel de testadora no app Meta; ' +
    'para outras contas, a permissão exige acesso avançado e análise da Meta.'
  )
}
