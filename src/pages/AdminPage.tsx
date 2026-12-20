import { useEffect, useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import { useAuth } from '../context/AuthContext'
import { loadCatalog, getAll, invalidateHiddenCache } from '../lib/catalog'
import { CheckIcon, XIcon, SearchIcon, SettingsIcon, UserIcon, FilmIcon, KeyIcon, DownloadIcon, InfoIcon } from '../components/Icons'
import type { Title } from '../lib/types'
import { FreeTrialTab, PlanChangePanel } from '../components/AdminExtras'

type Tab = 'overview' | 'catalog' | 'users' | 'plans' | 'availability' | 'megaembed' | 'apps' | 'hidden' | 'trial'

interface Stats {
  users: number
  favorites: number
  history: number
  editedMovies: number
  editedSeries: number
  hidden: number
  updatedAt: string | null
}

/**
 * COBERTURA REAL DE QUALIDADE — os dois indicadores.
 *
 * ── POR QUE DOIS E NÃO UM ────────────────────────────────────────────────────
 *
 * "1080p ou superior" e "4K ou superior" respondem perguntas diferentes. Somar
 * os dois num número só esconderia que o 4K é uma fração pequena do 1080p.
 * Aqui cada um tem sua linha, seu percentual e sua barra.
 *
 * ── O QUE O PAINEL NÃO ESCONDE ───────────────────────────────────────────────
 *
 * `nao_medidos` aparece na tela. Um título que não pôde ser medido NÃO é
 * contado como coberto — e o painel diz quantos são, para que ninguém leia
 * "0%" como "não tem nada" nem "100%" como "tudo medido".
 */
interface Cobertura {
  gerado_em: string | null
  auditoria_disponivel: boolean
  meta_percentual: number
  indicador_a_1080p: { titulos: number; total: number; percentual: number; meta_atingida: boolean }
  indicador_b_4k: { titulos: number; total: number; percentual: number }
  filmes: {
    total: number
    cobertos_1080p: number
    cobertos_4k: number
    abaixo_1080p: number
    sem_fonte: number
    nao_medidos: number
    percentual_1080p: number
    percentual_4k: number
  }
  series: {
    total: number
    completas_1080p: number
    completas_4k: number
    parciais: number
    sem_fonte: number
    nao_medidas: number
    episodios_testados: number
    episodios_1080p: number
    percentual_1080p: number
    percentual_4k: number
    amostragem: string
  }
}

function Barra({ pct, cor }: { pct: number; cor: string }) {
  return (
    <div
      style={{
        height: 8,
        borderRadius: 999,
        background: 'rgba(255,255,255,0.09)',
        overflow: 'hidden',
        marginTop: 8,
      }}
    >
      <div
        style={{
          width: `${Math.min(100, Math.max(0, pct))}%`,
          height: '100%',
          background: cor,
          borderRadius: 999,
          transition: 'width .4s ease',
        }}
      />
    </div>
  )
}

function CoberturaPanel({ api }: { api: (p: string) => Promise<any> }) {
  const [c, setC] = useState<Cobertura | null>(null)
  const [erro, setErro] = useState<string | null>(null)

  useEffect(() => {
    let vivo = true
    api('/cobertura')
      .then((d) => { if (vivo) setC(d) })
      .catch((e) => { if (vivo) setErro((e as Error).message) })
    return () => { vivo = false }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  if (erro) {
    return (
      <div className="panel" style={{ marginTop: 20 }}>
        <div className="panel-title">Cobertura real de qualidade</div>
        <p className="panel-sub" style={{ marginBottom: 0 }}>Não foi possível carregar: {erro}</p>
      </div>
    )
  }
  if (!c) {
    return (
      <div className="panel" style={{ marginTop: 20 }}>
        <div className="panel-title">Cobertura real de qualidade</div>
        <p className="panel-sub" style={{ marginBottom: 0 }}>Medindo…</p>
      </div>
    )
  }

  const a = c.indicador_a_1080p
  const b = c.indicador_b_4k

  return (
    <div className="panel" style={{ marginTop: 20 }}>
      <div className="panel-title">Cobertura real de qualidade</div>
      <p className="panel-sub">
        Resolução medida no segmento de inicialização do stream — não é a etiqueta do fornecedor.
        {c.gerado_em && <> Auditoria de {new Date(c.gerado_em).toLocaleString('pt-BR')}.</>}
        {!c.auditoria_disponivel && (
          <> <strong>Sem arquivo de auditoria:</strong> os números abaixo contam apenas as fontes abertas.</>
        )}
      </p>

      <div className="grid" style={{ gridTemplateColumns: 'repeat(auto-fit,minmax(240px,1fr))' }}>
        <div>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline' }}>
            <span className="muted" style={{ fontSize: '0.82rem' }}>Indicador A · 1080p ou superior</span>
            <span style={{ fontWeight: 800, fontSize: '1.5rem' }}>{a.percentual}%</span>
          </div>
          <Barra pct={a.percentual} cor={a.meta_atingida ? '#22c55e' : '#f59e0b'} />
          <div className="muted" style={{ fontSize: '0.78rem', marginTop: 6 }}>
            {a.titulos.toLocaleString('pt-BR')} de {a.total.toLocaleString('pt-BR')} títulos · meta {c.meta_percentual}%{' '}
            {a.meta_atingida ? '✓ atingida' : '✗ não atingida'}
          </div>
        </div>

        <div>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline' }}>
            <span className="muted" style={{ fontSize: '0.82rem' }}>Indicador B · 4K ou superior</span>
            <span style={{ fontWeight: 800, fontSize: '1.5rem' }}>{b.percentual}%</span>
          </div>
          <Barra pct={b.percentual} cor="#3b82f6" />
          <div className="muted" style={{ fontSize: '0.78rem', marginTop: 6 }}>
            {b.titulos.toLocaleString('pt-BR')} de {b.total.toLocaleString('pt-BR')} títulos
          </div>
        </div>
      </div>

      <div className="grid" style={{ gridTemplateColumns: 'repeat(auto-fit,minmax(200px,1fr))', marginTop: 18 }}>
        {[
          ['Filmes', c.filmes.total],
          ['Filmes 1080p+', c.filmes.cobertos_1080p],
          ['Filmes 4K+', c.filmes.cobertos_4k],
          ['Filmes abaixo de 1080p', c.filmes.abaixo_1080p],
          ['Filmes sem fonte', c.filmes.sem_fonte],
          ['Filmes não medidos', c.filmes.nao_medidos],
          ['Séries', c.series.total],
          ['Séries completas 1080p+', c.series.completas_1080p],
          ['Séries completas 4K+', c.series.completas_4k],
          ['Séries parciais', c.series.parciais],
          ['Séries não medidas', c.series.nao_medidas],
          ['Episódios testados', c.series.episodios_testados],
          ['Episódios 1080p+', c.series.episodios_1080p],
        ].map(([label, valor]) => (
          <div key={String(label)}>
            <div style={{ fontSize: '1.25rem', fontWeight: 800 }}>
              {Number(valor).toLocaleString('pt-BR')}
            </div>
            <div className="muted" style={{ fontSize: '0.78rem' }}>{label}</div>
          </div>
        ))}
      </div>

      <p className="panel-sub" style={{ marginBottom: 0, marginTop: 14, fontSize: '0.78rem' }}>
        Séries: {c.series.amostragem}. Uma série só conta como completa quando todos os episódios
        testados estão em 1080p+.
      </p>
    </div>
  )
}

interface AdminUser {
  id: string
  email: string | null
  name: string | null
  is_admin: boolean
  created_at: string
}

/** Linha de plano editável no painel. */
interface PlanRow {
  code: string
  name: string
  price_cents: number
  discount_3m: number
  discount_12m: number
  is_active: boolean
}

/** Configuração vinda de /api/admin/plans (só o que o painel alterou). */
type PlanConfig = Record<
  string,
  { price_cents?: number; discount_3m?: number; discount_12m?: number; is_active?: boolean }
>

/**
 * Configuração canônica — precisa refletir DEFAULT_PLANS de
 * server/routes/plans.js. Serve só como valor inicial do formulário; o que vale
 * é o que o servidor devolve em /api/plans depois de salvar.
 */
const PLAN_DEFAULTS: PlanRow[] = [
  { code: 'basico', name: 'Básico', price_cents: 1990, discount_3m: 0.2, discount_12m: 0.5, is_active: true },
  { code: 'standard', name: 'Médio', price_cents: 2990, discount_3m: 0.2, discount_12m: 0.5, is_active: true },
  { code: 'premium', name: 'Premium', price_cents: 3990, discount_3m: 0.2, discount_12m: 0.5, is_active: true },
]

const PERIODS = [
  { code: '1m', label: '1 mês', days: 30 },
  { code: '3m', label: '3 meses', days: 90 },
  { code: '12m', label: '1 ano', days: 365 },
] as const

const brl = (cents: number) => `R$ ${(cents / 100).toFixed(2).replace('.', ',')}`

export function AdminPage() {
  const { user, profile, loading, session } = useAuth()
  const [tab, setTab] = useState<Tab>('overview')
  const [stats, setStats] = useState<Stats | null>(null)
  const [users, setUsers] = useState<AdminUser[]>([])
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const [ready, setReady] = useState(false)
  const [query, setQuery] = useState('')
  const [editing, setEditing] = useState<Title | null>(null)

  useEffect(() => {
    loadCatalog().then(() => setReady(true))
  }, [])

  const token = session?.access_token

  async function api(path: string, init?: RequestInit) {
    const res = await fetch(`/api/admin${path}`, {
      ...init,
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${token}`,
        ...(init?.headers ?? {}),
      },
    })
    const data = await res.json().catch(() => ({}))
    if (!res.ok) throw new Error(data.error ?? `Erro ${res.status}`)
    return data
  }

  async function loadAll() {
    try {
      const s = await api('/stats')
      setStats(s)
      const u = await api('/users?limit=100')
      setUsers(u.users ?? [])
    } catch (e) {
      setError((e as Error).message)
    }
  }

  useEffect(() => {
    if (!token || !profile?.is_admin) return
    void loadAll()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [token, profile?.is_admin])

  const results = useMemo(() => {
    if (!ready) return []
    const q = query.trim().toLowerCase()
    if (!q) return []
    return getAll()
      .filter((t) => t.title.toLowerCase().includes(q))
      .slice(0, 40)
  }, [ready, query])

  if (loading) {
    return (
      <div className="page">
        <div className="spinner-page">
          <div className="player-spinner" />
        </div>
      </div>
    )
  }

  if (!user) {
    return (
      <div className="page">
        <div className="empty">
          <div className="empty-icon">
            <UserIcon size={30} />
          </div>
          <h3>Entre para acessar o painel</h3>
          <p>O painel administrativo exige uma conta com permissão de administrador.</p>
          <Link to="/login" className="btn btn--primary">
            Entrar
          </Link>
        </div>
      </div>
    )
  }

  if (!profile?.is_admin) {
    return (
      <div className="page">
        <div className="empty">
          <div className="empty-icon">
            <XIcon size={30} />
          </div>
          <h3>Acesso restrito</h3>
          <p>
            Sua conta não tem permissão de administrador. A permissão é verificada no banco de
            dados (profiles.is_admin) e no servidor — não pode ser alterada pelo navegador.
          </p>
          <Link to="/" className="btn btn--outline">
            Voltar ao início
          </Link>
        </div>
      </div>
    )
  }

  return (
    <div className="page" style={{ paddingTop: 32 }}>
      <div className="section-head">
        <h1 className="section-title" style={{ fontSize: 'clamp(1.5rem,2.6vw,2.2rem)' }}>
          Painel administrativo
        </h1>
        <span className="badge badge--red">Administrador</span>
      </div>

      {error && <div className="alert alert--error">{error}</div>}
      {notice && (
        <div className="alert alert--success">
          <CheckIcon size={17} />
          <span>{notice}</span>
        </div>
      )}

      <div className="filters">
        {(
          [
            ['overview', 'Visão geral'],
            ['catalog', 'Catálogo'],
            ['users', 'Usuários'],
            ['plans', 'Planos'],
            ['availability', 'Disponibilidade'],
            ['hidden', 'Títulos ocultos'],
            ['megaembed', 'MegaEmbed'],
            ['apps', 'Aplicativos'],
            ['trial', 'Período grátis'],
          ] as const
        ).map(([k, label]) => (
          <button key={k} className={`chip ${tab === k ? 'active' : ''}`} onClick={() => setTab(k)}>
            {label}
          </button>
        ))}
      </div>

      {tab === 'overview' && (
        <>
          <div className="grid" style={{ gridTemplateColumns: 'repeat(auto-fit,minmax(180px,1fr))' }}>
            {[
              ['Usuários', stats?.users ?? '—'],
              ['Favoritos', stats?.favorites ?? '—'],
              ['Histórico', stats?.history ?? '—'],
              ['Filmes editados', stats?.editedMovies ?? '—'],
              ['Séries editadas', stats?.editedSeries ?? '—'],
              ['Ocultos', stats?.hidden ?? '—'],
            ].map(([label, value]) => (
              <div key={String(label)} className="panel" style={{ marginBottom: 0 }}>
                <div style={{ fontSize: '1.9rem', fontWeight: 800 }}>{value}</div>
                <div className="muted" style={{ fontSize: '0.82rem' }}>
                  {label}
                </div>
              </div>
            ))}
          </div>

          <CoberturaPanel api={api} />

          <div className="panel" style={{ marginTop: 20 }}>
            <div className="panel-title">Como o catálogo funciona</div>
            <p className="panel-sub" style={{ marginBottom: 0 }}>
              O catálogo base vem do TMDB (gerado por <code>scripts/gerar-catalogo.mjs</code>). As
              edições feitas aqui são gravadas em <code>server/data/catalog-overrides.json</code> e
              aplicadas por cima do catálogo base — sem alterar o banco de dados nem o Supabase.
              {stats?.updatedAt && (
                <>
                  <br />
                  Última alteração: {new Date(stats.updatedAt).toLocaleString('pt-BR')}
                </>
              )}
            </p>
          </div>
        </>
      )}

      {tab === 'catalog' && (
        <>
          <div className="search-bar" style={{ margin: '0 0 20px', maxWidth: '100%' }}>
            <SearchIcon size={20} />
            <input
              type="search"
              placeholder="Buscar título no catálogo para editar…"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
            />
          </div>

          {query && results.length === 0 && <p className="muted">Nenhum título encontrado.</p>}

          <div className="episode-list">
            {results.map((t) => (
              <div key={`${t.type}-${t.tmdb_id}`} className="episode" style={{ cursor: 'default' }}>
                <img
                  src={t.poster_url || '/icon-192.png'}
                  alt=""
                  style={{ width: 40, height: 58, objectFit: 'cover', borderRadius: 6, flexShrink: 0 }}
                />
                <div className="episode-info">
                  <div className="episode-title">{t.title}</div>
                  <div className="episode-sub">
                    {t.type === 'movie' ? 'Filme' : 'Série'} · {t.year} · {t.category}
                    {t.video_url ? ' · com fonte' : ' · sem fonte'}
                  </div>
                </div>
                <button className="btn btn--outline btn--sm" onClick={() => setEditing(t)}>
                  <SettingsIcon size={15} /> Editar
                </button>
              </div>
            ))}
          </div>

          {!query && (
            <div className="empty">
              <div className="empty-icon">
                <FilmIcon size={30} />
              </div>
              <h3>Busque um título</h3>
              <p>Digite o nome para editar metadados, adicionar fonte de vídeo ou ocultar do catálogo.</p>
            </div>
          )}
        </>
      )}

      {tab === 'users' && (
        <UsersTab
          users={users}
          api={api}
          onChanged={async (msg) => {
            setNotice(msg)
            await loadAll()
          }}
          onError={(m) => setError(m)}
          selfId={user.id}
        />
      )}

      {tab === 'availability' && <AvailabilityTab api={api} />}

      {tab === 'hidden' && (
        <HiddenTitlesTab
          api={api}
          onChanged={(msg) => {
            setNotice(msg)
            // O catálogo do site fica em cache no navegador; limpar aqui faz a
            // mudança aparecer na mesma sessão, sem recarregar a página.
            invalidateHiddenCache()
            void loadCatalog()
          }}
          onError={(m) => setError(m)}
        />
      )}

      {tab === 'megaembed' && <MegaEmbedTab api={api} />}

      {tab === 'apps' && <AppsTab token={token} />}

      {tab === 'trial' && (
        <FreeTrialTab
          api={api}
          onChanged={async (msg) => {
            setNotice(msg)
            await loadAll()
          }}
          onError={(m) => setError(m)}
        />
      )}

      {tab === 'plans' && (
        <PlansTab
          api={api}
          onSaved={(msg) => setNotice(msg)}
          onError={(m) => setError(m)}
        />
      )}

      {editing && (
        <EditModal
          title={editing}
          onClose={() => setEditing(null)}
          onSave={async (patch) => {
            await api(`/overrides/${editing.type === 'movie' ? 'movie' : 'series'}/${editing.tmdb_id}`, {
              method: 'PUT',
              body: JSON.stringify(patch),
            })
            setEditing(null)
            window.location.reload()
          }}
        />
      )}
    </div>
  )
}

/* ──────────────────────────────────────────────────────────────────────────
 * ABA PLANOS — preço mensal, descontos de 3 meses / 1 ano, ativar-desativar
 * ────────────────────────────────────────────────────────────────────────── */

/**
 * Disponibilidade do catálogo no provedor (MegaEmbed).
 *
 * O catálogo base tem 18.080 filmes e 8.093 séries, mas o MegaEmbed não entrega
 * todos. `scripts/gerar-disponibilidade-megaembed.mjs` cruza o nosso catálogo
 * com o catálogo oficial do provedor (`/api/movie` = 21.317 IDs,
 * `/api/series` = 7.741 IDs) e grava o resultado em
 * `public/filmes/megaembed-disponibilidade.json`; o servidor filtra o catálogo
 * por esse arquivo. Esta aba só mostra o resultado.
 */
/* ────────────────────────────────────────────────────────────────────────────
 * ABA APLICATIVOS — distribuição privada do app de TV
 *
 * O aplicativo de TV está em manutenção e saiu do site público. O APK continua
 * existindo, mas só é entregue por aqui: a rota `/api/admin/apps/tv/download`
 * exige o Bearer token de um administrador (validado no Supabase, com
 * `profiles.is_admin`). O arquivo fica em `storage/apps/`, fora de `public/`,
 * então não há URL estática que o entregue a mais ninguém.
 *
 * O download é feito por `fetch` com o cabeçalho Authorization e vira um blob —
 * um `<a href>` simples não carregaria o token e receberia 401.
 * ──────────────────────────────────────────────────────────────────────────── */

interface TvAppInfo {
  name: string
  version: string
  available: boolean
  sizeBytes: number
  updatedAt: string | null
  downloadUrl: string
}

function AppsTab({ token }: { token?: string }) {
  const [tv, setTv] = useState<TvAppInfo | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    if (!token) return
    fetch('/api/admin/apps/tv', {
      headers: { Authorization: `Bearer ${token}` },
      cache: 'no-store',
    })
      .then(async (r) => {
        const d = await r.json().catch(() => ({}))
        if (!r.ok) throw new Error(d.error ?? `Erro ${r.status}`)
        setTv(d as TvAppInfo)
      })
      .catch((e) => setError((e as Error).message))
  }, [token])

  async function downloadTv() {
    if (!token) return
    setBusy(true)
    setError(null)
    try {
      const res = await fetch('/api/admin/apps/tv/download', {
        headers: { Authorization: `Bearer ${token}` },
      })
      if (!res.ok) {
        const d = await res.json().catch(() => ({}))
        throw new Error(d.error ?? `Erro ${res.status}`)
      }
      const blob = await res.blob()
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = `movieflix-tv-${tv?.version ?? '1.0.8'}.apk`
      document.body.appendChild(a)
      a.click()
      a.remove()
      setTimeout(() => URL.revokeObjectURL(url), 10_000)
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const size = tv?.sizeBytes ? `${(tv.sizeBytes / 1048576).toFixed(1).replace('.', ',')} MB` : null
  // O botão só fica bloqueado quando o servidor CONFIRMA que o arquivo não
  // existe. Antes ele dependia de `tv?.available`, e como a rota de metadados
  // respondia 404 o estado ficava `null` para sempre — botão morto.
  const blocked = tv ? !tv.available : false

  return (
    <>
      <div className="alert alert--info">
        <InfoIcon size={18} />
        <span>
          Esta aba é a única forma de baixar o aplicativo de TV. Ele não aparece no site público
          e o arquivo não tem endereço estático — cada download passa pela verificação de
          administrador.
        </span>
      </div>

      {error && <div className="alert alert--error">{error}</div>}

      <SmartBotAiCard token={token} />

      <VybeCard token={token} />

      <div className="panel">
        <div className="row-between">
          <div>
            <div className="panel-title">📺 MovieFlix TV</div>
            <p className="panel-sub" style={{ marginBottom: 6 }}>
              Versão para Android TV, Google TV e TV Box. Distribuição restrita ao administrador
              enquanto o aplicativo está em manutenção.
            </p>
            <p className="muted" style={{ margin: 0, fontSize: '0.82rem' }}>
              {tv
                ? `Versão ${tv.version}${size ? ` · ${size}` : ''}${
                    tv.updatedAt ? ` · atualizado em ${new Date(tv.updatedAt).toLocaleString('pt-BR')}` : ''
                  }`
                : 'Carregando informações do arquivo…'}
            </p>
          </div>
          <span className={`badge ${tv?.available ? 'badge--outline' : 'badge--red'}`}>
            {tv ? (tv.available ? 'Disponível' : 'Arquivo ausente') : '—'}
          </span>
        </div>

        <div className="inline" style={{ marginTop: 14 }}>
          <button
            className="btn btn--primary"
            onClick={() => void downloadTv()}
            disabled={busy || blocked}
          >
            <DownloadIcon size={17} /> {busy ? 'Preparando…' : 'Baixar APK da TV'}
          </button>
        </div>
      </div>

      <InstagramPublisherCard token={token} />

      <SocialBotCard token={token} />

      <div className="panel">
        <div className="panel-title">Aplicativos públicos</div>
        <p className="panel-sub" style={{ marginBottom: 0 }}>
          Android e iPhone são distribuídos na página <code>/baixar-app</code>. Os dois carregam o
          site publicado, então qualquer alteração feita no site aparece neles na próxima
          abertura — sem gerar versão nova.
        </p>
      </div>
    </>
  )
}

/**
 * CARD DO PUBLICADOR EM LOTE DO INSTAGRAM.
 *
 * App privado: publica vários Reels de uma vez na conta da própria usuária.
 * O download passa por `/api/admin/apps/instagram/download`, que exige
 * `requireAdmin` no servidor — esconder o botão aqui não seria controle de
 * acesso, então o arquivo nem tem endereço estático.
 *
 * O botão só fica bloqueado quando o servidor CONFIRMA que o arquivo não
 * existe (`available: false`). Enquanto os metadados carregam, ele fica
 * habilitado — um 404 do servidor mostra a mensagem real em vez de um botão
 * morto sem explicação.
 */
interface InstagramAppInfo {
  name: string
  version: string
  versionCode: number
  available: boolean
  sizeBytes: number
  updatedAt: string | null
  downloadUrl: string
  /** Histórico de versões publicadas (mais recente primeiro). */
  history?: Array<{ version: string; versionCode: number; publishedAt: string | null; sizeBytes: number }>
}

/**
 * Situação da configuração do Meta no SERVIDOR.
 *
 * `hasAppSecret` é só um booleano — o valor do segredo nunca sai do processo.
 * Ele existe para o painel poder dizer "falta configurar a variável
 * META_APP_SECRET" em vez de deixar o administrador descobrir com um erro de
 * OAuth incompreensível na hora do login.
 */
interface InstagramConfigInfo {
  configured: boolean
  appId: string | null
  hasAppSecret: boolean
  redirectUri: string
  secretEnvVar: string
  appIdEnvVar: string
}

function InstagramPublisherCard({ token }: { token?: string }) {
  const [info, setInfo] = useState<InstagramAppInfo | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  // ── Configuração do Meta ──────────────────────────────────────────────────
  const [cfg, setCfg] = useState<InstagramConfigInfo | null>(null)
  const [appIdInput, setAppIdInput] = useState('')
  const [savingCfg, setSavingCfg] = useState(false)
  const [cfgMsg, setCfgMsg] = useState<string | null>(null)
  const [cfgErr, setCfgErr] = useState<string | null>(null)

  useEffect(() => {
    if (!token) return
    fetch('/api/admin/apps/instagram', {
      headers: { Authorization: `Bearer ${token}` },
      cache: 'no-store',
    })
      .then(async (r) => {
        const d = await r.json().catch(() => ({}))
        if (!r.ok) throw new Error(d.error ?? `Erro ${r.status}`)
        setInfo(d as InstagramAppInfo)
      })
      .catch((e) => setError((e as Error).message))
  }, [token])

  useEffect(() => {
    if (!token) return
    fetch('/api/admin/instagram/config', {
      headers: { Authorization: `Bearer ${token}` },
      cache: 'no-store',
    })
      .then(async (r) => {
        const d = await r.json().catch(() => ({}))
        if (!r.ok) throw new Error(d.error ?? `Erro ${r.status}`)
        setCfg(d as InstagramConfigInfo)
        setAppIdInput(d.appId ?? '')
      })
      .catch((e) => setCfgErr((e as Error).message))
  }, [token])

  /**
   * Grava o App ID no servidor.
   *
   * É esta ação que resolve o erro "App ID do Meta não configurado" — e ela
   * funciona para o APK JÁ INSTALADO, porque o app pergunta o App ID ao servidor
   * em tempo de execução. Não é preciso recompilar nem redistribuir nada.
   */
  async function saveConfig() {
    if (!token) return
    setSavingCfg(true)
    setCfgMsg(null)
    setCfgErr(null)
    try {
      const res = await fetch('/api/admin/instagram/config', {
        method: 'PUT',
        headers: {
          Authorization: `Bearer ${token}`,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({ appId: appIdInput.trim() }),
      })
      const d = await res.json().catch(() => ({}))
      if (!res.ok) throw new Error(d.error ?? `Erro ${res.status}`)
      setCfg((prev) =>
        prev
          ? { ...prev, configured: true, appId: d.appId, redirectUri: d.redirectUri }
          : prev,
      )
      setCfgMsg('App ID salvo. O app já instalado passa a usar este valor na próxima abertura.')
    } catch (e) {
      setCfgErr((e as Error).message)
    } finally {
      setSavingCfg(false)
    }
  }

  async function download() {
    if (!token) return
    setBusy(true)
    setError(null)
    try {
      const res = await fetch('/api/admin/apps/instagram/download', {
        headers: { Authorization: `Bearer ${token}` },
      })
      if (!res.ok) {
        const d = await res.json().catch(() => ({}))
        throw new Error(d.error ?? `Erro ${res.status}`)
      }
      const blob = await res.blob()
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = `instagram-publisher-${info?.version ?? '1.0.0'}.apk`
      document.body.appendChild(a)
      a.click()
      a.remove()
      setTimeout(() => URL.revokeObjectURL(url), 10_000)
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const size = info?.sizeBytes
    ? `${(info.sizeBytes / 1048576).toFixed(1).replace('.', ',')} MB`
    : null
  const blocked = info ? !info.available : false

  return (
    <div className="panel">
      <div className="row-between">
        <div>
          <div className="panel-title">📸 Publicador em Lote — Instagram</div>
          <p className="panel-sub" style={{ marginBottom: 6 }}>
            Publica vários Reels de uma vez na sua conta do Instagram: escolhe os vídeos da
            galeria, escreve uma legenda única e o app posta um por vez, na ordem, mostrando o
            andamento da fila.
          </p>
          <p className="muted" style={{ margin: 0, fontSize: '0.82rem' }}>
            {info
              ? `Versão ${info.version}${size ? ` · ${size}` : ''}${
                  info.updatedAt
                    ? ` · atualizado em ${new Date(info.updatedAt).toLocaleString('pt-BR')}`
                    : ''
                }`
              : 'Carregando informações do arquivo…'}
          </p>
        </div>
        <span className={`badge ${info?.available ? 'badge--outline' : 'badge--red'}`}>
          {info ? (info.available ? 'Disponível' : 'Arquivo ausente') : '—'}
        </span>
      </div>

      {error && (
        <div className="alert alert--error" style={{ marginTop: 12 }}>
          {error}
        </div>
      )}

      <div className="inline" style={{ marginTop: 14 }}>
        <button className="btn btn--primary" onClick={() => void download()} disabled={busy || blocked}>
          <DownloadIcon size={17} /> {busy ? 'Preparando…' : 'Baixar APK do publicador'}
        </button>
      </div>

      {/* ── CONFIGURAÇÃO DO META ─────────────────────────────────────────────
          Esta seção é a correção da causa raiz. Antes, o App ID era embutido na
          compilação e o APK publicado saiu sem ele — a tela travava em "App ID
          do Meta não configurado" e a única saída era recompilar. Agora o App ID
          é configuração de servidor: salvar aqui faz o app JÁ INSTALADO
          funcionar, sem novo APK. */}
      <div
        style={{
          marginTop: 18,
          paddingTop: 16,
          borderTop: '1px solid rgba(255,255,255,0.08)',
        }}
      >
        <div className="row-between" style={{ marginBottom: 8 }}>
          <div className="panel-title" style={{ fontSize: '0.95rem' }}>
            Conexão com o Instagram (Meta)
          </div>
          <span className={`badge ${cfg?.configured ? 'badge--outline' : 'badge--red'}`}>
            {cfg ? (cfg.configured ? 'Configurado' : 'Não configurado') : '—'}
          </span>
        </div>

        <p className="muted" style={{ marginTop: 0, marginBottom: 10, fontSize: '0.8rem' }}>
          O App ID fica no servidor e é lido pelo app em tempo de execução. Trocar de app no
          Meta não exige gerar um APK novo.
        </p>

        {cfgErr && (
          <div className="alert alert--error" style={{ marginBottom: 10 }}>
            {cfgErr}
          </div>
        )}
        {cfgMsg && (
          <div className="alert" style={{ marginBottom: 10 }}>
            {cfgMsg}
          </div>
        )}

        <label className="muted" style={{ fontSize: '0.78rem', display: 'block', marginBottom: 4 }}>
          App ID do Meta
        </label>
        <div className="inline" style={{ gap: 8 }}>
          <input
            className="input"
            value={appIdInput}
            onChange={(e) => setAppIdInput(e.target.value)}
            placeholder="Ex.: 1234567890123456"
            inputMode="numeric"
            style={{ flex: 1, minWidth: 200 }}
          />
          <button
            className="btn btn--primary"
            onClick={() => void saveConfig()}
            disabled={savingCfg || !appIdInput.trim()}
          >
            {savingCfg ? 'Salvando…' : 'Salvar App ID'}
          </button>
        </div>

        <div style={{ marginTop: 12, fontSize: '0.78rem' }} className="muted">
          <div>
            <strong>URL de retorno:</strong> <code>{cfg?.redirectUri ?? 'run.velixir.igpublisher://oauth'}</code>
          </div>
          <div style={{ marginTop: 4 }}>
            <strong>App Secret:</strong>{' '}
            {cfg?.hasAppSecret ? (
              <span style={{ color: '#7BE0A8' }}>configurado no servidor</span>
            ) : (
              <span style={{ color: '#FF9A9A' }}>
                ausente — defina a variável <code>{cfg?.secretEnvVar ?? 'META_APP_SECRET'}</code> no
                servidor
              </span>
            )}
          </div>
        </div>

        {/*
          O secret NÃO tem campo de entrada aqui de propósito: guardá-lo pelo
          painel significaria gravá-lo em disco e devolvê-lo em algum momento.
          Ele só entra por variável de ambiente do servidor.
        */}
        <p className="muted" style={{ marginTop: 10, marginBottom: 0, fontSize: '0.75rem' }}>
          O App Secret nunca é gravado pelo painel nem enviado ao navegador — ele existe apenas
          como variável de ambiente do servidor. Sem ele, o login não conclui.
        </p>
      </div>

      {/* ── HISTÓRICO DE VERSÕES ─────────────────────────────────────────────
          Preserva as versões anteriores em vez de sobrescrever o registro. O
          pedido exige histórico, e ele também serve de auditoria: dá para ver
          qual build estava no ar em cada data. */}
      {info?.history && info.history.length > 0 && (
        <div style={{ marginTop: 18, paddingTop: 16, borderTop: '1px solid rgba(255,255,255,0.08)' }}>
          <div className="panel-title" style={{ fontSize: '0.95rem', marginBottom: 8 }}>
            Histórico de versões
          </div>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
            {info.history.map((h, i) => (
              <div
                key={`${h.version}-${h.versionCode}-${i}`}
                className="row-between"
                style={{ fontSize: '0.8rem' }}
              >
                <span>
                  <strong>v{h.version}</strong>{' '}
                  <span className="muted">(code {h.versionCode})</span>
                  {i === 0 && (
                    <span className="badge badge--outline" style={{ marginLeft: 8 }}>
                      atual
                    </span>
                  )}
                </span>
                <span className="muted">
                  {h.publishedAt ? new Date(h.publishedAt).toLocaleString('pt-BR') : '—'}
                  {h.sizeBytes ? ` · ${(h.sizeBytes / 1048576).toFixed(1).replace('.', ',')} MB` : ''}
                </span>
              </div>
            ))}
          </div>
        </div>
      )}

      <p className="muted" style={{ marginTop: 12, marginBottom: 0, fontSize: '0.78rem' }}>
        Download restrito: o arquivo não tem endereço estático e cada download passa pela
        verificação de administrador no servidor. Usuário comum e acesso sem login recebem
        negativa.
      </p>
    </div>
  )
}

/**
 * CARD DO MOVIEFLIX SOCIAL BOT PRO.
 *
 * App privado de administração de contatos/mensagens do Instagram. O download
 * passa por `/api/admin/apps/socialbot/download`, que exige `requireAdmin` no
 * servidor — o arquivo vive em `storage/apps/`, fora de `public/`.
 */
interface SocialBotAppInfo {
  name: string
  version: string
  versionCode: number
  available: boolean
  sizeBytes: number
  updatedAt: string | null
  downloadUrl: string
  history?: Array<{ version: string; versionCode: number; publishedAt: string | null; sizeBytes: number }>
}

function SocialBotCard({ token }: { token?: string }) {
  const [info, setInfo] = useState<SocialBotAppInfo | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    if (!token) return
    fetch('/api/admin/apps/socialbot', {
      headers: { Authorization: `Bearer ${token}` },
      cache: 'no-store',
    })
      .then(async (r) => {
        const d = await r.json().catch(() => ({}))
        if (!r.ok) throw new Error(d.error ?? `Erro ${r.status}`)
        setInfo(d as SocialBotAppInfo)
      })
      .catch((e) => setError((e as Error).message))
  }, [token])

  async function download() {
    if (!token) return
    setBusy(true)
    setError(null)
    try {
      const res = await fetch('/api/admin/apps/socialbot/download', {
        headers: { Authorization: `Bearer ${token}` },
      })
      if (!res.ok) {
        const d = await res.json().catch(() => ({}))
        throw new Error(d.error ?? `Erro ${res.status}`)
      }
      const blob = await res.blob()
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = 'MovieFlix-Social-Bot-PRO.apk'
      document.body.appendChild(a)
      a.click()
      a.remove()
      setTimeout(() => URL.revokeObjectURL(url), 10_000)
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const size = info?.sizeBytes
    ? `${(info.sizeBytes / 1048576).toFixed(1).replace('.', ',')} MB`
    : null
  const blocked = info ? !info.available : false

  return (
    <div className="panel">
      <div className="row-between">
        <div>
          <div className="panel-title">🤖 MovieFlix Social Bot PRO</div>
          <p className="panel-sub" style={{ marginBottom: 6 }}>
            Aplicativo Android de administração de contatos, mensagens e divulgação do MovieFlix
            pelo Instagram. Login próprio (usuário e senha), importação de seguidores, automações
            permitidas, agendamentos e execução em segundo plano.
          </p>
          <p className="muted" style={{ margin: 0, fontSize: '0.82rem' }}>
            {info
              ? `Versão ${info.version}${size ? ` · ${size}` : ''}${
                  info.updatedAt
                    ? ` · atualizado em ${new Date(info.updatedAt).toLocaleString('pt-BR')}`
                    : ''
                }`
              : 'Carregando informações do arquivo…'}
          </p>
        </div>
        <span className={`badge ${info?.available ? 'badge--outline' : 'badge--red'}`}>
          {info ? (info.available ? 'Disponível' : 'Arquivo ausente') : '—'}
        </span>
      </div>

      {error && (
        <div className="alert alert--error" style={{ marginTop: 12 }}>
          {error}
        </div>
      )}

      <div className="inline" style={{ marginTop: 14 }}>
        <button className="btn btn--primary" onClick={() => void download()} disabled={busy || blocked}>
          <DownloadIcon size={17} /> {busy ? 'Preparando…' : 'Baixar APK do Social Bot PRO'}
        </button>
      </div>

      <div className="inline" style={{ marginTop: 10 }}>
        <Link to="/admin/socialbot" className="btn btn--outline">
          <KeyIcon size={17} /> Configurar acesso do Social Bot
        </Link>
      </div>

      <p className="muted" style={{ marginTop: 12, marginBottom: 0, fontSize: '0.78rem' }}>
        Download restrito: o arquivo não tem endereço estático e cada download passa pela
        verificação de administrador no servidor.
      </p>
    </div>
  )
}


/**
 * CARD DO VYBE.
 *
 * Aplicativo independente de relacionamento e amizades. O MovieFlix é apenas o
 * distribuidor do APK; o download passa por `/api/admin/apps/vybe/download`,
 * que exige `requireAdmin` no servidor. O arquivo vive em `storage/apps/`, fora
 * de `public/`, e não existe rota pública para ele.
 */
function VybeCard({ token }: { token?: string }) {
  const [info, setInfo] = useState<SocialBotAppInfo | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    if (!token) return
    fetch('/api/admin/apps/vybe', {
      headers: { Authorization: `Bearer ${token}` },
      cache: 'no-store',
    })
      .then(async (r) => {
        const d = await r.json().catch(() => ({}))
        if (!r.ok) throw new Error(d.error ?? `Erro ${r.status}`)
        setInfo(d as SocialBotAppInfo)
      })
      .catch((e) => setError((e as Error).message))
  }, [token])

  async function download() {
    if (!token) return
    setBusy(true)
    setError(null)
    try {
      const res = await fetch('/api/admin/apps/vybe/download', {
        headers: { Authorization: `Bearer ${token}` },
      })
      if (!res.ok) {
        const d = await res.json().catch(() => ({}))
        throw new Error(d.error ?? `Erro ${res.status}`)
      }
      const blob = await res.blob()
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = `VYBE-${info?.version ?? '1.3.2'}.apk`
      document.body.appendChild(a)
      a.click()
      a.remove()
      setTimeout(() => URL.revokeObjectURL(url), 10_000)
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const size = info?.sizeBytes
    ? `${(info.sizeBytes / 1048576).toFixed(1).replace('.', ',')} MB`
    : null
  const blocked = info ? !info.available : false

  return (
    <div
      className="panel"
      style={{
        borderColor: 'var(--mf-purple)',
        boxShadow: '0 0 0 1px var(--mf-purple), 0 10px 32px rgba(139,92,246,.25)',
      }}
    >
      <div className="row-between">
        <div>
          <div className="panel-title">💜 VYBE</div>
          <p className="panel-sub" style={{ marginBottom: 6 }}>
            Aplicativo independente de relacionamento e amizades.
          </p>
          <p className="muted" style={{ margin: 0, fontSize: '0.82rem' }}>
            {info
              ? `Versão ${info.version}${size ? ` · ${size}` : ''}${
                  info.updatedAt
                    ? ` · atualizado em ${new Date(info.updatedAt).toLocaleString('pt-BR')}`
                    : ''
                }`
              : 'Carregando informações do arquivo…'}
          </p>
        </div>
        <span className={`badge ${info?.available ? 'badge--outline' : 'badge--red'}`}>
          {info ? (info.available ? 'Disponível' : 'Arquivo ausente') : '—'}
        </span>
      </div>

      {error && (
        <div className="alert alert--error" style={{ marginTop: 12 }}>
          {error}
        </div>
      )}

      <div className="inline" style={{ marginTop: 14 }}>
        <button className="btn btn--primary" onClick={() => void download()} disabled={busy || blocked}>
          <DownloadIcon size={17} /> {busy ? 'Preparando…' : 'BAIXAR APK ANDROID'}
        </button>
      </div>

      <p className="muted" style={{ marginTop: 12, marginBottom: 0, fontSize: '0.78rem' }}>
        Download restrito: o arquivo não tem endereço estático e cada download passa pela
        verificação de administrador no servidor.
      </p>
    </div>
  )
}

/**
 * CARD DO SMART BOT AI INSTAGRAM.
 *
 * App Android independente (agente de automação visual). O MovieFlix é apenas
 * o distribuidor do APK; o download passa por
 * `/api/admin/apps/smartbot-ai/download`, que exige `requireAdmin`.
 */
function SmartBotAiCard({ token }: { token?: string }) {
  const [info, setInfo] = useState<SocialBotAppInfo | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    if (!token) return
    fetch('/api/admin/apps/smartbot-ai', {
      headers: { Authorization: `Bearer ${token}` },
      cache: 'no-store',
    })
      .then(async (r) => {
        const d = await r.json().catch(() => ({}))
        if (!r.ok) throw new Error(d.error ?? `Erro ${r.status}`)
        setInfo(d as SocialBotAppInfo)
      })
      .catch((e) => setError((e as Error).message))
  }, [token])

  async function download() {
    if (!token) return
    setBusy(true)
    setError(null)
    try {
      const res = await fetch('/api/admin/apps/smartbot-ai/download', {
        headers: { Authorization: `Bearer ${token}` },
      })
      if (!res.ok) {
        const d = await res.json().catch(() => ({}))
        throw new Error(d.error ?? `Erro ${res.status}`)
      }
      const blob = await res.blob()
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = 'Smart-Bot-AI-Instagram.apk'
      document.body.appendChild(a)
      a.click()
      a.remove()
      setTimeout(() => URL.revokeObjectURL(url), 10_000)
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const size = info?.sizeBytes
    ? `${(info.sizeBytes / 1048576).toFixed(1).replace('.', ',')} MB`
    : null
  const blocked = info ? !info.available : false

  return (
    <div
      className="panel"
      style={{
        borderColor: 'var(--mf-purple)',
        boxShadow: '0 0 0 1px var(--mf-purple), 0 10px 32px rgba(139,92,246,.25)',
      }}
    >
      <div className="row-between">
        <div>
          <div className="panel-title">🧠 Smart Bot AI Instagram</div>
          <p className="panel-sub" style={{ marginBottom: 6 }}>
            Agente de automação visual para Android: Smart Vision Engine, central de tarefas,
            Smart Reply AI, mensagens, marketing e conteúdo. App independente do MovieFlix.
          </p>
          <p className="muted" style={{ margin: 0, fontSize: '0.82rem' }}>
            {info
              ? `Versão ${info.version}${size ? ` · ${size}` : ''}${
                  info.updatedAt
                    ? ` · atualizado em ${new Date(info.updatedAt).toLocaleString('pt-BR')}`
                    : ''
                }`
              : 'Carregando informações do arquivo…'}
          </p>
        </div>
        <span className={`badge ${info?.available ? 'badge--outline' : 'badge--red'}`}>
          {info ? (info.available ? 'Disponível' : 'Arquivo ausente') : '—'}
        </span>
      </div>

      {error && (
        <div className="alert alert--error" style={{ marginTop: 12 }}>
          {error}
        </div>
      )}

      <div className="inline" style={{ marginTop: 14 }}>
        <button className="btn btn--primary" onClick={() => void download()} disabled={busy || blocked}>
          <DownloadIcon size={17} /> {busy ? 'Preparando…' : 'Baixar APK do Smart Bot AI'}
        </button>
      </div>

      <p className="muted" style={{ marginTop: 12, marginBottom: 0, fontSize: '0.78rem' }}>
        Download restrito: o arquivo não tem endereço estático e cada download passa pela
        verificação de administrador no servidor.
      </p>
    </div>
  )
}

/**
 * ABA "TÍTULOS OCULTOS" — a ferramenta manual do dono.
 *
 * ── Por que ela existe ─────────────────────────────────────────────────────
 * A verificação automática cruza o nosso catálogo com o catálogo do provedor,
 * mas só sabe o que o provedor DECLARA ter. Título que o provedor lista e que
 * mesmo assim abre a tela de erro ("Todas as fontes falharam") passa pela
 * verificação — foi o caso de "Visões de um Amor" (TMDB 1550338). Quem vê o
 * erro é o cliente, no aparelho dele; então o dono precisa de um botão.
 *
 * ── Como funciona ──────────────────────────────────────────────────────────
 * A busca usa `/api/admin/hidden/search`, que varre o catálogo BRUTO — inclui
 * o que já está oculto e o que está fora da listagem pública, senão o dono não
 * conseguiria reexibir nem corrigir um oculto por engano.
 *
 * Ocultar e reexibir gravam em `server/data/catalog-overrides.json` (campo
 * `hidden`). Nenhuma tabela nova, nenhuma migração, nada no Supabase. O filtro
 * é aplicado na leitura, então vale na hora no site, na TV e no app.
 *
 * O visual reaproveita as classes do painel (`panel`, `chip`, `episode`,
 * `btn`) — nada de CSS novo, nada de redesenho.
 */
function HiddenTitlesTab({
  api,
  onChanged,
  onError,
}: {
  api: (p: string, i?: RequestInit) => Promise<any>
  onChanged: (msg: string) => void
  onError: (msg: string) => void
}) {
  const [query, setQuery] = useState('')
  const [results, setResults] = useState<any[]>([])
  const [searching, setSearching] = useState(false)
  const [hidden, setHidden] = useState<any[]>([])
  const [loadingHidden, setLoadingHidden] = useState(true)
  const [busy, setBusy] = useState<string | null>(null)
  const [motivo, setMotivo] = useState('')
  const [target, setTarget] = useState<any | null>(null)
  const [verifying, setVerifying] = useState(false)
  const [verifyResult, setVerifyResult] = useState<any | null>(null)

  async function loadHidden() {
    setLoadingHidden(true)
    try {
      const data = await api('/hidden')
      setHidden(data.items ?? [])
    } catch (e) {
      onError((e as Error).message)
    } finally {
      setLoadingHidden(false)
    }
  }

  useEffect(() => {
    void loadHidden()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  // Busca com atraso de 350 ms: o catálogo tem 27 MB e não faz sentido disparar
  // uma requisição por tecla digitada.
  useEffect(() => {
    const q = query.trim()
    if (q.length < 2) {
      setResults([])
      return
    }
    setSearching(true)
    const timer = setTimeout(() => {
      api(`/hidden/search?q=${encodeURIComponent(q)}&limit=30`)
        .then((d) => setResults(d.items ?? []))
        .catch((e) => onError((e as Error).message))
        .finally(() => setSearching(false))
    }, 350)
    return () => clearTimeout(timer)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [query])

  async function ocultar(item: any) {
    setBusy(`${item.type}-${item.tmdb_id}`)
    try {
      await api('/hidden', {
        method: 'POST',
        body: JSON.stringify({
          tmdb_id: item.tmdb_id,
          type: item.type,
          title: item.title,
          poster_url: item.poster_url,
          motivo,
        }),
      })
      onChanged(`"${item.title}" foi ocultado do catálogo.`)
      setMotivo('')
      setTarget(null)
      setResults((prev) =>
        prev.map((r) =>
          r.tmdb_id === item.tmdb_id && r.type === item.type ? { ...r, hidden: true } : r,
        ),
      )
      await loadHidden()
    } catch (e) {
      onError((e as Error).message)
    } finally {
      setBusy(null)
    }
  }

  /**
   * Roda a verificação de reprodução NO SERVIDOR.
   *
   * O navegador não pode fazer isso: o embed é cross-origin e o Cloudflare
   * bloqueia o ambiente de build. O servidor de produção tenta abrir o embed de
   * cada título e só oculta o que o provedor responde como "sem fonte".
   *
   * `dry_run` primeiro: mostra o resultado sem gravar nada. O dono confere e só
   * então aplica. É a diferença entre "achei 200 quebrados" e "escondi 200".
   */
  async function verificar(dryRun: boolean) {
    setVerifying(true)
    setVerifyResult(null)
    try {
      const data = await api('/hidden/verify', {
        method: 'POST',
        body: JSON.stringify({ dry_run: dryRun, type: 'all' }),
      })
      setVerifyResult(data)
      if (!dryRun && data.ocultados > 0) {
        onChanged(`${data.ocultados} título(s) ocultado(s) pela verificação.`)
        await loadHidden()
      }
    } catch (e) {
      onError((e as Error).message)
    } finally {
      setVerifying(false)
    }
  }

  async function reexibir(item: any) {
    setBusy(`${item.type}-${item.tmdb_id}`)
    try {
      await api(`/hidden/${item.type}/${item.tmdb_id}`, { method: 'DELETE' })
      onChanged(`"${item.title || item.tmdb_id}" voltou a aparecer no catálogo.`)
      setResults((prev) =>
        prev.map((r) =>
          r.tmdb_id === item.tmdb_id && r.type === item.type ? { ...r, hidden: false } : r,
        ),
      )
      await loadHidden()
    } catch (e) {
      onError((e as Error).message)
    } finally {
      setBusy(null)
    }
  }

  return (
    <>
      <div className="panel">
        <div className="panel-title">Verificação automática</div>
        <p className="panel-sub">
          Abre o player de cada título no servidor e oculta os que o provedor responde como{' '}
          <strong>sem fonte</strong> — é o caso de títulos que mostram a tela de erro em vez do
          player. Roda no servidor porque o navegador não consegue ler o player de outro domínio.
        </p>
        <p className="panel-sub">
          <strong>Recomendado:</strong> rode primeiro a conferência (não grava nada), veja quantos
          apareceram e só depois aplique. Se o servidor estiver bloqueado pelo provedor, a
          verificação avisa e não oculta nada.
        </p>

        <div style={{ display: 'flex', gap: 10, flexWrap: 'wrap' }}>
          <button
            className="btn btn--outline btn--sm"
            disabled={verifying}
            onClick={() => void verificar(true)}
          >
            {verifying ? 'Verificando…' : 'Conferir (sem alterar)'}
          </button>
          <button
            className="btn btn--primary btn--sm"
            disabled={verifying}
            onClick={() => void verificar(false)}
          >
            {verifying ? 'Verificando…' : 'Verificar e ocultar os quebrados'}
          </button>
        </div>

        {verifying && (
          <p className="muted" style={{ marginTop: 12, marginBottom: 0 }}>
            Verificando o catálogo no servidor. Isso pode levar alguns minutos — não feche a página.
          </p>
        )}

        {verifyResult && (
          <div style={{ marginTop: 16 }}>
            {verifyResult.aviso && <div className="alert alert--error">{verifyResult.aviso}</div>}
            <div
              className="grid"
              style={{ gridTemplateColumns: 'repeat(auto-fit,minmax(150px,1fr))' }}
            >
              {[
                ['Verificados', verifyResult.verificado],
                ['Funcionam', verifyResult.funcionam],
                ['Quebrados', verifyResult.quebrados],
                ['Incerto', verifyResult.incertos],
                [verifyResult.dry_run ? 'Seriam ocultados' : 'Ocultados', verifyResult.ocultados],
              ].map(([label, value]) => (
                <div key={String(label)} className="panel" style={{ marginBottom: 0 }}>
                  <div style={{ fontSize: '1.6rem', fontWeight: 800 }}>{value}</div>
                  <div className="muted" style={{ fontSize: '0.8rem' }}>
                    {label}
                  </div>
                </div>
              ))}
            </div>

            {verifyResult.amostra_quebrados?.length > 0 && (
              <div style={{ marginTop: 14 }}>
                <div className="muted" style={{ fontSize: '0.85rem', marginBottom: 6 }}>
                  Exemplos de quebrados:
                </div>
                <div className="episode-sub">
                  {verifyResult.amostra_quebrados
                    .map((r: any) => `${r.title || r.tmdb_id} (${r.type === 'movie' ? 'filme' : 'série'})`)
                    .join(' · ')}
                </div>
              </div>
            )}
          </div>
        )}
      </div>

      <div className="panel">
        <div className="panel-title">Ocultar um título</div>
        <p className="panel-sub">
          Busque pelo nome. Use quando o título abre a tela de erro em vez do player — ele sai das
          listas, da busca, das categorias, dos destaques, do histórico e dos favoritos no site, no
          app de TV e no app normal. Nada é apagado: dá para reexibir a qualquer momento.
        </p>

        <div className="search-bar" style={{ margin: '0 0 16px', maxWidth: '100%' }}>
          <SearchIcon size={20} />
          <input
            type="search"
            placeholder="Buscar filme ou série pelo nome…"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
          />
        </div>

        {searching && <p className="muted">Buscando…</p>}
        {!searching && query.trim().length >= 2 && results.length === 0 && (
          <p className="muted">Nenhum título encontrado com esse nome.</p>
        )}

        <div className="episode-list">
          {results.map((t) => {
            const key = `${t.type}-${t.tmdb_id}`
            const isBusy = busy === key
            return (
              <div key={key} className="episode" style={{ cursor: 'default' }}>
                <img
                  src={t.poster_url || '/icon-192.png'}
                  alt=""
                  style={{ width: 40, height: 58, objectFit: 'cover', borderRadius: 6, flexShrink: 0 }}
                />
                <div className="episode-info">
                  <div className="episode-title">{t.title}</div>
                  <div className="episode-sub">
                    {t.type === 'movie' ? 'Filme' : 'Série'} · {t.year || '—'}
                    {t.category ? ` · ${t.category}` : ''} · TMDB {t.tmdb_id}
                  </div>
                </div>
                {t.hidden ? (
                  <span className="badge badge--red" style={{ flexShrink: 0 }}>
                    Oculto
                  </span>
                ) : target && target.tmdb_id === t.tmdb_id && target.type === t.type ? (
                  <div style={{ display: 'flex', gap: 8, alignItems: 'center', flexShrink: 0 }}>
                    <input
                      type="text"
                      placeholder="Motivo (opcional)"
                      value={motivo}
                      onChange={(e) => setMotivo(e.target.value)}
                      style={{
                        padding: '8px 10px',
                        borderRadius: 8,
                        border: '1px solid var(--border, #333)',
                        background: 'transparent',
                        color: 'inherit',
                        width: 190,
                      }}
                    />
                    <button
                      className="btn btn--primary btn--sm"
                      disabled={isBusy}
                      onClick={() => void ocultar(t)}
                    >
                      {isBusy ? 'Ocultando…' : 'Confirmar'}
                    </button>
                    <button
                      className="btn btn--outline btn--sm"
                      onClick={() => {
                        setTarget(null)
                        setMotivo('')
                      }}
                    >
                      Cancelar
                    </button>
                  </div>
                ) : (
                  <button
                    className="btn btn--outline btn--sm"
                    style={{ flexShrink: 0 }}
                    onClick={() => {
                      setTarget(t)
                      setMotivo('')
                    }}
                  >
                    <XIcon size={15} /> Ocultar
                  </button>
                )}
              </div>
            )
          })}
        </div>
      </div>

      <div className="panel" style={{ marginTop: 20 }}>
        <div className="panel-title">
          Títulos ocultos {hidden.length > 0 && <span className="muted">({hidden.length})</span>}
        </div>
        <p className="panel-sub">
          Estes títulos não aparecem em lugar nenhum. Clique em <strong>Reexibir</strong> para
          devolvê-los ao catálogo quando voltarem a funcionar.
        </p>

        {loadingHidden && <p className="muted">Carregando…</p>}
        {!loadingHidden && hidden.length === 0 && (
          <p className="muted" style={{ marginBottom: 0 }}>
            Nenhum título oculto no momento.
          </p>
        )}

        <div className="episode-list">
          {hidden.map((t) => {
            const key = `${t.type}-${t.tmdb_id}`
            const isBusy = busy === key
            return (
              <div key={key} className="episode" style={{ cursor: 'default' }}>
                <img
                  src={t.poster_url || '/icon-192.png'}
                  alt=""
                  style={{ width: 40, height: 58, objectFit: 'cover', borderRadius: 6, flexShrink: 0 }}
                />
                <div className="episode-info">
                  <div className="episode-title">{t.title || `TMDB ${t.tmdb_id}`}</div>
                  <div className="episode-sub">
                    {t.type === 'movie' ? 'Filme' : t.type === 'tv' ? 'Série' : 'Filme e série'} ·
                    TMDB {t.tmdb_id}
                    {t.motivo ? ` · ${t.motivo}` : ''}
                    {t.em ? ` · ${new Date(t.em).toLocaleDateString('pt-BR')}` : ''}
                  </div>
                </div>
                <button
                  className="btn btn--outline btn--sm"
                  style={{ flexShrink: 0 }}
                  disabled={isBusy}
                  onClick={() => void reexibir(t)}
                >
                  {isBusy ? 'Reexibindo…' : 'Reexibir'}
                </button>
              </div>
            )
          })}
        </div>
      </div>
    </>
  )
}

function AvailabilityTab({ api }: { api: (p: string, i?: RequestInit) => Promise<any> }) {
  const [data, setData] = useState<any>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    api('/availability')
      .then(setData)
      .catch((e) => setError(e.message))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  if (error) return <p className="muted">Não foi possível carregar: {error}</p>
  if (!data) return <p className="muted">Carregando…</p>

  return (
    <>
      <div className="grid" style={{ gridTemplateColumns: 'repeat(auto-fit,minmax(180px,1fr))' }}>
        {[
          ['Filmes disponíveis', data.movies ?? 0],
          ['Séries disponíveis', data.series ?? 0],
          ['Filmes exibidos', data.exibindo?.filmes ?? 0],
          ['Séries exibidas', data.exibindo?.series ?? 0],
        ].map(([label, value]) => (
          <div key={String(label)} className="panel" style={{ marginBottom: 0 }}>
            <div style={{ fontSize: '1.9rem', fontWeight: 800 }}>{value}</div>
            <div className="muted" style={{ fontSize: '0.82rem' }}>
              {label}
            </div>
          </div>
        ))}
      </div>

      <div className="panel" style={{ marginTop: 20 }}>
        <div className="panel-title">Como a disponibilidade é verificada</div>
        <p className="panel-sub">
          Provedor: <strong>{data.provedor ?? 'megaembed'}</strong>. O MegaEmbed publica o catálogo
          de IDs que serve (<code>/api/movie</code> e <code>/api/series</code>), e o nosso catálogo
          é cruzado com ele — o resultado vai para{' '}
          <code>public/filmes/megaembed-disponibilidade.json</code>. O catálogo exibe apenas o que
          o provedor declara ter.
        </p>
        <p className="panel-sub" style={{ marginBottom: 0 }}>
          {data.geradoEm ? (
            <>
              Última verificação: {new Date(data.geradoEm).toLocaleString('pt-BR')}
              <br />
            </>
          ) : (
            <>
              Nenhuma verificação registrada — o catálogo completo está sendo exibido.
              <br />
            </>
          )}
          Para atualizar: <code>{data.comoAtualizar ?? 'node scripts/validar-disponibilidade.cjs'}</code>
        </p>
      </div>
    </>
  )
}

/**
 * ABA MEGAEMBED — estado da integração.
 *
 * Mostra o que a sonda REALMENTE devolveu, não um "conectado" otimista. Se o
 * Cloudflare estiver bloqueando, aparece "em verificação" com a explicação —
 * é a verdade, e é o que o admin precisa saber para decidir.
 */
function MegaEmbedTab({ api }: { api: (p: string, i?: RequestInit) => Promise<any> }) {
  const [data, setData] = useState<any>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    api('/megaembed/status')
      .then(setData)
      .catch((e) => setError(e.message))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  if (error) {
    return (
      <div className="panel">
        <div className="panel-title">MegaEmbed</div>
        <p className="panel-sub" style={{ marginBottom: 0 }}>
          {error}
        </p>
      </div>
    )
  }
  if (!data) return <p className="muted">Carregando…</p>

  const estado = data.connected
    ? 'Conectado'
    : data.probe?.challenge
      ? 'Em verificação (Cloudflare)'
      : 'Sem conexão'

  return (
    <>
      <div className="grid" style={{ gridTemplateColumns: 'repeat(auto-fit,minmax(180px,1fr))' }}>
        {[
          ['Estado da conexão', estado],
          ['Filmes disponíveis', data.catalogo?.filmes ?? 0],
          ['Séries disponíveis', data.catalogo?.series ?? 0],
          ['Episódios disponíveis', data.catalogo?.episodios ?? 0],
          ['Fontes indisponíveis', data.fontesIndisponiveis ?? 0],
        ].map(([label, value]) => (
          <div key={String(label)} className="panel" style={{ marginBottom: 0 }}>
            <div style={{ fontSize: '1.5rem', fontWeight: 800 }}>{value}</div>
            <div className="muted" style={{ fontSize: '0.82rem' }}>
              {label}
            </div>
          </div>
        ))}
      </div>

      <div className="panel" style={{ marginTop: 20 }}>
        <div className="panel-title">Sonda do player</div>
        <p className="panel-sub">
          Base: <code>{data.base}</code>
          <br />
          HTTP <strong>{data.probe?.http ?? '—'}</strong> · estado{' '}
          <strong>{data.probe?.state ?? '—'}</strong> · {data.probe?.ms ?? 0} ms
          <br />
          Player encontrado: <strong>{data.probe?.hasPlayer ? 'sim' : 'não'}</strong> · Anúncio
          detectado: <strong>{data.probe?.hasAds ? 'sim' : 'não'}</strong>
        </p>
        <p className="panel-sub" style={{ marginBottom: 0 }}>
          {data.ultimaAtualizacao ? (
            <>
              Última verificação: {new Date(data.ultimaAtualizacao).toLocaleString('pt-BR')}
              <br />
            </>
          ) : (
            <>
              Nenhuma verificação registrada.
              <br />
            </>
          )}
          Para atualizar: <code>{data.comoAtualizar}</code>
        </p>
      </div>

      {Array.isArray(data.falhas) && data.falhas.length > 0 && (
        <div className="panel" style={{ marginTop: 20 }}>
          <div className="panel-title">Relatório de falhas</div>
          <div style={{ maxHeight: 260, overflow: 'auto', fontSize: '0.82rem' }}>
            {data.falhas.map((f: any, i: number) => (
              <div key={i} className="muted">
                {f.type} {f.id} — {f.state}
                {f.http ? ` (HTTP ${f.http})` : ''}
                {f.error ? ` · ${f.error}` : ''}
              </div>
            ))}
          </div>
        </div>
      )}
    </>
  )
}

function PlansTab({
  api,
  onSaved,
  onError,
}: {
  api: (path: string, init?: RequestInit) => Promise<Record<string, unknown>>
  onSaved: (msg: string) => void
  onError: (msg: string) => void
}) {
  const [rows, setRows] = useState<PlanRow[]>(PLAN_DEFAULTS)
  const [busy, setBusy] = useState<string | null>(null)

  useEffect(() => {
    let alive = true
    ;(async () => {
      try {
        const data = (await api('/plans')) as { plans?: PlanConfig }
        if (!alive) return
        const cfg = data.plans ?? {}
        setRows(
          PLAN_DEFAULTS.map((d) => {
            const o = cfg[d.code] ?? {}
            return {
              ...d,
              price_cents: o.price_cents ?? d.price_cents,
              discount_3m: o.discount_3m ?? d.discount_3m,
              discount_12m: o.discount_12m ?? d.discount_12m,
              is_active: o.is_active ?? d.is_active,
            }
          }),
        )
      } catch (e) {
        if (alive) onError((e as Error).message)
      }
    })()
    return () => {
      alive = false
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  async function save(row: PlanRow) {
    setBusy(row.code)
    try {
      await api(`/plans/${row.code}`, {
        method: 'PUT',
        body: JSON.stringify({
          price_cents: row.price_cents,
          discount_3m: row.discount_3m,
          discount_12m: row.discount_12m,
          is_active: row.is_active,
        }),
      })
      onSaved(`Plano ${row.name} salvo. A página de planos já mostra o valor novo.`)
    } catch (e) {
      onError((e as Error).message)
    } finally {
      setBusy(null)
    }
  }

  function patch(code: string, p: Partial<PlanRow>) {
    setRows((rs) => rs.map((r) => (r.code === code ? { ...r, ...p } : r)))
  }

  return (
    <>
      <div className="panel">
        <div className="panel-title">Preços e descontos</div>
        <p className="panel-sub">
          O valor do período é calculado como <strong>mensal × meses × (1 − desconto)</strong>. O
          desconto é aplicado sobre o valor cheio — o site mostra o preço riscado e a economia.
        </p>

        <div className="episode-list">
          {rows.map((r) => {
            const full3 = r.price_cents * 3
            const full12 = r.price_cents * 12
            const p3 = Math.round(full3 * (1 - r.discount_3m))
            const p12 = Math.round(full12 * (1 - r.discount_12m))
            return (
              <div key={r.code} className="episode" style={{ cursor: 'default', flexWrap: 'wrap', gap: 12 }}>
                <div className="episode-info" style={{ minWidth: 130 }}>
                  <div className="episode-title">{r.name}</div>
                  <div className="episode-sub">{r.code}</div>
                </div>

                <div className="field" style={{ margin: 0, minWidth: 130 }}>
                  <label htmlFor={`price-${r.code}`}>Mensal (R$)</label>
                  <input
                    id={`price-${r.code}`}
                    className="input"
                    type="number"
                    step="0.01"
                    min="0"
                    value={(r.price_cents / 100).toFixed(2)}
                    onChange={(e) =>
                      patch(r.code, { price_cents: Math.round(Number(e.target.value) * 100) || 0 })
                    }
                  />
                </div>

                <div className="field" style={{ margin: 0, minWidth: 110 }}>
                  <label htmlFor={`d3-${r.code}`}>Desconto 3m (%)</label>
                  <input
                    id={`d3-${r.code}`}
                    className="input"
                    type="number"
                    step="1"
                    min="0"
                    max="90"
                    value={Math.round(r.discount_3m * 100)}
                    onChange={(e) => patch(r.code, { discount_3m: Number(e.target.value) / 100 || 0 })}
                  />
                </div>

                <div className="field" style={{ margin: 0, minWidth: 110 }}>
                  <label htmlFor={`d12-${r.code}`}>Desconto 1 ano (%)</label>
                  <input
                    id={`d12-${r.code}`}
                    className="input"
                    type="number"
                    step="1"
                    min="0"
                    max="90"
                    value={Math.round(r.discount_12m * 100)}
                    onChange={(e) => patch(r.code, { discount_12m: Number(e.target.value) / 100 || 0 })}
                  />
                </div>

                <div style={{ minWidth: 190, fontSize: '0.82rem' }} className="muted">
                  <div>1 mês: {brl(r.price_cents)}</div>
                  <div>
                    3 meses: <s>{brl(full3)}</s> {brl(p3)}
                  </div>
                  <div>
                    1 ano: <s>{brl(full12)}</s> {brl(p12)}
                  </div>
                </div>

                <label className="inline" style={{ cursor: 'pointer', gap: 6 }}>
                  <input
                    type="checkbox"
                    checked={r.is_active}
                    onChange={(e) => patch(r.code, { is_active: e.target.checked })}
                  />
                  <span style={{ fontSize: '0.85rem' }}>{r.is_active ? 'Ativo' : 'Inativo'}</span>
                </label>

                <button
                  className="btn btn--primary btn--sm"
                  onClick={() => void save(r)}
                  disabled={busy === r.code}
                >
                  <CheckIcon size={15} /> {busy === r.code ? 'Salvando…' : 'Salvar'}
                </button>
              </div>
            )
          })}
        </div>
      </div>
    </>
  )
}

/* ──────────────────────────────────────────────────────────────────────────
 * ABA USUÁRIOS — ativar/desativar acesso, conceder plano e ver validade
 * ────────────────────────────────────────────────────────────────────────── */

function UsersTab({
  users,
  api,
  onChanged,
  onError,
  selfId,
}: {
  users: AdminUser[]
  api: (path: string, init?: RequestInit) => Promise<Record<string, unknown>>
  onChanged: (msg: string) => Promise<void>
  onError: (msg: string) => void
  selfId: string
}) {
  const [openId, setOpenId] = useState<string | null>(null)
  const [busy, setBusy] = useState<string | null>(null)

  /**
   * BUSCA DE CLIENTES
   *
   * O filtro roda no SERVIDOR (`GET /api/admin/users?q=`), não só no navegador:
   * a lista carregada no painel é limitada a 100 contas, então filtrar em
   * memória deixaria de fora quem está além disso. A digitação é agrupada
   * (debounce de 300 ms) para não disparar uma requisição por tecla.
   *
   * Com o campo vazio, a lista é a que o painel já carregou (`users`).
   */
  const [search, setSearch] = useState('')
  const [found, setFound] = useState<AdminUser[] | null>(null)
  const [searching, setSearching] = useState(false)
  const [searchInfo, setSearchInfo] = useState<{ total: number; truncated: boolean } | null>(null)

  useEffect(() => {
    const q = search.trim()
    if (!q) {
      setFound(null)
      setSearchInfo(null)
      setSearching(false)
      return
    }
    let alive = true
    setSearching(true)
    const timer = setTimeout(async () => {
      try {
        const r = (await api(`/users?limit=200&q=${encodeURIComponent(q)}`)) as {
          users?: AdminUser[]
          total?: number
          truncated?: boolean
        }
        if (!alive) return
        setFound(r.users ?? [])
        setSearchInfo({ total: r.total ?? (r.users ?? []).length, truncated: Boolean(r.truncated) })
      } catch (e) {
        if (alive) onError((e as Error).message)
      } finally {
        if (alive) setSearching(false)
      }
    }, 300)
    return () => {
      alive = false
      clearTimeout(timer)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [search])

  const visible = found ?? users

  /**
   * CRIAR CONTA PARA O CLIENTE
   *
   * O formulário chama `POST /api/admin/users`, que cria a conta com o e-mail
   * JÁ CONFIRMADO (Service Role) — a mesma função do cadastro público. Por isso
   * a conta entra normalmente no site, no app e na TV, e segue o mesmo fluxo de
   * assinatura/plano dos outros usuários.
   *
   * O plano é opcional: sem ele, a conta nasce como qualquer cadastro novo
   * (sem período grátis automático). Com ele, o plano é concedido na mesma chamada.
   */
  const [showCreate, setShowCreate] = useState(false)
  const [newName, setNewName] = useState('')
  const [newEmail, setNewEmail] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [newPlan, setNewPlan] = useState('')
  const [newPeriod, setNewPeriod] = useState('1m')
  const [creating, setCreating] = useState(false)
  const [createErr, setCreateErr] = useState<string | null>(null)
  const [created, setCreated] = useState<{
    email: string
    password: string
    name: string | null
    plan: string | null
    expires: string | null
  } | null>(null)

  async function createAccount(e: React.FormEvent) {
    e.preventDefault()
    setCreateErr(null)
    const email = newEmail.trim().toLowerCase()
    if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) {
      setCreateErr('E-mail inválido.')
      return
    }
    if (newPassword.length < 6) {
      setCreateErr('A senha precisa ter pelo menos 6 caracteres.')
      return
    }
    setCreating(true)
    try {
      const r = (await api('/users', {
        method: 'POST',
        body: JSON.stringify({
          email,
          password: newPassword,
          fullName: newName.trim(),
          ...(newPlan ? { plan_code: newPlan, period: newPeriod } : {}),
        }),
      })) as {
        user?: { email?: string; name?: string | null }
        plan?: { plan_code?: string; plan_expires_at?: string } | null
      }
      setCreated({
        email: r.user?.email ?? email,
        password: newPassword,
        name: r.user?.name ?? (newName.trim() || null),
        plan: r.plan?.plan_code ?? null,
        expires: r.plan?.plan_expires_at ?? null,
      })
      setNewName('')
      setNewEmail('')
      setNewPassword('')
      setNewPlan('')
      setNewPeriod('1m')
      setShowCreate(false)
      await onChanged('Conta criada. Entregue o e-mail e a senha ao cliente.')
    } catch (e2) {
      setCreateErr((e2 as Error).message)
    } finally {
      setCreating(false)
    }
  }
  // Situação de acesso carregada por usuário (app_metadata).
  const [access, setAccess] = useState<
    Record<string, { disabled: boolean; plan_code: string | null; plan_expires_at: string | null }>
  >({})
  const [plan, setPlan] = useState<Record<string, string>>({})
  const [period, setPeriod] = useState<Record<string, string>>({})
  // Código de 7 dias grátis: código recém-gerado e histórico, por usuário.
  const [trialCode, setTrialCode] = useState<Record<string, { code: string; expiresAt: string }>>({})
  const [trialCodes, setTrialCodes] = useState<
    Record<
      string,
      { id: string; created_at: string | null; expires_at: string | null; used_at: string | null; status: string }[]
    >
  >({})

  async function loadCodes(id: string) {
    try {
      const r = (await api(`/users/${id}/trial-codes`)) as {
        codes: {
          id: string
          created_at: string | null
          expires_at: string | null
          used_at: string | null
          status: string
        }[]
      }
      setTrialCodes((m) => ({ ...m, [id]: r.codes ?? [] }))
    } catch (e) {
      onError((e as Error).message)
    }
  }

  async function genCode(id: string) {
    setBusy(id)
    try {
      const r = (await api(`/users/${id}/trial-code`, { method: 'POST' })) as {
        code: string
        expiresAt: string
      }
      setTrialCode((m) => ({ ...m, [id]: { code: r.code, expiresAt: r.expiresAt } }))
      await loadCodes(id)
    } catch (e) {
      onError((e as Error).message)
    } finally {
      setBusy(null)
    }
  }

  async function loadAccess(id: string) {
    try {
      const a = (await api(`/users/${id}/access`)) as {
        disabled: boolean
        plan_code: string | null
        plan_expires_at: string | null
      }
      setAccess((m) => ({ ...m, [id]: a }))
    } catch (e) {
      onError((e as Error).message)
    }
  }

  async function toggle(id: string, disabled: boolean) {
    setBusy(id)
    try {
      await api(`/users/${id}/access`, {
        method: 'PUT',
        body: JSON.stringify({ disabled }),
      })
      await loadAccess(id)
      await onChanged(disabled ? 'Acesso desativado.' : 'Acesso reativado.')
    } catch (e) {
      onError((e as Error).message)
    } finally {
      setBusy(null)
    }
  }

  async function grant(id: string) {
    const planCode = plan[id] ?? 'basico'
    const per = period[id] ?? '1m'
    setBusy(id)
    try {
      const r = (await api(`/users/${id}/plan`, {
        method: 'POST',
        body: JSON.stringify({ plan_code: planCode, period: per }),
      })) as { plan_expires_at?: string }
      await loadAccess(id)
      await onChanged(
        `Plano concedido até ${r.plan_expires_at ? new Date(r.plan_expires_at).toLocaleDateString('pt-BR') : '—'}.`,
      )
    } catch (e) {
      onError((e as Error).message)
    } finally {
      setBusy(null)
    }
  }

  return (
    <>
      <div className="panel">
        <div className="panel-title">Usuários</div>
        <p className="panel-sub">
          Desativar bloqueia a reprodução na hora (inclusive com plano vigente). Conceder plano
          grava a validade em <code>app_metadata</code> — a mesma fonte que o servidor confia.
        </p>

        {/* ── Busca de clientes (e-mail ou nome) ─────────────────────────── */}
        <div className="field" style={{ marginBottom: 14 }}>
          <label htmlFor="user-search">Buscar cliente</label>
          <div style={{ position: 'relative' }}>
            <span
              style={{
                position: 'absolute',
                left: 12,
                top: '50%',
                transform: 'translateY(-50%)',
                color: 'var(--muted, #9ca3af)',
                display: 'flex',
                pointerEvents: 'none',
              }}
            >
              <SearchIcon size={16} />
            </span>
            <input
              id="user-search"
              className="input"
              type="search"
              style={{ paddingLeft: 36 }}
              placeholder="Digite o e-mail ou o nome…"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              autoComplete="off"
            />
          </div>
          <p className="field-hint">
            {search.trim()
              ? searching
                ? 'Buscando…'
                : `${searchInfo?.total ?? visible.length} cliente(s) encontrado(s) para “${search.trim()}”.`
              : 'Filtra na hora por e-mail ou nome. Deixe vazio para ver todos.'}
            {searchInfo?.truncated ? ' (busca limitada às primeiras 20.000 contas)' : ''}
          </p>
        </div>

        {/* ── Criar conta para o cliente ─────────────────────────────────── */}
        <div style={{ marginBottom: 16 }}>
          <button
            className={`btn btn--sm ${showCreate ? 'btn--outline' : 'btn--primary'}`}
            onClick={() => {
              setShowCreate((v) => !v)
              setCreateErr(null)
            }}
          >
            <UserIcon size={15} /> {showCreate ? 'Fechar formulário' : 'Criar conta para o cliente'}
          </button>

          {showCreate && (
            <form
              onSubmit={createAccount}
              style={{
                marginTop: 12,
                padding: 14,
                border: '1px solid rgba(255,255,255,.1)',
                borderRadius: 12,
                display: 'grid',
                gap: 10,
              }}
            >
              {createErr && <div className="alert alert--error">{createErr}</div>}

              <div className="field" style={{ margin: 0 }}>
                <label htmlFor="new-name">Nome do cliente</label>
                <input
                  id="new-name"
                  className="input"
                  type="text"
                  value={newName}
                  onChange={(e) => setNewName(e.target.value)}
                  placeholder="Nome completo"
                  autoComplete="off"
                />
              </div>

              <div className="field" style={{ margin: 0 }}>
                <label htmlFor="new-email">E-mail (será o login)</label>
                <input
                  id="new-email"
                  className="input"
                  type="email"
                  required
                  value={newEmail}
                  onChange={(e) => setNewEmail(e.target.value)}
                  placeholder="cliente@email.com"
                  autoComplete="off"
                />
              </div>

              <div className="field" style={{ margin: 0 }}>
                <label htmlFor="new-password">Senha (mínimo 6 caracteres)</label>
                <input
                  id="new-password"
                  className="input"
                  type="text"
                  required
                  minLength={6}
                  value={newPassword}
                  onChange={(e) => setNewPassword(e.target.value)}
                  placeholder="Senha que você vai entregar ao cliente"
                  autoComplete="off"
                  spellCheck={false}
                />
                <p className="field-hint">
                  A conta nasce com o e-mail já confirmado — o cliente entra direto, sem esperar
                  e-mail de confirmação.
                </p>
              </div>

              <div style={{ display: 'flex', gap: 10, flexWrap: 'wrap' }}>
                <div className="field" style={{ margin: 0, minWidth: 150 }}>
                  <label htmlFor="new-plan">Plano (opcional)</label>
                  <select
                    id="new-plan"
                    className="input"
                    value={newPlan}
                    onChange={(e) => setNewPlan(e.target.value)}
                  >
                    <option value="">Sem plano (como cadastro normal)</option>
                    <option value="basico">Básico</option>
                    <option value="standard">Médio</option>
                    <option value="premium">Premium</option>
                  </select>
                </div>
                {newPlan && (
                  <div className="field" style={{ margin: 0, minWidth: 130 }}>
                    <label htmlFor="new-period">Duração</label>
                    <select
                      id="new-period"
                      className="input"
                      value={newPeriod}
                      onChange={(e) => setNewPeriod(e.target.value)}
                    >
                      {PERIODS.map((p) => (
                        <option key={p.code} value={p.code}>
                          {p.label}
                        </option>
                      ))}
                    </select>
                  </div>
                )}
              </div>

              <div className="inline">
                <button className="btn btn--primary btn--sm" type="submit" disabled={creating}>
                  <CheckIcon size={15} /> {creating ? 'Criando…' : 'Criar conta'}
                </button>
                <button
                  className="btn btn--outline btn--sm"
                  type="button"
                  onClick={() => setShowCreate(false)}
                >
                  Cancelar
                </button>
              </div>
            </form>
          )}

          {created && (
            <div className="alert alert--success" style={{ marginTop: 12, alignItems: 'flex-start' }}>
              <span>
                Conta criada. Entregue estes dados ao cliente:
                <br />
                <strong>E-mail:</strong> {created.email}
                <br />
                <strong>Senha:</strong>{' '}
                <strong style={{ fontFamily: 'ui-monospace, monospace', letterSpacing: '0.06em' }}>
                  {created.password}
                </strong>
                {created.name ? (
                  <>
                    <br />
                    <strong>Nome:</strong> {created.name}
                  </>
                ) : null}
                {created.plan ? (
                  <>
                    <br />
                    <strong>Plano:</strong> {created.plan}
                    {created.expires
                      ? ` até ${new Date(created.expires).toLocaleDateString('pt-BR')}`
                      : ''}
                  </>
                ) : null}
                <br />
                <span className="muted" style={{ fontSize: '0.8rem' }}>
                  A senha não fica salva em lugar nenhum — copie agora. Se perder, defina outra
                  pelo Supabase.
                </span>
              </span>
              <button
                className="btn btn--ghost btn--sm"
                type="button"
                onClick={() => setCreated(null)}
              >
                <XIcon size={15} /> Fechar
              </button>
            </div>
          )}
        </div>

        {visible.length === 0 && (
          <p className="muted">
            {search.trim()
              ? searching
                ? 'Buscando…'
                : 'Nenhum cliente bate com essa busca.'
              : 'Nenhum usuário carregado.'}
          </p>
        )}

        <div className="episode-list">
          {visible.map((u) => {
            const a = access[u.id]
            const isOpen = openId === u.id
            return (
              <div key={u.id} className="episode" style={{ cursor: 'default', flexWrap: 'wrap', gap: 10 }}>
                <div className="episode-num" style={{ background: 'rgba(139,92,246,.14)', color: '#c4b5fd' }}>
                  {(u.name || u.email || '?').charAt(0).toUpperCase()}
                </div>
                <div className="episode-info" style={{ minWidth: 200 }}>
                  <div className="episode-title">
                    {u.name || 'Sem nome'}
                    {u.is_admin && (
                      <span className="badge badge--red" style={{ marginLeft: 8 }}>
                        Admin
                      </span>
                    )}
                    {a?.disabled && (
                      <span className="badge" style={{ marginLeft: 8, background: 'rgba(239,68,68,.2)', color: '#fca5a5' }}>
                        Desativado
                      </span>
                    )}
                  </div>
                  <div className="episode-sub">
                    {u.email} · desde {new Date(u.created_at).toLocaleDateString('pt-BR')}
                  </div>
                  {a?.plan_code && (
                    <div className="episode-sub" style={{ color: 'var(--accent)' }}>
                      Plano {a.plan_code} até{' '}
                      {a.plan_expires_at
                        ? new Date(a.plan_expires_at).toLocaleDateString('pt-BR')
                        : '—'}
                    </div>
                  )}
                </div>

                <button
                  className="btn btn--ghost btn--sm"
                  onClick={async () => {
                    if (isOpen) {
                      setOpenId(null)
                    } else {
                      setOpenId(u.id)
                      if (!access[u.id]) await loadAccess(u.id)
                      await loadCodes(u.id)
                    }
                  }}
                >
                  <SettingsIcon size={15} /> Gerenciar
                </button>

                {u.id !== selfId && (
                  <button
                    className={`btn btn--sm ${a?.disabled ? 'btn--primary' : 'btn--outline'}`}
                    onClick={() => void toggle(u.id, !a?.disabled)}
                    disabled={busy === u.id}
                  >
                    {a?.disabled ? 'Reativar' : 'Desativar'}
                  </button>
                )}

                {isOpen && (
                  <div
                    style={{
                      flexBasis: '100%',
                      borderTop: '1px solid rgba(255,255,255,.08)',
                      paddingTop: 12,
                      marginTop: 4,
                      display: 'flex',
                      gap: 10,
                      flexWrap: 'wrap',
                      alignItems: 'flex-end',
                    }}
                  >
                    <div className="field" style={{ margin: 0, minWidth: 130 }}>
                      <label htmlFor={`plan-${u.id}`}>Plano</label>
                      <select
                        id={`plan-${u.id}`}
                        className="input"
                        value={plan[u.id] ?? 'basico'}
                        onChange={(e) => setPlan((m) => ({ ...m, [u.id]: e.target.value }))}
                      >
                        <option value="basico">Básico</option>
                        <option value="standard">Médio</option>
                        <option value="premium">Premium</option>
                      </select>
                    </div>

                    <div className="field" style={{ margin: 0, minWidth: 120 }}>
                      <label htmlFor={`per-${u.id}`}>Duração</label>
                      <select
                        id={`per-${u.id}`}
                        className="input"
                        value={period[u.id] ?? '1m'}
                        onChange={(e) => setPeriod((m) => ({ ...m, [u.id]: e.target.value }))}
                      >
                        {PERIODS.map((p) => (
                          <option key={p.code} value={p.code}>
                            {p.label}
                          </option>
                        ))}
                      </select>
                    </div>

                    <button
                      className="btn btn--primary btn--sm"
                      onClick={() => void grant(u.id)}
                      disabled={busy === u.id}
                    >
                      <CheckIcon size={15} /> Conceder plano
                    </button>

                    {/*
                      TROCA DE PLANO — 30 dias completos ou manter os dias
                      restantes, com confirmação e histórico.

                      Fica ao lado do "Conceder plano" porque é o mesmo tipo de
                      operação (concessão manual), mas com regras próprias: a
                      opção "manter dias restantes" preserva o vencimento e é
                      recusada quando não há período válido.
                    */}
                    <PlanChangePanel
                      userId={u.id}
                      api={api}
                      onChanged={async (msg) => {
                        await loadAccess(u.id)
                        await onChanged(msg)
                      }}
                      onError={onError}
                    />

                    {/* ── Código de 7 dias grátis ─────────────────────────────── */}
                    <button
                      className="btn btn--outline btn--sm"
                      onClick={() => void genCode(u.id)}
                      disabled={busy === u.id}
                    >
                      <KeyIcon size={15} /> Gerar código de 7 dias grátis
                    </button>

                    {trialCode[u.id] && (
                      <div
                        className="alert alert--success"
                        style={{ flexBasis: '100%', alignItems: 'flex-start' }}
                      >
                        <span>
                          Código de <strong>{u.email}</strong>:{' '}
                          <strong
                            style={{
                              fontSize: '1.15rem',
                              letterSpacing: '0.16em',
                              fontFamily: 'ui-monospace, monospace',
                            }}
                          >
                            {trialCode[u.id].code}
                          </strong>{' '}
                          — passe para o cliente. Vale até{' '}
                          {new Date(trialCode[u.id].expiresAt).toLocaleDateString('pt-BR')} e só funciona uma vez.
                        </span>
                      </div>
                    )}

                    {(trialCodes[u.id]?.length ?? 0) > 0 && (
                      <div style={{ flexBasis: '100%', marginTop: 4 }}>
                        <div className="muted" style={{ fontSize: '0.78rem', marginBottom: 6 }}>
                          Códigos já gerados para este cliente
                        </div>
                        <div style={{ display: 'grid', gap: 4 }}>
                          {trialCodes[u.id].map((c) => (
                            <div
                              key={c.id}
                              className="muted"
                              style={{ fontSize: '0.76rem', display: 'flex', gap: 12, flexWrap: 'wrap' }}
                            >
                              <span>
                                {c.created_at
                                  ? new Date(c.created_at).toLocaleString('pt-BR')
                                  : '—'}
                              </span>
                              <span
                                style={{
                                  color:
                                    c.status === 'usado'
                                      ? 'var(--accent)'
                                      : c.status === 'expirado'
                                        ? '#fca5a5'
                                        : '#86efac',
                                }}
                              >
                                {c.status}
                              </span>
                              {c.used_at && <span>usado em {new Date(c.used_at).toLocaleString('pt-BR')}</span>}
                            </div>
                          ))}
                        </div>
                      </div>
                    )}

                    <span className="muted" style={{ fontSize: '0.78rem', flexBasis: '100%' }}>
                      A validade é somada ao fim do plano atual, se ainda estiver vigente — assim
                      ninguém perde dias já pagos.
                    </span>
                  </div>
                )}
              </div>
            )
          })}
        </div>
      </div>
    </>
  )
}

function EditModal({
  title,
  onClose,
  onSave,
}: {
  title: Title
  onClose: () => void
  onSave: (patch: Record<string, unknown>) => Promise<void>
}) {
  const [form, setForm] = useState({
    title: title.title,
    description: title.description ?? '',
    poster_url: title.poster_url ?? '',
    backdrop_url: title.backdrop_url ?? '',
    video_url: title.video_url ?? '',
    quality: title.quality ?? 'HD',
    category: title.category ?? '',
  })
  const [hidden, setHidden] = useState(false)
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState<string | null>(null)

  return (
    <div
      style={{
        position: 'fixed',
        inset: 0,
        zIndex: 2000,
        background: 'rgba(0,0,0,.8)',
        display: 'grid',
        placeItems: 'center',
        padding: 20,
        overflowY: 'auto',
      }}
      onClick={onClose}
    >
      <div
        className="panel"
        style={{ maxWidth: 640, width: '100%', maxHeight: '90vh', overflowY: 'auto' }}
        onClick={(e) => e.stopPropagation()}
      >
        <div className="row-between" style={{ marginBottom: 18 }}>
          <div className="panel-title" style={{ marginBottom: 0 }}>
            Editar: {title.title}
          </div>
          <button className="icon-btn" onClick={onClose} aria-label="Fechar">
            <XIcon size={18} />
          </button>
        </div>

        {err && <div className="alert alert--error">{err}</div>}

        <form
          onSubmit={async (e) => {
            e.preventDefault()
            setBusy(true)
            setErr(null)
            try {
              await onSave({ ...form, hidden })
            } catch (e2) {
              setErr((e2 as Error).message)
              setBusy(false)
            }
          }}
        >
          {(
            [
              ['title', 'Título'],
              ['category', 'Categoria'],
              ['quality', 'Qualidade'],
              ['poster_url', 'URL da capa'],
              ['backdrop_url', 'URL do banner'],
              ['video_url', 'URL de reprodução (MP4/HLS ou embed autorizado)'],
            ] as const
          ).map(([key, label]) => (
            <div className="field" key={key}>
              <label htmlFor={key}>{label}</label>
              <input
                id={key}
                className="input"
                value={form[key]}
                onChange={(e) => setForm({ ...form, [key]: e.target.value })}
              />
            </div>
          ))}

          <div className="field">
            <label htmlFor="description">Sinopse</label>
            <textarea
              id="description"
              className="input"
              rows={4}
              value={form.description}
              onChange={(e) => setForm({ ...form, description: e.target.value })}
            />
          </div>

          <label className="inline" style={{ marginBottom: 18, cursor: 'pointer' }}>
            <input type="checkbox" checked={hidden} onChange={(e) => setHidden(e.target.checked)} />
            <span style={{ fontSize: '0.88rem' }}>Ocultar do catálogo</span>
          </label>

          <div className="inline">
            <button className="btn btn--primary" type="submit" disabled={busy}>
              <CheckIcon size={17} /> {busy ? 'Salvando…' : 'Salvar'}
            </button>
            <button className="btn btn--outline" type="button" onClick={onClose}>
              Cancelar
            </button>
          </div>
        </form>
      </div>
    </div>
  )
}
