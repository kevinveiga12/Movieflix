import { useEffect, useRef, useState } from 'react'
import Hls from 'hls.js'
import { fetchLiveEmbed, fetchLiveTicket, liveStreamUrl, type LiveChannel } from '../lib/liveTv'
import { PlayIcon, PauseIcon, VolumeIcon, FullscreenIcon, ArrowLeft } from '../components/Icons'

/*
  PLAYERS DA TV AO VIVO — extraídos de LiveTvPage.tsx.

  Ficam num arquivo próprio porque a página passou a ser um layout de três
  colunas (categorias / canais / player+programação) e o arquivo único estava
  com mais de mil linhas. Nenhuma lógica mudou: o player HLS e o player de
  embed do YouTube são exatamente os mesmos, só moram aqui.

  Nada aqui toca o player de filmes/séries.
*/

/**
 * Player de canal com transmissão OFICIAL no YouTube.
 *
 * ════════════════════════════════════════════════════════════════════════════
 * POR QUE IFRAME E NÃO HLS
 * ════════════════════════════════════════════════════════════════════════════
 *
 * Globo, Band, Record, SBT, CNN, Jovem Pan, TV Senado, Canal Gov e ESPN não
 * publicam HLS aberto — o sinal completo está atrás de DRM/assinatura. O que
 * elas publicam de forma aberta e autorizada é a transmissão ao vivo no canal
 * oficial do YouTube, com o player de embed habilitado pela própria emissora.
 *
 * Reproduzir por esse embed é distribuição autorizada: o vídeo é servido pelo
 * YouTube, dentro do iframe oficial, e a emissora recebe a audiência. Não é
 * relay pirata, não é engenharia reversa, não contorna DRM.
 *
 * O ID do vídeo ao vivo muda a cada transmissão, então pedimos ao servidor
 * (`/api/live-tv/embed`) o ID ATUAL, já confirmado como ao vivo. Se o canal
 * não estiver transmitindo agora, mostramos "fora do ar" — nunca um iframe
 * vazio fingindo que está no ar.
 *
 * A reprodução acontece DENTRO do MovieFlix: o iframe fica no nosso player,
 * em tela cheia quando pedido. Nenhuma aba nova, nenhum redirecionamento.
 */
