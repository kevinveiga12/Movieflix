import React, { useEffect, useState, useCallback } from 'react';
import { createRoot } from 'react-dom/client';
import './styles.css';

const API = `${import.meta.env.BASE_URL.replace(/\/$/, '')}/api`;
let token = localStorage.getItem('vybe_token') || '';

async function api(path, opts = {}) {
  const r = await fetch(API + path, {
    method: opts.method || 'GET',
    headers: { 'content-type': 'application/json', ...(token ? { authorization: `Bearer ${token}` } : {}) },
    body: opts.body ? JSON.stringify(opts.body) : undefined,
  });
  const data = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(data.error || 'Erro na requisição');
  return data;
}

const Icon = ({ name }) => {
  const paths = {
    home: 'M3 10.5 12 3l9 7.5V21h-6v-6H9v6H3z',
    discover: 'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm0 4a6 6 0 1 1 0 12 6 6 0 0 1 0-12zm0 3a3 3 0 1 0 0 6 3 3 0 0 0 0-6z',
    chat: 'M4 4h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H8l-4 4V6a2 2 0 0 1 2-2z',
    groups: 'M16 11a4 4 0 1 0-8 0 4 4 0 0 0 8 0zm-8 9a6 6 0 0 1 12 0H8zM4 11a3 3 0 1 0 0-6 3 3 0 0 0 0 6zm0 2c-2 0-4 1-4 3v2h4v-2c0-1 .5-2 1.5-3H4z',
    profile: 'M12 12a5 5 0 1 0 0-10 5 5 0 0 0 0 10zm0 2c-5 0-9 2.5-9 5v1h18v-1c0-2.5-4-5-9-5z',
    sun: 'M12 17a5 5 0 1 0 0-10 5 5 0 0 0 0 10zm0-15v3m0 14v3M2 12h3m14 0h3M4.9 4.9l2.1 2.1m10 10 2.1 2.1M19.1 4.9 17 7m-10 10-2.1 2.1',
    moon: 'M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z',
    back: 'M15 18l-6-6 6-6',
    heart: 'M12 21s-7-4.5-9.5-9A5.5 5.5 0 0 1 12 6a5.5 5.5 0 0 1 9.5 6C19 16.5 12 21 12 21z',
    x: 'M6 6l12 12M18 6 6 18',
  };
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" width="22" height="22">
      <path d={paths[name] || paths.home} />
    </svg>
  );
};

function Avatar({ user, size = '' }) {
  const initial = (user?.displayName || '?').slice(0, 1).toUpperCase();
  return (
    <div className={`avatar ${size}`}>
      {user?.avatarUrl ? <img src={user.avatarUrl} alt="" /> : initial}
    </div>
  );
}

function Toast({ msg }) {
  if (!msg) return null;
  return <div className="toast">{msg}</div>;
}

