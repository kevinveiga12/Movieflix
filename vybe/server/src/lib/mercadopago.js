import crypto from 'node:crypto';

/**
 * Cliente da API do Mercado Pago — SOMENTE SERVIDOR (VYBE).
 *
 * Credenciais próprias do VYBE: VYBE_MP_ACCESS_TOKEN / VYBE_MP_WEBHOOK_SECRET.
 * Nenhuma variável do MovieFlix é lida aqui. O token nunca sai do servidor.
 */

export function mpApiBase() {
  return process.env.VYBE_MP_API_BASE || 'https://api.mercadopago.com';
}

export function mpConfigured() {
  return Boolean(process.env.VYBE_MP_ACCESS_TOKEN);
}

export function mpMode() {
  const t = process.env.VYBE_MP_ACCESS_TOKEN ?? '';
  if (!t) return 'unconfigured';
  if (t.startsWith('TEST-')) return 'test';
  if (t.startsWith('APP_USR-')) return 'production';
  return 'unknown';
}

function token() {
  const t = process.env.VYBE_MP_ACCESS_TOKEN;
  if (!t) {
    const err = new Error('Pagamento Pix indisponível: VYBE_MP_ACCESS_TOKEN não configurado no servidor.');
    err.code = 'mp_unconfigured';
    throw err;
  }
  return t;
}

async function mpFetch(path, init = {}) {
  const res = await fetch(`${mpApiBase()}${path}`, {
    ...init,
    headers: {
      Authorization: `Bearer ${token()}`,
      'Content-Type': 'application/json',
      ...(init.headers ?? {}),
    },
  });
  const text = await res.text();
  let body = null;
  try { body = text ? JSON.parse(text) : null; } catch { body = { raw: text }; }
  if (!res.ok) {
    const err = new Error(body?.message ?? `Mercado Pago respondeu HTTP ${res.status}`);
    err.status = res.status;
    err.body = body;
    throw err;
  }
  return body;
}

export async function createPixPayment({
  amountCents,
  description,
  email,
  firstName,
  externalReference,
  expiresInMinutes = 30,
  idempotencyKey,
}) {
  const expires = new Date(Date.now() + expiresInMinutes * 60_000)
    .toISOString()
    .replace('Z', '-00:00');

  const body = {
    transaction_amount: Number((amountCents / 100).toFixed(2)),
    description,
    payment_method_id: 'pix',
    external_reference: externalReference,
    date_of_expiration: expires,
    payer: {
      email,
      ...(firstName ? { first_name: firstName } : {}),
    },
  };

  return mpFetch('/v1/payments', {
    method: 'POST',
    headers: idempotencyKey ? { 'X-Idempotency-Key': idempotencyKey } : {},
    body: JSON.stringify(body),
  });
}

export async function getPayment(id) {
  return mpFetch(`/v1/payments/${encodeURIComponent(String(id))}`);
}

export function verifyWebhookSignature({ signature, requestId, dataId, secret }) {
  if (!secret) return { ok: false, reason: 'no_secret' };
  if (!signature) return { ok: false, reason: 'no_signature' };
  if (!dataId) return { ok: false, reason: 'no_data_id' };

  const parts = {};
  for (const chunk of String(signature).split(',')) {
    const idx = chunk.indexOf('=');
    if (idx === -1) continue;
    parts[chunk.slice(0, idx).trim()] = chunk.slice(idx + 1).trim();
  }
  const ts = parts.ts;
  const v1 = parts.v1;
  if (!ts || !v1) return { ok: false, reason: 'malformed' };

  const manifest = `id:${String(dataId).toLowerCase()};request-id:${requestId ?? ''};ts:${ts};`;
  const expected = crypto.createHmac('sha256', secret).update(manifest).digest('hex');
  const a = Buffer.from(expected, 'utf8');
  const b = Buffer.from(String(v1), 'utf8');
  if (a.length !== b.length) return { ok: false, reason: 'mismatch' };
  return crypto.timingSafeEqual(a, b) ? { ok: true, reason: null } : { ok: false, reason: 'mismatch' };
}

export function paymentIdFromNotification(body, query) {
  const fromBody = body?.data?.id;
  const fromQuery = query?.['data.id'] ?? query?.id;
  const id = fromBody ?? fromQuery;
  return id ? String(id) : null;
}
