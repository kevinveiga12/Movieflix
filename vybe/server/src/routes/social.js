import express from 'express';
import bcrypt from 'bcryptjs';
import { db } from '../db.js';
import { authRequired, publicUser, sameEnvironment } from '../auth.js';

const router = express.Router();
router.use(authRequired);

const DAILY_LIKE_LIMIT = 50;

function isBlocked(a, b) {
  return !!db.prepare('SELECT 1 FROM blocks WHERE (blocker = ? AND blocked = ?) OR (blocker = ? AND blocked = ?)').get(a, b, b, a);
}

function notify(userId, kind, body) {
  db.prepare('INSERT INTO notifications (user_id, kind, body) VALUES (?, ?, ?)').run(userId, kind, body);
}

// ---------- Perfil ----------
router.patch('/me', (req, res) => {
  const allowed = ['display_name', 'bio', 'city', 'goal', 'relationship_status', 'avatar_url', 'show_location', 'radar_enabled', 'lat', 'lng'];
  const jsonFields = ['interests', 'hobbies', 'languages', 'music', 'movies', 'photos'];
  const updates = [];
  const values = [];
  for (const k of allowed) {
    if (req.body[k] !== undefined) { updates.push(`${k} = ?`); values.push(req.body[k]); }
  }
  for (const k of jsonFields) {
    if (req.body[k] !== undefined) { updates.push(`${k} = ?`); values.push(JSON.stringify(req.body[k])); }
  }
  if (req.user.environment === 'teen') {
    // Teen: localização precisa nunca é armazenada
    const idx = updates.findIndex(u => u.startsWith('lat') || u.startsWith('lng'));
    if (idx >= 0) return res.status(403).json({ error: 'Localização precisa não é permitida no ambiente Teen' });
  }
  if (!updates.length) return res.json({ user: publicUser(req.user) });
  updates.push("updated_at = datetime('now')");
  values.push(req.user.id);
  db.prepare(`UPDATE users SET ${updates.join(', ')} WHERE id = ?`).run(...values);
  res.json({ user: publicUser(db.prepare('SELECT * FROM users WHERE id = ?').get(req.user.id)) });
});

router.get('/users/:id', (req, res) => {
  const target = db.prepare('SELECT * FROM users WHERE id = ?').get(req.params.id);
  if (!target || target.status !== 'active') return res.status(404).json({ error: 'Perfil não encontrado' });
  if (!sameEnvironment(req.user, target)) return res.status(404).json({ error: 'Perfil não encontrado' });
  if (isBlocked(req.user.id, target.id)) return res.status(404).json({ error: 'Perfil não encontrado' });
  res.json({ user: publicUser(target) });
});

// ---------- Descoberta (sempre filtrada por ambiente) ----------
router.get('/discovery', (req, res) => {
  const limit = Math.min(Number(req.query.limit) || 20, 50);
  const rows = db.prepare(`
    SELECT * FROM users
    WHERE environment = ? AND status = 'active' AND id != ?
      AND id NOT IN (SELECT to_user FROM likes WHERE from_user = ?)
      AND id NOT IN (SELECT blocked FROM blocks WHERE blocker = ?)
      AND id NOT IN (SELECT blocker FROM blocks WHERE blocked = ?)
    ORDER BY RANDOM() LIMIT ?
  `).all(req.user.environment, req.user.id, req.user.id, req.user.id, req.user.id, limit);
  res.json({ users: rows.map(publicUser) });
});

// ---------- Likes e matches ----------
router.post('/likes', (req, res) => {
  const { toUserId, kind = 'like' } = req.body || {};
  const target = db.prepare('SELECT * FROM users WHERE id = ?').get(toUserId);
  if (!target || target.status !== 'active') return res.status(404).json({ error: 'Perfil não encontrado' });
  if (!sameEnvironment(req.user, target)) return res.status(403).json({ error: 'Conexão entre ambientes diferentes não é permitida' });
  if (isBlocked(req.user.id, target.id)) return res.status(403).json({ error: 'Interação bloqueada' });
  if (kind === 'super' && !req.user.premium) return res.status(403).json({ error: 'Super Like é exclusivo do Premium' });
  if (!req.user.premium) {
    const today = db.prepare(`SELECT COUNT(*) c FROM likes WHERE from_user = ? AND date(created_at) = date('now')`).get(req.user.id).c;
    if (today >= DAILY_LIKE_LIMIT) return res.status(429).json({ error: 'Limite diário de 50 likes atingido' });
  }
  db.prepare('INSERT OR IGNORE INTO likes (from_user, to_user, kind) VALUES (?, ?, ?)').run(req.user.id, target.id, kind);
  const reciprocal = db.prepare('SELECT 1 FROM likes WHERE from_user = ? AND to_user = ?').get(target.id, req.user.id);
  let matched = false;
  if (reciprocal) {
    const [a, b] = [Math.min(req.user.id, target.id), Math.max(req.user.id, target.id)];
    db.prepare('INSERT OR IGNORE INTO matches (user_a, user_b) VALUES (?, ?)').run(a, b);
    matched = true;
    notify(target.id, 'match', 'Você tem um novo match!');
  } else {
    notify(target.id, 'like', 'Alguém curtiu seu perfil');
  }
  res.json({ ok: true, matched });
});