export function LiveYoutubePlayer({
  channel,
  onClose,
  inline = false,
  onTitle,
}: {
  channel: LiveChannel
  onClose: () => void
  /** `true`: renderiza dentro da coluna do player, sem cobrir a tela. */
  inline?: boolean
  /** Recebe o título REAL da transmissão (o que a emissora exibe agora). */
  onTitle?: (t: string) => void
}) {
  const [embedUrl, setEmbedUrl] = useState<string | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [offline, setOffline] = useState(false)
  const [attempt, setAttempt] = useState(0)
  const wrapRef = useRef<HTMLDivElement | null>(null)

  useEffect(() => {
    let cancelled = false
    setLoading(true)
    setError(null)
    setOffline(false)
    fetchLiveEmbed(channel.id)
      .then((r) => {
        if (cancelled) return
        if (r.live && r.embedUrl) {
          setEmbedUrl(r.embedUrl)
          // Título real do programa, quando a emissora o informa.
          onTitle?.(r.title || '')
        } else {
          setOffline(true)
          onTitle?.('')
        }
        setLoading(false)
      })
      .catch((e: Error) => {
        if (cancelled) return
        setError(e.message)
        setLoading(false)
      })
    return () => {
      cancelled = true
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [channel.id, attempt])

  // Esc fecha o player.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose()
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose])

  function toggleFullscreen() {
    const el = wrapRef.current
    if (!el) return
    if (document.fullscreenElement) void document.exitFullscreen()
    else void el.requestFullscreen?.().catch(() => {})
  }

  return (
    <div
      className={inline ? 'live-inline' : 'live-player-backdrop'}
      onClick={inline ? undefined : onClose}
    >
      <div className="live-player" ref={wrapRef} onClick={(e) => e.stopPropagation()}>
        {embedUrl && !offline && (
          <iframe
            className="live-video"
            src={embedUrl}
            title={channel.name}
            allow="autoplay; encrypted-media; picture-in-picture; fullscreen"
            allowFullScreen
            referrerPolicy="strict-origin-when-cross-origin"
          />
        )}

        {loading && (
          <div className="live-player-loading">
            <div className="player-spinner" />
            <span>Conectando a {channel.name}…</span>
          </div>
        )}

        {offline && (
          <div className="live-player-error">
            <strong>{channel.name} não está transmitindo ao vivo agora.</strong>
            <p className="live-blocked-note">
              A emissora não está com transmissão aberta neste momento. Tente novamente mais tarde.
            </p>
            <button
              className="btn btn--primary btn--sm"
              onClick={() => {
                setAttempt((n) => n + 1)
              }}
            >
              Verificar de novo
            </button>
          </div>
        )}

        {error && (
          <div className="live-player-error">
            <strong>{error}</strong>
            <button
              className="btn btn--primary btn--sm"
              onClick={() => {
                setError(null)
                setAttempt((n) => n + 1)
              }}
            >
              Tentar de novo
            </button>
          </div>
        )}

        <div className="live-player-ui is-visible">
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

/**
 * Player da TV ao vivo.
 *
 * Componente separado e autocontido: monta o hls.js, cuida dos controles e
 * desmonta tudo ao fechar. Nenhuma referência ao player de filmes.
 */
export function LivePlayer({
  channel,
  onClose,
  onPrev,
  onNext,
  inline = false,
}: {
  channel: LiveChannel
  onClose: () => void
  onPrev?: () => void
  onNext?: () => void
  /** `true`: renderiza dentro da coluna do player, sem cobrir a tela. */
  inline?: boolean
}) {
  const videoRef = useRef<HTMLVideoElement | null>(null)
  const hlsRef = useRef<Hls | null>(null)
  const hideTimer = useRef<number | null>(null)
  const retryTimer = useRef<number | null>(null)
  const retries = useRef(0)
  const shellRef = useRef<HTMLDivElement | null>(null)

  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [paused, setPaused] = useState(false)
  const [muted, setMuted] = useState(false)
  const [volume, setVolume] = useState(1)
  const [showUi, setShowUi] = useState(true)
  const [isFs, setIsFs] = useState(false)
  // Nome do canal que acabou de entrar, para o overlay de zapping.
  const [zapName, setZapName] = useState<string | null>(null)
  // Muda para forçar o efeito de montagem a rodar de novo (reconectar sem
  // recarregar a página — recarregar tirava o usuário da TV ao vivo).
  const [attempt, setAttempt] = useState(0)

  /**
   * Reinicia o relógio do auto-hide. Chamado em toda interação.
   *
   * 3 s, não 4: o pedido é explícito ("ocultar após aproximadamente três
   * segundos"). Com o mouse virtual e o D-pad, 4 s deixava a barra na frente
   * do vídeo tempo demais.
   */
  function poke() {
    setShowUi(true)
    if (hideTimer.current) window.clearTimeout(hideTimer.current)
    hideTimer.current = window.setTimeout(() => setShowUi(false), 3000)
  }

  useEffect(() => {
    poke()
    return () => {
      if (hideTimer.current) window.clearTimeout(hideTimer.current)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  /*
    OVERLAY DE ZAPPING.

    Ao trocar de canal, mostra o nome por 1,6 s. Sem isso o usuário aperta ↑
    e a tela simplesmente pisca — ele não sabe em que canal parou. O timer é
    limpo no unmount para não gravar estado em componente desmontado.
  */
  useEffect(() => {
    setZapName(channel.name)
    const t = window.setTimeout(() => setZapName(null), 1600)
    return () => window.clearTimeout(t)
  }, [channel.id, channel.name])

  /*
    ESTADO REAL DA TELA CHEIA.

    `isFs` não é um booleano nosso: é espelho do `fullscreenchange`. Se o
    usuário sair pelo botão voltar do Android ou pelo Esc, o evento dispara e
    a interface volta ao normal — sem isso o botão continuaria dizendo "sair"
    com o vídeo já fora da tela cheia.
  */
  useEffect(() => {
    const sync = () => setIsFs(Boolean(document.fullscreenElement))
    document.addEventListener('fullscreenchange', sync)
    sync()
    return () => document.removeEventListener('fullscreenchange', sync)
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
        return
      }
      /*
        VOLUME PELO CONTROLE REMOTO.

        Muitos controles de Android TV mandam `+`/`-` (ou `AudioVolumeUp`/
        `AudioVolumeDown`) em vez de mexer no volume do sistema. Aqui o volume
        é do elemento <video>, então funciona igual em celular, TV Box e
        navegador — e não depende de permissão do aparelho.
      */
      if (e.key === '+' || e.key === '=' || e.key === 'AudioVolumeUp') {
        e.preventDefault()
        changeVolume(0.1)
        return
      }
      if (e.key === '-' || e.key === '_' || e.key === 'AudioVolumeDown') {
        e.preventDefault()
        changeVolume(-0.1)
        return
      }
      // Qualquer outra tecla só reexibe os controles (regra do auto-hide).
      poke()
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

  /** Ajusta o volume do elemento, com trava em 0..1. */
  function changeVolume(delta: number) {
    const video = videoRef.current
    if (!video) return
    const next = Math.min(1, Math.max(0, Number((video.volume + delta).toFixed(2))))
    video.volume = next
    // Sair do mudo ao subir o volume é o que o usuário espera de uma TV.
    if (next > 0 && video.muted) {
      video.muted = false
      setMuted(false)
    }
    setVolume(next)
    poke()
  }

  /**
   * TELA CHEIA DE VERDADE.
   *
   * Antes: `videoRef.current.parentElement.requestFullscreen()`. O pai é
   * `.live-player`, que tem `aspect-ratio: 16/9` e `width: min(1200px, 100%)`
   * — em tela cheia o navegador esticava esse contêiner, mas o `aspect-ratio`
   * continuava mandando e o vídeo ficava com tarjas enormes (ou, no celular
   * em retrato, uma faixa fina no meio). O usuário via "tela cheia" com o
   * vídeo pequeno.
   *
   * Agora o alvo é o próprio <video>. Em tela cheia o elemento ocupa a tela
   * inteira e o `object-fit: contain` decide as tarjas — que é o
   * comportamento correto de um player.
   *
   * No iOS o <video> não aceita `requestFullscreen`; lá o caminho é
   * `webkitEnterFullscreen()`, que é o player nativo da Apple.
   */
  function toggleFullscreen() {
    const video = videoRef.current as
      | (HTMLVideoElement & { webkitEnterFullscreen?: () => void })
      | null
    if (!video) return

    if (document.fullscreenElement) {
      void document.exitFullscreen().catch(() => {})
      poke()
      return
    }

    const el = video as HTMLVideoElement & {
      webkitRequestFullscreen?: () => Promise<void> | void
    }
    if (el.requestFullscreen) {
      void el.requestFullscreen({ navigationUI: 'hide' }).catch(() => {
        // Recusa (gesto expirado / política): cai no modo imersivo por CSS.
        setImmersive(true)
      })
    } else if (el.webkitRequestFullscreen) {
      void el.webkitRequestFullscreen()
    } else if (video.webkitEnterFullscreen) {
      video.webkitEnterFullscreen()
    } else {
      setImmersive(true)
    }
    poke()
  }

  /** Modo imersivo por CSS: cobre a tela quando a Fullscreen API não existe. */
  const [immersive, setImmersive] = useState(false)

  return (
    <div
      className={
        inline
          ? `live-inline ${immersive ? 'is-immersive' : ''}`
          : `live-player-backdrop ${immersive ? 'is-immersive' : ''}`
      }
      onClick={inline ? undefined : onClose}
    >
      <div
        ref={shellRef}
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

        {/*
          OVERLAY DE ZAPPING — nome do canal ao trocar com ↑/↓.
          Fica acima do vídeo e abaixo dos controles, e não captura clique.
        */}
        {zapName && (
          <div className="live-zap" aria-live="polite">
            <span className="live-zap-name">{zapName}</span>
            <span className="live-zap-hint">↑ anterior · ↓ próximo</span>
          </div>
        )}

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
              {channel.logo ? <img src={channel.logo} alt="" /> : null}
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
            {/*
              CONTROLE DE VOLUME VISÍVEL.

              O pedido lista "controle de volume" e "modo mudo" como itens
              separados. O botão de mudo sozinho não deixa escolher o nível, e
              no celular não há tecla de volume do aparelho que o player
              respeite. Este slider é o mesmo `video.volume` que as teclas
              +/- alteram — uma fonte de verdade só.
            */}
            <input
              type="range"
              className="live-volume"
              min={0}
              max={1}
              step={0.05}
              value={muted ? 0 : volume}
              onChange={(e) => {
                const v = Number(e.target.value)
                const video = videoRef.current
                if (video) {
                  video.volume = v
                  video.muted = v === 0
                }
                setVolume(v)
                setMuted(v === 0)
                poke()
              }}
              aria-label="Volume"
            />
            <div className="live-player-live-tag">
              <span className="live-dot" /> AO VIVO
            </div>
            <div className="live-player-spacer" />
            <button
              className="live-icon-btn"
              onClick={toggleFullscreen}
              aria-label={isFs ? 'Sair da tela cheia' : 'Tela cheia'}
            >
              <FullscreenIcon size={20} />
            </button>
          </div>
        </div>
      </div>
    </div>
  )
}
