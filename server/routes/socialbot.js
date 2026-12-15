import { Router } from 'express'
import rateLimit from 'express-rate-limit'
import { requireAdmin } from '../lib/auth.js'
import {
  authenticate,
  createSession,
  destroySession,
  ensureBootstrapUser,
  hasAnyUser,
  listUsers,
  provisionAdminAccess,
  resolveSession,
  setUserPassword,
} from '../lib/socialbot-store.js'
import { setVelixirEnv, velixirEnvConfigured } from '../lib/velixir-env.js'

/**
 * ── LOGIN PRÓPRIO DO MOVIEFLIX SOCIAL BOT PRO ───────────────────────────────
 *
 * Rotas PÚBLICAS (montadas em `/api/socialbot`):
 *
 *   POST /login   { username, password } → { token, expiresAt, user }
 *   GET  /me      (Bearer)               → { user }
 *   POST /logout  (Bearer)               → 204
 *
 * Rotas ADMIN (montadas em `/api/admin/socialbot`, atrás de `requireAdmin`):
 *
 *   GET  /users                          → lista usuários (sem hash)
 *   POST /reset-password { username, password } → define/troca a senha
 *
 * O login é independente do Instagram e do Supabase: o app Android entra com
 * usuário e senha próprios e só depois, se quiser, conecta o Instagram.
 *
 * NÃO existe senha padrão. A conta inicial vem de `SOCIALBOT_ADMIN_USER` +
 * `SOCIALBOT_ADMIN_PASSWORD_HASH`. Sem isso, o login responde 503.
 */

const router = Router()
const adminRouter = Router()

const loginLimiter = rateLimit({
  windowMs: 15 * 60 * 1000,
  max: 20,
  standardHeaders: true,
  legacyHeaders: false,
  message: { error: 'Muitas tentativas de login. Aguarde alguns minutos.' },
})

function bearer(req) {
  const h = req.headers.authorization ?? ''
  return h.startsWith('Bearer ') ? h.slice(7).trim() : null
}

/** Middleware: exige sessão válida do Social Bot. */
async function requireSocialBotSession(req, res, next) {
  try {
    const token = bearer(req)
    if (!token) return res.status(401).json({ error: 'Sessão ausente.' })
    const session = await resolveSession(token)
    if (!session) return res.status(401).json({ error: 'Sessão inválida ou expirada.' })
    req.socialbot = session
    req.socialbotToken = token
    next()
  } catch (e) {
    next(e)
  }
}

router.post('/login', loginLimiter, async (req, res, next) => {
  try {
    const { username, password } = req.body ?? {}
    if (!username || !password) {
      return res.status(400).json({ error: 'Informe usuário e senha.' })
    }

    // Provisiona a conta inicial a partir do ambiente, se ainda não existir.
    await ensureBootstrapUser()
    if (!(await hasAnyUser())) {
      return res.status(503).json({
        error:
          'Login do Social Bot ainda não provisionado. Defina SOCIALBOT_ADMIN_USER e ' +
          'SOCIALBOT_ADMIN_PASSWORD_HASH no servidor (gere o hash com scripts/socialbot-hash.mjs).',
      })
    }

    const user = await authenticate(username, password)
    if (!user) {
      return res.status(401).json({ error: 'Usuário ou senha inválidos.' })
    }

    const session = await createSession(user.username)
    res.set('Cache-Control', 'no-store')
    res.json({
      token: session.token,
      expiresAt: session.expiresAt,
      user: { username: user.username, role: user.role },
    })
  } catch (e) {
    next(e)
  }
})

router.get('/me', requireSocialBotSession, (req, res) => {
  res.set('Cache-Control', 'no-store')
  res.json({
    user: { username: req.socialbot.username, role: req.socialbot.role },
    expiresAt: req.socialbot.expiresAt,
  })
})

router.post('/logout', requireSocialBotSession, async (req, res, next) => {
  try {
    await destroySession(req.socialbotToken)
    res.status(204).end()
  } catch (e) {
    next(e)
  }
})

// ── ADMIN ────────────────────────────────────────────────────────────────────

adminRouter.use(requireAdmin)

adminRouter.get('/users', async (_req, res, next) => {
  try {
    res.json({ users: await listUsers() })
  } catch (e) {
    next(e)
  }
})

