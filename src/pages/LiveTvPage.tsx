import { useEffect, useMemo, useRef, useState } from 'react'
import { useAuth } from '../context/AuthContext'
import {
  fetchLiveAccess,
  fetchLiveChannels,
  type LiveAccess,
  type LiveCategory,
  type LiveChannel,
} from '../lib/liveTv'
import { StarIcon } from '../components/Icons'
import { LivePlayer, LiveYoutubePlayer } from '../components/LivePlayers'

/**
 * Normaliza texto para busca: minúsculo, sem acento, sem pontuação.
 *
 * Existe porque o pedido exige aceitar pequenas variações de digitação:
 * "noticia" precisa achar "Notícias", "musica" precisa achar "Música", e
 * "rede tv" precisa achar "RedeTV!". `toLowerCase()` sozinho não resolve —
 * "Notícias".toLowerCase() continua com o "í".
 */
function normalize(s: string): string {
  return s
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9\s]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()
}

/**
 * Compara ignorando também o ESPAÇO.
 *
 * `normalize('RedeTV!')` dá `redetv` (uma palavra), mas o usuário digita
 * "rede tv" (duas). Sem isto, o canal mais óbvio do exemplo do pedido não
 * aparecia na busca. Comparar as duas formas sem espaço resolve — e não
 * atrapalha o resto, porque "band sp" continua casando com "Band SP".
 */
function matches(haystack: string, needle: string): boolean {
  if (!needle) return true
  if (haystack.includes(needle)) return true
  return haystack.replace(/\s/g, '').includes(needle.replace(/\s/g, ''))
}

/* ══════════════════════════════════════════════════════════════════════════
   FAVORITOS E HISTÓRICO — guardados no aparelho
   ══════════════════════════════════════════════════════════════════════════

   Por que `localStorage` e não o banco: favoritar um canal é preferência de
   aparelho, não dado de conta. Guardar no servidor exigiria migração de
   schema e uma rota nova — mudança que o pedido proíbe ("não alterar o banco
   de dados sem necessidade"). Aqui a lista sobrevive a recarregar a página e
   a fechar o navegador, que é o que o usuário percebe.

   Tudo é lido com try/catch: em modo privado o `localStorage` lança, e uma
   TV ao vivo não pode quebrar por causa de um favorito.
*/
const FAV_KEY = 'mf:live:favs'
const HIST_KEY = 'mf:live:history'
const HIST_MAX = 12

function readIds(key: string): string[] {
  try {
    const raw = localStorage.getItem(key)
    if (!raw) return []
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? parsed.filter((x) => typeof x === 'string') : []
  } catch {
    return []
  }
}

function writeIds(key: string, ids: string[]): void {
  try {
    localStorage.setItem(key, JSON.stringify(ids))
  } catch {
    /* storage bloqueado: a sessão continua, só não persiste */
  }
}

/**
 * Categorias da coluna esquerda.
 *
 * O pedido lista um conjunto fixo (Todos, Favoritos, Jogos do dia, Músicas,
 * Filmes, Notícias, Globo, Record, Band, SBT, Esportes, Premiere, SporTV,
 * ESPN, Canais 4K, Entretenimento, Documentários, Infantil, Outros). Nem todas
 * existem como `category` no catálogo — algumas são recortes por EMISSORA
 * (Globo, Record, Band, SBT) ou por NOME (Premiere, SporTV, ESPN).
 *
 * Por isso cada item tem um `match`: um predicado sobre o canal. Assim a
 * coluna mostra exatamente o que o pedido pede, com contagem REAL, sem
 * inventar categoria no servidor nem mexer no banco.
 */
type CatItem = {
  code: string
  label: string
  icon: string
  match: (c: LiveChannel) => boolean
}

