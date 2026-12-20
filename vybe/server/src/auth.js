import crypto from 'node:crypto';
import jwt from 'jsonwebtoken';
import { db } from './db.js';

const JWT_SECRET = process.env.VYBE_JWT_SECRET || crypto.randomBytes(32).toString('hex');
if (!process.env.VYBE_JWT_SECRET) {
  console.warn('[vybe] VYBE_JWT_SECRET não definido — usando segredo efêmero (sessões caem ao reiniciar).');
}

export function hashToken(token) {
  return crypto.createHash('sha256').update(token).digest('hex');
}

export function signSession(user) {
  const token = jwt.sign({ sub: user.id, env: user.environment, role: user.role, jti: crypto.randomUUID() }, JWT_SECRET, { expiresIn: '30d' });
  db.prepare('INSERT INTO sessions (user_id, token_hash) VALUES (?, ?)').run(user.id, hashToken(token));
  return token;
}

export function revokeSession(token) {
  db.prepare('UPDATE sessions SET revoked_at = datetime(\'now\') WHERE token_hash = ?').run(hashToken(token));
}

export function revokeAllSessions(userId) {
  db.prepare('UPDATE sessions SET revoked_at = datetime(\'now\') WHERE user_id = ? AND revoked_at IS NULL').run(userId);
}

export function authRequired(req, res, next) {
  const header = req.headers.authorization || '';
  const token = header.startsWith('Bearer ') ? header.slice(7) : null;
  if (!token) return res.status(401).json({ error: 'Não autenticado' });
  try {
    const payload = jwt.verify(token, JWT_SECRET);
    const session = db.prepare('SELECT * FROM sessions WHERE token_hash = ? AND revoked_at IS NULL').get(hashToken(token));
    if (!session) return res.status(401).json({ error: 'Sessão inválida' });
    const user = db.prepare('SELECT * FROM users WHERE id = ?').get(payload.sub);
    if (!user) return res.status(401).json({ error: 'Usuário não encontrado' });
    if (user.status !== 'active') return res.status(403).json({ error: 'Conta ' + user.status });
    req.user = user;
    req.token = token;
    next();
  } catch {
    return res.status(401).json({ error: 'Token inválido ou expirado' });
  }
}

export function adminRequired(req, res, next) {
  if (!req.user || req.user.role !== 'admin') return res.status(403).json({ error: 'Acesso administrativo necessário' });
  next();
}

export function publicUser(u) {
  if (!u) return null;
  return {
    id: u.id,
    displayName: u.display_name,
    age: u.age,
    environment: u.environment,
    role: u.role,
    premium: !!u.premium,
    bio: u.bio,
    city: u.city,
    interests: JSON.parse(u.interests || '[]'),
    hobbies: JSON.parse(u.hobbies || '[]'),
    goal: u.goal,
    relationshipStatus: u.relationship_status,
    languages: JSON.parse(u.languages || '[]'),
    music: JSON.parse(u.music || '[]'),
    movies: JSON.parse(u.movies || '[]'),
    avatarUrl: u.avatar_url,
    photos: JSON.parse(u.photos || '[]'),
    showLocation: !!u.show_location,
    radarEnabled: !!u.radar_enabled,
    emailVerified: !!u.email_verified,
    phoneVerified: !!u.phone_verified,
    createdAt: u.created_at,
  };
}

export function sameEnvironment(a, b) {
  return a && b && a.environment === b.environment;
}
