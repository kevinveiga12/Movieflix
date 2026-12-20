import { test, before, after } from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';

process.env.NODE_ENV = 'test';
process.env.VYBE_DB_PATH = ':memory:';
process.env.VYBE_JWT_SECRET = 'test-secret';

// Mock local da API do Mercado Pago (nunca chama a rede real)
let mpServer, mpBase;
let paymentState = { status: 'pending', amount: 29.9, ref: null, id: '9001' };

before(async () => {
  mpServer = http.createServer((req, res) => {
    let body = '';
    req.on('data', c => { body += c; });
    req.on('end', () => {
      res.setHeader('content-type', 'application/json');
      if (req.method === 'POST' && req.url === '/v1/payments') {
        const parsed = JSON.parse(body || '{}');
        paymentState.ref = parsed.external_reference;
        paymentState.amount = parsed.transaction_amount;
        res.statusCode = 201;
        return res.end(JSON.stringify({
          id: paymentState.id,
          status: 'pending',
          status_detail: 'pending_waiting_payment',
          transaction_amount: parsed.transaction_amount,
          currency_id: 'BRL',
          external_reference: parsed.external_reference,
          date_of_expiration: new Date(Date.now() + 1800000).toISOString(),
          point_of_interaction: { transaction_data: { qr_code: '000201PIXMOCK', qr_code_base64: 'MOCKBASE64' } },
        }));
      }
      if (req.method === 'GET' && req.url.startsWith('/v1/payments/')) {
        return res.end(JSON.stringify({
          id: paymentState.id,
          status: paymentState.status,
          status_detail: paymentState.status === 'approved' ? 'accredited' : 'pending_waiting_payment',
          transaction_amount: paymentState.amount,
          currency_id: 'BRL',
          external_reference: paymentState.ref,
          date_approved: paymentState.status === 'approved' ? new Date().toISOString() : null,
        }));
      }
      res.statusCode = 404;
      res.end(JSON.stringify({ message: 'not found' }));
    });
  });
  await new Promise(r => mpServer.listen(0, r));
  mpBase = `http://127.0.0.1:${mpServer.address().port}`;
  process.env.VYBE_MP_API_BASE = mpBase;
  process.env.VYBE_MP_ACCESS_TOKEN = 'TEST-mock-token';
  process.env.VYBE_MP_WEBHOOK_SECRET = 'whsec-test';
});

after(() => mpServer.close());

const { default: app } = await import('../src/server.js');
let server, base;
before(async () => {
  await new Promise(resolve => { server = app.listen(0, resolve); });
  base = `http://127.0.0.1:${server.address().port}`;
});
after(() => server.close());

