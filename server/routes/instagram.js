import { Router } from 'express'
import rateLimit from 'express-rate-limit'
import { requireAdmin } from '../lib/auth.js'
import {
  IgError,
  authorizeUrl,
  callbackUri,
  deepLinkFor,
  claimTicket,
  exchangeCode,
  instagramConfig,
  issueTicket,
  newOAuthState,
  publicBaseUrl,
  publicConfig,
  readState,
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
 * ── PÁGINA DE RETORNO DO CALLBACK ─────────────────────────────────────────
 *
 * O navegador do aparelho fica nesta página por um instante. Ela faz duas coisas:
 *
 *   1. tenta abrir o app pelo esquema nativo com `ticket` + `state`;
 *   2. se o app não abrir (navegador que bloqueia deep link automático), mostra
 *      um botão para o usuário tocar.
 *
 * Nada de token aqui. O `ticket` é de uso único e vale dois minutos; mesmo que
 * alguém copie a URL, sem o `appState` (que só existe na memória do app) ele não
 * entrega sessão.
 *
 * `escapeHtml` porque a mensagem de erro pode conter texto vindo do Meta.
 */
function escapeHtml(value) {
  return String(value ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

function callbackPage({ ok, message, ticket, appState, client }) {
  const deepLink = ok
    ? `${deepLinkFor(client)}?ticket=${encodeURIComponent(ticket)}&state=${encodeURIComponent(appState)}`
    : ''

  const title = ok ? 'Conectado' : 'Não foi possível conectar'
  const body = ok
    ? client === 'socialbotpro'
      ? 'Autorização concluída. Voltando para o Social Bot PRO…'
      : 'Autorização concluída. Voltando para o Publicador de Reels…'
    : escapeHtml(message)

  return `<!DOCTYPE html>
<html lang="pt-BR">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex, nofollow">
<title>${title} — MovieFlix</title>
<style>
  :root { color-scheme: dark; }
  body {
    margin: 0; min-height: 100vh; display: grid; place-items: center;
    background: #0b0b0f; color: #f2f2f5;
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
    padding: 24px; box-sizing: border-box;
  }
  .card {
    max-width: 420px; width: 100%; background: #15151c; border-radius: 18px;
    padding: 32px 24px; text-align: center; border: 1px solid #26262f;
  }
  .dot {
    width: 56px; height: 56px; border-radius: 50%; margin: 0 auto 20px;
    display: grid; place-items: center; font-size: 28px;
    background: ${ok ? 'linear-gradient(135deg,#E1306C,#F58529)' : '#3a1d24'};
  }
  h1 { font-size: 20px; margin: 0 0 12px; font-weight: 600; }
  p { font-size: 15px; line-height: 1.55; color: #b9b9c6; margin: 0 0 24px; }
  a.btn {
    display: inline-block; padding: 14px 22px; border-radius: 12px;
    background: linear-gradient(135deg,#E1306C,#F58529); color: #fff;
    text-decoration: none; font-weight: 600; font-size: 15px;
  }
  .hint { font-size: 12px; color: #6f6f80; margin-top: 18px; }
</style>
</head>
<body>
  <div class="card">
    <div class="dot">${ok ? '✓' : '!'}</div>
    <h1>${title}</h1>
    <p>${body}</p>
    ${ok ? `<a class="btn" href="${deepLink}">Abrir o Publicador</a>
    <div class="hint">Se o app não abrir sozinho, toque no botão acima.</div>` : ''}
  </div>
  ${ok ? `<script>
    // Tentativa automática. Se o navegador bloquear, o botão acima resolve.
    setTimeout(function () { window.location.href = ${JSON.stringify(deepLink)}; }, 60);
  </script>` : ''}
</body>
</html>`
}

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
 * ── GET /api/instagram/authorize ──────────────────────────────────────────
 *
 * Ponto de entrada do login. O app abre esta URL no navegador do aparelho com o
 * `state` que ele mesmo gerou; o servidor assina esse `state` e redireciona para
 * o diálogo do Meta com o callback HTTPS.
 *
 * Por que o app não monta a URL do Meta sozinho: o `state` precisa ser assinado
 * com o App Secret, que não existe no aparelho. E o redirect URI precisa ser
 * exatamente o que está cadastrado no painel — centralizar aqui elimina a chance
 * de o APK e o servidor divergirem (foi essa divergência que produziu o erro 191).
 *
 * Query: `state` (obrigatório, gerado pelo app), `redirect` (opcional, só https).
 */
router.get('/authorize', oauthLimiter, (req, res) => {
  const appState = typeof req.query.state === 'string' ? req.query.state.trim() : ''
  if (!appState || appState.length < 16) {
    return res.status(400).json({
      error: 'Parâmetro state ausente ou curto demais. O app precisa gerar um state aleatório por tentativa.',
    })
  }
  /*
    `client` diz para qual aplicativo o callback deve devolver o ticket.
    Allowlist em `deepLinkFor` — um valor desconhecido cai no Publicador de
    Reels, nunca num esquema arbitrário.
  */
  const client = typeof req.query.client === 'string' ? req.query.client.trim() : 'igpublisher'
  try {
    const { redirectUri } = instagramConfig()
    res.set('Cache-Control', 'no-store')
    res.redirect(302, authorizeUrl(appState, redirectUri, client))
  } catch (e) {
    const status = e instanceof IgError ? e.status : 500
    const message = e instanceof Error ? e.message : 'Falha ao iniciar a autorização.'
    console.warn(`[instagram] authorize falhou (${status}): ${message}`)
    res.status(status).json({ error: message })
  }
})

/**
 * ── GET /api/instagram/callback ───────────────────────────────────────────
 *
 * É AQUI que a Meta devolve o usuário. Este endereço está cadastrado no painel
 * do app como URI de redirecionamento do OAuth válida.
 *
 * O que este handler FAZ (não é um 200 decorativo):
 *
 *   1. trata `error`/`error_description` (usuário cancelou, permissão negada);
 *   2. valida o `state` pelo HMAC — sem isso um callback forjado entregaria uma
 *      sessão de outra conta;
 *   3. troca o `code` por token no servidor (o App Secret nunca sai daqui);
 *   4. resolve a conta profissional do Instagram;
 *   5. guarda a sessão sob um ticket de uso único;
 *   6. devolve uma página que abre o app com `?ticket=…&state=…`.
 *
 * O token NUNCA aparece na URL, no HTML ou em log.
 */
router.get('/callback', oauthLimiter, async (req, res) => {
  res.set('Cache-Control', 'no-store')

  const fail = (message, status = 400) => {
    console.warn(`[instagram] callback recusado (${status}): ${message}`)
    res.status(status).type('html').send(callbackPage({ ok: false, message }))
  }

  // 1 — o usuário pode ter cancelado, ou o Meta pode ter recusado o escopo.
  const oauthError = req.query.error
  if (oauthError) {
    const description =
      typeof req.query.error_description === 'string' ? req.query.error_description : ''
    const friendly =
      oauthError === 'access_denied'
        ? 'A autorização foi cancelada. Nada foi conectado.'
        : `O Instagram recusou a autorização: ${description || oauthError}`
    return fail(friendly, 400)
  }

  const code = typeof req.query.code === 'string' ? req.query.code.trim() : ''
  const state = typeof req.query.state === 'string' ? req.query.state.trim() : ''
  if (!code) return fail('O Instagram não devolveu o código de autorização.', 400)
  if (!state) return fail('Resposta sem state: não é possível confirmar que veio desta tentativa.', 400)

  // 2 — valida a assinatura do state ANTES de gastar o código.
  let appState
  let client = 'igpublisher'
  try {
    const parsed = readState(state)
    appState = parsed.appState
    client = parsed.client
  } catch (e) {
    return fail(e instanceof Error ? e.message : 'State inválido.', 400)
  }

  // 3 e 4 — troca do código e resolução da conta, tudo no servidor.
  let session
  try {
    session = await exchangeCode(code)
  } catch (e) {
    const status = e instanceof IgError ? e.status : 502
    const message = e instanceof Error ? e.message : 'Falha ao concluir a conexão.'
    return fail(message, status)
  }

  // 5 — a sessão fica no servidor; o app recebe só a chave.
  const ticket = issueTicket(session, appState)

  // 6 — página de retorno. O deep link leva ticket + state, nunca o token.
  res.status(200).type('html').send(callbackPage({ ok: true, ticket, appState, client }))
})

/**
 * ── POST /api/instagram/claim ─────────────────────────────────────────────
 *
 * O app troca o ticket pela sessão. Body: `{ ticket, state }`.
 *
 * O `state` aqui é o `appState` que o app gerou — comparado com o que foi
 * assinado no início. Um ticket vazado sem o `appState` correspondente não
 * entrega sessão nenhuma, e o ticket é queimado na tentativa.
 */
router.post('/claim', oauthLimiter, (req, res) => {
  const ticket = typeof req.body?.ticket === 'string' ? req.body.ticket.trim() : ''
  const appState = typeof req.body?.state === 'string' ? req.body.state.trim() : ''
  if (!ticket) return res.status(400).json({ error: 'Ticket ausente.' })

  try {
    const session = claimTicket(ticket, appState)
    res.set('Cache-Control', 'no-store')
    res.json(session)
  } catch (e) {
    const status = e instanceof IgError ? e.status : 400
    const message = e instanceof Error ? e.message : 'Falha ao concluir a conexão.'
    console.warn(`[instagram] claim falhou (${status}): ${message}`)
    res.status(status).json({ error: message })
  }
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
 * para a causa.
 *
 * `redirectUri` NÃO é mais configurável. Ele é derivado de `PUBLIC_BASE_URL` +
 * `/api/instagram/callback`, e é exatamente esse valor que precisa estar
 * cadastrado no painel da Meta. Aceitar um valor livre aqui era o que permitia
 * alguém gravar `run.velixir.igpublisher://oauth` e quebrar o login com erro 191
 * — a Meta recusa esquema customizado no diálogo web. Se o corpo trouxer um
 * `redirectUri` diferente do efetivo, respondemos 400 explicando qual usar, em
 * vez de gravar algo que não funciona.
 */
instagramAdminRouter.put('/config', requireAdmin, (req, res) => {
  const appId = String(req.body?.appId ?? '').trim()
  const requestedRedirect = String(req.body?.redirectUri ?? '').trim()
  const effectiveRedirect = callbackUri()

  if (!/^\d{10,20}$/.test(appId)) {
    return res.status(400).json({
      error:
        'App ID inválido. Ele é só de números (10 a 20 dígitos), encontrado em ' +
        'developers.facebook.com → seu app → Configurações → Básico.',
    })
  }
  if (requestedRedirect && requestedRedirect !== effectiveRedirect) {
    return res.status(400).json({
      error:
        `A URL de retorno é fixa e derivada de PUBLIC_BASE_URL: ${effectiveRedirect}. ` +
        'Cadastre exatamente esse endereço em Login do Facebook → Configurações → ' +
        'URIs de redirecionamento do OAuth válidas, e o domínio em Configurações → ' +
        'Básico → Domínios do aplicativo.',
      redirectUri: effectiveRedirect,
    })
  }

  const saved = saveAppId(appId)
  res.set('Cache-Control', 'no-store')
  res.json({
    ok: true,
    appId: saved.appId,
    redirectUri: effectiveRedirect,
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