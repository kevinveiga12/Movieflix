import { Router } from 'express'
import rateLimit from 'express-rate-limit'
import crypto from 'node:crypto'
import { requireAdmin } from '../lib/auth.js'
import { resolveSession } from '../lib/socialbot-store.js'
import {
  addHistory,
  decryptToken,
  encryptToken,
  mutate,
  newId,
  nowIso,
  publicAccount,
  readData,
} from '../lib/socialbot-data.js'
import {
  MetaError,
  authorizeUrl,
  claimTicket,
  createMediaContainer,
  exchangeCode,
  fetchComments,
  fetchMedia,
  fetchPermissions,
  fetchProfile,
  getAccountInsights,
  getContainerStatus,
  getMediaInsights,
  getSubscribedApps,
  issueTicket,
  listConversations,
  listMessages,
  newOAuthState,
  parseSignedRequest,
  permissionMessage,
  publicMetaConfig,
  publishContainer,
  readState,
  refreshToken,
  replyToComment,
  revokePermissions,
  sendMessage,
  socialbotMetaConfig,
  subscribeWebhook,
  verifySession,
  verifyWebhookChallenge,
  verifyWebhookSignature,
  waitContainerReady,
} from '../lib/socialbot-meta.js'

/**
 * ── ROTAS OFICIAIS META / INSTAGRAM DO SOCIAL BOT PRO ────────────────────────
 *
 * Montadas em `/api/socialbot/instagram/*` (públicas: OAuth, webhook,
 * desautorização, exclusão de dados) e `/api/socialbot/meta/*` (autenticadas
 * pela sessão do login próprio do Social Bot PRO).
 *
 * NÃO usa o callback do MovieFlix (`/api/instagram/callback`). O callback é
 * exclusivo: `/api/socialbot/instagram/oauth/callback`.
 *
 * O App Secret e o Verify Token ficam somente no servidor (variáveis de
 * ambiente). Nenhuma resposta devolve token, segredo ou senha.
 */

const router = Router()
const adminRouter = Router()

const oauthLimiter = rateLimit({
  windowMs: 15 * 60 * 1000,
  max: 60,
  standardHeaders: true,
  legacyHeaders: false,
  message: { error: 'Muitas tentativas de conexão. Aguarde alguns minutos.' },
})

function bearer(req) {
  const h = req.headers.authorization ?? ''
  return h.startsWith('Bearer ') ? h.slice(7).trim() : null
}

async function requireSocialBotSession(req, res, next) {
  try {
    const token = bearer(req)
    if (!token) return res.status(401).json({ error: 'Sessão ausente.' })
    const session = await resolveSession(token)
    if (!session) return res.status(401).json({ error: 'Sessão inválida ou expirada.' })
    req.socialbot = session
    next()
  } catch (e) {
    next(e)
  }
}

