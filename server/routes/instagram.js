import { Router } from 'express'
import rateLimit from 'express-rate-limit'
import { requireAdmin } from '../lib/auth.js'
import {
  IgError,
  exchangeCode,
  instagramConfig,
  newOAuthState,
  publicConfig,
  refreshToken,
  saveAppId,
  verifySession,
} from '../lib/instagram.js'

/**
 * ── ROTAS DO INSTAGRAM ───────────────────────────────────────────────────────
 *
 * Duas famílias, com públicos diferentes:
 *
 * ── PÚBLICO (`/api/instagram/*`) ─────────────────────────────────────────────
 *
 *   GET  /api/instagram/config          → App ID + redirect URI + escopos
 *   POST /api/instagram/exchange        → code → sessão (troca no servidor)
 *   POST /api/instagram/session         → a sessão ainda vale?
 *   POST /api/instagram/refresh         → estende o token por ~60 dias
 *
 * Nenhuma delas aceita senha. `exchange` recebe um `code` de uso único que só
 * existe depois que a pessoa autorizou o app NA PÁGINA DO META.
 *
 * ── ADMIN (`/api/admin/instagram/*`) ─────────────────────────────────────────
 *
 *   GET  /api/admin/instagram/config    → configuração (sem o secret)
 *   PUT  /api/admin/instagram/config    → grava o App ID
 *   POST /api/admin/instagram/generate-state → gera um `state` de OAuth
 *
 * O App Secret NÃO tem rota de escrita: ele só entra por variável de ambiente
 * no servidor. Guardá-lo pelo painel significaria gravá-lo em disco e devolvê-lo
 * em algum momento — e a regra do pedido é clara: segredo só no servidor.
 */

const router = Router()

/**
 * Limite de tentativas nas rotas de OAuth.
 *
 * `exchange` é a única rota pública que fala com o Meta em nome do MovieFlix.
 * Sem limite, alguém poderia queimar a cota do app (ou testar códigos em
 * massa). 30 por 10 minutos por IP é folgado para uso humano e apertado para
 * abuso. `skipSuccessfulRequests` porque um login legítimo não deve contar.
 */
const oauthLimiter = rateLimit({
  windowMs: 10 * 60 * 1000,
  limit: 30,
  standardHeaders: 'draft-7',
  legacyHeaders: false,
  skipSuccessfulRequests: true,
  message: { error: 'Muitas tentativas de conexão. Aguarde alguns minutos e tente de novo.' },
})

/** GET /api/instagram/config — o que o app precisa para abrir o OAuth. */
router.get('/config', (_req, res) => {
  res.set('Cache-Control', 'no-store')
  res.json(publicConfig())
})

/**
 * POST /api/instagram/exchange — troca o `code` por uma sessão.
 *
 * Body: `{ code, redirectUri? }`
 *
 * `redirectUri` é opcional e existe só para o caso de um app antigo ter sido
 * compilado com outra URI. Se vier diferente da configurada, o Meta recusaria a
 * troca — então usamos a do corpo apenas quando a do servidor estiver vazia.
 */
router.post('/exchange', oauthLimiter, async (req, res) => {
  const code = typeof req.body?.code === 'string' ? req.body.code.trim() : ''
  if (!code) {
    return res.status(400).json({ error: 'Código de autorização ausente.' })
  }
  try {
    const session = await exchangeCode(code)
    /*
      O token vai no corpo porque o app precisa guardá-lo no Keystore para
      publicar. Não vai para log: as linhas abaixo nunca imprimem `accessToken`.
    */
    res.set('Cache-Control', 'no-store')
    res.json(session)
  } catch (e) {
    const status = e instanceof IgError ? e.status : 502
    const message = e instanceof Error ? e.message : 'Falha ao concluir a conexão.'
    console.warn(`[instagram] exchange falhou (${status}): ${message}`)
    res.status(status).json({ error: message })
  }
})

/**
 * POST /api/instagram/session — a sessão salva no aparelho ainda é válida?
 *
 * Body: `{ accessToken }`
 *
 * Devolve `{ valid, username, profilePictureUrl }`. Se o token foi revogado no
 * app do Instagram ou expirou, `valid: false` e o app limpa a sessão — em vez de
 * mostrar "conectado" e falhar na hora de publicar.
 */