router.get('/likes/received', (req, res) => {
  const rows = db.prepare(`
    SELECT u.* FROM likes l JOIN users u ON u.id = l.from_user
    WHERE l.to_user = ? AND u.environment = ? AND u.status = 'active'
  `).all(req.user.id, req.user.environment);
  res.json({ users: rows.map(publicUser) });
});

router.get('/matches', (req, res) => {
  const rows = db.prepare(`
    SELECT u.* FROM matches m
    JOIN users u ON u.id = CASE WHEN m.user_a = ? THEN m.user_b ELSE m.user_a END
    WHERE (m.user_a = ? OR m.user_b = ?) AND u.environment = ?
  `).all(req.user.id, req.user.id, req.user.id, req.user.environment);
  res.json({ users: rows.map(publicUser) });
});

// ---------- Bloqueios ----------
router.post('/blocks', (req, res) => {
  const { userId } = req.body || {};
  if (!userId || Number(userId) === req.user.id) return res.status(400).json({ error: 'Usuário inválido' });
  db.prepare('INSERT OR IGNORE INTO blocks (blocker, blocked) VALUES (?, ?)').run(req.user.id, userId);
  res.json({ ok: true });
});

router.delete('/blocks/:userId', (req, res) => {
  db.prepare('DELETE FROM blocks WHERE blocker = ? AND blocked = ?').run(req.user.id, req.params.userId);
  res.json({ ok: true });
});

// ---------- Chat (somente mesmo ambiente e após match) ----------
function getOrCreateConversation(a, b) {
  const [x, y] = [Math.min(a, b), Math.max(a, b)];
  let conv = db.prepare('SELECT * FROM conversations WHERE user_a = ? AND user_b = ?').get(x, y);
  if (!conv) {
    const info = db.prepare('INSERT INTO conversations (user_a, user_b) VALUES (?, ?)').run(x, y);
    conv = db.prepare('SELECT * FROM conversations WHERE id = ?').get(info.lastInsertRowid);
  }
  return conv;
}

router.get('/conversations', (req, res) => {
  const rows = db.prepare(`
    SELECT c.*, u.id AS other_id, u.display_name, u.avatar_url, u.environment
    FROM conversations c
    JOIN users u ON u.id = CASE WHEN c.user_a = ? THEN c.user_b ELSE c.user_a END
    WHERE (c.user_a = ? OR c.user_b = ?) AND u.environment = ?
    ORDER BY c.created_at DESC
  `).all(req.user.id, req.user.id, req.user.id, req.user.environment);
  res.json({ conversations: rows.map(r => ({ id: r.id, other: { id: r.other_id, displayName: r.display_name, avatarUrl: r.avatar_url } })) });
});

router.get('/conversations/:id/messages', (req, res) => {
  const conv = db.prepare('SELECT * FROM conversations WHERE id = ?').get(req.params.id);
  if (!conv || (conv.user_a !== req.user.id && conv.user_b !== req.user.id)) return res.status(404).json({ error: 'Conversa não encontrada' });
  const otherId = conv.user_a === req.user.id ? conv.user_b : conv.user_a;
  const other = db.prepare('SELECT * FROM users WHERE id = ?').get(otherId);
  if (!sameEnvironment(req.user, other)) return res.status(403).json({ error: 'Conversa entre ambientes diferentes não é permitida' });
  const msgs = db.prepare('SELECT * FROM messages WHERE conversation_id = ? ORDER BY id ASC LIMIT 200').all(conv.id);
  db.prepare('UPDATE messages SET read_at = datetime(\'now\') WHERE conversation_id = ? AND sender_id != ? AND read_at IS NULL').run(conv.id, req.user.id);
  res.json({ messages: msgs.map(m => ({ id: m.id, senderId: m.sender_id, body: m.body, readAt: m.read_at, createdAt: m.created_at })) });
});

