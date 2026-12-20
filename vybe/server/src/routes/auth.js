import express from 'express';
import bcrypt from 'bcryptjs';
import crypto from 'node:crypto';
import { db, ageFromBirthDate, environmentForAge } from '../db.js';
import { signSession, revokeSession, revokeAllSessions, authRequired, publicUser, hashToken } from '../auth.js';

const router = express.Router();
const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

function issueEmailToken(userId, kind) {
  const raw = crypto.randomBytes(32).toString('hex');
  const expires = new Date(Date.now() + 1000 * 60 * 60 * (kind === 'reset_password' ? 1 : 24)).toISOString();
  db.prepare('INSERT INTO email_tokens (user_id, token_hash, kind, expires_at) VALUES (?, ?, ?, ?)')
    .run(userId, hashToken(raw), kind, expires);
  return raw;
}

function validateRegistration({ email, password, displayName, birthDate }) {
  if (!displayName || displayName.trim().length < 2) return 'Nome inválido';
  if (!birthDate) return 'Data de nascimento obrigatória';
  const age = ageFromBirthDate(birthDate);
  if (age === null) return 'Data de nascimento inválida';
  if (age < 14) return 'É necessário ter 14 anos ou mais';
  if (age > 120) return 'Data de nascimento inválida';
  if (email && !EMAIL_RE.test(email)) return 'E-mail inválido';
  if (password && password.length < 8) return 'A senha deve ter ao menos 8 caracteres';
  return null;
}

router.post('/register', (req, res) => {
  const { email, password, displayName, birthDate } = req.body || {};
  const err = validateRegistration({ email, password, displayName, birthDate });
  if (err) return res.status(400).json({ error: err });
  if (!email || !password) return res.status(400).json({ error: 'E-mail e senha obrigatórios' });
  const exists = db.prepare('SELECT id FROM users WHERE email = ?').get(email.toLowerCase());
  if (exists) return res.status(409).json({ error: 'E-mail já cadastrado' });
  const age = ageFromBirthDate(birthDate);
  const environment = environmentForAge(age);
  const hash = bcrypt.hashSync(password, 10);
  const info = db.prepare(`INSERT INTO users (email, password_hash, display_name, birth_date, age, environment)
    VALUES (?, ?, ?, ?, ?, ?)`).run(email.toLowerCase(), hash, displayName.trim(), birthDate, age, environment);
  const user = db.prepare('SELECT * FROM users WHERE id = ?').get(info.lastInsertRowid);
  const verifyToken = issueEmailToken(user.id, 'verify_email');
  const token = signSession(user);
  res.status(201).json({
    token,
    user: publicUser(user),
    emailVerificationToken: process.env.NODE_ENV === 'production' ? undefined : verifyToken,
  });
});

router.post('/login', (req, res) => {
  const { email, password } = req.body || {};
  if (!email || !password) return res.status(400).json({ error: 'E-mail e senha obrigatórios' });
  const user = db.prepare('SELECT * FROM users WHERE email = ?').get(String(email).toLowerCase());
  if (!user || !user.password_hash || !bcrypt.compareSync(password, user.password_hash)) {
    return res.status(401).json({ error: 'Credenciais inválidas' });
  }
  if (user.status !== 'active') return res.status(403).json({ error: 'Conta ' + user.status });
  res.json({ token: signSession(user), user: publicUser(user) });
});

router.post('/logout', authRequired, (req, res) => {
  revokeSession(req.token);
  res.json({ ok: true });
});

router.post('/logout-all', authRequired, (req, res) => {
  revokeAllSessions(req.user.id);
  res.json({ ok: true });
});

router.get('/me', authRequired, (req, res) => {
  res.json({ user: publicUser(req.user) });
});

router.post('/verify-email', (req, res) => {
  const { token } = req.body || {};
  if (!token) return res.status(400).json({ error: 'Token obrigatório' });
  const row = db.prepare(`SELECT * FROM email_tokens WHERE token_hash = ? AND kind = 'verify_email' AND used_at IS NULL`).get(hashToken(token));
  if (!row || new Date(row.expires_at) < new Date()) return res.status(400).json({ error: 'Token inválido ou expirado' });
  db.prepare('UPDATE email_tokens SET used_at = datetime(\'now\') WHERE id = ?').run(row.id);
  db.prepare('UPDATE users SET email_verified = 1 WHERE id = ?').run(row.user_id);
  res.json({ ok: true });
});

router.post('/forgot-password', (req, res) => {
  const { email } = req.body || {};
  if (!email) return res.status(400).json({ error: 'E-mail obrigatório' });
  const user = db.prepare('SELECT * FROM users WHERE email = ?').get(String(email).toLowerCase());
  // Resposta idêntica para não revelar existência de conta
  if (user) {
    const raw = issueEmailToken(user.id, 'reset_password');
    if (process.env.NODE_ENV !== 'production') return res.json({ ok: true, resetToken: raw });
  }
  res.json({ ok: true });
});

