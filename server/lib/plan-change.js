import { PLAN_MAX_HEIGHT, PLAN_QUALITY_LABEL, normalizePlanCode } from './video-quality.js'
import { getFreeTrialDays } from './free-trial-config.js'

/**
 * TROCA DE PLANO — a REGRA, separada do transporte HTTP.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * POR QUE ESTE MÓDULO EXISTE
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * A regra de "trocar plano concedendo 30 dias" vs "trocar plano mantendo os dias
 * restantes" é a parte que pode errar de forma cara: um cálculo de data errado
 * dá ou tira dias de um cliente pagante. Por isso ela vive aqui, PURA e
 * testável (`scripts/test-plan-change.mjs`), e a rota (`routes/admin-extras.js`)
 * só faz o I/O: lê o usuário, chama `computePlanChange`, grava.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * AS DUAS OPÇÕES
 * ══════════════════════════════════════════════════════════════════════════════
 *
 *   'full'           → novo vencimento = agora + 30 dias. Reinicia o período.
 *   'keep_remaining' → novo vencimento = o MESMO de antes. Preserva os dias.
 *                      Recusado quando não há período restante válido.
 *
 * Em nenhuma das duas o plano anterior é apagado: o histórico guarda de/para.
 */

const DAY_MS = 24 * 60 * 60 * 1000

const PLAN_NAMES = { basico: 'Básico', standard: 'Médio', premium: 'Premium' }

/** Diferença em dias inteiros, arredondada para cima. Nunca negativa. */
export function daysBetween(fromMs, toMs) {
  if (!Number.isFinite(fromMs) || !Number.isFinite(toMs)) return 0
  return Math.max(0, Math.ceil((toMs - fromMs) / DAY_MS))
}

/**
 * Resumo da assinatura de um usuário.
 *
 * Devolve plano, início, vencimento, total de dias, dias usados e restantes.
 * Sem plano vigente, mostra o período gratuito (se houver) como referência.
 */
export function subscriptionSummary(user, now = Date.now()) {
  const meta = user?.app_metadata ?? {}

  const planCode = normalizePlanCode(meta.plan_code)
  const expiresMs = meta.plan_expires_at ? new Date(meta.plan_expires_at).getTime() : 0
  const startedMs = meta.plan_started_at ? new Date(meta.plan_started_at).getTime() : 0

  if (planCode && Number.isFinite(expiresMs) && expiresMs > now) {
    /**
     * Início: o campo explícito quando existe; senão, derivado do vencimento
     * menos a duração do período. Nunca inventamos "hoje" — isso faria "dias
     * usados" parecer zero para todo mundo.
     */
    const totalDays = startedMs
      ? daysBetween(startedMs, expiresMs)
      : Number(meta.plan_period_days) || 30
    const start = startedMs || expiresMs - totalDays * DAY_MS
    const used = daysBetween(start, now)
    return {
      kind: 'plan',
      plan_code: planCode,
      plan_name: PLAN_NAMES[planCode] ?? planCode,
      quality_label: PLAN_QUALITY_LABEL[planCode] ?? null,
      max_height: PLAN_MAX_HEIGHT[planCode] ?? null,
      started_at: new Date(start).toISOString(),
      expires_at: new Date(expiresMs).toISOString(),
      total_days: totalDays,
      used_days: Math.min(used, totalDays),
      remaining_days: daysBetween(now, expiresMs),
      expired: false,
    }
  }

  // Sem plano vigente: mostra o período gratuito, se ainda houver.
  const trial = meta.trial
  const trialEnd = trial?.granted === true && trial?.ends_at ? new Date(trial.ends_at).getTime() : 0
  if (Number.isFinite(trialEnd) && trialEnd > now) {
    const trialStart = trial?.started_at
      ? new Date(trial.started_at).getTime()
      : trialEnd - getFreeTrialDays() * DAY_MS
    const total = daysBetween(trialStart, trialEnd)
    return {
      kind: 'trial',
      plan_code: null,
      plan_name: 'Período gratuito',
      quality_label: PLAN_QUALITY_LABEL.basico,
      max_height: PLAN_MAX_HEIGHT.basico,
      started_at: new Date(trialStart).toISOString(),
      expires_at: new Date(trialEnd).toISOString(),
      total_days: total,
      used_days: Math.min(daysBetween(trialStart, now), total),
      remaining_days: daysBetween(now, trialEnd),
      expired: false,
    }
  }

  return {
    kind: 'none',
    plan_code: planCode ?? null,
    plan_name: planCode ? `${PLAN_NAMES[planCode] ?? planCode} (vencido)` : 'Sem plano',
    quality_label: null,
    max_height: null,
    started_at: null,
    expires_at: Number.isFinite(expiresMs) && expiresMs > 0 ? new Date(expiresMs).toISOString() : null,
    total_days: 0,
    used_days: 0,
    remaining_days: 0,
    expired: Boolean(planCode),
  }
}