router.post('/conversations/:id/messages', (req, res) => {
  const conv = db.prepare('SELECT * FROM conversations WHERE id = ?').get(req.params.id);
  if (!conv || (conv.user_a !== req.user.id && conv.user_b !== req.user.id)) return res.status(404).json({ error: 'Conversa não encontrada' });
  const otherId = conv.user_a === req.user.id ? conv.user_b : conv.user_a;
  const other = db.prepare('SELECT * FROM users WHERE id = ?').get(otherId);
  if (!sameEnvironment(req.user, other)) return res.status(403).json({ error: 'Conversa entre ambientes diferentes não é permitida' });
  if (isBlocked(req.user.id, otherId)) return res.status(403).json({ error: 'Interação bloqueada' });
  const [a, b] = [Math.min(req.user.id, otherId), Math.max(req.user.id, otherId)];
  const matched = db.prepare('SELECT 1 FROM matches WHERE user_a = ? AND user_b = ?').get(a, b);
  if (!matched) return res.status(403).json({ error: 'Mensagens somente após Match' });
  const body = String(req.body?.body || '').trim();
  if (!body || body.length > 2000) return res.status(400).json({ error: 'Mensagem inválida' });
  const info = db.prepare('INSERT INTO messages (conversation_id, sender_id, body) VALUES (?, ?, ?)').run(conv.id, req.user.id, body);
  notify(otherId, 'message', 'Nova mensagem recebida');
  res.status(201).json({ id: info.lastInsertRowid });
});

router.post('/conversations/start', (req, res) => {
  const { userId } = req.body || {};
  const other = db.prepare('SELECT * FROM users WHERE id = ?').get(userId);
  if (!other || other.status !== 'active') return res.status(404).json({ error: 'Usuário não encontrado' });
  if (!sameEnvironment(req.user, other)) return res.status(403).json({ error: 'Conexão entre ambientes diferentes não é permitida' });
  if (isBlocked(req.user.id, other.id)) return res.status(403).json({ error: 'Interação bloqueada' });
  const [a, b] = [Math.min(req.user.id, other.id), Math.max(req.user.id, other.id)];
  const matched = db.prepare('SELECT 1 FROM matches WHERE user_a = ? AND user_b = ?').get(a, b);
  if (!matched) return res.status(403).json({ error: 'Mensagens somente após Match' });
  const conv = getOrCreateConversation(req.user.id, other.id);
  res.json({ conversationId: conv.id });
});

// ---------- Grupos ----------
router.get('/groups', (req, res) => {
  const rows = db.prepare('SELECT * FROM groups WHERE environment = ? ORDER BY id DESC LIMIT 100').all(req.user.environment);
  res.json({ groups: rows });
});

router.post('/groups', (req, res) => {
  const { name, description = '' } = req.body || {};
  if (!name || name.trim().length < 2) return res.status(400).json({ error: 'Nome inválido' });
  const info = db.prepare('INSERT INTO groups (name, description, environment, owner_id) VALUES (?, ?, ?, ?)')
    .run(name.trim(), description, req.user.environment, req.user.id);
  db.prepare('INSERT INTO group_members (group_id, user_id, role) VALUES (?, ?, ?)').run(info.lastInsertRowid, req.user.id, 'owner');
  res.status(201).json({ id: info.lastInsertRowid });
});

router.post('/groups/:id/join', (req, res) => {
  const g = db.prepare('SELECT * FROM groups WHERE id = ?').get(req.params.id);
  if (!g) return res.status(404).json({ error: 'Grupo não encontrado' });
  if (g.environment !== req.user.environment) return res.status(403).json({ error: 'Grupo de outro ambiente' });
  db.prepare('INSERT OR IGNORE INTO group_members (group_id, user_id) VALUES (?, ?)').run(g.id, req.user.id);
  res.json({ ok: true });
});

// ---------- Eventos ----------
router.get('/events', (req, res) => {
  const rows = db.prepare('SELECT * FROM events WHERE environment = ? ORDER BY starts_at ASC LIMIT 100').all(req.user.environment);
  res.json({ events: rows });
});

