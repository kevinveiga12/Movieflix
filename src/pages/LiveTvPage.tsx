import { useEffect, useRef, useState } from 'react'
import Hls from 'hls.js'
import { useAuth } from '../context/AuthContext'
import {
  fetchLiveAccess,
  fetchLiveChannels,
  fetchLiveTicket,
  liveStreamUrl,
  type LiveAccess,
  type LiveCategory,
  type LiveChannel,
} from '../lib/liveTv'
import { PlayIcon, PauseIcon, VolumeIcon, FullscreenIcon, ArrowLeft } from '../components/Icons'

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
 * TV AO VIVO — página do site.
 *
 * ════════════════════════════════════════════════════════════════════════════
 * PLAYER PRÓPRIO, INDEPENDENTE DO DE FILMES/SÉRIES
 * ════════════════════════════════════════════════════════════════════════════
 *
 * Não importa nada de `PlayerPage.tsx` e não compartilha estado com ele. Isso é
 * deliberado: o pedido proíbe tocar no player de filmes, no limite de qualidade
 * e no sistema de proteção de conteúdo. Um bug aqui não pode alcançar um filme.
 *
 * O que este player faz:
 *   • reproduz HLS ao vivo (hls.js, com fallback nativo do Safari);
 *   • pausa/retoma quando o provedor permite (ao vivo, pausar é "congelar");
 *   • tela cheia;
 *   • indicador de carregamento;
 *   • tratamento de erro com reconexão controlada (3 tentativas, com espera
 *     crescente) — TV ao vivo cai, e cair sem tentar de novo é pior que esperar;
 *   • controles que somem sozinhos depois de 4 s, e voltam ao tocar.
 *
 * NÃO aplica limite de qualidade: TV ao vivo é outro recurso, com outra regra.
 */