async function api(method, path, body, token) {
  const r = await fetch(base + path, {
    method,
    headers: { 'content-type': 'application/json', ...(token ? { authorization: `Bearer ${token}` } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  let data = null;
  try { data = await r.json(); } catch {}
  return { status: r.status, data };
}

let adultToken, adultId;

test('cadastro adulto para pagamentos', async () => {
  const r = await api('POST', '/api/auth/register', { email: 'pay@test.com', password: 'password123', displayName: 'Pagador', birthDate: '1990-01-01' });
  assert.equal(r.status, 201);
  adultToken = r.data.token; adultId = r.data.user.id;
});

test('planos listam periodos com preco', async () => {
  const r = await api('GET', '/api/plans', null, adultToken);
  assert.equal(r.status, 200);
  const periods = r.data.plans.premium.periods;
  assert.equal(periods.length, 3);
  assert.equal(periods.find(p => p.code === '1m').priceCents, 2990);
  assert.equal(periods.find(p => p.code === '3m').priceCents, 7176);
  assert.equal(periods.find(p => p.code === '12m').priceCents, 17940);
});

test('cria cobranca Pix e devolve QR', async () => {
  const r = await api('POST', '/api/payments/pix', { plan: 'premium', period: '1m' }, adultToken);
  assert.equal(r.status, 201);
  assert.equal(r.data.qrCode, '000201PIXMOCK');
  assert.equal(r.data.amountCents, 2990);
  assert.equal(r.data.status, 'pending');
});

test('webhook com assinatura invalida e recusado', async () => {
  const r = await fetch(base + '/api/webhook/mercadopago', {
    method: 'POST',
    headers: { 'content-type': 'application/json', 'x-signature': 'ts=1,v1=deadbeef', 'x-request-id': 'req1' },
    body: JSON.stringify({ type: 'payment', data: { id: '9001' } }),
  });
  assert.equal(r.status, 401);
});

test('webhook valido com pagamento pendente nao ativa premium', async () => {
  const crypto = await import('node:crypto');
  const ts = '1700000000';
  const manifest = `id:9001;request-id:req2;ts:${ts};`;
  const v1 = crypto.createHmac('sha256', 'whsec-test').update(manifest).digest('hex');
  const r = await fetch(base + '/api/webhook/mercadopago', {
    method: 'POST',
    headers: { 'content-type': 'application/json', 'x-signature': `ts=${ts},v1=${v1}`, 'x-request-id': 'req2' },
    body: JSON.stringify({ type: 'payment', data: { id: '9001' } }),
  });
  assert.equal(r.status, 200);
  const d = await r.json();
  assert.equal(d.activated, false);
  const me = await api('GET', '/api/auth/me', null, adultToken);
  assert.equal(me.data.user.premium, false);
});

test('webhook aprovado ativa premium e e idempotente', async () => {
  paymentState.status = 'approved';
  const crypto = await import('node:crypto');
  const ts = '1700000001';
  const manifest = `id:9001;request-id:req3;ts:${ts};`;
  const v1 = crypto.createHmac('sha256', 'whsec-test').update(manifest).digest('hex');
  const headers = { 'content-type': 'application/json', 'x-signature': `ts=${ts},v1=${v1}`, 'x-request-id': 'req3' };
  let r = await fetch(base + '/api/webhook/mercadopago', { method: 'POST', headers, body: JSON.stringify({ type: 'payment', data: { id: '9001' } }) });
  let d = await r.json();
  assert.equal(d.activated, true);
  const me = await api('GET', '/api/auth/me', null, adultToken);
  assert.equal(me.data.user.premium, true);
  const until1 = (await api('GET', '/api/payments/9001', null, adultToken)).data.premiumUntil;

  // reenvio do mesmo webhook nao estende de novo
  r = await fetch(base + '/api/webhook/mercadopago', { method: 'POST', headers, body: JSON.stringify({ type: 'payment', data: { id: '9001' } }) });
  d = await r.json();
  assert.equal(d.alreadyApplied, true);
  const until2 = (await api('GET', '/api/payments/9001', null, adultToken)).data.premiumUntil;
  assert.equal(until1, until2);
});

test('webhook de pagamento desconhecido e ignorado', async () => {
  const crypto = await import('node:crypto');
  const ts = '1700000002';
  const v1 = crypto.createHmac('sha256', 'whsec-test').update(`id:999999;request-id:req4;ts:${ts};`).digest('hex');
  const r = await fetch(base + '/api/webhook/mercadopago', {
    method: 'POST',
    headers: { 'content-type': 'application/json', 'x-signature': `ts=${ts},v1=${v1}`, 'x-request-id': 'req4' },
    body: JSON.stringify({ type: 'payment', data: { id: '999999' } }),
  });
  assert.equal(r.status, 200);
  const d = await r.json();
  assert.equal(d.ignored, 'unknown_payment');
});

test('historico de pagamentos do usuario', async () => {
  const r = await api('GET', '/api/payments', null, adultToken);
  assert.equal(r.status, 200);
  assert.equal(r.data.payments.length, 1);
  assert.equal(r.data.payments[0].status, 'approved');
});
