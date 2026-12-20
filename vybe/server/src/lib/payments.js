import crypto from 'node:crypto';
import { db } from '../db.js';
import { createPixPayment, getPayment, mpConfigured } from './mercadopago.js';

/**
 * Planos e pagamentos do VYBE (Mercado Pago Pix).
 *
 * Regra que não pode ser quebrada: nada aqui confia no que o cliente ou o
 * webhook DIZEM. A única fonte aceita é GET /v1/payments/{id} na API oficial.
 * A ativação é idempotente (payments.applied_at) e só ocorre com status
 * 'approved', valor igual ao registrado, moeda BRL e external_reference igual.
 */

export const PERIODS = [
  { code: '1m', days: 30, label: '1 mês', discount: 0 },
  { code: '3m', days: 90, label: '3 meses', discount: 0.2 },
  { code: '12m', days: 365, label: '1 ano', discount: 0.5 },
];

export const PLAN_DAYS = { '1m': 30, '3m': 90, '12m': 365 };

export const PLANS = {
  free: {
    code: 'free',
    name: 'Gratuito',
    priceCents: 0,
    likesPerDay: 50,
    features: ['Descoberta', '50 likes/dia', 'Chat após match', 'Feed e stories'],
  },
  premium: {
    code: 'premium',
    name: 'Premium',
    priceCents: 2990,
    likesPerDay: null,
    features: ['Likes ilimitados', 'Super Likes', 'Boost', 'Filtros avançados', 'Modo invisível', 'Sem anúncios'],
  },
};

export function priceFor(planCode, periodCode) {
  const plan = PLANS[planCode];
  const period = PERIODS.find(p => p.code === periodCode);
  if (!plan || !period || plan.priceCents === 0) return null;
  const months = { '1m': 1, '3m': 3, '12m': 12 }[period.code] ?? 1;
  const base = plan.priceCents * months;
  return Math.round(base * (1 - period.discount));
}

export function publicPlans() {
  return {
    plans: {
      free: PLANS.free,
      premium: {
        ...PLANS.premium,
        periods: PERIODS.map(p => ({
          code: p.code,
          label: p.label,
          days: p.days,
          priceCents: priceFor('premium', p.code),
        })),
      },
    },
  };
}

function nowIso() { return new Date().toISOString(); }

export function getPaymentRecord(providerPaymentId) {
  return db.prepare('SELECT * FROM payments WHERE provider_payment_id = ?').get(String(providerPaymentId)) || null;
}

export function paymentsForUser(userId) {
  return db.prepare('SELECT * FROM payments WHERE user_id = ? ORDER BY id DESC LIMIT 50').all(userId);
}

export function upsertPayment(providerPaymentId, patch) {
  const key = String(providerPaymentId);
  const existing = getPaymentRecord(key);
  const now = nowIso();
  if (!existing) {
    const info = db.prepare(`INSERT INTO payments
      (user_id, provider_payment_id, plan_code, period_code, amount_cents, currency, status, status_detail, external_reference, qr_code, qr_code_base64, expires_at, created_at, updated_at)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`).run(
      patch.user_id, key, patch.plan_code, patch.period_code, patch.amount_cents,
      patch.currency || 'BRL', patch.status || 'pending', patch.status_detail || null,
      patch.external_reference || null, patch.qr_code || null, patch.qr_code_base64 || null,
      patch.expires_at || null, now, now,
    );
    return db.prepare('SELECT * FROM payments WHERE id = ?').get(info.lastInsertRowid);
  }
  const fields = ['status', 'status_detail', 'approved_at', 'applied_at', 'qr_code', 'qr_code_base64', 'expires_at', 'amount_cents', 'external_reference'];
  const sets = [];
  const vals = [];
  for (const f of fields) {
    if (patch[f] !== undefined) { sets.push(`${f} = ?`); vals.push(patch[f]); }
  }
  if (!sets.length) return existing;
  sets.push('updated_at = ?'); vals.push(now);
  vals.push(existing.id);
  db.prepare(`UPDATE payments SET ${sets.join(', ')} WHERE id = ?`).run(...vals);
  return db.prepare('SELECT * FROM payments WHERE id = ?').get(existing.id);
}