router.post('/session', oauthLimiter, async (req, res) => {
  const accessToken = typeof req.body?.accessToken === 'string' ? req.body.accessToken.trim() : ''
  if (!accessToken) return res.status(400).json({ error: 'Sessão ausente.' })

  try {
    const info = await verifySession(accessToken)
    res.set('Cache-Control', 'no-store')
    res.json(info)
  } catch (e) {
    const status = e instanceof IgError ? e.status : 502
    const message = e instanceof Error ? e.message : 'Falha ao verificar a sessão.'
    /*
      401 é resposta normal aqui (token revogado), não erro de servidor — por
      isso o app consegue distinguir "expirou" de "servidor fora do ar".
    */
    res.status(status === 401 ? 401 : status).json({ valid: false, error: message })
  }
})

/** POST /api/instagram/refresh — renova o token longo. */
router.post('/refresh', oauthLimiter, async (req, res) => {
  const accessToken = typeof req.body?.accessToken === 'string' ? req.body.accessToken.trim() : ''
  if (!accessToken) return res.status(400).json({ error: 'Sessão ausente.' })

  try {
    const refreshed = await refreshToken(accessToken)
    res.set('Cache-Control', 'no-store')
    res.json(refreshed)
  } catch (e) {
    const status = e instanceof IgError ? e.status : 502
    const message = e instanceof Error ? e.message : 'Falha ao renovar a sessão.'
    res.status(status).json({ error: message })
  }
})

/**
 * ── ROTAS ADMINISTRATIVAS ─────────────────────────────────────────────────────
 *
 * Router próprio porque este é montado sob `/api/admin`, que já aplica
 * `requireAdmin` no `adminRouter` — mas aqui a rota é registrada antes, então o
 * guard é aplicado explicitamente. Nunca confiar na ordem de montagem.
 */

export const instagramAdminRouter = Router()

/** GET /api/admin/instagram/config — situação da configuração. */
instagramAdminRouter.get('/config', requireAdmin, (_req, res) => {
  const { appId, appSecret, redirectUri } = instagramConfig()
  res.set('Cache-Control', 'no-store')
  res.json({
    configured: Boolean(appId),
    appId: appId || null,
    /*
      Dizemos apenas SE o secret existe. O valor em si nunca sai do processo —
      nem mascarado, porque uma máscara com o tamanho certo ainda entrega
      informação sobre a credencial.
    */
    hasAppSecret: Boolean(appSecret),
    redirectUri,
    /*
      Onde o secret precisa ser configurado. Vai como dica operacional para o
      administrador; não é um segredo, é um nome de variável de ambiente.
    */
    secretEnvVar: 'META_APP_SECRET',
    appIdEnvVar: 'META_APP_ID',
  })
})

/**
 * PUT /api/admin/instagram/config — grava o App ID.
 *
 * Body: `{ appId, redirectUri? }`
 *
 * O App ID é validado no formato (só dígitos, 10–20) porque um valor com espaço
 * ou aspas quebraria a URL de autorização com um erro do Meta que não aponta
 * para a causa. `redirectUri` precisa usar um esquema próprio (não http/https),
 * que é o que um app Android registra.
 */
instagramAdminRouter.put('/config', requireAdmin, (req, res) => {
  const appId = String(req.body?.appId ?? '').trim()
  const redirectUri = String(req.body?.redirectUri ?? '').trim()

  if (!/^\d{10,20}$/.test(appId)) {
    return res.status(400).json({
      error:
        'App ID inválido. Ele é só de números (10 a 20 dígitos), encontrado em ' +
        'developers.facebook.com → seu app → Configurações → Básico.',
    })
  }
  if (redirectUri && !/^[a-z][a-z0-9+.-]*:\/\//i.test(redirectUri)) {
    return res.status(400).json({
      error: 'A URL de retorno precisa ser um esquema de app, como run.velixir.igpublisher://oauth.',
    })
  }
  if (redirectUri && /^https?:/i.test(redirectUri)) {
    return res.status(400).json({
      error:
        'A URL de retorno não pode ser http(s): o app Android captura o retorno por ' +
        'esquema próprio (run.velixir.igpublisher://oauth).',
    })
  }

  const saved = saveAppId(appId, redirectUri || undefined)
  res.set('Cache-Control', 'no-store')
  res.json({
    ok: true,
    appId: saved.appId,
    redirectUri: saved.redirectUri,
    updatedAt: saved.updatedAt,
  })
})

/**
 * POST /api/admin/instagram/generate-state — gera um `state` de OAuth.
 *
 * Existe para o app não precisar implementar geração criptográfica própria (e
 * para que o painel possa testar o fluxo). O app também pode gerar o seu.
 */
instagramAdminRouter.post('/generate-state', requireAdmin, (_req, res) => {
  res.set('Cache-Control', 'no-store')
  res.json({ state: newOAuthState() })
})

export { router as instagramRouter }