// ---------------- Auth ----------------
function AuthScreen({ onAuth }) {
  const [mode, setMode] = useState('login');
  const [form, setForm] = useState({ email: '', password: '', displayName: '', birthDate: '' });
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [forgot, setForgot] = useState(false);

  const submit = async (e) => {
    e.preventDefault();
    setError(''); setBusy(true);
    try {
      if (forgot) {
        await api('/auth/forgot-password', { method: 'POST', body: { email: form.email } });
        setError('Se o e-mail existir, enviaremos o link de redefinição.');
        setBusy(false); return;
      }
      const data = mode === 'login'
        ? await api('/auth/login', { method: 'POST', body: { email: form.email, password: form.password } })
        : await api('/auth/register', { method: 'POST', body: form });
      token = data.token;
      localStorage.setItem('vybe_token', token);
      onAuth(data.user);
    } catch (err) { setError(err.message); }
    setBusy(false);
  };

  return (
    <div className="auth-wrap">
      <div className="auth-logo">
        <img src={`${import.meta.env.BASE_URL}logo.png`} alt="VYBE" className="auth-logo-img" />
        <p>Connect Your World</p>
      </div>
      {!forgot && (
        <div className="tabs">
          <button className={mode === 'login' ? 'active' : ''} onClick={() => setMode('login')}>Entrar</button>
          <button className={mode === 'register' ? 'active' : ''} onClick={() => setMode('register')}>Criar conta</button>
        </div>
      )}
      <form className="card" onSubmit={submit}>
        {mode === 'register' && !forgot && (
          <>
            <div className="field"><label>Nome</label><input value={form.displayName} onChange={e => setForm({ ...form, displayName: e.target.value })} required /></div>
            <div className="field"><label>Data de nascimento</label><input type="date" value={form.birthDate} onChange={e => setForm({ ...form, birthDate: e.target.value })} required /></div>
          </>
        )}
        <div className="field"><label>E-mail</label><input type="email" value={form.email} onChange={e => setForm({ ...form, email: e.target.value })} required /></div>
        {!forgot && <div className="field"><label>Senha</label><input type="password" value={form.password} onChange={e => setForm({ ...form, password: e.target.value })} required minLength={8} /></div>}
        {error && <div className="error-text">{error}</div>}
        <button className="btn" disabled={busy}>{busy ? 'Aguarde…' : forgot ? 'Enviar link' : mode === 'login' ? 'Entrar' : 'Criar conta'}</button>
        <button type="button" className="btn ghost" style={{ marginTop: 10 }} onClick={() => { setForgot(!forgot); setError(''); }}>
          {forgot ? 'Voltar ao login' : 'Esqueci minha senha'}
        </button>
      </form>
      <p className="muted" style={{ textAlign: 'center', marginTop: 18, fontSize: 12 }}>
        Ao continuar você concorda com os Termos e a Política de Privacidade (LGPD).
      </p>
    </div>
  );
}

// ---------------- Discovery ----------------
function Discovery({ user, toast }) {
  const [list, setList] = useState([]);
  const [idx, setIdx] = useState(0);
  const [loading, setLoading] = useState(true);

  const load = useCallback(async () => {
    setLoading(true);
    try { const d = await api('/discovery'); setList(d.users); setIdx(0); }
    catch (e) { toast(e.message); }
    setLoading(false);
  }, []);
  useEffect(() => { load(); }, [load]);

  const current = list[idx];
  const act = async (kind) => {
    if (!current) return;
    try {
      if (kind === 'pass') { setIdx(i => i + 1); return; }
      const d = await api('/likes', { method: 'POST', body: { toUserId: current.id, kind } });
      toast(d.matched ? 'É um match! 🎉' : 'Curtida enviada');
      setIdx(i => i + 1);
    } catch (e) { toast(e.message); }
  };

  if (loading) return <div className="empty">Carregando…</div>;
  if (!current) return (
    <div className="empty">
      <span className="emoji">✨</span>
      Você viu todos os perfis por agora.
      <div style={{ marginTop: 14 }}><button className="btn small" onClick={load}>Atualizar</button></div>
    </div>
  );

  return (
    <div>
      <div className="discovery-card">
        <div className="discovery-photo">
          {current.photos?.[0] ? <img src={current.photos[0]} alt="" /> : (current.displayName || '?').slice(0, 1).toUpperCase()}
        </div>
        <div className="discovery-info">
          <div className="row between">
            <h2>{current.displayName}, {current.age}</h2>
            <span className={`badge ${current.environment}`}>{current.environment === 'teen' ? 'TEEN' : 'ADULT'}</span>
          </div>
          {current.city && <div className="muted">📍 {current.city}</div>}
          {current.bio && <p style={{ margin: '10px 0 0', fontSize: 14 }}>{current.bio}</p>}
          <div className="chips">
            {[...(current.interests || []), ...(current.hobbies || [])].slice(0, 6).map((t, i) => <span className="chip" key={i}>{t}</span>)}
          </div>
        </div>
      </div>
      <div className="actions">
        <button className="btn pass" onClick={() => act('pass')}><Icon name="x" /></button>
        <button className="btn like" onClick={() => act('like')}><Icon name="heart" /></button>
      </div>
    </div>
  );
}

