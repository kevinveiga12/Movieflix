/**
 * ── PERSISTÊNCIA DO BANCO SQLITE DO VYBE ────────────────────────────────────
 *
 * O container da Velixir é efêmero: o arquivo SQLite some a cada redeploy.
 * O VYBE roda dentro do processo do MovieFlix (subcaminho /vybe), e o
 * MovieFlix já tem um projeto Supabase com SERVICE ROLE KEY no ambiente.
 *
 * Aqui o banco do VYBE é espelhado no Supabase Storage, em um bucket PRÓPRIO
 * (`vybe`), com um objeto próprio (`vybe.db`). Nenhuma tabela, bucket ou dado
 * do MovieFlix é lido ou alterado — o VYBE só usa as credenciais de infra
 * (SUPABASE_URL + SUPABASE_SERVICE_ROLE_KEY) para guardar o SEU arquivo.
 *
 * Fluxo:
 *   1. No boot, antes de abrir o SQLite: baixa `vybe/vybe.db` (se existir)
 *      para VYBE_DB_PATH.
 *   2. Depois de abrir: a cada N segundos, se o arquivo mudou, faz
 *      `wal_checkpoint(TRUNCATE)` e envia o arquivo de volta.
 *   3. No encerramento (SIGTERM/SIGINT), faz um último envio.
 *
 * Sem credenciais Supabase, o VYBE continua funcionando em memória/disco
 * local, mas o health check informa `persistence: 'ephemeral'` — nunca finge
 * persistência que não existe.
 */
import fs from 'node:fs';
import path from 'node:path';

const BUCKET = process.env.VYBE_STORAGE_BUCKET || 'vybe';
const OBJECT = process.env.VYBE_STORAGE_OBJECT || 'vybe.db';

function supabaseConfig() {
  const url = (process.env.SUPABASE_URL || process.env.VITE_SUPABASE_URL || '').replace(/\/+$/, '');
  const key = process.env.SUPABASE_SERVICE_ROLE_KEY || '';
  return { url, key, configured: Boolean(url && key) };
}

export function persistenceMode() {
  const { configured } = supabaseConfig();
  const dbPath = process.env.VYBE_DB_PATH || '';
  if (dbPath === ':memory:') return 'memory';
  return configured ? 'supabase-storage' : 'ephemeral';
}

function dbFile() {
  return process.env.VYBE_DB_PATH || path.join(process.cwd(), 'data', 'vybe.db');
}

async function ensureBucket(url, key) {
  const res = await fetch(`${url}/storage/v1/bucket`, {
    method: 'POST',
    headers: {
      apikey: key,
      Authorization: `Bearer ${key}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify({ id: BUCKET, name: BUCKET, public: false, file_size_limit: 52428800 }),
  });
  // 400/409 = já existe; qualquer outro erro é ignorado (o upload dirá se falha)
  if (!res.ok && res.status !== 400 && res.status !== 409) {
    const t = await res.text().catch(() => '');
    console.warn('[vybe] bucket:', res.status, t.slice(0, 200));
  }
}

/** Baixa o banco do Storage para o disco local. Devolve true se restaurou. */
export async function restoreDb() {
  const { url, key, configured } = supabaseConfig();
  if (!configured) return false;
  const file = dbFile();
  if (file === ':memory:') return false;
  try {
    const res = await fetch(`${url}/storage/v1/object/${BUCKET}/${OBJECT}`, {
      headers: { apikey: key, Authorization: `Bearer ${key}` },
    });
    if (!res.ok) {
      if (res.status !== 404) console.warn('[vybe] restore:', res.status);
      return false;
    }
    const buf = Buffer.from(await res.arrayBuffer());
    if (buf.length < 16 || buf.slice(0, 15).toString('latin1') !== 'SQLite format 3') {
      console.warn('[vybe] restore: objeto remoto não é um SQLite válido — ignorado');
      return false;
    }
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.writeFileSync(file, buf);
    // Remove WAL/SHM antigos para não misturar com o arquivo restaurado.
    for (const suffix of ['-wal', '-shm']) {
      try { fs.rmSync(file + suffix, { force: true }); } catch {}
    }
    console.log(`[vybe] banco restaurado do Storage (${buf.length} bytes)`);
    return true;
  } catch (e) {
    console.warn('[vybe] restore falhou:', e?.message ?? e);
    return false;
  }
}

/** Envia o arquivo local para o Storage. */
export async function backupDb(db) {
  const { url, key, configured } = supabaseConfig();
  if (!configured) return false;
  const file = dbFile();
  if (file === ':memory:') return false;
  try {
    if (db) {
      try { db.pragma('wal_checkpoint(TRUNCATE)'); } catch {}
    }
    if (!fs.existsSync(file)) return false;
    const buf = fs.readFileSync(file);
    const res = await fetch(`${url}/storage/v1/object/${BUCKET}/${OBJECT}`, {
      method: 'POST',
      headers: {
        apikey: key,
        Authorization: `Bearer ${key}`,
        'Content-Type': 'application/octet-stream',
        'x-upsert': 'true',
      },
      body: buf,
    });
    if (!res.ok) {
      const t = await res.text().catch(() => '');
      console.warn('[vybe] backup:', res.status, t.slice(0, 200));
      return false;
    }
    return true;
  } catch (e) {
    console.warn('[vybe] backup falhou:', e?.message ?? e);
    return false;
  }
}

/**
 * Liga o espelhamento periódico. Só envia quando o arquivo mudou
 * (mtime/tamanho), para não gastar banda à toa.
 */
export function startSync(db, { intervalMs = Number(process.env.VYBE_SYNC_INTERVAL_MS || 15000) } = {}) {
  if (persistenceMode() !== 'supabase-storage') return null;
  const file = dbFile();
  let last = '';
  const stat = () => {
    try {
      const s = fs.statSync(file);
      return `${s.mtimeMs}:${s.size}`;
    } catch { return ''; }
  };
  last = stat();
  let busy = false;
  const tick = async () => {
    if (busy) return;
    const cur = stat();
    if (!cur || cur === last) return;
    busy = true;
    try {
      const ok = await backupDb(db);
      if (ok) last = stat();
    } finally { busy = false; }
  };
  const timer = setInterval(tick, intervalMs);
  timer.unref?.();
  const flush = () => { backupDb(db).catch(() => {}); };
  process.once('SIGTERM', flush);
  process.once('SIGINT', flush);
  return { tick, stop: () => clearInterval(timer) };
}

export { ensureBucket };
