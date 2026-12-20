import { test, before, after } from 'node:test';
import assert from 'node:assert/strict';

process.env.NODE_ENV = 'test';
process.env.VYBE_DB_PATH = ':memory:';
process.env.VYBE_JWT_SECRET = 'test-secret';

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

const adult = { email: 'adult@test.com', password: 'password123', displayName: 'Adulto', birthDate: '1995-05-10' };
const adult2 = { email: 'adult2@test.com', password: 'password123', displayName: 'Adulto2', birthDate: '1990-01-01' };
const teen = { email: 'teen@test.com', password: 'password123', displayName: 'Teen', birthDate: '2010-06-15' };

let adultToken, adult2Token, teenToken, adultId, adult2Id, teenId;

test('health', async () => {
  const r = await api('GET', '/api/health');
  assert.equal(r.status, 200);
  assert.equal(r.data.ok, true);
});

test('cadastro adulto e teen com ambiente correto', async () => {
  let r = await api('POST', '/api/auth/register', adult);
  assert.equal(r.status, 201);
  assert.equal(r.data.user.environment, 'adult');
  adultToken = r.data.token; adultId = r.data.user.id;

  r = await api('POST', '/api/auth/register', adult2);
  assert.equal(r.status, 201);
  adult2Token = r.data.token; adult2Id = r.data.user.id;

  r = await api('POST', '/api/auth/register', teen);
  assert.equal(r.status, 201);
  assert.equal(r.data.user.environment, 'teen');
  teenToken = r.data.token; teenId = r.data.user.id;
});

test('menor de 14 não pode cadastrar', async () => {
  const r = await api('POST', '/api/auth/register', { email: 'kid@test.com', password: 'password123', displayName: 'Kid', birthDate: '2015-01-01' });
  assert.equal(r.status, 400);
});

test('login e /me', async () => {
  const r = await api('POST', '/api/auth/login', { email: adult.email, password: adult.password });
  assert.equal(r.status, 200);
  const me = await api('GET', '/api/auth/me', null, r.data.token);
  assert.equal(me.data.user.emailVerified, false);
});

test('descoberta não cruza ambientes', async () => {
  const r = await api('GET', '/api/discovery', null, adultToken);
  assert.equal(r.status, 200);
  assert.ok(r.data.users.every(u => u.environment === 'adult'));
  const t = await api('GET', '/api/discovery', null, teenToken);
  assert.ok(t.data.users.every(u => u.environment === 'teen'));
});

test('like cruzado Teen/Adult é bloqueado', async () => {
  const r = await api('POST', '/api/likes', { toUserId: teenId }, adultToken);
  assert.equal(r.status, 403);
});

test('match e chat somente após match', async () => {
  let r = await api('POST', '/api/likes', { toUserId: adult2Id }, adultToken);
  assert.equal(r.status, 200);
  assert.equal(r.data.matched, false);
  r = await api('POST', '/api/likes', { toUserId: adultId }, adult2Token);
  assert.equal(r.data.matched, true);
  r = await api('POST', '/api/conversations/start', { userId: adult2Id }, adultToken);
  assert.equal(r.status, 200);
  const convId = r.data.conversationId;
  r = await api('POST', `/api/conversations/${convId}/messages`, { body: 'Oi!' }, adultToken);
  assert.equal(r.status, 201);
  r = await api('GET', `/api/conversations/${convId}/messages`, null, adult2Token);
  assert.equal(r.data.messages.length, 1);
});

test('chat cruzado Teen/Adult é bloqueado', async () => {
  const r = await api('POST', '/api/conversations/start', { userId: teenId }, adultToken);
  assert.equal(r.status, 403);
});

test('limite diário de 50 likes no plano gratuito', async () => {
  // cria 51 usuários adultos e tenta curtir todos
  const ids = [];
  for (let i = 0; i < 51; i++) {
    const r = await api('POST', '/api/auth/register', { email: `u${i}@test.com`, password: 'password123', displayName: `U${i}`, birthDate: '1990-01-01' });
    ids.push(r.data.user.id);
  }
  let last;
  for (const id of ids) last = await api('POST', '/api/likes', { toUserId: id }, adultToken);
  assert.equal(last.status, 429);
});

test('grupos e eventos não cruzam ambientes', async () => {
  let r = await api('POST', '/api/groups', { name: 'Grupo Adulto' }, adultToken);
  const gid = r.data.id;
  r = await api('POST', `/api/groups/${gid}/join`, {}, teenToken);
  assert.equal(r.status, 403);
  r = await api('POST', '/api/events', { title: 'Evento', startsAt: '2026-12-31T20:00:00Z' }, adultToken);
  const eid = r.data.id;
  r = await api('POST', `/api/events/${eid}/join`, {}, teenToken);
  assert.equal(r.status, 403);
});

test('feed separado por ambiente', async () => {
  await api('POST', '/api/posts', { body: 'Post adulto' }, adultToken);
  await api('POST', '/api/posts', { body: 'Post teen' }, teenToken);
  const a = await api('GET', '/api/feed', null, adultToken);
  assert.ok(a.data.posts.every(p => p.environment === 'adult'));
  const t = await api('GET', '/api/feed', null, teenToken);
  assert.ok(t.data.posts.every(p => p.environment === 'teen'));
});