// ---------------- Matches / Chat ----------------
function Matches({ toast, onOpenChat }) {
  const [users, setUsers] = useState([]);
  useEffect(() => { api('/matches').then(d => setUsers(d.users)).catch(e => toast(e.message)); }, []);
  if (!users.length) return <div className="empty"><span className="emoji">💜</span>Nenhum match ainda. Curta perfis na Descoberta.</div>;
  return (
    <div className="card">
      {users.map(u => (
        <div className="list-item" key={u.id} onClick={() => onOpenChat(u)} style={{ cursor: 'pointer' }}>
          <Avatar user={u} />
          <div className="grow"><strong>{u.displayName}</strong><div className="muted">{u.age} anos</div></div>
          <span className="muted">Conversar →</span>
        </div>
      ))}
    </div>
  );
}

function ChatView({ user, other, onBack, toast }) {
  const [convId, setConvId] = useState(null);
  const [messages, setMessages] = useState([]);
  const [text, setText] = useState('');

  useEffect(() => {
    (async () => {
      try {
        const d = await api('/conversations/start', { method: 'POST', body: { userId: other.id } });
        setConvId(d.conversationId);
        const m = await api(`/conversations/${d.conversationId}/messages`);
        setMessages(m.messages);
      } catch (e) { toast(e.message); }
    })();
  }, [other.id]);

  const send = async (e) => {
    e.preventDefault();
    if (!text.trim() || !convId) return;
    try {
      await api(`/conversations/${convId}/messages`, { method: 'POST', body: { body: text } });
      setText('');
      const m = await api(`/conversations/${convId}/messages`);
      setMessages(m.messages);
    } catch (err) { toast(err.message); }
  };

  return (
    <div>
      <div className="row" style={{ marginBottom: 14 }}>
        <button className="icon-btn" onClick={onBack}><Icon name="back" /></button>
        <Avatar user={other} size="sm" />
        <strong>{other.displayName}</strong>
      </div>
      <div style={{ minHeight: 300 }}>
        {messages.map(m => (
          <div key={m.id} className={`chat-bubble ${m.senderId === user.id ? 'me' : 'them'}`}>{m.body}</div>
        ))}
      </div>
      <form className="chat-input" onSubmit={send}>
        <input value={text} onChange={e => setText(e.target.value)} placeholder="Escreva uma mensagem…" />
        <button className="btn small">Enviar</button>
      </form>
    </div>
  );
}

// ---------------- Stories ----------------
function Stories({ toast }) {
  const [stories, setStories] = useState([]);
  const [caption, setCaption] = useState('');
  const load = () => api('/stories').then(d => setStories(d.stories)).catch(e => toast(e.message));
  useEffect(() => { load(); }, []);
  const create = async (e) => {
    e.preventDefault();
    if (!caption.trim()) return;
    try { await api('/stories', { method: 'POST', body: { caption } }); setCaption(''); load(); toast('Story publicado (24h)'); }
    catch (err) { toast(err.message); }
  };
  return (
    <div className="card">
      <div className="section-title" style={{ marginTop: 0 }}>Stories</div>
      <div className="stories-row">
        {stories.map(s => (
          <button key={s.id} className="story-pill" onClick={async () => { await api(`/stories/${s.id}/view`, { method: 'POST' }); toast('Story visualizado'); }}>
            <Avatar user={{ displayName: s.display_name, avatarUrl: s.avatar_url }} size="sm" />
            <span>{(s.caption || 'Story').slice(0, 18)}</span>
          </button>
        ))}
        {!stories.length && <span className="muted">Nenhum story ativo.</span>}
      </div>
      <form className="row" style={{ marginTop: 10 }} onSubmit={create}>
        <input className="grow" value={caption} onChange={e => setCaption(e.target.value)} placeholder="Novo story (24h)…" />
        <button className="btn small">Publicar</button>
      </form>
    </div>
  );
}