function escapeHtml(value) {
  return String(value ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

function callbackPage({ ok, message, ticket, appState, returnUri, errorCode }) {
  const deepLink = ok
    ? `${returnUri}?ticket=${encodeURIComponent(ticket)}&state=${encodeURIComponent(appState)}`
    : `${returnUri}?error=${encodeURIComponent(errorCode || 'authorization_failed')}`
  const title = ok ? 'Conectado' : 'Não foi possível conectar'
  const body = ok
    ? 'Autorização concluída. Voltando para o Social Bot PRO…'
    : escapeHtml(message)
  return `<!DOCTYPE html>
<html lang="pt-BR">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex, nofollow">
<title>${title} — Social Bot PRO</title>
<style>
  :root { color-scheme: dark; }
  body { margin:0; min-height:100vh; display:grid; place-items:center; background:#0b0b0f; color:#f2f2f5;
    font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif; padding:24px; box-sizing:border-box; }
  .card { max-width:420px; width:100%; background:#15151c; border-radius:18px; padding:32px 24px;
    text-align:center; border:1px solid #26262f; }
  .dot { width:56px; height:56px; border-radius:50%; margin:0 auto 20px; display:grid; place-items:center;
    font-size:28px; background:${ok ? 'linear-gradient(135deg,#E1306C,#F58529)' : '#3a1d24'}; }
  h1 { font-size:20px; margin:0 0 12px; font-weight:600; }
  p { font-size:15px; line-height:1.55; color:#b9b9c6; margin:0 0 24px; }
  a.btn { display:inline-block; padding:14px 22px; border-radius:12px;
    background:linear-gradient(135deg,#E1306C,#F58529); color:#fff; text-decoration:none; font-weight:600; font-size:15px; }
  .hint { font-size:12px; color:#6f6f80; margin-top:18px; }
</style>
</head>
<body>
<div class="card">
  <div class="dot">${ok ? '✓' : '!'}</div>
  <h1>${title}</h1>
  <p>${body}</p>
  <a class="btn" href="${deepLink}">Abrir o Social Bot PRO</a>
  <div class="hint">Social Bot PRO · MovieFlix</div>
</div>
<script>setTimeout(function(){location.href=${JSON.stringify(deepLink)}},${ok ? 300 : 1200})</script>
</body>
</html>`
}

// ── PÚBLICAS: configuração e OAuth ───────────────────────────────────────────

/** GET /api/socialbot/instagram/config — o que o app precisa (sem segredos). */
router.get('/instagram/config', (_req, res) => {
  res.set('Cache-Control', 'no-store')
  res.json(publicMetaConfig())
})

/**
 * GET /api/socialbot/instagram/oauth/authorize?state=<appState>
 * Assina o state e redireciona ao diálogo oficial do Facebook Login for Business.
 */
router.get('/instagram/oauth/authorize', oauthLimiter, (req, res) => {
  const appState = typeof req.query.state === 'string' ? req.query.state.trim() : ''
  if (!appState || appState.length < 16) {
    return res.status(400).json({
      error: 'Parâmetro state ausente ou curto demais. O app precisa gerar um state aleatório por tentativa.',
    })
  }
  try {
    const url = authorizeUrl(appState, { client: 'socialbotpro' })
    res.set('Cache-Control', 'no-store')
    res.redirect(302, url)
  } catch (e) {
    const status = e instanceof MetaError ? e.httpStatus : 500
    const message = e instanceof Error ? e.message : 'Falha ao iniciar a autorização.'
    console.warn(`[socialbot-meta] authorize falhou (${status}): ${message}`)
    res.status(status).json({ error: message })
  }
})

/**
 * GET /api/socialbot/instagram/oauth/callback
 * Callback EXCLUSIVO do Social Bot PRO. Valida state (HMAC), troca o code no
 * servidor, guarda a sessão sob ticket de uso único e devolve o deep link
 * `run.velixir.socialbotpro://oauth?ticket=…&state=…`.
 */
router.get('/instagram/oauth/callback', oauthLimiter, async (req, res) => {
  res.set('Cache-Control', 'no-store')
  const cfg = socialbotMetaConfig()
  const fail = (message, status = 400, errorCode = 'authorization_failed') => {
    console.warn(`[socialbot-meta] callback recusado (${status}): ${message}`)
    res.status(status).type('html').send(
      callbackPage({ ok: false, message, returnUri: cfg.androidReturnUri, errorCode }),
    )
  }

  const oauthError = req.query.error
  if (oauthError) {
    const description = typeof req.query.error_description === 'string' ? req.query.error_description : ''
    const friendly =
      oauthError === 'access_denied'
        ? 'A autorização foi cancelada. Nada foi conectado.'
        : `O Instagram recusou a autorização: ${description || oauthError}`
    return fail(friendly, 400, String(oauthError))
  }

  const code = typeof req.query.code === 'string' ? req.query.code.trim() : ''
  const state = typeof req.query.state === 'string' ? req.query.state.trim() : ''
  if (!code) return fail('O Instagram não devolveu o código de autorização.', 400)
  if (!state) return fail('Resposta sem state: não é possível confirmar que veio desta tentativa.', 400)

  let parsed
  try {
    parsed = readState(state)
  } catch (e) {
    return fail(e instanceof Error ? e.message : 'State inválido.', 400)
  }

  let session
  try {
    session = await exchangeCode(code)
  } catch (e) {
    const status = e instanceof MetaError ? e.httpStatus : 502
    const message = e instanceof Error ? e.message : 'Falha ao concluir a conexão.'
    return fail(message, status)
  }

  const ticket = issueTicket(session, parsed.appState)
  res.status(200).type('html').send(
    callbackPage({ ok: true, ticket, appState: parsed.appState, returnUri: cfg.androidReturnUri }),
  )
})

/**
 * POST /api/socialbot/instagram/oauth/claim — body { ticket, state }
 * Troca o ticket de uso único pela sessão do Instagram.
 */
router.post('/instagram/oauth/claim', oauthLimiter, (req, res) => {
  const ticket = typeof req.body?.ticket === 'string' ? req.body.ticket.trim() : ''
  const appState = typeof req.body?.state === 'string' ? req.body.state.trim() : ''
  if (!ticket) return res.status(400).json({ error: 'Ticket ausente.' })
  try {
    const session = claimTicket(ticket, appState)
    res.set('Cache-Control', 'no-store')
    res.json(session)
  } catch (e) {
    const status = e instanceof MetaError ? e.httpStatus : 400
    const message = e instanceof Error ? e.message : 'Falha ao concluir a conexão.'
    console.warn(`[socialbot-meta] claim falhou (${status}): ${message}`)
    res.status(status).json({ error: message })
  }
})

/** POST /api/socialbot/instagram/oauth/exchange — body { code } (troca no servidor). */
router.post('/instagram/oauth/exchange', oauthLimiter, async (req, res) => {
  const code = typeof req.body?.code === 'string' ? req.body.code.trim() : ''
  if (!code) return res.status(400).json({ error: 'Código de autorização ausente.' })
  try {
    const session = await exchangeCode(code)
    res.set('Cache-Control', 'no-store')
    res.json(session)
  } catch (e) {
    const status = e instanceof MetaError ? e.httpStatus : 502
    const message = e instanceof Error ? e.message : 'Falha ao concluir a conexão.'
    console.warn(`[socialbot-meta] exchange falhou (${status}): ${message}`)
    res.status(status).json({ error: message })
  }
})

/** POST /api/socialbot/instagram/oauth/session — body { accessToken }. */
router.post('/instagram/oauth/session', oauthLimiter, async (req, res) => {
  const accessToken = typeof req.body?.accessToken === 'string' ? req.body.accessToken.trim() : ''
  if (!accessToken) return res.status(400).json({ error: 'Sessão ausente.' })
  try {
    const info = await verifySession(accessToken)
    res.set('Cache-Control', 'no-store')
    res.json(info)
  } catch (e) {
    const status = e instanceof MetaError ? e.httpStatus : 502
    const message = e instanceof Error ? e.message : 'Falha ao verificar a sessão.'
    res.status(status).json({ valid: false, error: message })
  }
})

/** POST /api/socialbot/instagram/oauth/refresh — body { accessToken }. */
router.post('/instagram/oauth/refresh', oauthLimiter, async (req, res) => {
  const accessToken = typeof req.body?.accessToken === 'string' ? req.body.accessToken.trim() : ''
  if (!accessToken) return res.status(400).json({ error: 'Sessão ausente.' })
  try {
    const refreshed = await refreshToken(accessToken)
    res.set('Cache-Control', 'no-store')
    res.json(refreshed)
  } catch (e) {
    const status = e instanceof MetaError ? e.httpStatus : 502
    res.status(status).json({ error: e instanceof Error ? e.message : 'Falha ao renovar.' })
  }
})

// ── PÚBLICAS: webhook, desautorização e exclusão de dados ────────────────────

/** GET /api/socialbot/instagram/webhook — verificação inicial da Meta. */
export function verifySocialbotWebhook(req, res) {
  const cfg = socialbotMetaConfig()
  if (!cfg.webhookVerifyToken) {
    return res.status(503).json({ error: 'Webhook não configurado (META_WEBHOOK_VERIFY_TOKEN ausente).' })
  }
  const challenge = verifyWebhookChallenge(req.query, cfg.webhookVerifyToken)
  if (challenge === null) {
    return res.status(403).json({ error: 'Token de verificação inválido.' })
  }
  res.set('Cache-Control', 'no-store')
  res.type('text/plain').status(200).send(challenge)
}

/**
 * POST /api/socialbot/instagram/webhook — eventos oficiais da Meta.
 * Valida X-Hub-Signature-256 com o App Secret, deduplica por eventId e
 * registra o evento. Comentários podem disparar automações (mesma lógica do
 * webhook existente); mensagens são registradas para a tela de mensagens.
 */
export async function handleSocialbotWebhook(req, res) {
  const cfg = socialbotMetaConfig()
  if (!cfg.appSecret) return res.status(503).json({ error: 'Webhook não configurado (META_APP_SECRET ausente).' })

  const signature = String(req.headers['x-hub-signature-256'] ?? '')
  const raw = req.rawBody ?? Buffer.from(JSON.stringify(req.body ?? {}))
  if (!verifyWebhookSignature(raw, signature, cfg.appSecret)) {
    return res.status(401).json({ error: 'Assinatura inválida.' })
  }

  if (req.body?.object !== 'instagram') {
    return res.json({ ok: true, processed: 0, ignored: 'object' })
  }

  const entries = Array.isArray(req.body?.entry) ? req.body.entry : []
  const data = await readData()
  const accounts = Object.values(data.accounts)
  if (accounts.length === 0) return res.json({ ok: true, processed: 0 })

  let processed = 0
  for (const entry of entries) {
    const acc = accounts.find((a) => String(a.igUserId) === String(entry?.id ?? ''))
    if (!acc) continue
    for (const change of entry?.changes ?? []) {
      const field = change?.field
      if (field !== 'comments' && field !== 'messages') continue
      const value = change?.value ?? {}
      const eventId = String(value.id ?? value.comment_id ?? value.message_id ?? '')
      if (!eventId) continue

      const reservation = await mutate((d) => {
        const prior = d.webhookEvents.find((e) => e.eventId === eventId)
        if (prior) return null
        d.webhookEvents.unshift({
          id: newId('wh'),
          eventId,
          field,
          mediaId: String(value.media?.id ?? ''),
          text: String(value.text ?? value.message?.text ?? ''),
          username: value.from?.username ?? null,
          receivedAt: nowIso(),
          status: 'RECEIVED',
        })
        if (d.webhookEvents.length > 500) d.webhookEvents.length = 500
        addHistory(d, {
          account: acc.username,
          operation: field === 'comments' ? 'webhook_comment' : 'webhook_message',
          result: 'SUCESSO',
          status: 'RECEIVED',
          externalId: eventId,
        })
        return true
      })
      if (reservation) processed++
    }
  }
  res.json({ ok: true, processed })
}

router.get('/instagram/webhook', verifySocialbotWebhook)
router.post('/instagram/webhook', handleSocialbotWebhook)

/** POST /api/socialbot/instagram/deauthorize — signed_request da Meta. */
router.post('/instagram/deauthorize', async (req, res) => {
  const cfg = socialbotMetaConfig()
  const signed = req.body?.signed_request ?? req.query?.signed_request
  const payload = parseSignedRequest(signed, cfg.appSecret)
  if (!payload) return res.status(400).json({ error: 'signed_request inválido.' })
  const userId = String(payload.user_id ?? '')
  await mutate((d) => {
    for (const [id, acc] of Object.entries(d.accounts)) {
      if (String(acc.igUserId) === userId || String(acc.userId ?? '') === userId) {
        delete d.accounts[id]
        addHistory(d, {
          account: acc.username,
          operation: 'instagram_deauthorize',
          result: 'SUCESSO',
          status: 'DEAUTHORIZED',
          externalId: userId,
        })
      }
    }
  })
  res.json({ ok: true })
})

/** POST /api/socialbot/instagram/data-deletion — signed_request da Meta. */
router.post('/instagram/data-deletion', async (req, res) => {
  const cfg = socialbotMetaConfig()
  const signed = req.body?.signed_request ?? req.query?.signed_request
  const payload = parseSignedRequest(signed, cfg.appSecret)
  if (!payload) return res.status(400).json({ error: 'signed_request inválido.' })
  const userId = String(payload.user_id ?? '')
  const confirmationCode = crypto.randomBytes(12).toString('hex')
  await mutate((d) => {
    for (const [id, acc] of Object.entries(d.accounts)) {
      if (String(acc.igUserId) === userId || String(acc.userId ?? '') === userId) {
        delete d.accounts[id]
      }
    }
    addHistory(d, {
      account: '',
      operation: 'instagram_data_deletion',
      result: 'SUCESSO',
      status: 'DELETED',
      externalId: userId,
      detail: `Código de confirmação: ${confirmationCode}`,
    })
  })
  res.json({
    url: `${cfg.baseUrl}/api/socialbot/instagram/data-deletion/status?code=${confirmationCode}`,
    confirmation_code: confirmationCode,
  })
})

router.get('/instagram/data-deletion/status', (req, res) => {
  res.json({ status: 'completed', confirmation_code: String(req.query.code ?? '') })
})

// ── ADMIN: configuração (sem segredos) ───────────────────────────────────────

adminRouter.use(requireAdmin)

adminRouter.get('/config', (_req, res) => {
  res.set('Cache-Control', 'no-store')
  res.json(publicMetaConfig())
})

// ── AUTENTICADAS: conta, permissões, mensagens, comentários, publicação, insights

router.use('/meta', requireSocialBotSession)

/**
 * Conta ativa do usuário autenticado. Contas antigas sem `owner` continuam
 * visíveis (compatibilidade); contas novas pertencem a quem conectou.
 */
async function activeAccount(data, owner = null) {
  const all = Object.values(data.accounts)
  const mine = owner
    ? all.filter((a) => !a.owner || a.owner === owner)
    : all
  const list = mine.sort((a, b) => String(b.connectedAt).localeCompare(String(a.connectedAt)))
  return list[0] ?? null
}

async function requireAccount(req, res) {
  const data = await readData()
  const acc = await activeAccount(data, req.socialbot?.username ?? null)
  if (!acc) {
    res.status(404).json({ error: 'Nenhuma conta do Instagram conectada.' })
    return null
  }
  const token = decryptToken(acc.tokenEnc)
  if (!token) {
    res.status(401).json({ error: 'Token da conta não pôde ser lido. Reconecte.' })
    return null
  }
  return { acc, token }
}

function hasPermission(acc, permission) {
  const list = Array.isArray(acc.permissions) ? acc.permissions : []
  return list.length === 0 || list.includes(permission)
}

function requirePermission(acc, permission, res) {
  if (hasPermission(acc, permission)) return true
  res.status(403).json({ error: permissionMessage(permission), missingPermission: permission })
  return false
}

function metaErrorResponse(e, res) {
  const status = e instanceof MetaError ? e.httpStatus : 502
  const message = e instanceof Error ? e.message : 'Falha na operação.'
  res.status(status).json({
    error: message,
    metaCode: e instanceof MetaError ? e.metaCode : null,
    kind: e instanceof MetaError ? e.kind : 'unknown',
  })
}

/** GET /api/socialbot/meta/account — conta conectada (sem token). */
router.get('/meta/account', async (req, res, next) => {
  try {
    const data = await readData()
    const acc = await activeAccount(data, req.socialbot?.username ?? null)
    res.set('Cache-Control', 'no-store')
    res.json({ account: publicAccount(acc) })
  } catch (e) {
    next(e)
  }
})

/** POST /api/socialbot/meta/account/connect — salva a sessão OAuth (token cifrado). */
router.post('/meta/account/connect', async (req, res, next) => {
  try {
    const { accessToken, igUserId, username, profilePictureUrl, expiresAtMs, permissions, authMode } = req.body ?? {}
    if (!accessToken || !igUserId) {
      return res.status(400).json({ error: 'Sessão do Instagram incompleta.' })
    }
    const saved = await mutate((data) => {
      const id = newId('acc')
      const acc = {
        id,
        igUserId: String(igUserId),
        username: String(username ?? ''),
        name: null,
        profilePictureUrl: profilePictureUrl ?? null,
        followersCount: null,
        followsCount: null,
        mediaCount: null,
        tokenEnc: encryptToken(accessToken),
        connectedAt: nowIso(),
        expiresAt: Number(expiresAtMs ?? 0),
        tokenStatus: 'valid',
        permissions: Array.isArray(permissions) ? permissions.map(String) : [],
        authMode: String(authMode ?? 'facebook_login_for_business'),
        owner: req.socialbot?.username ?? null,
        lastSyncAt: null,
        lastSyncError: null,
      }
      data.accounts[id] = acc
      addHistory(data, {
        account: acc.username,
        operation: 'instagram_connect',
        result: 'SUCESSO',
        status: 'CONNECTED',
        externalId: acc.igUserId,
      })
      return acc
    })
    res.set('Cache-Control', 'no-store')
    res.json({ account: publicAccount(saved) })
  } catch (e) {
    next(e)
  }
})

/** POST /api/socialbot/meta/account/disconnect — revoga e remove a conta. */
router.post('/meta/account/disconnect', async (req, res, next) => {
  try {
    const data = await readData()
    const acc = await activeAccount(data, req.socialbot?.username ?? null)
    let revoked = false
    if (acc) {
      const token = decryptToken(acc.tokenEnc)
      if (token) {
        const r = await revokePermissions(token)
        revoked = r.revoked
      }
    }
    await mutate((d) => {
      const a = acc ? d.accounts[acc.id] : null
      if (a) {
        addHistory(d, {
          account: a.username,
          operation: 'instagram_disconnect',
          result: 'SUCESSO',
          status: 'DISCONNECTED',
        })
      }
      if (acc) delete d.accounts[acc.id]
    })
    res.json({ ok: true, revoked })
  } catch (e) {
    next(e)
  }
})

/** POST /api/socialbot/meta/account/sync — perfil real + contagens. */
router.post('/meta/account/sync', async (_req, res, next) => {
  try {
    const ctx = await requireAccount(req, res)
    if (!ctx) return
    const { acc, token } = ctx
    try {
      const profile = await fetchProfile(acc.igUserId, token)
      const updated = await mutate((d) => {
        const a = d.accounts[acc.id]
        if (!a) return null
        a.username = profile.username || a.username
        a.name = profile.name
        a.profilePictureUrl = profile.profilePictureUrl
        a.followersCount = profile.followersCount
        a.followsCount = profile.followsCount
        a.mediaCount = profile.mediaCount
        a.lastSyncAt = nowIso()
        a.lastSyncError = null
        a.tokenStatus = 'valid'
        addHistory(d, {
          account: a.username,
          operation: 'instagram_sync',
          result: 'SUCESSO',
          status: 'SYNCED',
          externalId: a.igUserId,
        })
        return a
      })
      res.set('Cache-Control', 'no-store')
      res.json({ account: publicAccount(updated) })
    } catch (e) {
      const expired = e instanceof MetaError && (e.metaCode === 190 || e.httpStatus === 401)
      await mutate((d) => {
        const a = d.accounts[acc.id]
        if (a) {
          a.lastSyncError = e.message
          if (expired) a.tokenStatus = 'expired'
        }
        addHistory(d, {
          account: acc.username,
          operation: 'instagram_sync',
          result: 'ERRO',
          status: expired ? 'TOKEN_EXPIRED' : 'FAILED',
          error: e.message,
        })
      })
      res.status(expired ? 401 : 502).json({ error: e.message, tokenExpired: expired })
    }
  } catch (e) {
    next(e)
  }
})

/** GET /api/socialbot/meta/account/permissions — permissões concedidas/ausentes. */
router.get('/meta/account/permissions', async (_req, res, next) => {
  try {
    const ctx = await requireAccount(req, res)
    if (!ctx) return
    const { acc, token } = ctx
    try {
      const perms = await fetchPermissions(token)
      const updated = await mutate((d) => {
        const a = d.accounts[acc.id]
        if (a) a.permissions = perms.granted
        return a
      })
      res.set('Cache-Control', 'no-store')
      res.json({
        account: publicAccount(updated),
        granted: perms.granted,
        declined: perms.declined,
        all: perms.all,
      })
    } catch (e) {
      metaErrorResponse(e, res)
    }
  } catch (e) {
    next(e)
  }
})

/** POST /api/socialbot/meta/account/refresh-token */
router.post('/meta/account/refresh-token', async (_req, res, next) => {
  try {
    const ctx = await requireAccount(req, res)
    if (!ctx) return
    const { acc, token } = ctx
    try {
      const refreshed = await refreshToken(token)
      const updated = await mutate((d) => {
        const a = d.accounts[acc.id]
        if (!a) return null
        a.tokenEnc = encryptToken(refreshed.accessToken)
        a.expiresAt = refreshed.expiresAtMs || a.expiresAt
        a.tokenStatus = 'valid'
        addHistory(d, {
          account: a.username,
          operation: 'instagram_refresh_token',
          result: 'SUCESSO',
          status: 'REFRESHED',
        })
        return a
      })
      res.json({ account: publicAccount(updated) })
    } catch (e) {
      metaErrorResponse(e, res)
    }
  } catch (e) {
    next(e)
  }
})

/** GET /api/socialbot/meta/account/posts?limit=&after= */
router.get('/meta/account/posts', async (req, res, next) => {
  try {
    const ctx = await requireAccount(req, res)
    if (!ctx) return
    const { acc, token } = ctx
    if (!requirePermission(acc, 'instagram_basic', res)) return
    const limit = Math.min(Math.max(Number(req.query.limit) || 12, 1), 50)
    const after = typeof req.query.after === 'string' && req.query.after ? req.query.after : null
    try {
      const result = await fetchMedia(acc.igUserId, token, { limit, after })
      res.set('Cache-Control', 'no-store')
      res.json(result)
    } catch (e) {
      metaErrorResponse(e, res)
    }
  } catch (e) {
    next(e)
  }
})

// ── Comentários ──────────────────────────────────────────────────────────────

router.get('/meta/comments', async (req, res, next) => {
  try {
    const ctx = await requireAccount(req, res)
    if (!ctx) return
    const { acc, token } = ctx
    if (!requirePermission(acc, 'instagram_manage_comments', res)) return
    const mediaId = String(req.query.mediaId ?? '').trim()
    if (!mediaId) return res.status(400).json({ error: 'Informe mediaId.' })
    const limit = Math.min(Math.max(Number(req.query.limit) || 25, 1), 50)
    const after = typeof req.query.after === 'string' && req.query.after ? req.query.after : null
    try {
      const result = await fetchComments(mediaId, token, { limit, after })
      res.set('Cache-Control', 'no-store')
      res.json(result)
    } catch (e) {
      metaErrorResponse(e, res)
    }
  } catch (e) {
    next(e)
  }
})

router.post('/meta/comments/:commentId/reply', async (req, res, next) => {
  try {
    const ctx = await requireAccount(req, res)
    if (!ctx) return
    const { acc, token } = ctx
    if (!requirePermission(acc, 'instagram_manage_comments', res)) return
    const message = String(req.body?.message ?? '').trim()
    if (!message) return res.status(400).json({ error: 'Informe a mensagem da resposta.' })
    try {
      const r = await replyToComment(req.params.commentId, token, message)
      await mutate((d) => {
        addHistory(d, {
          account: acc.username,
          operation: 'comment_reply',
          result: 'SUCESSO',
          status: 'REPLIED',
          externalId: r.replyId,
          detail: `Comentário ${req.params.commentId}`,
        })
      })
      res.json({ ok: true, replyId: r.replyId })
    } catch (e) {
      metaErrorResponse(e, res)
    }
  } catch (e) {
    next(e)
  }
})

// ── Mensagens ────────────────────────────────────────────────────────────────

router.get('/meta/messages/conversations', async (req, res, next) => {
  try {
    const ctx = await requireAccount(req, res)
    if (!ctx) return
    const { acc, token } = ctx
    if (!requirePermission(acc, 'instagram_manage_messages', res)) return
    const limit = Math.min(Math.max(Number(req.query.limit) || 20, 1), 50)
    const after = typeof req.query.after === 'string' && req.query.after ? req.query.after : null
    try {
      const result = await listConversations(acc.igUserId, token, { limit, after })
      res.set('Cache-Control', 'no-store')
      res.json(result)
    } catch (e) {
      metaErrorResponse(e, res)
    }
  } catch (e) {
    next(e)
  }
})

router.get('/meta/messages/conversations/:conversationId', async (req, res, next) => {
  try {
    const ctx = await requireAccount(req, res)
    if (!ctx) return
    const { acc, token } = ctx
    if (!requirePermission(acc, 'instagram_manage_messages', res)) return
    const limit = Math.min(Math.max(Number(req.query.limit) || 25, 1), 50)
    const after = typeof req.query.after === 'string' && req.query.after ? req.query.after : null
    try {
      const result = await listMessages(req.params.conversationId, token, { limit, after })
      res.set('Cache-Control', 'no-store')
      res.json(result)
    } catch (e) {
      metaErrorResponse(e, res)
    }
  } catch (e) {
    next(e)
  }
})

router.post('/meta/messages/send', async (req, res, next) => {
  try {
    const ctx = await requireAccount(req, res)
    if (!ctx) return
    const { acc, token } = ctx
    if (!requirePermission(acc, 'instagram_manage_messages', res)) return
    const recipientId = String(req.body?.recipientId ?? '').trim()
    const text = String(req.body?.text ?? '').trim()
    if (!recipientId || !text) return res.status(400).json({ error: 'Informe recipientId e text.' })
    try {
      const r = await sendMessage(acc.igUserId, token, { recipientId, text })
      await mutate((d) => {
        addHistory(d, {
          account: acc.username,
          operation: 'message_send',
          result: 'SUCESSO',
          status: 'SENT',
          externalId: r.messageId,
          detail: `Destinatário ${recipientId}`,
        })
      })
      res.json({ ok: true, messageId: r.messageId })
    } catch (e) {
      metaErrorResponse(e, res)
    }
  } catch (e) {
    next(e)
  }
})

// ── Publicação ───────────────────────────────────────────────────────────────

router.post('/meta/publish/container', async (req, res, next) => {
  try {
    const ctx = await requireAccount(req, res)
    if (!ctx) return
    const { acc, token } = ctx
    if (!requirePermission(acc, 'instagram_content_publish', res)) return
    const { mediaUrl, mediaType, caption, isVideo } = req.body ?? {}
    if (!mediaUrl) return res.status(400).json({ error: 'Informe mediaUrl.' })
    try {
      const r = await createMediaContainer(acc.igUserId, token, {
        mediaUrl: String(mediaUrl),
        mediaType: ['REELS', 'STORIES', 'IMAGE'].includes(mediaType) ? mediaType : 'IMAGE',
        caption: caption ? String(caption) : '',
        isVideo: Boolean(isVideo),
      })
      res.json({ ok: true, containerId: r.containerId })
    } catch (e) {
      metaErrorResponse(e, res)
    }
  } catch (e) {
    next(e)
  }
})

router.get('/meta/publish/container/:containerId', async (req, res, next) => {
  try {
    const ctx = await requireAccount(req, res)
    if (!ctx) return
    const { acc, token } = ctx
    if (!requirePermission(acc, 'instagram_content_publish', res)) return
    try {
      const r = await getContainerStatus(req.params.containerId, token)
      res.json(r)
    } catch (e) {
      metaErrorResponse(e, res)
    }
  } catch (e) {
    next(e)
  }
})

router.post('/meta/publish/container/:containerId/publish', async (req, res, next) => {
  try {
    const ctx = await requireAccount(req, res)
    if (!ctx) return
    const { acc, token } = ctx
    if (!requirePermission(acc, 'instagram_content_publish', res)) return
    try {
      const ready = await waitContainerReady(req.params.containerId, token, { attempts: 1, intervalMs: 0 })
      if (!ready.ready) {
        return res.status(202).json({ ok: false, retryable: true, status: ready.status })
      }
      const r = await publishContainer(acc.igUserId, token, req.params.containerId)
      await mutate((d) => {
        addHistory(d, {
          account: acc.username,
          operation: 'publish_media',
          result: 'SUCESSO',
          status: 'PUBLISHED',
          externalId: r.mediaId,
        })
      })
      res.json({ ok: true, mediaId: r.mediaId })
    } catch (e) {
      metaErrorResponse(e, res)
    }
  } catch (e) {
    next(e)
  }
})

// ── Insights ─────────────────────────────────────────────────────────────────

router.get('/meta/insights/account', async (req, res, next) => {
  try {
    const ctx = await requireAccount(req, res)
    if (!ctx) return
    const { acc, token } = ctx
    if (!requirePermission(acc, 'instagram_manage_insights', res)) return
    const metric = typeof req.query.metric === 'string' && req.query.metric ? req.query.metric : undefined
    const period = typeof req.query.period === 'string' && req.query.period ? req.query.period : 'day'
    try {
      const r = await getAccountInsights(acc.igUserId, token, { metric, period })
      res.set('Cache-Control', 'no-store')
      res.json(r)
    } catch (e) {
      metaErrorResponse(e, res)
    }
  } catch (e) {
    next(e)
  }
})

router.get('/meta/insights/media/:mediaId', async (req, res, next) => {
  try {
    const ctx = await requireAccount(req, res)
    if (!ctx) return
    const { acc, token } = ctx
    if (!requirePermission(acc, 'instagram_manage_insights', res)) return
    const metric = typeof req.query.metric === 'string' && req.query.metric ? req.query.metric : undefined
    try {
      const r = await getMediaInsights(req.params.mediaId, token, { metric })
      res.set('Cache-Control', 'no-store')
      res.json(r)
    } catch (e) {
      metaErrorResponse(e, res)
    }
  } catch (e) {
    next(e)
  }
})

// ── Webhook: inscrição e diagnóstico ─────────────────────────────────────────

router.post('/meta/webhook/subscribe', async (_req, res, next) => {
  try {
    const ctx = await requireAccount(req, res)
    if (!ctx) return
    const { acc, token } = ctx
    if (!requirePermission(acc, 'instagram_manage_comments', res)) return
    try {
      const r = await subscribeWebhook(acc.igUserId, token)
      await mutate((d) => {
        const a = d.accounts[acc.id]
        if (a) {
          a.webhookSubscribed = r.success
          a.webhookSubscribedAt = r.success ? nowIso() : null
        }
        addHistory(d, {
          account: acc.username,
          operation: 'webhook_subscribe',
          result: r.success ? 'SUCESSO' : 'ERRO',
          status: r.success ? 'SUBSCRIBED' : 'FAILED',
        })
      })
      res.json({ ok: r.success, webhookSubscribed: r.success })
    } catch (e) {
      metaErrorResponse(e, res)
    }
  } catch (e) {
    next(e)
  }
})

router.get('/meta/webhook/subscriptions', async (_req, res, next) => {
  try {
    const ctx = await requireAccount(req, res)
    if (!ctx) return
    const { acc, token } = ctx
    try {
      const r = await getSubscribedApps(acc.igUserId, token)
      res.json(r)
    } catch (e) {
      metaErrorResponse(e, res)
    }
  } catch (e) {
    next(e)
  }
})

/** GET /api/socialbot/meta/diagnostics — estado honesto da integração. */
router.get('/meta/diagnostics', async (req, res, next) => {
  try {
    const cfg = publicMetaConfig()
    const data = await readData()
    const acc = await activeAccount(data, req.socialbot?.username ?? null)
    res.set('Cache-Control', 'no-store')
    res.json({
      config: cfg,
      account: publicAccount(acc),
      mode: cfg.mode,
      developmentRestrictions: cfg.mode !== 'live',
      notes: [
        'Em modo Desenvolvimento, apenas contas com papel de testadora no app Meta conseguem autorizar.',
        'Permissões de Instagram exigem acesso avançado e análise da Meta para contas que não são testadoras.',
        'Webhooks só ficam operacionais depois de cadastrar a URL e o Verify Token no painel Meta.',
      ],
    })
  } catch (e) {
    next(e)
  }
})

export { router as socialbotMetaRouter, adminRouter as socialbotMetaAdminRouter }