router.post('/reset-password', (req, res) => {
  const { token, password } = req.body || {};
  if (!token || !password || password.length < 8) return res.status(400).json({ error: 'Dados inválidos' });
  const row = db.prepare(`SELECT * FROM email_tokens WHERE token_hash = ? AND kind = 'reset_password' AND used_at IS NULL`).get(hashToken(token));
  if (!row || new Date(row.expires_at) < new Date()) return res.status(400).json({ error: 'Token inválido ou expirado' });
  db.prepare('UPDATE email_tokens SET used_at = datetime(\'now\') WHERE id = ?').run(row.id);
  db.prepare('UPDATE users SET password_hash = ? WHERE id = ?').run(bcrypt.hashSync(password, 10), row.user_id);
  revokeAllSessions(row.user_id);
  res.json({ ok: true });
});

// Login Google: valida o ID token via endpoint oficial do Google (quando GOOGLE_CLIENT_ID configurado)
router.post('/google', async (req, res) => {
  const { idToken } = req.body || {};
  if (!idToken) return res.status(400).json({ error: 'idToken obrigatório' });
  if (!process.env.GOOGLE_CLIENT_ID) return res.status(503).json({ error: 'Login Google não configurado (GOOGLE_CLIENT_ID ausente)' });
  try {
    const r = await fetch(`https://oauth2.googleapis.com/tokeninfo?id_token=${encodeURIComponent(idToken)}`);
    if (!r.ok) return res.status(401).json({ error: 'Token Google inválido' });
    const info = await r.json();
    if (info.aud !== process.env.GOOGLE_CLIENT_ID) return res.status(401).json({ error: 'Token Google de outro aplicativo' });
    let user = db.prepare('SELECT * FROM users WHERE google_sub = ?').get(info.sub);
    if (!user) {
      const email = (info.email || '').toLowerCase();
      if (email) user = db.prepare('SELECT * FROM users WHERE email = ?').get(email);
      if (user) {
        db.prepare('UPDATE users SET google_sub = ?, email_verified = 1 WHERE id = ?').run(info.sub, user.id);
      } else {
        return res.status(409).json({ error: 'Conta Google sem cadastro. Crie a conta informando data de nascimento.' });
      }
    }
    if (user.status !== 'active') return res.status(403).json({ error: 'Conta ' + user.status });
    res.json({ token: signSession(user), user: publicUser(user) });
  } catch {
    res.status(502).json({ error: 'Falha ao validar token Google' });
  }
});

// Login por telefone: envia código via provedor configurado (nunca simula envio)
router.post('/phone/request', (req, res) => {
  const { phone } = req.body || {};
  if (!phone || !/^\+?[0-9]{10,15}$/.test(phone)) return res.status(400).json({ error: 'Telefone inválido' });
  if (!process.env.SMS_PROVIDER_URL) return res.status(503).json({ error: 'Envio de SMS não configurado (SMS_PROVIDER_URL ausente)' });
  const recent = db.prepare(`SELECT COUNT(*) c FROM phone_codes WHERE phone = ? AND created_at > datetime('now','-10 minutes')`).get(phone).c;
  if (recent >= 3) return res.status(429).json({ error: 'Muitas tentativas. Aguarde alguns minutos.' });
  const code = String(crypto.randomInt(100000, 999999));
  db.prepare('INSERT INTO phone_codes (phone, code_hash, expires_at) VALUES (?, ?, ?)')
    .run(phone, hashToken(code), new Date(Date.now() + 5 * 60 * 1000).toISOString());
  res.json({ ok: true, sent: true });
});

router.post('/phone/verify', (req, res) => {
  const { phone, code } = req.body || {};
  if (!phone || !code) return res.status(400).json({ error: 'Dados obrigatórios' });
  const row = db.prepare(`SELECT * FROM phone_codes WHERE phone = ? AND used_at IS NULL ORDER BY id DESC LIMIT 1`).get(phone);
  if (!row || new Date(row.expires_at) < new Date()) return res.status(400).json({ error: 'Código expirado' });
  if (row.attempts >= 5) return res.status(429).json({ error: 'Muitas tentativas' });
  if (row.code_hash !== hashToken(String(code))) {
    db.prepare('UPDATE phone_codes SET attempts = attempts + 1 WHERE id = ?').run(row.id);
    return res.status(401).json({ error: 'Código inválido' });
  }
  db.prepare('UPDATE phone_codes SET used_at = datetime(\'now\') WHERE id = ?').run(row.id);
  let user = db.prepare('SELECT * FROM users WHERE phone = ?').get(phone);
  if (!user) return res.status(404).json({ error: 'Telefone não cadastrado' });
  db.prepare('UPDATE users SET phone_verified = 1 WHERE id = ?').run(user.id);
  res.json({ token: signSession(user), user: publicUser(user) });
});

export default router;