// ---------------- Feed ----------------
function Feed({ user, toast }) {
  const [posts, setPosts] = useState([]);
  const [body, setBody] = useState('');
  const load = () => api('/feed').then(d => setPosts(d.posts)).catch(e => toast(e.message));
  useEffect(() => { load(); }, []);
  const publish = async (e) => {
    e.preventDefault();
    if (!body.trim()) return;
    try { await api('/posts', { method: 'POST', body: { body } }); setBody(''); load(); }
    catch (err) { toast(err.message); }
  };
  return (
    <div>
      <Stories toast={toast} />
      <form className="card" onSubmit={publish}>
        <div className="field" style={{ marginBottom: 8 }}>
          <textarea rows={2} placeholder="O que está acontecendo?" value={body} onChange={e => setBody(e.target.value)} />
        </div>
        <button className="btn small">Publicar</button>
      </form>
      {posts.map(p => (
        <div className="card" key={p.id}>
          <div className="row">
            <Avatar user={{ displayName: p.display_name, avatarUrl: p.avatar_url }} size="sm" />
            <div className="grow"><strong>{p.display_name}</strong><div className="muted">{new Date(p.created_at).toLocaleString('pt-BR')}</div></div>
          </div>
          <p style={{ margin: '10px 0' }}>{p.body}</p>
          <button className="btn ghost small" onClick={async () => { await api(`/posts/${p.id}/like`, { method: 'POST' }); load(); }}>♥ {p.likes}</button>
        </div>
      ))}
    </div>
  );
}

// ---------------- Groups & Events ----------------
function Groups({ toast }) {
  const [groups, setGroups] = useState([]);
  const [name, setName] = useState('');
  const load = () => api('/groups').then(d => setGroups(d.groups)).catch(e => toast(e.message));
  useEffect(() => { load(); }, []);
  const create = async (e) => {
    e.preventDefault();
    if (!name.trim()) return;
    try { await api('/groups', { method: 'POST', body: { name } }); setName(''); load(); }
    catch (err) { toast(err.message); }
  };
  return (
    <div>
      <form className="card" onSubmit={create}>
        <div className="field"><label>Criar grupo</label><input value={name} onChange={e => setName(e.target.value)} placeholder="Nome do grupo" /></div>
        <button className="btn small">Criar</button>
      </form>
      {groups.map(g => (
        <div className="card" key={g.id}>
          <div className="row between">
            <div><strong>{g.name}</strong><div className="muted">{g.description || 'Sem descrição'}</div></div>
            <button className="btn small" onClick={async () => { await api(`/groups/${g.id}/join`, { method: 'POST' }); toast('Entrou no grupo'); }}>Entrar</button>
          </div>
        </div>
      ))}
    </div>
  );
}

function Events({ toast }) {
  const [events, setEvents] = useState([]);
  const [form, setForm] = useState({ title: '', locationName: '', startsAt: '' });
  const load = () => api('/events').then(d => setEvents(d.events)).catch(e => toast(e.message));
  useEffect(() => { load(); }, []);
  const create = async (e) => {
    e.preventDefault();
    if (!form.title || !form.startsAt) return;
    try { await api('/events', { method: 'POST', body: form }); setForm({ title: '', locationName: '', startsAt: '' }); load(); }
    catch (err) { toast(err.message); }
  };
  return (
    <div>
      <form className="card" onSubmit={create}>
        <div className="field"><label>Novo evento</label><input value={form.title} onChange={e => setForm({ ...form, title: e.target.value })} placeholder="Título" /></div>
        <div className="field"><input value={form.locationName} onChange={e => setForm({ ...form, locationName: e.target.value })} placeholder="Local público" /></div>
        <div className="field"><input type="datetime-local" value={form.startsAt} onChange={e => setForm({ ...form, startsAt: e.target.value })} /></div>
        <button className="btn small">Criar evento</button>
      </form>
      {events.map(ev => (
        <div className="card" key={ev.id}>
          <div className="row between">
            <div><strong>{ev.title}</strong><div className="muted">{ev.location_name} · {new Date(ev.starts_at).toLocaleString('pt-BR')}</div></div>
            <button className="btn small" onClick={async () => { await api(`/events/${ev.id}/join`, { method: 'POST' }); toast('Presença confirmada'); }}>Participar</button>
          </div>
        </div>
      ))}
    </div>
  );
}