export function LiveTvPage() {
  const { user } = useAuth()

  const [access, setAccess] = useState<LiveAccess | null>(null)
  const [checking, setChecking] = useState(true)
  const [categories, setCategories] = useState<LiveCategory[]>([])
  const [channels, setChannels] = useState<LiveChannel[]>([])
  const [loadError, setLoadError] = useState<string | null>(null)
  const [activeCat, setActiveCat] = useState<string | null>(null)
  // Busca local: refina a lista já carregada, sem ida ao servidor.
  const [query, setQuery] = useState('')
  const [playing, setPlaying] = useState<LiveChannel | null>(null)
  // Canal sem link direto: avisamos DENTRO do MovieFlix, sem abrir site externo.
  const [blocked, setBlocked] = useState<LiveChannel | null>(null)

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

  if (checking) {
    return (
      <div className="page">
        <div className="spinner-page">
          <div className="player-spinner" />
        </div>
      </div>
    )
  }

  // Sem sessão ou sem autorização: a página não existe para este usuário.
  // Não é só a aba escondida — a rota também recusa, e as APIs devolvem 403.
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

  const visible = activeCat ? channels.filter((c) => c.category === activeCat) : channels
  const catsWithChannels = categories.filter((c) => channels.some((ch) => ch.category === c.code))

  /** Rótulo legível de uma categoria (para a busca casar "Notícias"). */
  const labelOf = (code: string) => categories.find((c) => c.code === code)?.label ?? ''

  /*
    BUSCA

    Filtra sobre a lista já carregada, não no servidor: o módulo entrega o
    catálogo inteiro de uma vez (~2 mil canais), então o recorte local é
    instantâneo e não gera uma requisição por tecla digitada.

    Casa nome, categoria e a descrição — digitar "notícia" acha os canais de
    notícia mesmo que o nome não tenha a palavra.
  */
  const term = normalize(query)
  const searched = term
    ? visible.filter((c) => {
        // Nome, descrição, categoria e fonte — normalizados (sem acento,
        // minúsculo), para "noticia" achar "Notícias" e "musica" achar "Música".
        const hay = normalize(
          `${c.name} ${c.description || ''} ${c.category} ${c.source || ''} ${labelOf(c.category)}`,
        )
        return hay.includes(term)
      })
    : visible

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

      {catsWithChannels.length > 0 && (
        <div className="live-cats">
          <button
            className={`chip ${activeCat === null ? 'active' : ''}`}
            onClick={() => setActiveCat(null)}
          >
            Todos
          </button>
          {catsWithChannels.map((c) => (
            <button
              key={c.code}
              className={`chip ${activeCat === c.code ? 'active' : ''}`}
              onClick={() => setActiveCat(c.code)}
            >
              {c.label}
            </button>
          ))}
        </div>
      )}

      <div className="live-search">
        <span className="live-search-icon" aria-hidden="true">
          🔍
        </span>
        <input
          type="search"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          placeholder="Buscar canal"
          aria-label="Buscar canal"
          className="live-search-input"
        />
        {query && (
          <button className="live-search-clear" onClick={() => setQuery('')} aria-label="Limpar busca">
            ✕
          </button>
        )}
      </div>

      {searched.length === 0 && !loadError ? (
        <div className="empty">
          <h3>{term ? 'Nenhum canal encontrado' : 'Nenhum canal nesta categoria'}</h3>
          <p>
            {term
              ? `Nada corresponde a “${query.trim()}”.`
              : 'Escolha outra categoria ou volte para “Todos”.'}
          </p>
        </div>
      ) : (
        <div className="live-grid">
          {searched.map((c) => (
            <button
              key={c.id}
              className="live-card"
              onClick={() => {
                /*
                  REGRA: REPRODUÇÃO DENTRO DO MOVIEFLIX.

                  Antes, canal sem link direto abria `window.open(officialUrl)`
                  — o usuário saía do app, exatamente o que o pedido proíbe.
                  Agora mostramos um aviso DENTRO da página, explicando que o
                  sinal daquela emissora só existe no player dela. Nenhum
                  redirecionamento, nenhuma aba nova.
                */
                if (!c.playable) {
                  setBlocked(c)
                } else {
                  setPlaying(c)
                }
              }}
            >
              <div className="live-card-logo">
                <img src={c.logo} alt="" loading="lazy" />
                <span className="live-card-live">
                  <span className="live-dot" /> AO VIVO
                </span>
              </div>
              <div className="live-card-body">
                <strong>{c.name}</strong>
                <span>{c.description}</span>
                <em>{c.source}</em>
                {!c.playable && (
                  <span className="live-card-official">só no app da emissora</span>
                )}
              </div>
            </button>
          ))}
        </div>
      )}

      {playing && (
        <LivePlayer
          channel={playing}
          onClose={() => setPlaying(null)}
          /*
            TROCA DE CANAL PELO CONTROLE REMOTO (↑/↓).

            A sequência de zapping é a lista que o usuário está vendo agora
            (respeita categoria e busca), como numa TV. Nas pontas paramos —
            não damos a volta, para o usuário não se perder.
          */
          onPrev={
            searched.findIndex((c) => c.id === playing.id) > 0
              ? () => setPlaying(searched[searched.findIndex((c) => c.id === playing.id) - 1])
              : undefined
          }
          onNext={
            searched.findIndex((c) => c.id === playing.id) >= 0 &&
            searched.findIndex((c) => c.id === playing.id) < searched.length - 1
              ? () => setPlaying(searched[searched.findIndex((c) => c.id === playing.id) + 1])
              : undefined
          }
        />
      )}

      {blocked && (
        <div className="live-player-backdrop" onClick={() => setBlocked(null)}>
          <div className="live-blocked" onClick={(e) => e.stopPropagation()}>
            <div className="live-blocked-logo">
              <img src={blocked.logo} alt="" />
            </div>
            <h3>{blocked.name}</h3>
            <p>
              O sinal desta emissora não é distribuído em HLS aberto — ela só o
              disponibiliza no próprio aplicativo. Por isso não é possível
              reproduzi-la aqui dentro.
            </p>
            <p className="live-blocked-note">
              Os canais que aparecem com o selo <strong>AO VIVO</strong> tocam
              direto no MovieFlix.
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

/**
 * Player da TV ao vivo.
 *
 * Componente separado e autocontido: monta o hls.js, cuida dos controles e
 * desmonta tudo ao fechar. Nenhuma referência ao player de filmes.
 */
function LivePlayer({
  channel,
  onClose,
  onPrev,
  onNext,
}: {
  channel: LiveChannel
  onClose: () => void
  onPrev?: () => void
  onNext?: () => void
}) {
  const videoRef = useRef<HTMLVideoElement | null>(null)
  const hlsRef = useRef<Hls | null>(null)
  const hideTimer = useRef<number | null>(null)
  const retryTimer = useRef<number | null>(null)
  const retries = useRef(0)

  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [paused, setPaused] = useState(false)
  const [muted, setMuted] = useState(false)
  const [showUi, setShowUi] = useState(true)
  // Muda para forçar o efeito de montagem a rodar de novo (reconectar sem
  // recarregar a página — recarregar tirava o usuário da TV ao vivo).
  const [attempt, setAttempt] = useState(0)

  /** Reinicia o relógio do auto-hide. Chamado em toda interação. */
  function poke() {
    setShowUi(true)
    if (hideTimer.current) window.clearTimeout(hideTimer.current)
    hideTimer.current = window.setTimeout(() => setShowUi(false), 4000)
  }

  useEffect(() => {
    poke()
    return () => {
      if (hideTimer.current) window.clearTimeout(hideTimer.current)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  // ── Montagem do stream ────────────────────────────────────────────────────
  useEffect(() => {
    const video = videoRef.current
    if (!video) return

    let destroyed = false

    async function attach() {
      if (destroyed || !video) return
      setError(null)
      setLoading(true)

      /*
        TICKET ANTES DO MANIFESTO.

        O hls.js busca o manifesto sem cabeçalho de autorização, então a URL
        precisa carregar o ticket (`?t=`). Ele é pedido aqui, com a sessão, e
        renovado a cada tentativa — um ticket vencido daria 401.
      */
      let src: string
      try {
        const ticket = await fetchLiveTicket(channel.id)
        if (destroyed) return
        src = liveStreamUrl(channel.id, ticket)
      } catch (e) {
        if (destroyed) return
        setError(e instanceof Error ? e.message : 'Não foi possível autorizar este canal.')
        setLoading(false)
        return
      }

      if (Hls.isSupported()) {
        const hls = new Hls({
          // Ao vivo: começa perto da borda e não guarda buffer grande.
          liveSyncDurationCount: 3,
          maxBufferLength: 20,
          enableWorker: true,
        })
        hlsRef.current = hls
        hls.loadSource(src)
        hls.attachMedia(video)

        hls.on(Hls.Events.MANIFEST_PARSED, () => {
          void video.play().catch(() => setPaused(true))
        })
        hls.on(Hls.Events.ERROR, (_e, data) => {
          if (!data.fatal) return
          /*
            TICKET VENCIDO / RECUSADO.

            401 e 403 aqui quase sempre significam ticket expirado. Renovar é
            barato: `attach()` pede um ticket novo antes de recarregar, então
            basta reanexar sem gastar uma das 3 tentativas de rede.
          */
          const code = data.response?.code
          if (code === 401 || code === 403) {
            hls.destroy()
            hlsRef.current = null
            void attach()
            return
          }
          // Erro fatal: tenta de novo até 3 vezes, com espera crescente.
          if (retries.current < 3) {
            retries.current += 1
            const wait = 1500 * retries.current
            setError(`Reconectando… (${retries.current}/3)`)
            retryTimer.current = window.setTimeout(() => {
              hls.destroy()
              hlsRef.current = null
              attach()
            }, wait)
          } else {
            /*
              Mensagem específica, não genérica.

              O texto antigo ("Não foi possível conectar a este canal. Tente
              novamente mais tarde.") era o mesmo para 404, 403, CORS, codec e
              timeout — o usuário não sabia se o canal estava fora do ar, se
              era problema da rede dele, ou se o canal simplesmente não existe
              mais. Agora o tipo do erro do hls.js vai junto, e o botão de
              tentar de novo aparece em vez de só um texto.
            */
            const kind = data.details || data.type || 'erro desconhecido'
            setError(
              data.response?.code === 404
                ? 'Este canal saiu do ar (endereço não encontrado).'
                : data.response?.code === 403
                  ? 'O canal recusou a conexão. Pode estar bloqueado na sua região.'
                  : `Não foi possível abrir este canal (${kind}).`,
            )
            setLoading(false)
          }
        })
      } else if (video.canPlayType('application/vnd.apple.mpegurl')) {
        // Safari/iOS: HLS nativo.
        video.src = src
        void video.play().catch(() => setPaused(true))
      } else {
        setError('Este navegador não reproduz HLS.')
        setLoading(false)
      }
    }

    attach()

    return () => {
      destroyed = true
      if (retryTimer.current) window.clearTimeout(retryTimer.current)
      hlsRef.current?.destroy()
      hlsRef.current = null
      if (video) {
        video.removeAttribute('src')
        video.load()
      }
    }
  }, [channel.id, attempt])

  // ── Estado real do vídeo ──────────────────────────────────────────────────
  useEffect(() => {
    const video = videoRef.current
    if (!video) return
    const onPlay = () => setPaused(false)
    const onPause = () => setPaused(true)
    const onWaiting = () => setLoading(true)
    const onPlaying = () => {
      setLoading(false)
      retries.current = 0
    }
    video.addEventListener('play', onPlay)
    video.addEventListener('pause', onPause)
    video.addEventListener('waiting', onWaiting)
    video.addEventListener('playing', onPlaying)
    return () => {
      video.removeEventListener('play', onPlay)
      video.removeEventListener('pause', onPause)
      video.removeEventListener('waiting', onWaiting)
      video.removeEventListener('playing', onPlaying)
    }
  }, [])

  /*
    TECLADO E CONTROLE REMOTO.

    Além do teclado do navegador, muitos controles remotos de Android TV e
    TV Box enviam as mesmas teclas de mídia do padrão de TV. Mapeamos as duas
    famílias para o player não depender de mouse:

      Esc / Backspace        → fecha o player
      Espaço / k / Enter     → play/pause
      MediaPlayPause         → play/pause (tecla de controle remoto)
      m                      → mudo
      f                      → tela cheia
      ↑ / ↓                  → canal anterior / próximo (zapping)
  */
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape' || e.key === 'Backspace') {
        onClose()
        return
      }
      /*
        ZAPPING PELO CONTROLE REMOTO.

        Muitos controles de Android TV / TV Box mandam as setas como
        ArrowUp/ArrowDown. Trocamos de canal sem voltar à lista, como numa TV.
        `preventDefault` evita que a página role junto.
      */
      if (e.key === 'ArrowUp') {
        if (onPrev) {
          e.preventDefault()
          onPrev()
        }
        return
      }
      if (e.key === 'ArrowDown') {
        if (onNext) {
          e.preventDefault()
          onNext()
        }
        return
      }
      if (e.key === ' ' || e.key === 'k' || e.key === 'Enter' || e.key === 'MediaPlayPause') {
        e.preventDefault()
        togglePlay()
        return
      }
      if (e.key === 'm' || e.key === 'M') {
        toggleMute()
        return
      }
      if (e.key === 'f' || e.key === 'F') {
        toggleFullscreen()
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [onPrev, onNext])

  function togglePlay() {
    const video = videoRef.current
    if (!video) return
    if (video.paused) void video.play().catch(() => {})
    else video.pause()
    poke()
  }

  function toggleMute() {
    const video = videoRef.current
    if (!video) return
    video.muted = !video.muted
    setMuted(video.muted)
    poke()
  }

  function toggleFullscreen() {
    const el = videoRef.current?.parentElement
    if (!el) return
    if (document.fullscreenElement) void document.exitFullscreen()
    else void el.requestFullscreen?.().catch(() => {})
    poke()
  }

  return (
    <div className="live-player-backdrop" onClick={onClose}>
      <div
        className="live-player"
        onClick={(e) => {
          e.stopPropagation()
          poke()
        }}
      >
        <video
          ref={videoRef}
          className="live-video"
          playsInline
          autoPlay
          controls={false}
        />

        {loading && !error && (
          <div className="live-player-loading">
            <div className="player-spinner" />
            <span>Conectando a {channel.name}…</span>
          </div>
        )}

        {error && (
          <div className="live-player-error">
            <strong>{error}</strong>
            <button
              className="btn btn--primary btn--sm"
              onClick={() => {
                /*
                  RECONECTAR SEM RECARREGAR.

                  Antes: `window.location.reload()` — o usuário perdia a aba,
                  o canal e o scroll. Agora só incrementamos `attempt`, o que
                  reexecuta o efeito de montagem: pede ticket novo, destrói o
                  hls.js antigo e reanexa. Tudo dentro do player.
                */
                retries.current = 0
                setError(null)
                setLoading(true)
                setAttempt((n) => n + 1)
              }}
            >
              Tentar de novo
            </button>
          </div>
        )}

        <div className={`live-player-ui ${showUi ? 'is-visible' : ''}`}>
          <div className="live-player-top">
            <button className="live-icon-btn" onClick={onClose} aria-label="Fechar">
              <ArrowLeft size={20} />
            </button>
            <div className="live-player-title">
              <img src={channel.logo} alt="" />
              <div>
                <strong>{channel.name}</strong>
                <span>
                  <span className="live-dot" /> AO VIVO
                </span>
              </div>
            </div>
          </div>

          <div className="live-player-bottom">
            <button className="live-icon-btn" onClick={togglePlay} aria-label={paused ? 'Reproduzir' : 'Pausar'}>
              {paused ? <PlayIcon size={22} /> : <PauseIcon size={22} />}
            </button>
            <button className="live-icon-btn" onClick={toggleMute} aria-label={muted ? 'Ativar som' : 'Silenciar'}>
              <VolumeIcon size={20} muted={muted} />
            </button>
            <div className="live-player-live-tag">
              <span className="live-dot" /> AO VIVO
            </div>
            <div className="live-player-spacer" />
            <button className="live-icon-btn" onClick={toggleFullscreen} aria-label="Tela cheia">
              <FullscreenIcon size={20} />
            </button>
          </div>
        </div>
      </div>
    </div>
  )
}
