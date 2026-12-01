import { Router } from 'express'
import { requireAdmin, supabaseAdmin } from '../lib/auth.js'
import {
  setFreeTrialDays,
  freeTrialConfigState,
  MIN_FREE_TRIAL_DAYS,
  MAX_FREE_TRIAL_DAYS,
} from '../lib/free-trial-config.js'
import { subscriptionSummary, applyPlanChange } from '../lib/plan-change.js'
import { PLAN_MAX_HEIGHT, PLAN_QUALITY_LABEL } from '../lib/video-quality.js'

/**
 * PAINEL ADMINISTRATIVO — período gratuito e troca de plano do cliente.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * POR QUE ESTE ARQUIVO EXISTE SEPARADO DE `routes/admin.js`
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * `admin.js` já tem ~970 linhas e cuida de catálogo, títulos ocultos, planos e
 * usuários. As duas funcionalidades novas são um bloco coeso e independente —
 * ficam aqui para não engordar ainda mais o arquivo existente nem arriscar o
 * que já funciona. O router é montado no MESMO prefixo `/api/admin`, com o
 * MESMO `requireAdmin`, então para o frontend é como se sempre tivesse existido.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * ONDE OS DADOS SÃO GRAVADOS
 * ══════════════════════════════════════════════════════════════════════════════
 *
 *   • Plano do cliente  → `auth.users.app_metadata` (plan_code, plan_expires_at).
 *     É o MESMO campo que o gate de reprodução (`entitlement.js`) e o Pix já
 *     usam. Não criamos um segundo sistema de permissão.
 *   • Período gratuito  → `server/data/admin-config.json` (free_trial_days).
 *   • Histórico         → `auth.users.app_metadata.plan_history` (máx. 50).
 *
 * A REGRA de cálculo (30 dias completos vs manter restantes) NÃO está aqui: ela
 * vive em `lib/plan-change.js`, pura e testada por `scripts/test-plan-change.mjs`.
 * Este arquivo só faz o I/O.
 *
 * Nada aqui registra pagamento: a troca de plano é uma concessão MANUAL de um
 * administrador autenticado, e o pedido proíbe marcar pagamento que não houve.
 */

const router = Router()
router.use(requireAdmin)

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i

const PLAN_NAMES = { basico: 'Básico', standard: 'Médio', premium: 'Premium' }

function validUserId(req, res) {
  if (!UUID_RE.test(String(req.params.id ?? ''))) {
    res.status(400).json({ error: 'ID de usuário inválido.' })
    return null
  }
  return req.params.id
}

/* ──────────────────────────────────────────────────────────────────────────
 * PERÍODO GRATUITO — consultar e alterar
 * ────────────────────────────────────────────────────────────────────────── */

/** GET /api/admin/free-trial — configuração vigente */
router.get('/free-trial', async (_req, res, next) => {
  try {
    res.json({ ok: true, ...freeTrialConfigState() })
  } catch (e) {
    next(e)
  }
})

/**
 * PUT /api/admin/free-trial
 * body: { days: number }
 *
 * Grava no arquivo E no cache — vale imediatamente, sem reiniciar o servidor.
 * A validação é feita no backend (não só na tela): um valor fora da faixa é
 * recusado com 400.
 */
router.put('/free-trial', async (req, res, next) => {
  try {
    const result = await setFreeTrialDays(req.body?.days)
    if (!result.ok) {
      return res.status(400).json({
        error: result.error,
        min: MIN_FREE_TRIAL_DAYS,
        max: MAX_FREE_TRIAL_DAYS,
      })
    }
    res.json({
      ok: true,
      ...freeTrialConfigState(),
      message: `Período gratuito agora é de ${result.days} dia${result.days === 1 ? '' : 's'}.`,
    })
  } catch (e) {
    next(e)
  }
})

/* ──────────────────────────────────────────────────────────────────────────
 * CLIENTE — resumo da assinatura
 * ────────────────────────────────────────────────────────────────────────── */

/**
 * GET /api/admin/users/:id/subscription
 *
 * Devolve nome, e-mail, plano atual, datas, total de dias, dias usados e dias
 * restantes — exatamente o que o pedido exige mostrar ao abrir o cliente.
 */