// ---------------- Profile ----------------
function Profile({ user, setUser, toast, onLogout }) {
  const [form, setForm] = useState({ bio: user.bio || '', city: user.city || '', goal: user.goal || '', interests: (user.interests || []).join(', ') });
  const save = async (e) => {
    e.preventDefault();
    try {
      const d = await api('/me', { method: 'PATCH', body: { ...form, interests: form.interests.split(',').map(s => s.trim()).filter(Boolean) } });
      setUser(d.user); toast('Perfil atualizado');
    } catch (err) { toast(err.message); }
  };
  return (
    <div>
      <div className="card" style={{ textAlign: 'center' }}>
        <Avatar user={user} size="lg" />
        <h2 style={{ margin: '10px 0 4px' }}>{user.displayName}</h2>
        <div className="muted">{user.age} anos · {user.environment === 'teen' ? 'VYBE TEEN' : 'VYBE ADULT'}</div>
        {user.premium && <span className="badge premium" style={{ marginTop: 8 }}>PREMIUM</span>}
      </div>
      <form className="card" onSubmit={save}>
        <div className="field"><label>Bio</label><textarea rows={2} value={form.bio} onChange={e => setForm({ ...form, bio: e.target.value })} /></div>
        <div className="field"><label>Cidade</label><input value={form.city} onChange={e => setForm({ ...form, city: e.target.value })} /></div>
        <div className="field"><label>Objetivo</label><input value={form.goal} onChange={e => setForm({ ...form, goal: e.target.value })} placeholder="Amizade, relacionamento…" /></div>
        <div className="field"><label>Interesses (separados por vírgula)</label><input value={form.interests} onChange={e => setForm({ ...form, interests: e.target.value })} /></div>
        <button className="btn">Salvar</button>
      </form>
      <PremiumCard user={user} toast={toast} />
      <PrivacyCard toast={toast} onLogout={onLogout} />
      <button className="btn secondary" style={{ marginTop: 12 }} onClick={onLogout}>Sair</button>
    </div>
  );
}

function PremiumCard({ user, toast }) {
  const [plans, setPlans] = useState(null);
  const [period, setPeriod] = useState('1m');
  const [charge, setCharge] = useState(null);
  const [busy, setBusy] = useState(false);
  useEffect(() => { api('/plans').then(d => setPlans(d)).catch(e => toast(e.message)); }, []);
  if (!plans) return null;
  const periods = plans.plans.premium.periods || [];
  const selected = periods.find(p => p.code === period);
  const subscribe = async () => {
    setBusy(true);
    try {
      const d = await api('/payments/pix', { method: 'POST', body: { plan: 'premium', period } });
      setCharge(d);
      toast('Cobrança Pix gerada');
    } catch (e) { toast(e.message); }
    setBusy(false);
  };
  const check = async () => {
    if (!charge) return;
    try {
      const d = await api(`/payments/${charge.paymentId}`);
      if (d.premium) { toast('Premium ativado!'); setCharge(null); }
      else toast('Pagamento ainda pendente');
    } catch (e) { toast(e.message); }
  };
  return (
    <div className="card">
      <div className="section-title" style={{ marginTop: 0 }}>Plano</div>
      <div className="muted" style={{ marginBottom: 8 }}>Atual: <strong>{plans.current === 'premium' ? 'Premium' : 'Gratuito'}</strong></div>
      {user.environment === 'teen' ? (
        <div className="muted">O ambiente Teen não possui plano pago.</div>
      ) : (
        <>
          <div className="chips">{plans.plans.premium.features.map((f, i) => <span className="chip" key={i}>{f}</span>)}</div>
          {plans.current !== 'premium' && (
            <>
              <div className="chips" style={{ marginTop: 10 }}>
                {periods.map(p => (
                  <button key={p.code} className={`chip ${period === p.code ? 'active' : ''}`} style={{ cursor: 'pointer', border: period === p.code ? '1px solid #7C5CFF' : undefined }} onClick={() => setPeriod(p.code)}>
                    {p.label} · R$ {(p.priceCents / 100).toFixed(2).replace('.', ',')}
                  </button>
                ))}
              </div>
              <button className="btn small" style={{ marginTop: 10 }} disabled={busy} onClick={subscribe}>
                {busy ? 'Gerando Pix…' : `Pagar com Pix${selected ? ' · R$ ' + (selected.priceCents / 100).toFixed(2).replace('.', ',') : ''}`}
              </button>
              {charge && (
                <div style={{ marginTop: 12 }}>
                  {charge.qrCodeBase64 && <img src={`data:image/png;base64,${charge.qrCodeBase64}`} alt="QR Code Pix" style={{ width: 180, height: 180, background: '#fff', borderRadius: 8 }} />}
                  {charge.qrCode && (
                    <div className="field" style={{ marginTop: 8 }}>
                      <label>Pix copia e cola</label>
                      <textarea rows={3} readOnly value={charge.qrCode} onFocus={e => e.target.select()} />
                    </div>
                  )}
                  <button className="btn ghost small" style={{ marginTop: 8 }} onClick={check}>Já paguei — verificar</button>
                </div>
              )}
            </>
          )}
        </>
      )}
    </div>
  );
}

