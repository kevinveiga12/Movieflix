import express from 'express';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { db } from '../db.js';
import { authRequired, adminRequired, publicUser } from '../auth.js';

const router = express.Router();
router.use(authRequired, adminRequired);

function log(adminId, action, target, details) {
  db.prepare('INSERT INTO admin_logs (admin_id, action, target, details) VALUES (?, ?, ?, ?)').run(adminId, action, target, details);
}

router.get('/stats', (req, res) => {
  const stats = {
    users: db.prepare('SELECT COUNT(*) c FROM users').get().c,
    teens: db.prepare("SELECT COUNT(*) c FROM users WHERE environment = 'teen'").get().c,
    adults: db.prepare("SELECT COUNT(*) c FROM users WHERE environment = 'adult'").get().c,
    premium: db.prepare('SELECT COUNT(*) c FROM users WHERE premium = 1').get().c,
    openReports: db.prepare("SELECT COUNT(*) c FROM reports WHERE status = 'open'").get().c,
    posts: db.prepare('SELECT COUNT(*) c FROM posts').get().c,
    groups: db.prepare('SELECT COUNT(*) c FROM groups').get().c,
    events: db.prepare('SELECT COUNT(*) c FROM events').get().c,
  };
  res.json({ stats });
});

router.get('/users', (req, res) => {
  const q = String(req.query.q || '').trim();
  const rows = q
    ? db.prepare('SELECT * FROM users WHERE email LIKE ? OR display_name LIKE ? ORDER BY id DESC LIMIT 100').all(`%${q}%`, `%${q}%`)
    : db.prepare('SELECT * FROM users ORDER BY id DESC LIMIT 100').all();
  res.json({ users: rows.map(u => ({ ...publicUser(u), email: u.email, status: u.status })) });
});

router.post('/users/:id/status', (req, res) => {
  const { status } = req.body || {};
  if (!['active', 'suspended', 'banned'].includes(status)) return res.status(400).json({ error: 'Status inválido' });
  const target = db.prepare('SELECT * FROM users WHERE id = ?').get(req.params.id);
  if (!target) return res.status(404).json({ error: 'Usuário não encontrado' });
  if (target.role === 'admin' && status !== 'active') return res.status(403).json({ error: 'Não é possível suspender um administrador' });
  db.prepare('UPDATE users SET status = ? WHERE id = ?').run(status, target.id);
  log(req.user.id, 'user_status', `user:${target.id}`, status);
  res.json({ ok: true });
});

router.post('/users/:id/premium', (req, res) => {
  const { premium, until } = req.body || {};
  db.prepare('UPDATE users SET premium = ?, premium_until = ? WHERE id = ?').run(premium ? 1 : 0, until || null, req.params.id);
  log(req.user.id, 'user_premium', `user:${req.params.id}`, String(!!premium));
  res.json({ ok: true });
});

router.get('/reports', (req, res) => {
  const rows = db.prepare('SELECT * FROM reports ORDER BY id DESC LIMIT 200').all();
  res.json({ reports: rows });
});

router.post('/reports/:id/status', (req, res) => {
  const { status } = req.body || {};
  if (!['open', 'reviewing', 'resolved', 'dismissed'].includes(status)) return res.status(400).json({ error: 'Status inválido' });
  db.prepare('UPDATE reports SET status = ? WHERE id = ?').run(status, req.params.id);
  log(req.user.id, 'report_status', `report:${req.params.id}`, status);
  res.json({ ok: true });
});

router.get('/logs', (req, res) => {
  const rows = db.prepare('SELECT * FROM admin_logs ORDER BY id DESC LIMIT 200').all();
  res.json({ logs: rows });
});

// ---------------- Aplicativo Android ----------------
function apkDir() {
  if (process.env.VYBE_APK_DIR) return process.env.VYBE_APK_DIR;
  const dbPath = process.env.VYBE_DB_PATH || path.join(process.cwd(), 'data', 'vybe.db');
  const base = dbPath === ':memory:' ? path.join(process.cwd(), 'data') : path.dirname(dbPath);
  return path.join(base, 'apk');
}

function releaseView(r) {
  if (!r) return null;
  return {
    id: r.id,
    versionName: r.version_name,
    versionCode: r.version_code,
    status: r.status,
    notes: r.notes,
    filename: r.filename,
    sizeBytes: r.size_bytes,
    sha256: r.sha256,
    createdAt: r.created_at,
  };
}