router.get('/users/:id/subscription', async (req, res, next) => {
  try {
    const admin = supabaseAdmin
    if (!admin) return res.status(503).json({ error: 'Servidor sem Service Role.' })
    if (!validUserId(req, res)) return

    const { data, error } = await admin.auth.admin.getUserById(req.params.id)
    if (error || !data?.user) return res.status(404).json({ error: 'Usuário não encontrado.' })

    const user = data.user
    const meta = user.app_metadata ?? {}

    // Nome: tenta `profiles` (a coluna varia entre projetos), sem derrubar a
    // resposta se a tabela não existir.
    let name = null
    try {
      const { data: prof } = await admin.from('profiles').select('*').eq('id', user.id).maybeSingle()
      name = prof?.name ?? prof?.full_name ?? null
    } catch {
      name = null
    }

    res.json({
      ok: true,
      user: {
        id: user.id,
        email: user.email ?? null,
        name,
        created_at: user.created_at ?? null,
        disabled: meta.access_disabled === true,
      },
      subscription: subscriptionSummary(user),
      history: Array.isArray(meta.plan_history) ? meta.plan_history.slice(-20).reverse() : [],
      plans: ['basico', 'standard', 'premium'].map((code) => ({
        code,
        name: PLAN_NAMES[code],
        quality_label: PLAN_QUALITY_LABEL[code],
        max_height: PLAN_MAX_HEIGHT[code],
      })),
    })
  } catch (e) {
    next(e)
  }
})

/* ──────────────────────────────────────────────────────────────────────────
 * CLIENTE — troca de plano
 * ────────────────────────────────────────────────────────────────────────── */

/**
 * POST /api/admin/users/:id/change-plan
 * body: {
 *   plan_code: 'basico'|'standard'|'premium',
 *   mode: 'full' | 'keep_remaining',
 *   confirm: true,
 * }
 *
 * OPÇÃO 1 — `full`: troca o plano e concede um período COMPLETO de 30 dias a
 *   partir de agora.
 *
 * OPÇÃO 2 — `keep_remaining`: troca o plano e PRESERVA exatamente os dias
 *   restantes. A data de vencimento NÃO muda. Recusada (409) quando a
 *   assinatura está vencida ou sem período restante válido.
 *
 * Em ambos os casos o plano é gravado em `app_metadata` (mesma fonte do gate),
 * o histórico é registrado e NENHUM pagamento é criado.
 */
router.post('/users/:id/change-plan', async (req, res, next) => {
  try {
    const admin = supabaseAdmin
    if (!admin) return res.status(503).json({ error: 'Servidor sem Service Role.' })
    if (!validUserId(req, res)) return

    if (req.body?.confirm !== true) {
      return res.status(400).json({ error: 'Confirmação obrigatória antes de alterar o plano.' })
    }

    const result = await applyPlanChange({
      admin,
      userId: req.params.id,
      planCode: req.body?.plan_code,
      mode: String(req.body?.mode ?? '').toLowerCase(),
      adminEmail: req.user?.email ?? null,
      adminId: req.user?.id ?? null,
    })

    if (!result.ok) {
      if (result.reason === 'not_found') {
        return res.status(404).json({ error: 'Usuário não encontrado.' })
      }
      if (result.reason === 'bad_plan') {
        return res.status(400).json({ error: 'Plano inválido. Use basico, standard ou premium.' })
      }
      if (result.reason === 'bad_mode') {
        return res
          .status(400)
          .json({ error: 'Tipo de alteração inválido. Use "full" ou "keep_remaining".' })
      }
      if (result.reason === 'no_remaining_days') {
        return res.status(409).json({
          error:
            'Esta assinatura está vencida ou não tem período restante válido. Use a opção de conceder 30 dias completos.',
          reason: 'no_remaining_days',
          subscription: result.before,
        })
      }
      return res.status(500).json({ error: result.error ?? 'Não foi possível alterar o plano.' })
    }

    const planName = PLAN_NAMES[result.after.plan_code] ?? result.after.plan_code
    res.json({
      ok: true,
      user: result.user,
      before: result.before,
      after: result.after,
      change: result.change,
      message:
        result.change.mode === 'full'
          ? `Plano alterado para ${planName} com 30 dias completos.`
          : `Plano alterado para ${planName} mantendo ${result.before.remaining_days} dia(s) restante(s).`,
    })
  } catch (e) {
    next(e)
  }
})

export { router as adminExtrasRouter }