const CAT_ITEMS: CatItem[] = [
  { code: '__all', label: 'Todos os canais', icon: '▦', match: () => true },
  { code: '__favs', label: 'Favoritos', icon: '★', match: () => true },
  { code: '__recent', label: 'Jogos do dia', icon: '⚽', match: (c) => /jogo|futebol|esporte|sport|caz[eé]|premiere/i.test(`${c.name} ${c.category} ${c.description || ''}`) },
  { code: 'musica', label: 'Músicas', icon: '♪', match: (c) => c.category === 'musica' },
  { code: 'filmes', label: 'Filmes', icon: '▤', match: (c) => c.category === 'filmes' },
  { code: 'noticias', label: 'Notícias', icon: '◉', match: (c) => c.category === 'noticias' },
  { code: '__globo', label: 'Globo', icon: '◍', match: (c) => /globo/i.test(c.name) },
  { code: '__record', label: 'Record', icon: '◍', match: (c) => /record/i.test(c.name) },
  { code: '__band', label: 'Band', icon: '◍', match: (c) => /band/i.test(c.name) },
  { code: '__sbt', label: 'SBT', icon: '◍', match: (c) => /sbt/i.test(c.name) },
  { code: 'esportes', label: 'Esportes', icon: '⚑', match: (c) => c.category === 'esportes' || c.category === 'futebol' },
  { code: '__premiere', label: 'Premiere', icon: '⚑', match: (c) => /premiere/i.test(c.name) },
  { code: '__sportv', label: 'SporTV', icon: '⚑', match: (c) => /sportv/i.test(c.name) },
  { code: '__espn', label: 'ESPN', icon: '⚑', match: (c) => /espn/i.test(c.name) },
  { code: '__4k', label: 'Canais 4K', icon: '4K', match: (c) => /4k|uhd/i.test(`${c.name} ${c.description || ''}`) },
  { code: 'entretenimento', label: 'Entretenimento', icon: '▣', match: (c) => c.category === 'entretenimento' || c.category === 'variedades' },
  { code: 'documentarios', label: 'Documentários', icon: '◫', match: (c) => c.category === 'documentarios' },
  { code: 'infantis', label: 'Infantil', icon: '☺', match: (c) => c.category === 'infantis' },
  { code: '__other', label: 'Outros', icon: '⋯', match: (c) => !['musica', 'filmes', 'noticias', 'esportes', 'futebol', 'entretenimento', 'variedades', 'documentarios', 'infantis', 'abertos'].includes(c.category) },
]

/**
 * TV AO VIVO — layout de três colunas.
 *
 * ══════════════════════════════════════════════════════════════════════════
 * ESQUERDA: categorias · CENTRO: lista de canais · DIREITA: player + programa
 * ══════════════════════════════════════════════════════════════════════════
 *
 * O player NÃO é mais um modal que cobre a tela: ele vive na coluna direita,
 * como numa TV. Selecionar um canal na lista troca o que toca ali, sem sair
 * da página. Tela cheia continua disponível pelo botão do player.
 *
 * O player em si (HLS e embed do YouTube) é o mesmo de antes — está em
 * `components/LivePlayers.tsx`, sem nenhuma mudança de lógica.
 */