function PrivacyCard({ toast, onLogout }) {
  const [password, setPassword] = useState('');
  const exportData = async () => {
    try {
      const d = await api('/privacy/export');
      const blob = new Blob([JSON.stringify(d.data, null, 2)], { type: 'application/json' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url; a.download = 'vybe-meus-dados.json'; a.click();
      URL.revokeObjectURL(url);
      toast('Dados exportados');
    } catch (e) { toast(e.message); }
  };
  const deleteAccount = async () => {
    if (!window.confirm('Excluir sua conta e todos os seus dados? Esta ação é irreversível.')) return;
    try { await api('/me', { method: 'DELETE', body: { password } }); toast('Conta excluída'); onLogout(); }
    catch (e) { toast(e.message); }
  };
  return (
    <div className="card">
      <div className="section-title" style={{ marginTop: 0 }}>Privacidade (LGPD)</div>
      <button className="btn ghost small" onClick={exportData}>Exportar meus dados</button>
      <div className="field" style={{ marginTop: 10 }}><label>Senha para excluir a conta</label><input type="password" value={password} onChange={e => setPassword(e.target.value)} /></div>
      <button className="btn secondary small" onClick={deleteAccount}>Excluir minha conta</button>
    </div>
  );
}


// ---------------- Admin: Aplicativo Android ----------------
function AdminAndroid({ toast }) {
  const [data, setData] = useState(null);
  const [busy, setBusy] = useState(false);
  const [form, setForm] = useState({ version: '', versionCode: '', notes: '', status: 'testing' });
  const [file, setFile] = useState(null);

  const load = useCallback(async () => {
    try { setData(await api('/admin/android')); }
    catch (e) { toast(e.message); }
  }, []);
  useEffect(() => { load(); }, [load]);

  const upload = async (e) => {
    e.preventDefault();
    if (!file) { toast('Selecione um arquivo .apk'); return; }
    if (!form.version.trim()) { toast('Informe a versão'); return; }
    setBusy(true);
    try {
      const qs = new URLSearchParams({ version: form.version.trim(), status: form.status, notes: form.notes || '' });
      if (form.versionCode) qs.set('versionCode', form.versionCode);
      const r = await fetch(`${API}/admin/android?${qs.toString()}`, {
        method: 'POST',
        headers: { 'content-type': 'application/octet-stream', ...(token ? { authorization: `Bearer ${token}` } : {}) },
        body: file,
      });
      const d = await r.json().catch(() => ({}));
      if (!r.ok) throw new Error(d.error || 'Falha no envio');
      toast('APK publicado');
      setForm({ version: '', versionCode: '', notes: '', status: 'testing' });
      setFile(null);
      load();
    } catch (err) { toast(err.message); }
    setBusy(false);
  };

  const download = async (id) => {
    try {
      const r = await fetch(`${API}/admin/android/download${id ? `?id=${id}` : ''}`, {
        headers: token ? { authorization: `Bearer ${token}` } : {},
      });
      if (!r.ok) { const d = await r.json().catch(() => ({})); throw new Error(d.error || 'Falha no download'); }
      const blob = await r.blob();
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url; a.download = `vybe-${data?.current?.versionName || 'app'}.apk`; a.click();
      URL.revokeObjectURL(url);
      toast('Download iniciado');
    } catch (err) { toast(err.message); }
  };

  const setStatus = async (id, status) => {
    try { await api(`/admin/android/${id}`, { method: 'PATCH', body: { status } }); load(); toast('Status atualizado'); }
    catch (e) { toast(e.message); }
  };

  const cur = data?.current;
  const fmtSize = (b) => b ? `${(b / 1024 / 1024).toFixed(2)} MB` : '—';
  const fmtDate = (d) => d ? new Date(d + 'Z').toLocaleString('pt-BR') : '—';

  return (
    <div>
      <div className="section-title" style={{ marginTop: 0 }}>Aplicativo Android</div>
      <div className="card">
        {cur ? (
          <>
            <div className="row between"><strong>Versão {cur.versionName}</strong><span className={`badge ${cur.status === 'published' ? 'premium' : ''}`}>{cur.status === 'published' ? 'PUBLICADA' : cur.status === 'testing' ? 'EM TESTE' : 'ARQUIVADA'}</span></div>
            <div className="muted" style={{ marginTop: 6 }}>Atualizado em {fmtDate(cur.createdAt)} · {fmtSize(cur.sizeBytes)}</div>
            {cur.versionCode && <div className="muted">versionCode {cur.versionCode}</div>}
            {cur.notes && <p style={{ margin: '8px 0 0', fontSize: 14 }}>{cur.notes}</p>}
            <div className="muted" style={{ fontSize: 11, wordBreak: 'break-all', marginTop: 6 }}>SHA-256: {cur.sha256}</div>
            <button className="btn small" style={{ marginTop: 10 }} onClick={() => download(cur.id)}>Baixar APK</button>
          </>
        ) : (
          <div className="muted">Nenhum APK disponível ainda. Envie um arquivo abaixo.</div>
        )}
      </div>

      <form className="card" onSubmit={upload}>
        <div className="section-title" style={{ marginTop: 0 }}>Publicar nova versão</div>
        <div className="field"><label>Versão</label><input value={form.version} onChange={e => setForm({ ...form, version: e.target.value })} placeholder="1.3.0" required /></div>
        <div className="field"><label>versionCode</label><input type="number" value={form.versionCode} onChange={e => setForm({ ...form, versionCode: e.target.value })} placeholder="3" /></div>
        <div className="field"><label>Notas</label><textarea rows={2} value={form.notes} onChange={e => setForm({ ...form, notes: e.target.value })} /></div>
        <div className="field"><label>Status</label>
          <select value={form.status} onChange={e => setForm({ ...form, status: e.target.value })}>
            <option value="testing">Em teste</option>
            <option value="published">Publicada</option>
          </select>
        </div>
        <div className="field"><label>Arquivo APK</label><input type="file" accept=".apk,application/vnd.android.package-archive" onChange={e => setFile(e.target.files?.[0] || null)} /></div>
        <button className="btn small" disabled={busy}>{busy ? 'Enviando…' : 'Enviar APK'}</button>
      </form>

      {data?.releases?.length > 0 && (
        <div className="card">
          <div className="section-title" style={{ marginTop: 0 }}>Histórico</div>
          {data.releases.map(r => (
            <div className="list-item" key={r.id}>
              <div className="grow">
                <strong>{r.versionName}</strong>
                <div className="muted">{fmtDate(r.createdAt)} · {fmtSize(r.sizeBytes)} · {r.status}</div>
              </div>
              <button className="btn ghost small" onClick={() => download(r.id)}>Baixar</button>
              {r.status !== 'published' && <button className="btn ghost small" onClick={() => setStatus(r.id, 'published')}>Publicar</button>}
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

// ---------------- App ----------------
function App() {
  const [user, setUser] = useState(null);
  const [loading, setLoading] = useState(true);
  const [tab, setTab] = useState('home');
  const [chatWith, setChatWith] = useState(null);
  const [toastMsg, setToastMsg] = useState('');
  const [theme, setTheme] = useState(localStorage.getItem('vybe_theme') || 'dark');

  const toast = (m) => { setToastMsg(m); setTimeout(() => setToastMsg(''), 2600); };

  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
    localStorage.setItem('vybe_theme', theme);
  }, [theme]);

  useEffect(() => {
    if (!token) { setLoading(false); return; }
    api('/auth/me').then(d => setUser(d.user)).catch(() => { token = ''; localStorage.removeItem('vybe_token'); }).finally(() => setLoading(false));
  }, []);

  const logout = async () => {
    try { await api('/auth/logout', { method: 'POST' }); } catch {}
    token = ''; localStorage.removeItem('vybe_token'); setUser(null);
  };

  if (loading) return <div className="app-shell"><div className="empty"><img src={`${import.meta.env.BASE_URL}logo.png`} alt="VYBE" className="loading-logo" /><div>Carregando…</div></div></div>;
  if (!user) return <div className="app-shell"><AuthScreen onAuth={setUser} /></div>;

  const tabs = [
    { id: 'home', label: 'Início', icon: 'home' },
    { id: 'discover', label: 'Descobrir', icon: 'discover' },
    { id: 'matches', label: 'Matches', icon: 'chat' },
    { id: 'feed', label: 'Feed', icon: 'groups' },
    { id: 'profile', label: 'Perfil', icon: 'profile' },
    ...(user.role === 'admin' ? [{ id: 'admin', label: 'Admin', icon: 'groups' }] : []),
  ];

  return (
    <div className="app-shell">
      <Toast msg={toastMsg} />
      <header className="topbar">
        <div className="brand">
          <img src={`${import.meta.env.BASE_URL}logo-192.png`} alt="VYBE" className="brand-logo" />
          <div>VYBE<small>Connect Your World</small></div>
        </div>
        <button className="icon-btn" onClick={() => setTheme(theme === 'dark' ? 'light' : 'dark')}>
          <Icon name={theme === 'dark' ? 'sun' : 'moon'} />
        </button>
      </header>
      <main className="content">
        {chatWith ? (
          <ChatView user={user} other={chatWith} onBack={() => setChatWith(null)} toast={toast} />
        ) : tab === 'home' && (
          <>
            <div className="card">
              <div className="row">
                <Avatar user={user} size="lg" />
                <div className="grow">
                  <h2 style={{ margin: 0 }}>Olá, {user.displayName}</h2>
                  <div className="muted">{user.environment === 'teen' ? 'Ambiente Teen · amizades e comunidades' : 'Ambiente Adult · conexões e relacionamentos'}</div>
                </div>
              </div>
            </div>
            <div className="section-title">Atalhos</div>
            <div className="card">
              <div className="list-item" onClick={() => setTab('discover')} style={{ cursor: 'pointer' }}><span>🔎</span><div className="grow"><strong>Descobrir perfis</strong></div><span className="muted">→</span></div>
              <div className="list-item" onClick={() => setTab('matches')} style={{ cursor: 'pointer' }}><span>💬</span><div className="grow"><strong>Conversas</strong></div><span className="muted">→</span></div>
              <div className="list-item" onClick={() => setTab('feed')} style={{ cursor: 'pointer' }}><span>📰</span><div className="grow"><strong>Feed</strong></div><span className="muted">→</span></div>
            </div>
            <div className="section-title">Comunidades</div>
            <Groups toast={toast} />
            <div className="section-title">Eventos</div>
            <Events toast={toast} />
          </>
        )}
        {!chatWith && tab === 'discover' && <Discovery user={user} toast={toast} />}
        {!chatWith && tab === 'matches' && <Matches toast={toast} onOpenChat={setChatWith} />}
        {!chatWith && tab === 'feed' && <Feed user={user} toast={toast} />}
        {!chatWith && tab === 'profile' && <Profile user={user} setUser={setUser} toast={toast} onLogout={logout} />}
        {!chatWith && tab === 'admin' && user.role === 'admin' && <AdminAndroid toast={toast} />}
      </main>
      {!chatWith && (
        <nav className="bottom-nav">
          {tabs.map(t => (
            <button key={t.id} className={`nav-item ${tab === t.id ? 'active' : ''}`} onClick={() => setTab(t.id)}>
              <Icon name={t.icon} />
              {t.label}
            </button>
          ))}
        </nav>
      )}
    </div>
  );
}

createRoot(document.getElementById('root')).render(<App />);
