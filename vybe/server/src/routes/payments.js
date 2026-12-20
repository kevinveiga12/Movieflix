import express from 'express';
import { db } from '../db.js';
import { authRequired } from '../auth.js';
import { mpConfigured, paymentIdFromNotification, verifyWebhookSignature } from '../lib/mercadopago.js';
import {
  activateFromPayment, createPixCharge, getPaymentRecord, paymentsForUser,
  publicPlans, reconcilePending, upsertPayment,
} from '../lib/payments.js';

const router = express.Router();

// ---------- Webhook público do Mercado Pago (VYBE) ----------
// O corpo só diz QUAL pagamento consultar; o status vem da API oficial.
router.post('/webhook/mercadopago', async (req, res) => {
  try {
    if (!mpConfigured()) {
      return res.status(200).json({ ok: false, reason: 'mp_unconfigured' });
    }
    const body = req.body ?? {};
    const type = String(body.type ?? req.query.type ?? '').toLowerCase();
    if (type && type !== 'payment') return res.status(200).json({ ok: true, ignored: type });

    const paymentId = paymentIdFromNotification(body, req.query);
    if (!paymentId) return res.status(200).json({ ok: false, reason: 'no_payment_id' });

    const secret = process.env.VYBE_MP_WEBHOOK_SECRET;
    if (secret) {
      const check = verifyWebhookSignature({
        signature: req.headers['x-signature'],
        requestId: req.headers['x-request-id'],
        dataId: paymentId,
        secret,
      });
      if (!check.ok) return res.status(401).json({ ok: false, reason: 'invalid_signature' });
    }

    const known = getPaymentRecord(paymentId);
    if (!known) return res.status(200).json({ ok: true, ignored: 'unknown_payment' });

    const result = await activateFromPayment(paymentId);
    res.status(200).json({ ok: true, ...result });
  } catch (e) {
    console.error('[vybe] webhook mp erro:', e?.message);
    res.status(200).json({ ok: false, reason: 'internal' });
  }
});

router.get('/webhook/mercadopago', (_req, res) => {
  res.json({ ok: true, endpoint: 'vybe-mercadopago-webhook' });
});

// ---------- Rotas autenticadas ----------
router.get('/plans', authRequired, (req, res) => {
  res.json({ ...publicPlans(), current: req.user.premium ? 'premium' : 'free' });
});

router.post('/payments/pix', authRequired, async (req, res) => {
  const { plan = 'premium', period = '1m' } = req.body || {};
  try {
    const charge = await createPixCharge({ user: req.user, planCode: plan, periodCode: period });
    res.status(201).json(charge);
  } catch (e) {
    res.status(e.status || 502).json({ error: e.message });
  }
});

router.get('/payments/:id', authRequired, async (req, res) => {
  const record = getPaymentRecord(req.params.id);
  if (!record || record.user_id !== req.user.id) return res.status(404).json({ error: 'Pagamento não encontrado' });
  if (!record.applied_at && mpConfigured()) {
    try { await activateFromPayment(record.provider_payment_id); } catch {}
  }
  const fresh = getPaymentRecord(req.params.id);
  const user = db.prepare('SELECT premium, premium_until FROM users WHERE id = ?').get(req.user.id);
  res.json({
    payment: {
      id: fresh.provider_payment_id,
      status: fresh.status,
      amountCents: fresh.amount_cents,
      planCode: fresh.plan_code,
      periodCode: fresh.period_code,
      qrCode: fresh.qr_code,
      qrCodeBase64: fresh.qr_code_base64,
      expiresAt: fresh.expires_at,
      appliedAt: fresh.applied_at,
    },
    premium: !!user.premium,
    premiumUntil: user.premium_until,
  });
});

router.get('/payments', authRequired, (req, res) => {
  res.json({ payments: paymentsForUser(req.user.id) });
});

router.post('/payments/reconcile', authRequired, async (req, res) => {
  if (!mpConfigured()) return res.status(503).json({ error: 'Pagamento não configurado' });
  const results = await reconcilePending();
  res.json({ results });
});

export default router;
