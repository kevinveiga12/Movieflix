import { useEffect, useMemo, useRef, useState } from 'react'
import { useSearchParams, useNavigate } from 'react-router-dom'
import { PosterCard } from '../components/PosterCard'
import { SearchIcon, XIcon } from '../components/Icons'
import {
  loadCatalog,
  searchTitles,
  sortTitles,
  playableMovies,
  lerHistoricoBusca,
  salvarNoHistoricoBusca,
  limparHistoricoBusca,
} from '../lib/catalog'
import { usePesquisaVoz, interpretarComandoVoz } from '../lib/usePesquisaVoz'

export function SearchPage() {
  const [params, setParams] = useSearchParams()
  const navigate = useNavigate()
  const [ready, setReady] = useState(false)
  const [query, setQuery] = useState(params.get('q') ?? '')
  const [debounced, setDebounced] = useState(query)
  const [filter, setFilter] = useState<'all' | 'movie' | 'tv'>('all')
  const [historico, setHistorico] = useState<string[]>(() => lerHistoricoBusca())
  const [mostrarSugestoes, setMostrarSugestoes] = useState(false)
  const inputRef = useRef<HTMLInputElement>(null)

  useEffect(() => {
    loadCatalog().then(() => setReady(true))
  }, [])

  useEffect(() => {
    const id = setTimeout(() => setDebounced(query), 220)
    return () => clearTimeout(id)
  }, [query])

  useEffect(() => {
    const next = new URLSearchParams(params)
    if (debounced.trim()) next.set('q', debounced.trim())
    else next.delete('q')
    setParams(next, { replace: true })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [debounced])

  const results = useMemo(() => {
    if (!ready || !debounced.trim()) return []
    const type = filter === 'all' ? undefined : filter
    return searchTitles(debounced, type).slice(0, 200)
  }, [ready, debounced, filter])

  // Sugestões enquanto digita: títulos que contêm o termo.
  const sugestoes = useMemo(() => {
    if (!ready || !mostrarSugestoes) return []
    const termo = debounced.trim()
    if (termo.length < 2) return []
    return searchTitles(termo).slice(0, 6)
  }, [ready, debounced, mostrarSugestoes])

  const populares = useMemo(() => {
    if (!ready || debounced.trim()) return []
    return sortTitles(playableMovies(), 'popular').slice(0, 12)
  }, [ready, debounced])

  const executarBusca = (termo: string) => {
    const limpo = termo.trim()
    if (!limpo) return
    setQuery(limpo)
    setDebounced(limpo)
    setMostrarSugestoes(false)
    setHistorico(salvarNoHistoricoBusca(limpo))
    inputRef.current?.blur()
  }

  // Pesquisa por voz: preenche o campo e executa.
  const voz = usePesquisaVoz({
    idioma: 'pt-BR',
    onResultado: (fala) => {
      const { termo, tipo } = interpretarComandoVoz(fala)
      if (tipo) setFilter(tipo)
      if (termo) executarBusca(termo)
    },
  })

  return (
    <div className="page" style={{ paddingTop: 32 }}>
      <div className="search-bar" style={{ position: 'relative' }}>
        <SearchIcon size={20} />
        <input
          ref={inputRef}
          autoFocus
          type="search"
          placeholder="Buscar filmes e séries…"
          value={query}
          onChange={(e) => {
            setQuery(e.target.value)
            setMostrarSugestoes(true)
          }}
          onFocus={() => setMostrarSugestoes(true)}
          onBlur={() => window.setTimeout(() => setMostrarSugestoes(false), 150)}
          onKeyDown={(e) => {
            if (e.key === 'Enter') executarBusca(query)
            if (e.key === 'Escape') navigate(-1)
          }}
          aria-label="Buscar títulos"
        />

        <div style={{ position: 'absolute', right: 8, top: '50%', transform: 'translateY(-50%)', display: 'flex', gap: 4 }}>
          {query && (
            <button className="icon-btn" onClick={() => setQuery('')} aria-label="Limpar busca">
              <XIcon size={18} />
            </button>
          )}
          <button
            className="icon-btn"
            onClick={() => (voz.ouvindo ? voz.parar() : voz.iniciar())}
            disabled={!voz.disponivel}
            aria-label="Pesquisar por voz"
            title={voz.disponivel ? 'Pesquisar por voz' : 'Este dispositivo não oferece reconhecimento de voz'}
            style={{
              opacity: voz.disponivel ? 1 : 0.4,
              cursor: voz.disponivel ? 'pointer' : 'not-allowed',
              color: voz.ouvindo ? 'var(--mf-red-bright)' : undefined,
            }}
          >
            {/* Ícone de microfone em SVG inline (mesmo traço dos demais ícones). */}
            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
              <rect x="9" y="2" width="6" height="12" rx="3" />
              <path d="M5 10a7 7 0 0 0 14 0" />
              <line x1="12" y1="19" x2="12" y2="22" />
            </svg>
          </button>
        </div>

        {/* Sugestões enquanto digita */}
        {sugestoes.length > 0 && (
          <div
            style={{
              position: 'absolute',
              left: 0,
              right: 0,
              top: '100%',
              marginTop: 8,
              zIndex: 40,
              background: 'var(--mf-surface, #141414)',
              border: '1px solid rgba(255,255,255,0.12)',
              borderRadius: 14,
              overflow: 'hidden',
            }}
          >
            {sugestoes.map((s) => (
              <button
                key={`${s.type}-${s.tmdb_id}`}
                onMouseDown={(e) => e.preventDefault()}
                onClick={() => executarBusca(s.title)}
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  gap: 10,
                  width: '100%',
                  padding: '10px 14px',
                  background: 'transparent',
                  border: 0,
                  color: 'inherit',
                  textAlign: 'left',
                  cursor: 'pointer',
                }}
              >
                <SearchIcon size={15} />
                <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>{s.title}</span>
              </button>
            ))}
          </div>
        )}
      </div>

      {/* Estado do microfone */}
      {voz.ouvindo && (
        <p className="muted" style={{ textAlign: 'center', marginTop: 10, fontSize: '0.88rem' }}>
          Ouvindo… fale o nome do filme ou série.
        </p>
      )}
      {voz.erro && (
        <p style={{ textAlign: 'center', marginTop: 10, fontSize: '0.88rem', color: 'var(--mf-red-bright)' }}>{voz.erro}</p>
      )}
      {!voz.disponivel && (
        <p className="muted" style={{ textAlign: 'center', marginTop: 10, fontSize: '0.78rem' }}>
          Reconhecimento de voz indisponível neste dispositivo — a busca por texto funciona normalmente.
        </p>
      )}

      <div className="filters" style={{ justifyContent: 'center' }}>
        {(
          [
            ['all', 'Tudo'],
            ['movie', 'Filmes'],
            ['tv', 'Séries'],
          ] as const
        ).map(([k, label]) => (
          <button key={k} className={`chip ${filter === k ? 'active' : ''}`} onClick={() => setFilter(k)}>
            {label}
          </button>
        ))}
      </div>

      {!ready ? (
        <div className="grid" data-tv-row>
          {Array.from({ length: 12 }).map((_, i) => (
            <div key={i} className="skeleton skeleton-card" />
          ))}
        </div>
      ) : debounced.trim() ? (
        results.length ? (
          <>
            <p className="muted" style={{ marginBottom: 18, fontSize: '0.88rem' }}>
              {results.length} resultado(s) para “{debounced}”
            </p>
            <div className="grid" data-tv-row>
              {results.map((t) => (
                <PosterCard key={`${t.type}-${t.tmdb_id}`} title={t} />
              ))}
            </div>
          </>
        ) : (
          <div className="empty">
            <div className="empty-icon">
              <SearchIcon size={30} />
            </div>
            <h3>Nada encontrado para “{debounced}”</h3>
            <p>Verifique a grafia ou tente um termo mais curto.</p>
          </div>
        )
      ) : (
        <>
          {historico.length > 0 && (
            <div style={{ marginBottom: 26 }}>
              <div className="section-head">
                <h2 className="section-title">Pesquisas recentes</h2>
                <button
                  className="section-link"
                  onClick={() => setHistorico(limparHistoricoBusca())}
                  style={{ background: 'transparent', border: 0, cursor: 'pointer' }}
                >
                  Limpar
                </button>
              </div>
              <div className="filters">
                {historico.map((termo) => (
                  <button key={termo} className="chip" onClick={() => executarBusca(termo)}>
                    {termo}
                  </button>
                ))}
              </div>
            </div>
          )}

          <div className="section-head">
            <h2 className="section-title">Populares agora</h2>
          </div>
          <div className="grid" data-tv-row>
            {populares.map((t) => (
              <PosterCard key={`${t.type}-${t.tmdb_id}`} title={t} />
            ))}
          </div>
        </>
      )}
    </div>
  )
}
