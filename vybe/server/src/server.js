import express from 'express';
import cors from 'cors';
import path from 'node:path';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';
import { db } from './db.js';
import { startSync, persistenceMode } from './persist.js';
import authRoutes from './routes/auth.js';
import socialRoutes from './routes/social.js';
import adminRoutes from './routes/admin.js';
import paymentRoutes from './routes/payments.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));

/**
 * Caminho base opcional (ex.: "/vybe").
 *
 * Permite que o MESMO processo Node sirva o VYBE em um subcaminho isolado
 * (ex.: https://host/vybe) sem colidir com as rotas de outro projeto.
 * Vazio (padrão) = VYBE na raiz, como sempre foi.
 */
export function normalizeBasePath(raw) {
  const s = String(raw || '').trim();
  if (!s || s === '/') return '';
  return '/' + s.replace(/^\/+|\/+$/g, '');
}

export function createVybeApp({ basePath = process.env.VYBE_BASE_PATH || '' } = {}) {
  const BASE = normalizeBasePath(basePath);
  const app = express();
  app.disable('x-powered-by');
  app.use(cors());
  app.use(express.json({ limit: '1mb' }));

  // Cabeçalhos de segurança básicos (sem dependência externa)
  app.use((req, res, next) => {
    res.setHeader('X-Content-Type-Options', 'nosniff');
    res.setHeader('X-Frame-Options', 'DENY');
    res.setHeader('Referrer-Policy', 'strict-origin-when-cross-origin');
    res.setHeader('Permissions-Policy', 'geolocation=(self), camera=(), microphone=()');
    next();
  });

  const router = express.Router();

  // Rate limit simples em memória para rotas sensíveis de autenticação
  const authHits = new Map();
  const RATE_LIMITED_AUTH = ['/login', '/forgot-password', '/reset-password', '/phone/request', '/phone/verify', '/google'];
  router.use('/api/auth', (req, res, next) => {
    if (req.method !== 'POST' || !RATE_LIMITED_AUTH.includes(req.path)) return next();
    const key = `${req.ip}:${req.path}`;
    const now = Date.now();
    const entry = authHits.get(key) || { count: 0, reset: now + 60_000 };
    if (now > entry.reset) { entry.count = 0; entry.reset = now + 60_000; }
    entry.count += 1;
    authHits.set(key, entry);
    if (entry.count > 30) return res.status(429).json({ error: 'Muitas tentativas. Aguarde um minuto.' });
    next();
  });

  router.get('/api/health', (req, res) => res.json({ ok: true, service: 'vybe', version: '1.3.2', basePath: BASE || '/', persistence: persistenceMode() }));

  // Bootstrap do administrador principal: só funciona com VYBE_ADMIN_BOOTSTRAP_TOKEN definido
  router.post('/api/bootstrap/admin', (req, res) => {
    const token = process.env.VYBE_ADMIN_BOOTSTRAP_TOKEN;
    if (!token) return res.status(503).json({ error: 'Bootstrap não configurado' });
    if (req.headers['x-bootstrap-token'] !== token) return res.status(403).json({ error: 'Token inválido' });
    const email = (process.env.VYBE_ADMIN_EMAIL || 'veigakevin71@gmail.com').toLowerCase();
    const user = db.prepare('SELECT * FROM users WHERE email = ?').get(email);
    if (!user) return res.status(404).json({ error: 'Cadastre primeiro a conta com este e-mail' });
    db.prepare("UPDATE users SET role = 'admin' WHERE id = ?").run(user.id);
    res.json({ ok: true, userId: user.id });
  });

  router.use('/api/auth', authRoutes);
  router.use('/api', paymentRoutes);
  router.use('/api', socialRoutes);
  router.use('/api/admin', adminRoutes);

  // Servir o frontend buildado (web/dist) quando existir
  const dist = path.join(__dirname, '..', '..', 'web', 'dist');
  if (fs.existsSync(dist)) {
    router.use(express.static(dist));
    router.get('*', (req, res, next) => {
      if (req.path.startsWith('/api')) return next();
      res.sendFile(path.join(dist, 'index.html'));
    });
  }

  router.use((err, req, res, next) => {
    console.error('[vybe] erro:', err.message);
    res.status(500).json({ error: 'Erro interno' });
  });

  if (BASE) {
    app.use(BASE, router);
    // Raiz do host: não responde nada do VYBE fora do subcaminho.
    app.get('/', (_req, res) => res.status(404).json({ error: 'Not found' }));
  } else {
    app.use(router);
  }
  return app;
}

const app = createVybeApp();
// Espelha o SQLite no Supabase Storage (bucket próprio `vybe`) quando configurado.
try { startSync(db); } catch (e) { console.warn('[vybe] sync não iniciado:', e?.message ?? e); }

const PORT = process.env.PORT || 3000;
// Só sobe porta própria quando executado diretamente (`node src/server.js`).
// Quando importado pelo servidor do MovieFlix (mountVybe), quem escuta é o host.
const isDirectRun = (() => {
  try {
    return process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);
  } catch { return false; }
})();
if (process.env.NODE_ENV !== 'test' && isDirectRun) {
  app.listen(PORT, () => console.log(`[vybe] rodando na porta ${PORT}${process.env.VYBE_BASE_PATH ? ` em ${normalizeBasePath(process.env.VYBE_BASE_PATH)}` : ''}`));
}

export default app;
