#!/usr/bin/env node
/**
 * TESTE — TROCA DE PLANO PELO PAINEL ADMINISTRATIVO
 *
 * Exercita a LÓGICA das duas opções, sem rede e sem banco:
 *
 *   OPÇÃO 1 (`full`)           → troca o plano e concede 30 dias completos.
 *   OPÇÃO 2 (`keep_remaining`) → troca o plano e PRESERVA os dias restantes;
 *                                o vencimento NÃO muda.
 *
 * Também verifica:
 *   • assinatura vencida recusa "manter dias restantes";
 *   • o histórico registra quem alterou, de/para, modo e datas;
 *   • nenhum pagamento é registrado;
 *   • o resumo (total/usados/restantes) bate com as datas.
 *
 * A regra testada é a MESMA que a rota usa (`lib/plan-change.js`): a rota só
 * acrescenta o I/O do Supabase. Aqui chamamos a função pura e aplicamos o
 * `meta` resultante num objeto em memória, imitando o que a rota grava.
 *
 *   node scripts/test-plan-change.mjs
 */
import assert from 'node:assert/strict'
import { subscriptionSummary, computePlanChange } from '../server/lib/plan-change.js'

const DAY = 86400000
const iso = (ms) => new Date(ms).toISOString()

let pass = 0
let fail = 0
function check(name, fn) {
  try {
    fn()
    console.log(`  OK   ${name}`)
    pass++
  } catch (e) {
    console.log(`  FALHA ${name} — ${e.message}`)
    fail++
  }
}

/** Aplica o resultado da troca no "banco" em memória, como a rota faz. */
function apply(user, args) {
  const r = computePlanChange({ user, ...args })
  if (r.ok) user.app_metadata = r.meta
  return r
}

const NOW = Date.now()

/* ── Cliente com plano Básico, 30 dias, 13 usados → 17 restantes ─────────── */
const START = NOW - 13 * DAY
const EXPIRES = START + 30 * DAY
const u1 = {
  id: 'u1',
  email: 'cliente@example.com',
  created_at: iso(NOW - 60 * DAY),
  app_metadata: {
    plan_code: 'basico',
    plan_started_at: iso(START),
    plan_expires_at: iso(EXPIRES),
    plan_period_days: 30,
  },
}

console.log('\n=== Resumo da assinatura ===')

check('plano atual é Básico', () => {
  const s = subscriptionSummary(u1, NOW)
  assert.equal(s.plan_code, 'basico')
  assert.equal(s.plan_name, 'Básico')
})

check('total de dias = 30', () => {
  assert.equal(subscriptionSummary(u1, NOW).total_days, 30)
})

check('dias usados = 13', () => {
  assert.equal(subscriptionSummary(u1, NOW).used_days, 13)
})

check('dias restantes = 17', () => {
  assert.equal(subscriptionSummary(u1, NOW).remaining_days, 17)
})

check('qualidade prioritária do Básico = 720p', () => {
  assert.equal(subscriptionSummary(u1, NOW).quality_label, '720p')
})

console.log('\n=== OPÇÃO 2 — manter os dias restantes ===')

check('troca para Premium mantendo 17 dias', () => {
  const r = apply(u1, { planCode: 'premium', mode: 'keep_remaining', adminEmail: 'admin@example.com', now: NOW })
  assert.equal(r.ok, true)
  assert.equal(r.after.plan_code, 'premium')
  assert.equal(r.after.remaining_days, 17)
})

check('vencimento NÃO mudou', () => {
  assert.equal(new Date(u1.app_metadata.plan_expires_at).getTime(), EXPIRES)
})

check('não reiniciou os 30 dias', () => {
  const s = subscriptionSummary(u1, NOW)
  assert.equal(s.total_days, 30)
  assert.equal(s.remaining_days, 17)
})

check('qualidade prioritária agora é 4K', () => {
  assert.equal(subscriptionSummary(u1, NOW).quality_label, '4K')
})

check('histórico registrou a alteração', () => {
  const h = u1.app_metadata.plan_history
  assert.equal(h.length, 1)
  assert.equal(h[0].from_plan, 'basico')
  assert.equal(h[0].to_plan, 'premium')
  assert.equal(h[0].mode, 'keep_remaining')
  assert.equal(h[0].remaining_days, 17)
  assert.equal(h[0].admin_email, 'admin@example.com')
})