router.post('/events', (req, res) => {
  const { title, description = '', locationName = '', startsAt } = req.body || {};
  if (!title || !startsAt) return res.status(400).json({ error: 'Título e data obrigatórios' });
  const info = db.prepare('INSERT INTO events (title, description, environment, location_name, starts_at, owner_id) VALUES (?, ?, ?, ?, ?, ?)')
    .run(title, description, req.user.environment, locationName, startsAt, req.user.id);
  db.prepare('INSERT OR IGNORE INTO event_attendees (event_id, user_id) VALUES (?, ?)').run(info.lastInsertRowid, req.user.id);
  res.status(201).json({ id: info.lastInsertRowid });
});

router.post('/events/:id/join', (req, res) => {
  const e = db.prepare('SELECT * FROM events WHERE id = ?').get(req.params.id);
  if (!e) return res.status(404).json({ error: 'Evento não encontrado' });
  if (e.environment !== req.user.environment) return res.status(403).json({ error: 'Evento de outro ambiente' });
  db.prepare('INSERT OR IGNORE INTO event_attendees (event_id, user_id) VALUES (?, ?)').run(e.id, req.user.id);
  res.json({ ok: true });
});

// ---------- Feed ----------
router.get('/feed', (req, res) => {
  const rows = db.prepare(`
    SELECT p.*, u.display_name, u.avatar_url,
      (SELECT COUNT(*) FROM post_likes pl WHERE pl.post_id = p.id) AS likes
    FROM posts p JOIN users u ON u.id = p.author_id
    WHERE p.environment = ? AND u.status = 'active'
    ORDER BY p.id DESC LIMIT 50
  `).all(req.user.environment);
  res.json({ posts: rows });
});

router.post('/posts', (req, res) => {
  const { body, mediaUrl = '' } = req.body || {};
  if (!body || !body.trim()) return res.status(400).json({ error: 'Texto obrigatório' });
  const info = db.prepare('INSERT INTO posts (author_id, environment, body, media_url) VALUES (?, ?, ?, ?)')
    .run(req.user.id, req.user.environment, body.trim(), mediaUrl);
  res.status(201).json({ id: info.lastInsertRowid });
});

router.post('/posts/:id/like', (req, res) => {
  const p = db.prepare('SELECT * FROM posts WHERE id = ?').get(req.params.id);
  if (!p || p.environment !== req.user.environment) return res.status(404).json({ error: 'Publicação não encontrada' });
  db.prepare('INSERT OR IGNORE INTO post_likes (post_id, user_id) VALUES (?, ?)').run(p.id, req.user.id);
  res.json({ ok: true });
});

// ---------- Denúncias ----------
router.post('/reports', (req, res) => {
  const { targetType, targetId, reason, details = '' } = req.body || {};
  if (!targetType || !targetId || !reason) return res.status(400).json({ error: 'Dados obrigatórios' });
  const info = db.prepare('INSERT INTO reports (reporter_id, target_type, target_id, reason, details) VALUES (?, ?, ?, ?, ?)')
    .run(req.user.id, targetType, targetId, reason, details);
  res.status(201).json({ id: info.lastInsertRowid });
});

// ---------- Notificações ----------
router.get('/notifications', (req, res) => {
  const rows = db.prepare('SELECT * FROM notifications WHERE user_id = ? ORDER BY id DESC LIMIT 50').all(req.user.id);
  res.json({ notifications: rows });
});

router.post('/notifications/read', (req, res) => {
  db.prepare('UPDATE notifications SET read_at = datetime(\'now\') WHERE user_id = ? AND read_at IS NULL').run(req.user.id);
  res.json({ ok: true });
});

// ---------- Radar (somente Adult, com proteção de privacidade) ----------
router.get('/radar', (req, res) => {
  if (req.user.environment !== 'adult') return res.status(403).json({ error: 'Radar disponível apenas no ambiente Adult' });
  if (!req.user.show_location || !req.user.radar_enabled) return res.json({ users: [] });
  const rows = db.prepare(`
    SELECT * FROM users WHERE environment = 'adult' AND status = 'active' AND id != ?
      AND show_location = 1 AND radar_enabled = 1 AND lat IS NOT NULL AND lng IS NOT NULL
    LIMIT 50
  `).all(req.user.id);
  // Distância aproximada (arredondada para ~1km) — nunca localização exata
  const out = rows.map(u => {
    const dLat = (u.lat - req.user.lat) * 111;
    const dLng = (u.lng - req.user.lng) * 111 * Math.cos((req.user.lat * Math.PI) / 180);
    const km = Math.round(Math.sqrt(dLat * dLat + dLng * dLng));
    return { ...publicUser(u), distanceKm: Math.max(km, 1) };
  }).filter(u => u.distanceKm >= 1);
  res.json({ users: out });
});