export function LiveTvPage() {
  const { user } = useAuth()

  const [access, setAccess] = useState<LiveAccess | null>(null)
  const [checking, setChecking] = useState(true)
  const [categories, setCategories] = useState<LiveCategory[]>([])
  const [channels, setChannels] = useState<LiveChannel[]>([])
  const [loadError, setLoadError] = useState<string | null>(null)
  const [activeCat, setActiveCat] = useState<string>('__all')
  const [query, setQuery] = useState('')
  const [selected, setSelected] = useState<LiveChannel | null>(null)
  // Título REAL do programa em exibição (vem do player do YouTube).
  const [nowTitle, setNowTitle] = useState('')
  const [blocked, setBlocked] = useState<LiveChannel | null>(null)
  const [favs, setFavs] = useState<string[]>(() => readIds(FAV_KEY))
  const [history, setHistory] = useState<string[]>(() => readIds(HIST_KEY))
  // Coluna com foco (navegação por controle remoto): 0=categorias 1=canais 2=player
  const [col, setCol] = useState(0)
  const [catIdx, setCatIdx] = useState(0)
  const [chIdx, setChIdx] = useState(0)
  const listRef = useRef<HTMLDivElement | null>(null)

  function toggleFav(id: string) {
    setFavs((prev) => {
      const next = prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id]
      writeIds(FAV_KEY, next)
      return next
    })
  }

  function pushHistory(id: string) {
    setHistory((prev) => {
      const next = [id, ...prev.filter((x) => x !== id)].slice(0, HIST_MAX)
      writeIds(HIST_KEY, next)
      return next
    })
  }

  // ── Acesso ────────────────────────────────────────────────────────────────
  useEffect(() => {
    let cancelled = false
    setChecking(true)
    fetchLiveAccess()
      .then((a) => {
        if (cancelled) return
        setAccess(a)
        setChecking(false)
      })
      .catch(() => {
        if (!cancelled) {
          setAccess(null)
          setChecking(false)
        }
      })
    return () => {
      cancelled = true
    }
  }, [user?.id])

  // ── Canais (só quando autorizado) ─────────────────────────────────────────
  useEffect(() => {
    if (!access?.allowed) return
    let cancelled = false
    setLoadError(null)
    fetchLiveChannels()
      .then((data) => {
        if (cancelled) return
        setCategories(data.categories ?? [])
        setChannels(data.channels ?? [])
      })
      .catch((e: Error) => {
        if (!cancelled) setLoadError(e.message)
      })
    return () => {
      cancelled = true
    }
  }, [access?.allowed])

  /*
    HOOKS ANTES DE QUALQUER RETURN.

    `byId` e `visible` precisam ser chamados em TODA renderização. Se ficassem
    depois dos `return` de "carregando" e "sem acesso", a ordem dos hooks
    mudaria quando `checking` virasse false — o React aborta com o erro #310
    ("Rendered more hooks than during the previous render") e a página fica em
    branco. Por isso os `useMemo` sobem para cá, antes dos returns.
  */
  const byId = useMemo(() => new Map(channels.map((c) => [c.id, c])), [channels])

  const labelOf = (code: string) => categories.find((c) => c.code === code)?.label ?? ''

  /** Canais de uma categoria (resolvendo favoritos/recentes/recortes). */
  const channelsFor = useMemo(() => {
    return (item: CatItem): LiveChannel[] => {
      if (item.code === '__favs') {
        return favs.map((id) => byId.get(id)).filter((c): c is LiveChannel => Boolean(c))
      }
      if (item.code === '__recent') {
        // "Jogos do dia": esportes/futebol que estão no ar agora, mais os
        // recentes. Não inventamos grade — é o que existe de esporte.
        return channels.filter(item.match)
      }
      return channels.filter(item.match)
    }
  }, [channels, favs, byId])

  const term = normalize(query)

  /** Lista final da coluna central: categoria + busca. */
  const visible = useMemo(() => {
    const item = CAT_ITEMS.find((c) => c.code === activeCat) ?? CAT_ITEMS[0]
    let list = channelsFor(item)
    if (term) {
      list = list.filter((c) => {
        const hay = normalize(
          `${c.name} ${c.description || ''} ${c.category} ${c.source || ''} ${labelOf(c.category)}`,
        )
        return matches(hay, term)
      })
    }
    return list
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [activeCat, channelsFor, term, channels])

  /** Contagem real por categoria (só mostra as que têm canal). */
  const catCounts = useMemo(() => {
    const m = new Map<string, number>()
    for (const item of CAT_ITEMS) {
      const n = item.code === '__favs' ? favs.length : channelsFor(item).length
      m.set(item.code, n)
    }
    return m
  }, [channelsFor, favs.length])

  // Canal selecionado por padrão: o primeiro da lista, quando nada escolhido.
  useEffect(() => {
    if (!selected && visible.length > 0) setSelected(visible[0])
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [visible.length])

  // Ao trocar de canal, limpa o título do programa anterior (evita mostrar o
  // programa de um canal no painel de outro).
  useEffect(() => {
    setNowTitle('')
  }, [selected?.id])

  // Mantém o item focado visível na lista.
  useEffect(() => {
    const el = listRef.current?.querySelector<HTMLElement>(`[data-idx="${chIdx}"]`)
    el?.scrollIntoView({ block: 'nearest' })
  }, [chIdx, visible.length])

  /*
    NAVEGAÇÃO POR CONTROLE REMOTO.

    ↑/↓ percorrem a coluna com foco; ←/→ trocam de coluna; OK/Enter seleciona.
    Na coluna de canais, OK toca o canal. Na de categorias, OK aplica o filtro.
    O player (coluna 2) recebe as teclas de mídia pelo próprio componente.
  */
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      // Se o player está em tela cheia, ele cuida das teclas.
      if (document.fullscreenElement) return
      const tag = (e.target as HTMLElement)?.tagName
      if (tag === 'INPUT' || tag === 'TEXTAREA') return

      if (e.key === 'ArrowRight') {
        e.preventDefault()
        setCol((c) => Math.min(2, c + 1))
        return
      }
      if (e.key === 'ArrowLeft') {
        e.preventDefault()
        setCol((c) => Math.max(0, c - 1))
        return
      }
      if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
        e.preventDefault()
        const d = e.key === 'ArrowDown' ? 1 : -1
        if (col === 0) {
          const max = CAT_ITEMS.length - 1
          setCatIdx((i) => {
            const n = Math.min(max, Math.max(0, i + d))
            setActiveCat(CAT_ITEMS[n].code)
            return n
          })
        } else if (col === 1) {
          setChIdx((i) => Math.min(visible.length - 1, Math.max(0, i + d)))
        }
        return
      }
      if (e.key === 'Enter' || e.key === ' ') {
        if (col === 1 && visible[chIdx]) {
          e.preventDefault()
          const c = visible[chIdx]
          if (!c.playable) setBlocked(c)
          else {
            pushHistory(c.id)
            setSelected(c)
            setCol(2)
          }
        }
        return
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [col, chIdx, visible])

  if (checking) {
    return (
      <div className="page">
        <div className="spinner-page">
          <div className="player-spinner" />
        </div>
      </div>
    )
  }

  if (!access?.allowed) {
    return (
      <div className="page">
        <div className="empty">
          <h3>TV ao vivo indisponível</h3>
          <p>
            {access?.mode === 'private'
              ? 'Este recurso está em fase de testes e liberado apenas para o administrador.'
              : 'Entre na sua conta para assistir à TV ao vivo.'}
          </p>
          <a href="/" className="btn btn--primary">
            Voltar ao início
          </a>
        </div>
      </div>
    )
  }

  const activeItem = CAT_ITEMS.find((c) => c.code === activeCat) ?? CAT_ITEMS[0]

  return (
    <div className="page live-page">
      <header className="live-head">
        <div>
          <h1 className="live-title">
            TV ao vivo
            <span className="live-badge">
              <span className="live-dot" /> AO VIVO
            </span>
          </h1>
          <p className="live-sub">
            {access.mode === 'private'
              ? `Modo privado — visível apenas para o administrador. ${channels.length} canais.`
              : `${channels.length} canais abertos e oficiais.`}
          </p>
        </div>
      </header>

      {loadError && (
        <div className="empty">
          <h3>Não foi possível carregar os canais</h3>
          <p>{loadError}</p>
        </div>
      )}

      <div className="live-shell">
        {/* ── COLUNA 1: CATEGORIAS ─────────────────────────────────────── */}
        <aside className={`live-col live-col--cats ${col === 0 ? 'is-focus' : ''}`}>
          <div className="live-col-head">Categorias</div>
          <div className="live-cat-list">
            {CAT_ITEMS.map((item, i) => {
              const n = catCounts.get(item.code) ?? 0
              // Favoritos só aparece quando há favorito; as demais sempre.
              if (item.code === '__favs' && n === 0) return null
              return (
                <button
                  key={item.code}
                  className={`live-cat ${activeCat === item.code ? 'is-active' : ''} ${
                    col === 0 && catIdx === i ? 'is-cursor' : ''
                  }`}
                  onClick={() => {
                    setActiveCat(item.code)
                    setCatIdx(i)
                    setCol(0)
                    setChIdx(0)
                  }}
                >
                  <span className="live-cat-icon" aria-hidden="true">
                    {item.icon}
                  </span>
                  <span className="live-cat-label">{item.label}</span>
                  <span className="live-cat-count">{n}</span>
                </button>
              )
            })}
          </div>
        </aside>

        {/* ── COLUNA 2: CANAIS ─────────────────────────────────────────── */}
        <section className={`live-col live-col--channels ${col === 1 ? 'is-focus' : ''}`}>
          <div className="live-col-head">
            <span>{activeItem.label}</span>
            <span className="live-col-count">{visible.length}</span>
          </div>

          <div className="live-search">
            <span className="live-search-icon" aria-hidden="true">
              🔍
            </span>
            <input
              type="search"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Buscar canal, número ou categoria"
              aria-label="Buscar canal"
              className="live-search-input"
            />
            {query && (
              <button className="live-search-clear" onClick={() => setQuery('')} aria-label="Limpar busca">
                ✕
              </button>
            )}
          </div>

          <div className="live-ch-list" ref={listRef}>
            {visible.length === 0 ? (
              <div className="live-empty">
                <strong>{term ? 'Nenhum canal encontrado' : 'Nenhum canal nesta categoria'}</strong>
                <span>
                  {term ? `Nada corresponde a “${query.trim()}”.` : 'Escolha outra categoria.'}
                </span>
              </div>
            ) : (
              visible.map((c, i) => (
                <div
                  key={c.id}
                  data-idx={i}
                  className={`live-ch ${selected?.id === c.id ? 'is-active' : ''} ${
                    col === 1 && chIdx === i ? 'is-cursor' : ''
                  }`}
                  onClick={() => {
                    setChIdx(i)
                    setCol(1)
                    if (!c.playable) setBlocked(c)
                    else {
                      pushHistory(c.id)
                      setSelected(c)
                    }
                  }}
                >
                  <span className="live-ch-num">{String(i + 1).padStart(3, '0')}</span>
                  <span className="live-ch-logo">
                    {c.logo ? (
                      <img src={c.logo} alt="" loading="lazy" />
                    ) : (
                      <span className="live-ch-initial">{c.name.slice(0, 2).toUpperCase()}</span>
                    )}
                  </span>
                  <span className="live-ch-body">
                    <strong>{c.name}</strong>
                    <em>{labelOf(c.category) || c.category}</em>
                  </span>
                  {c.playable ? (
                    <span className="live-ch-live" title="Ao vivo">
                      <span className="live-dot" />
                    </span>
                  ) : (
                    <span className="live-ch-off" title="Sem fonte aberta">
                      —
                    </span>
                  )}
                  <button
                    className={`live-ch-fav ${favs.includes(c.id) ? 'is-on' : ''}`}
                    onClick={(e) => {
                      e.stopPropagation()
                      toggleFav(c.id)
                    }}
                    aria-label={favs.includes(c.id) ? `Remover ${c.name} dos favoritos` : `Favoritar ${c.name}`}
                    aria-pressed={favs.includes(c.id)}
                  >
                    <StarIcon size={14} filled={favs.includes(c.id)} />
                  </button>
                </div>
              ))
            )}
          </div>
        </section>

        {/* ── COLUNA 3: PLAYER + PROGRAMAÇÃO ───────────────────────────── */}
        <section className={`live-col live-col--player ${col === 2 ? 'is-focus' : ''}`}>
          {selected ? (
            <>
              <div className="live-stage">
                {selected.kind === 'youtube' ? (
                  <LiveYoutubePlayer
                    channel={selected}
                    onClose={() => setSelected(null)}
                    inline
                    onTitle={setNowTitle}
                  />
                ) : (
                  <LivePlayer
                    channel={selected}
                    onClose={() => setSelected(null)}
                    inline
                    onPrev={
                      visible.findIndex((c) => c.id === selected.id) > 0
                        ? () => {
                            const next = visible[visible.findIndex((c) => c.id === selected.id) - 1]
                            pushHistory(next.id)
                            setSelected(next)
                          }
                        : undefined
                    }
                    onNext={
                      visible.findIndex((c) => c.id === selected.id) >= 0 &&
                      visible.findIndex((c) => c.id === selected.id) < visible.length - 1
                        ? () => {
                            const next = visible[visible.findIndex((c) => c.id === selected.id) + 1]
                            pushHistory(next.id)
                            setSelected(next)
                          }
                        : undefined
                    }
                  />
                )}
              </div>

              <div className="live-now">
                <div className="live-now-head">
                  <span className="live-now-badge">
                    <span className="live-dot" /> AGORA
                  </span>
                  <strong>{selected.name}</strong>
                </div>
                <p className="live-now-desc">
                  {nowTitle || selected.description || labelOf(selected.category)}
                </p>
                <div className="live-now-meta">
                  <span>{labelOf(selected.category) || selected.category}</span>
                  <span>·</span>
                  <span>{selected.source}</span>
                </div>
                <p className="live-now-note">
                  O título do programa aparece quando a emissora o informa na transmissão. A grade
                  completa (próximos programas) não é exibida porque o MovieFlix não recebe um guia
                  eletrônico (EPG) das emissoras.
                </p>
              </div>
            </>
          ) : (
            <div className="live-stage live-stage--empty">
              <div className="live-empty">
                <strong>Escolha um canal</strong>
                <span>Selecione na lista ao lado para assistir aqui dentro.</span>
              </div>
            </div>
          )}
        </section>
      </div>

      {blocked && (
        <div className="live-player-backdrop" onClick={() => setBlocked(null)}>
          <div className="live-blocked" onClick={(e) => e.stopPropagation()}>
            <div className="live-blocked-logo">
              <img src={blocked.logo} alt="" />
            </div>
            <h3>{blocked.name}</h3>
            <p>
              O sinal desta emissora não é distribuído em HLS aberto — ela só o disponibiliza no
              próprio aplicativo. Por isso não é possível reproduzi-la aqui dentro.
            </p>
            <p className="live-blocked-note">
              Os canais que aparecem com o ponto <strong>AO VIVO</strong> tocam direto no MovieFlix.
            </p>
            <button className="btn btn--primary" onClick={() => setBlocked(null)}>
              Entendi
            </button>
          </div>
        </div>
      )}
    </div>
  )
}