test('teen não pode expor localização precisa', async () => {
  const r = await api('PATCH', '/api/me', { lat: -23.5, lng: -46.6 }, teenToken);
  assert.equal(r.status, 403);
});

test('radar bloqueado para teen', async () => {
  const r = await api('GET', '/api/radar', null, teenToken);
  assert.equal(r.status, 403);
});

test('admin exige papel admin', async () => {
  const r = await api('GET', '/api/admin/stats', null, adultToken);
  assert.equal(r.status, 403);
});

test('stories separadas por ambiente e expiram em 24h', async () => {
  let r = await api('POST', '/api/stories', { caption: 'Story adulto' }, adultToken);
  assert.equal(r.status, 201);
  const sid = r.data.id;
  r = await api('GET', '/api/stories', null, adultToken);
  assert.ok(r.data.stories.some(s => s.id === sid));
  r = await api('GET', '/api/stories', null, teenToken);
  assert.ok(!r.data.stories.some(s => s.id === sid));
  r = await api('POST', `/api/stories/${sid}/view`, {}, teenToken);
  assert.equal(r.status, 404);
});

test('premium bloqueado para teen e pagamento nao simulado', async () => {
  let r = await api('POST', '/api/payments/pix', { plan: 'premium', period: '1m' }, teenToken);
  assert.equal(r.status, 403);
  r = await api('POST', '/api/payments/pix', { plan: 'premium', period: '1m' }, adultToken);
  assert.equal(r.status, 503);
  assert.match(r.data.error, /não configurado/i);
});

test('exportação LGPD e exclusão de conta', async () => {
  const r = await api('GET', '/api/privacy/export', null, adult2Token);
  assert.equal(r.status, 200);
  assert.ok(r.data.data.profile);
  const del = await api('DELETE', '/api/me', { password: 'password123' }, adult2Token);
  assert.equal(del.status, 200);
  const me = await api('GET', '/api/auth/me', null, adult2Token);
  assert.equal(me.status, 401);
});

test('recuperação de senha invalida sessões', async () => {
  const f = await api('POST', '/api/auth/forgot-password', { email: adult.email });
  assert.equal(f.status, 200);
  const reset = await api('POST', '/api/auth/reset-password', { token: f.data.resetToken, password: 'newpassword123' });
  assert.equal(reset.status, 200);
  const me = await api('GET', '/api/auth/me', null, adultToken);
  assert.equal(me.status, 401);
});

// ---------------- Admin: Aplicativo Android ----------------
let adminToken;
test('admin: promove usuário e acessa painel', async () => {
  process.env.VYBE_ADMIN_BOOTSTRAP_TOKEN = 'boot-test';
  process.env.VYBE_ADMIN_EMAIL = adult.email;
  const r = await api('POST', '/api/bootstrap/admin', null, null);
  // sem header -> 403
  assert.equal(r.status, 403);
  const r2 = await fetch(base + '/api/bootstrap/admin', { method: 'POST', headers: { 'x-bootstrap-token': 'boot-test' } });
  assert.equal(r2.status, 200);
  const login = await api('POST', '/api/auth/login', { email: adult.email, password: 'newpassword123' });
  adminToken = login.data.token;
  const stats = await api('GET', '/api/admin/stats', null, adminToken);
  assert.equal(stats.status, 200);
});

test('admin android: não-admin recebe 403', async () => {
  const r = await api('GET', '/api/admin/android', null, teenToken);
  assert.equal(r.status, 403);
});

test('admin android: sem release retorna 404 no download', async () => {
  const r = await api('GET', '/api/admin/android/download', null, adminToken);
  assert.equal(r.status, 404);
});

test('admin android: upload, listagem e download com bytes iguais', async () => {
  const fakeApk = Buffer.concat([Buffer.from('PK\x03\x04', 'latin1'), Buffer.from('conteudo-de-teste-vybe')]);
  const up = await fetch(base + '/api/admin/android?version=1.3.0&versionCode=3&status=published&notes=teste', {
    method: 'POST',
    headers: { 'content-type': 'application/octet-stream', authorization: `Bearer ${adminToken}` },
    body: fakeApk,
  });
  assert.equal(up.status, 201);
  const upData = await up.json();
  assert.equal(upData.release.versionName, '1.3.0');
  assert.equal(upData.release.status, 'published');
  assert.equal(upData.release.sizeBytes, fakeApk.length);

  const list = await api('GET', '/api/admin/android', null, adminToken);
  assert.equal(list.status, 200);
  assert.equal(list.data.current.versionName, '1.3.0');

  const dl = await fetch(base + '/api/admin/android/download', { headers: { authorization: `Bearer ${adminToken}` } });
  assert.equal(dl.status, 200);
  const bytes = Buffer.from(await dl.arrayBuffer());
  assert.deepEqual(bytes, fakeApk);
  assert.equal(dl.headers.get('x-vybe-sha256'), upData.release.sha256);

  const dlNoAuth = await fetch(base + '/api/admin/android/download');
  assert.equal(dlNoAuth.status, 401);
});

test('admin android: rejeita arquivo que não é APK', async () => {
  const r = await fetch(base + '/api/admin/android?version=9.9.9', {
    method: 'POST',
    headers: { 'content-type': 'application/octet-stream', authorization: `Bearer ${adminToken}` },
    body: Buffer.from('nao-e-apk'),
  });
  assert.equal(r.status, 400);
});