check('nenhum pagamento foi registrado', () => {
  const m = u1.app_metadata
  assert.equal(m.last_payment, undefined)
  assert.equal(m.payment_id, undefined)
})

console.log('\n=== OPÇÃO 1 — conceder 30 dias completos ===')

check('troca para Básico com 30 dias completos', () => {
  const r = apply(u1, { planCode: 'basico', mode: 'full', adminEmail: 'admin@example.com', now: NOW })
  assert.equal(r.ok, true)
  assert.equal(r.after.plan_code, 'basico')
  assert.equal(r.after.total_days, 30)
  assert.equal(r.after.remaining_days, 30)
})

check('vencimento = agora + 30 dias', () => {
  const exp = new Date(u1.app_metadata.plan_expires_at).getTime()
  assert.ok(Math.abs(exp - (NOW + 30 * DAY)) < 1000, `exp=${iso(exp)}`)
})

check('histórico acumulou a segunda entrada', () => {
  const h = u1.app_metadata.plan_history
  assert.equal(h.length, 2)
  assert.equal(h[1].from_plan, 'premium')
  assert.equal(h[1].to_plan, 'basico')
  assert.equal(h[1].mode, 'full')
})

console.log('\n=== Assinatura vencida ===')

const u2 = {
  id: 'u2',
  email: 'vencido@example.com',
  created_at: iso(NOW - 90 * DAY),
  app_metadata: {
    plan_code: 'standard',
    plan_started_at: iso(NOW - 40 * DAY),
    plan_expires_at: iso(NOW - 10 * DAY),
    plan_period_days: 30,
  },
}

check('resumo marca como vencido', () => {
  const s = subscriptionSummary(u2, NOW)
  assert.equal(s.expired, true)
  assert.equal(s.remaining_days, 0)
})

check('"manter dias restantes" é RECUSADO', () => {
  const r = apply(u2, { planCode: 'premium', mode: 'keep_remaining', adminEmail: 'a@b.c', now: NOW })
  assert.equal(r.ok, false)
  assert.equal(r.reason, 'no_remaining_days')
})

check('plano NÃO foi alterado após a recusa', () => {
  assert.equal(u2.app_metadata.plan_code, 'standard')
})

check('"30 dias completos" é ACEITO para vencido', () => {
  const r = apply(u2, { planCode: 'premium', mode: 'full', adminEmail: 'a@b.c', now: NOW })
  assert.equal(r.ok, true)
  assert.equal(r.after.plan_code, 'premium')
  assert.equal(r.after.remaining_days, 30)
})

console.log('\n=== Validações ===')

check('plano inválido é recusado', () => {
  const r = computePlanChange({ user: u1, planCode: 'diamante', mode: 'full', now: NOW })
  assert.equal(r.ok, false)
  assert.equal(r.reason, 'bad_plan')
})

check('modo inválido é recusado', () => {
  const r = computePlanChange({ user: u1, planCode: 'premium', mode: 'qualquer', now: NOW })
  assert.equal(r.ok, false)
  assert.equal(r.reason, 'bad_mode')
})

check('trocar plano reativa conta desativada', () => {
  const u3 = {
    id: 'u3',
    email: 'bloqueado@example.com',
    created_at: iso(NOW - 5 * DAY),
    app_metadata: {
      plan_code: 'basico',
      plan_started_at: iso(NOW - 2 * DAY),
      plan_expires_at: iso(NOW + 28 * DAY),
      access_disabled: true,
    },
  }
  const r = apply(u3, { planCode: 'premium', mode: 'keep_remaining', now: NOW })
  assert.equal(r.ok, true)
  assert.equal(u3.app_metadata.access_disabled, undefined)
})

/* ── resultado ────────────────────────────────────────────────────────────── */
console.log(`\n${'─'.repeat(60)}`)
console.log(`  ${pass} passaram, ${fail} falharam`)
if (fail) process.exit(1)
console.log('  Troca de plano: OK\n')