export async function createPixCharge({ user, planCode = 'premium', periodCode = '1m' }) {
  if (!PLANS[planCode] || planCode === 'free') {
    const e = new Error('Plano inválido'); e.status = 400; throw e;
  }
  if (user.environment === 'teen') {
    const e = new Error('Premium não está disponível no ambiente Teen'); e.status = 403; throw e;
  }
  const amountCents = priceFor(planCode, periodCode);
  if (!amountCents) { const e = new Error('Período inválido'); e.status = 400; throw e; }
  if (!mpConfigured()) {
    const e = new Error('Pagamento não configurado (VYBE_MP_ACCESS_TOKEN ausente). Nenhuma cobrança foi feita.');
    e.status = 503; throw e;
  }
  const externalReference = `vybe:${user.id}:${planCode}:${periodCode}:${Date.now()}`;
  const mp = await createPixPayment({
    amountCents,
    description: `VYBE Premium — ${PERIODS.find(p => p.code === periodCode).label}`,
    email: user.email || `user${user.id}@vybe.local`,
    firstName: user.display_name,
    externalReference,
    expiresInMinutes: 30,
    idempotencyKey: crypto.randomUUID(),
  });
  const tx = mp?.point_of_interaction?.transaction_data ?? {};
  const record = upsertPayment(mp.id, {
    user_id: user.id,
    plan_code: planCode,
    period_code: periodCode,
    amount_cents: amountCents,
    currency: 'BRL',
    status: mp.status || 'pending',
    status_detail: mp.status_detail || null,
    external_reference: externalReference,
    qr_code: tx.qr_code || null,
    qr_code_base64: tx.qr_code_base64 || null,
    expires_at: mp.date_of_expiration || null,
  });
  return {
    paymentId: record.provider_payment_id,
    status: record.status,
    amountCents,
    qrCode: record.qr_code,
    qrCodeBase64: record.qr_code_base64,
    expiresAt: record.expires_at,
  };
}

export async function fetchOfficialPayment(paymentId) {
  const p = await getPayment(paymentId);
  return {
    id: String(p.id),
    status: String(p.status ?? 'unknown'),
    statusDetail: p.status_detail ?? null,
    amountCents: Math.round(Number(p.transaction_amount ?? 0) * 100),
    currency: String(p.currency_id ?? ''),
    externalReference: p.external_reference ?? null,
    dateApproved: p.date_approved ?? null,
  };
}

export function validatePayment(record, official) {
  if (!record) return { ok: false, reason: 'unknown_payment' };
  if (official.status !== 'approved') return { ok: false, reason: `status_${official.status}` };
  if (record.external_reference && official.externalReference !== record.external_reference) {
    return { ok: false, reason: 'external_reference_mismatch' };
  }
  if (Number(record.amount_cents) !== Number(official.amountCents)) {
    return { ok: false, reason: 'amount_mismatch' };
  }
  if (official.currency && official.currency !== 'BRL') {
    return { ok: false, reason: 'currency_mismatch' };
  }
  if (!record.user_id || !record.plan_code) return { ok: false, reason: 'incomplete_record' };
  return { ok: true, reason: null };
}

export async function activateFromPayment(paymentId) {
  const record = getPaymentRecord(paymentId);
  if (!record) return { activated: false, reason: 'unknown_payment' };
  if (record.applied_at) {
    return { activated: false, alreadyApplied: true, planCode: record.plan_code };
  }
  let official;
  try {
    official = await fetchOfficialPayment(paymentId);
  } catch (e) {
    return { activated: false, reason: 'mp_unreachable', detail: e?.message ?? null };
  }
  const check = validatePayment(record, official);
  if (!check.ok) {
    upsertPayment(paymentId, { status: official.status, status_detail: official.statusDetail });
    return { activated: false, reason: check.reason, status: official.status };
  }
  const user = db.prepare('SELECT * FROM users WHERE id = ?').get(record.user_id);
  if (!user) return { activated: false, reason: 'user_not_found' };

  const now = Date.now();
  const currentEnd = user.premium_until ? new Date(user.premium_until).getTime() : 0;
  const base = Number.isFinite(currentEnd) && currentEnd > now ? currentEnd : now;
  const days = PLAN_DAYS[record.period_code] ?? 30;
  const expires = new Date(base + days * 24 * 60 * 60 * 1000).toISOString();

  // Idempotência atômica: só aplica se applied_at ainda for NULL.
  const applied = db.prepare(`UPDATE payments SET applied_at = ?, approved_at = ?, status = 'approved', status_detail = ?, updated_at = ?
    WHERE id = ? AND applied_at IS NULL`).run(nowIso(), official.dateApproved || nowIso(), official.statusDetail, nowIso(), record.id);
  if (applied.changes === 0) {
    return { activated: false, alreadyApplied: true, planCode: record.plan_code };
  }
  db.prepare('UPDATE users SET premium = 1, premium_until = ?, updated_at = datetime(\'now\') WHERE id = ?').run(expires, user.id);
  db.prepare('INSERT INTO subscriptions (user_id, plan, status, ends_at) VALUES (?, ?, ?, ?)').run(user.id, record.plan_code, 'active', expires);
  db.prepare('INSERT INTO notifications (user_id, kind, body) VALUES (?, ?, ?)').run(user.id, 'premium', 'Seu VYBE Premium foi ativado!');
  return { activated: true, planCode: record.plan_code, periodCode: record.period_code, expiresAt: expires, days };
}

export async function reconcilePending({ maxAgeHours = 24, limit = 25 } = {}) {
  const cutoff = new Date(Date.now() - maxAgeHours * 60 * 60 * 1000).toISOString();
  const rows = db.prepare(`SELECT * FROM payments WHERE applied_at IS NULL AND status IN ('pending','in_process','authorized','unknown')
    AND created_at >= ? ORDER BY id DESC LIMIT ?`).all(cutoff, limit);
  const results = [];
  for (const r of rows) {
    const res = await activateFromPayment(r.provider_payment_id);
    results.push({ paymentId: r.provider_payment_id, ...res });
  }
  return results;
}