// ---------- Stories (24h, separadas por ambiente) ----------
router.get('/stories', (req, res) => {
  const rows = db.prepare(`
    SELECT s.*, u.display_name, u.avatar_url,
      (SELECT COUNT(*) FROM story_views sv WHERE sv.story_id = s.id) AS views
    FROM stories s JOIN users u ON u.id = s.author_id
    WHERE s.environment = ? AND u.status = 'active' AND s.expires_at > datetime('now')
    ORDER BY s.id DESC LIMIT 50
  `).all(req.user.environment);
  res.json({ stories: rows });
});

router.post('/stories', (req, res) => {
  const { mediaUrl = '', caption = '' } = req.body || {};
  if (!mediaUrl && !caption.trim()) return res.status(400).json({ error: 'Informe mídia ou legenda' });
  const expires = new Date(Date.now() + 24 * 60 * 60 * 1000).toISOString();
  const info = db.prepare('INSERT INTO stories (author_id, environment, media_url, caption, expires_at) VALUES (?, ?, ?, ?, ?)')
    .run(req.user.id, req.user.environment, mediaUrl, caption.trim(), expires);
  res.status(201).json({ id: info.lastInsertRowid, expiresAt: expires });
});

router.post('/stories/:id/view', (req, res) => {
  const s = db.prepare('SELECT * FROM stories WHERE id = ?').get(req.params.id);
  if (!s || s.environment !== req.user.environment) return res.status(404).json({ error: 'Story não encontrado' });
  db.prepare('INSERT OR IGNORE INTO story_views (story_id, viewer_id) VALUES (?, ?)').run(s.id, req.user.id);
  res.json({ ok: true });
});

// ---------- Premium / assinaturas ----------
// Planos e cobrança Pix vivem em routes/payments.js (Mercado Pago, credenciais próprias do VYBE).
router.post('/subscriptions', (req, res) => {
  const { plan = 'premium' } = req.body || {};
  if (plan !== 'premium') return res.status(400).json({ error: 'Plano inválido' });
  if (req.user.environment === 'teen') return res.status(403).json({ error: 'Premium não está disponível no ambiente Teen' });
  return res.status(410).json({ error: 'Use POST /api/payments/pix para gerar a cobrança Pix do Premium.' });
});

router.get('/subscriptions', (req, res) => {
  const rows = db.prepare('SELECT * FROM subscriptions WHERE user_id = ? ORDER BY id DESC LIMIT 20').all(req.user.id);
  res.json({ subscriptions: rows });
});

// ---------- Privacidade / LGPD ----------
router.get('/privacy/export', (req, res) => {
  const u = req.user;
  const data = {
    exportedAt: new Date().toISOString(),
    profile: publicUser(u),
    email: u.email,
    phone: u.phone,
    posts: db.prepare('SELECT id, body, media_url, created_at FROM posts WHERE author_id = ?').all(u.id),
    messages: db.prepare('SELECT id, conversation_id, body, created_at FROM messages WHERE sender_id = ?').all(u.id),
    likesGiven: db.prepare('SELECT to_user, kind, created_at FROM likes WHERE from_user = ?').all(u.id),
    matches: db.prepare('SELECT user_a, user_b, created_at FROM matches WHERE user_a = ? OR user_b = ?').all(u.id, u.id),
    groups: db.prepare('SELECT g.id, g.name FROM groups g JOIN group_members gm ON gm.group_id = g.id WHERE gm.user_id = ?').all(u.id),
    events: db.prepare('SELECT e.id, e.title FROM events e JOIN event_attendees ea ON ea.event_id = e.id WHERE ea.user_id = ?').all(u.id),
    notifications: db.prepare('SELECT kind, body, created_at FROM notifications WHERE user_id = ?').all(u.id),
  };
  res.json({ data });
});

router.delete('/me', (req, res) => {
  const { password } = req.body || {};
  if (req.user.password_hash) {
    if (!password || !bcrypt.compareSync(password, req.user.password_hash)) {
      return res.status(401).json({ error: 'Senha incorreta' });
    }
  }
  db.prepare('DELETE FROM users WHERE id = ?').run(req.user.id);
  res.json({ ok: true, deleted: true });
});

export default router;