/**
 * Calcula a troca de plano — PURA, sem I/O.
 *
 * Devolve:
 *   { ok: true,  meta, entry, before, after }   → pronto para gravar
 *   { ok: false, reason, before }               → recusado, nada a gravar
 *
 * `reason` ∈ 'bad_plan' | 'bad_mode' | 'no_remaining_days'
 */
export function computePlanChange({ user, planCode, mode, adminEmail = null, adminId = null, now = Date.now() }) {
  const before = subscriptionSummary(user, now)

  const code = normalizePlanCode(planCode)
  if (!code) return { ok: false, reason: 'bad_plan', before }
  if (mode !== 'full' && mode !== 'keep_remaining') return { ok: false, reason: 'bad_mode', before }

  const meta = { ...(user?.app_metadata ?? {}) }
  let expiresMs
  let totalDays

  if (mode === 'full') {
    // 30 dias completos a partir de agora.
    totalDays = 30
    expiresMs = now + totalDays * DAY_MS
  } else {
    /**
     * Preserva os dias restantes: o vencimento é o MESMO de antes.
     *
     * Recusamos quando não há período restante válido — "aproveitar dias
     * restantes" de uma assinatura vencida não significa nada, e conceder
     * silenciosamente 30 dias seria o oposto do que o administrador pediu.
     */
    const currentExpires = meta.plan_expires_at ? new Date(meta.plan_expires_at).getTime() : 0
    if (!Number.isFinite(currentExpires) || currentExpires <= now) {
      return { ok: false, reason: 'no_remaining_days', before }
    }
    expiresMs = currentExpires
    totalDays = before.total_days || daysBetween(now, currentExpires)
  }

  meta.plan_code = code
  meta.plan_expires_at = new Date(expiresMs).toISOString()
  meta.plan_period_days = totalDays
  meta.plan_source = 'admin_change'

  /**
   * DATA DE INÍCIO — preservada em `keep_remaining`, reiniciada em `full`.
   *
   * Em `keep_remaining` o período é o MESMO de antes: manter o início original
   * é o que faz o painel continuar mostrando "30 dias no total, 13 usados, 17
   * restantes" — exatamente o exemplo do pedido. Reiniciar o início zeraria os
   * dias usados e apagaria o histórico da assinatura em curso.
   *
   * Em `full` o período é novo, então o início é agora.
   */
  if (mode === 'full') {
    meta.plan_started_at = new Date(now).toISOString()
  } else if (!meta.plan_started_at) {
    // Assinatura antiga sem o campo: deriva do vencimento menos o período.
    meta.plan_started_at = new Date(expiresMs - totalDays * DAY_MS).toISOString()
  }

  // Dar plano a quem está bloqueado e continuar bloqueado não faz sentido.
  delete meta.access_disabled

  /**
   * HISTÓRICO ADMINISTRATIVO — quem alterou, o quê, quando e como.
   * Limitado a 50 entradas para não crescer sem limite dentro do JSONB.
   */
  const entry = {
    at: new Date(now).toISOString(),
    admin_email: adminEmail,
    admin_id: adminId,
    from_plan: before.plan_code,
    to_plan: code,
    mode,
    remaining_days: before.remaining_days,
    previous_expires_at: before.expires_at,
    new_expires_at: meta.plan_expires_at,
    total_days: totalDays,
  }
  const history = Array.isArray(meta.plan_history) ? meta.plan_history : []
  meta.plan_history = [...history, entry].slice(-50)

  const after = subscriptionSummary({ ...user, app_metadata: meta }, now)

  return { ok: true, meta, entry, before, after }
}

/**
 * Aplica a troca no Supabase — o I/O fica aqui, a regra fica acima.
 *
 * `admin` é o cliente com Service Role (`supabaseAdmin`).
 */
export async function applyPlanChange({ admin, userId, planCode, mode, adminEmail, adminId, now = Date.now() }) {
  const { data: current, error } = await admin.auth.admin.getUserById(userId)
  if (error || !current?.user) return { ok: false, reason: 'not_found' }

  const user = current.user
  const computed = computePlanChange({ user, planCode, mode, adminEmail, adminId, now })
  if (!computed.ok) return computed

  const { data: updated, error: writeErr } = await admin.auth.admin.updateUserById(user.id, {
    app_metadata: computed.meta,
  })
  if (writeErr) return { ok: false, reason: 'write_failed', error: writeErr.message }

  return {
    ok: true,
    user: { id: user.id, email: user.email ?? null },
    before: computed.before,
    after: subscriptionSummary(updated.user, now),
    change: computed.entry,
  }
}