/**
 * GET /api/admin/socialbot/access — situação do acesso administrativo.
 *
 * Devolve só metadados (nunca o hash, nunca a senha): se já existe conta, qual
 * usuário, e se a persistência na Velixir está disponível.
 */
adminRouter.get('/access', async (_req, res, next) => {
  try {
    // O container é efêmero: depois de um redeploy o arquivo local some, mas as
    // variáveis de ambiente continuam. Sem este bootstrap, a página mostraria
    // "não configurado" mesmo com o acesso já provisionado.
    await ensureBootstrapUser()
    const users = await listUsers()
    const admin = users.find((u) => u.role === 'admin') ?? users[0] ?? null
    res.set('Cache-Control', 'no-store')
    res.json({
      configured: Boolean(admin),
      username: admin?.username ?? null,
      updatedAt: admin?.updatedAt ?? null,
      persistent: velixirEnvConfigured(),
    })
  } catch (e) {
    next(e)
  }
})

/**
 * POST /api/admin/socialbot/access — define usuário e senha do Social Bot PRO.
 *
 * Body: { username, password, confirmPassword }
 *
 * 1. valida a sessão de administrador (requireAdmin, acima);
 * 2. confere senha == confirmação e mínimo de 8 caracteres;
 * 3. gera o hash scrypt (mesmo formato de scripts/socialbot-hash.mjs);
 * 4. grava no store local (vale imediatamente neste processo);
 * 5. grava SOCIALBOT_ADMIN_USER e SOCIALBOT_ADMIN_PASSWORD_HASH na Velixir
 *    (fonte persistente, sobrevive a redeploy);
 * 6. confirma que a autenticação funciona com a senha informada.
 *
 * A senha em texto puro nunca é gravada, logada nem devolvida.
 */
adminRouter.post('/access', async (req, res, next) => {
  try {
    const { username, password, confirmPassword } = req.body ?? {}
    if (!username || !password) {
      return res.status(400).json({ error: 'Informe usuário e senha.' })
    }
    if (String(password).length < 8) {
      return res.status(400).json({ error: 'A senha precisa ter pelo menos 8 caracteres.' })
    }
    if (confirmPassword !== undefined && String(password) !== String(confirmPassword)) {
      return res.status(400).json({ error: 'As senhas não conferem.' })
    }

    const result = await provisionAdminAccess(username, password)

    // Persistência na Velixir (fonte da verdade entre deploys).
    let persistent = false
    let persistError = null
    let approvalUrl = null
    if (velixirEnvConfigured()) {
      const r1 = await setVelixirEnv('SOCIALBOT_ADMIN_USER', result.username, { isSecret: false })
      const r2 = await setVelixirEnv('SOCIALBOT_ADMIN_PASSWORD_HASH', result.passwordHash, { isSecret: true })
      persistent = r1.ok && r2.ok
      if (!persistent) {
        persistError = r1.error ?? r2.error ?? 'Falha ao gravar na Velixir.'
        approvalUrl = r1.approvalUrl ?? r2.approvalUrl ?? null
      }
    } else {
      persistError = 'Persistência na Velixir não configurada neste servidor.'
    }

    // Confirma que o login funciona com a senha recém-definida.
    const check = await authenticate(result.username, password)
    if (!check) {
      return res.status(500).json({ error: 'A senha foi gravada, mas a verificação de login falhou.' })
    }

    res.set('Cache-Control', 'no-store')
    res.json({
      ok: true,
      username: result.username,
      updatedAt: result.updatedAt,
      persistent,
      persistError,
      approvalUrl,
      loginReady: true,
    })
  } catch (e) {
    if (e instanceof Error && (e.message.includes('senha') || e.message.includes('Usuário') || e.message.includes('usuário'))) {
      return res.status(400).json({ error: e.message })
    }
    next(e)
  }
})

adminRouter.post('/reset-password', async (req, res, next) => {
  try {
    const { username, password } = req.body ?? {}
    if (!username || !password) {
      return res.status(400).json({ error: 'Informe username e password.' })
    }
    const result = await setUserPassword(username, password)
    res.json({ ok: true, user: result })
  } catch (e) {
    if (e instanceof Error && e.message.includes('senha')) {
      return res.status(400).json({ error: e.message })
    }
    next(e)
  }
})

export { router as socialbotRouter, adminRouter as socialbotAdminRouter }