router.get('/android', (req, res) => {
  const rows = db.prepare('SELECT * FROM app_releases ORDER BY id DESC LIMIT 50').all();
  const current = rows.find(r => r.status === 'published') || rows.find(r => r.status === 'testing') || null;
  res.json({ current: releaseView(current), releases: rows.map(releaseView) });
});

router.post('/android', express.raw({ type: 'application/octet-stream', limit: '150mb' }), (req, res) => {
  const versionName = String(req.query.version || req.headers['x-vybe-version'] || '').trim();
  const versionCodeRaw = req.query.versionCode || req.headers['x-vybe-version-code'];
  const notes = String(req.query.notes || req.headers['x-vybe-notes'] || '').slice(0, 2000);
  const status = String(req.query.status || 'testing');
  if (!versionName) return res.status(400).json({ error: 'Informe a versão (version)' });
  if (!['testing', 'published'].includes(status)) return res.status(400).json({ error: 'Status inválido' });
  const buf = req.body;
  if (!Buffer.isBuffer(buf) || buf.length < 4) return res.status(400).json({ error: 'Arquivo APK vazio ou inválido' });
  if (buf.slice(0, 2).toString('latin1') !== 'PK') return res.status(400).json({ error: 'O arquivo enviado não é um APK válido' });
  const versionCode = versionCodeRaw ? Number(versionCodeRaw) : null;
  if (versionCodeRaw && !Number.isInteger(versionCode)) return res.status(400).json({ error: 'versionCode inválido' });

  const dir = apkDir();
  fs.mkdirSync(dir, { recursive: true });
  const safeVersion = versionName.replace(/[^a-zA-Z0-9._-]/g, '_');
  const filename = `vybe-${safeVersion}-${Date.now()}.apk`;
  fs.writeFileSync(path.join(dir, filename), buf);
  const sha256 = crypto.createHash('sha256').update(buf).digest('hex');

  if (status === 'published') {
    db.prepare("UPDATE app_releases SET status = 'archived' WHERE status = 'published'").run();
  }
  const info = db.prepare(
    'INSERT INTO app_releases (version_name, version_code, status, notes, filename, size_bytes, sha256, uploaded_by) VALUES (?, ?, ?, ?, ?, ?, ?, ?)'
  ).run(versionName, versionCode, status, notes, filename, buf.length, sha256, req.user.id);
  log(req.user.id, 'android_release_upload', `release:${info.lastInsertRowid}`, `${versionName} ${status} ${buf.length}b`);
  const row = db.prepare('SELECT * FROM app_releases WHERE id = ?').get(info.lastInsertRowid);
  res.status(201).json({ release: releaseView(row) });
});

router.patch('/android/:id', (req, res) => {
  const { status } = req.body || {};
  if (!['testing', 'published', 'archived'].includes(status)) return res.status(400).json({ error: 'Status inválido' });
  const row = db.prepare('SELECT * FROM app_releases WHERE id = ?').get(req.params.id);
  if (!row) return res.status(404).json({ error: 'Release não encontrada' });
  if (status === 'published') {
    db.prepare("UPDATE app_releases SET status = 'archived' WHERE status = 'published' AND id != ?").run(row.id);
  }
  db.prepare('UPDATE app_releases SET status = ? WHERE id = ?').run(status, row.id);
  log(req.user.id, 'android_release_status', `release:${row.id}`, status);
  res.json({ release: releaseView(db.prepare('SELECT * FROM app_releases WHERE id = ?').get(row.id)) });
});

router.get('/android/download', (req, res) => {
  const id = req.query.id ? Number(req.query.id) : null;
  const row = id
    ? db.prepare('SELECT * FROM app_releases WHERE id = ?').get(id)
    : (db.prepare("SELECT * FROM app_releases WHERE status = 'published' ORDER BY id DESC LIMIT 1").get()
      || db.prepare("SELECT * FROM app_releases WHERE status = 'testing' ORDER BY id DESC LIMIT 1").get());
  if (!row) return res.status(404).json({ error: 'Nenhum APK disponível' });
  const file = path.join(apkDir(), path.basename(row.filename));
  if (!fs.existsSync(file)) return res.status(404).json({ error: 'Arquivo do APK não encontrado no servidor' });
  res.setHeader('X-Vybe-Sha256', row.sha256);
  res.download(file, `vybe-${row.version_name}.apk`);
});

export default router;
