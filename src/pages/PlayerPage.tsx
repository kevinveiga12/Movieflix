import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useParams, useSearchParams, useNavigate, useLocation, Link } from 'react-router-dom'
import Hls from 'hls.js'
import { loadCatalog, getById } from '../lib/catalog'
import { nextEpisode, prevEpisode, formatTime } from '../lib/player'
import { authorizePlayback } from '../lib/access'
import {
  consumeAutoFullscreen,
  exitFullscreenNow,
  isDocumentFullscreen,
} from '../lib/autoFullscreen'
import { PlaybackGate } from '../components/PlaybackGate'
import type { PlaybackAuth, Title } from '../lib/types'
import { useAuth } from '../context/AuthContext'
import { useHistory } from '../lib/userData'
import {
  PlayIcon,
  PauseIcon,
  SkipBack,
  SkipForward,
  ArrowLeft,
  FullscreenIcon,
  XIcon,
} from '../components/Icons'

/**
 * ════════════════════════════════════════════════════════════════════════════
 * PLAYER — três pedidos do proprietário, resolvidos aqui
 * ════════════════════════════════════════════════════════════════════════════
 *
 * 1) PLAYER LIMPO
 *    Ao entrar no filme/série o vídeo ocupa a tela e NADA fica por cima. A
 *    nossa interface (voltar, título, tela cheia, trocar servidor) só aparece
 *    quando a pessoa toca na tela, e some sozinha depois de alguns segundos
 *    parada — ou no toque seguinte.
 *
 * 2) TELA CHEIA DE VERDADE
 *    O botão chama a Fullscreen API no NOSSO contêiner (`.player-stage`), não
 *    no iframe do provedor. Antes não existia botão nenhum: o que o cliente
 *    via era o botão do provedor, dentro de um iframe com `sandbox`, e o
 *    navegador recusava a chamada — a tela "enchia" mas o vídeo continuava
 *    pequeno e os controles do site seguiam na frente. Agora o contêiner vai
 *    para tela cheia, o iframe preenche 100% dele, e a nossa UI some.
 *
 * 3) UM ÚNICO PLAYER: MEGAEMBED
 *    O proprietário pediu um player só — o vermelho (MegaEmbed). O player azul
 *    saiu do fluxo por completo: não existe trocador de servidor, não existe
 *    fallback, não existe embed antigo. O servidor devolve UM item em `sources`
 *    e o player usa esse item. Se ele não carregar, o aviso aparece com
 *    "Tentar de novo" e "Voltar" — nunca com um segundo provedor.
 *
 * ── O QUE É POSSÍVEL E O QUE NÃO É (sem inventar) ───────────────────────────
 *
 * O vídeo roda em um iframe de OUTRO domínio. A política de origem do
 * navegador impede ler `currentTime`, `paused` ou o estado do player de dentro
 * dele. Por isso:
 *   • não existe barra de progresso nossa no modo embed (a do provedor é a
 *     única, e é a verdadeira);
 *   • "o vídeo começou?" não é observável — o que observamos é se a PÁGINA do
 *     provedor carregou e se ela tem player (verificação feita no servidor);
 *   • o progresso salvo no modo embed é o TEMPO DECORRIDO com a aba visível,
 *     declarado como aproximação, nunca uma posição inventada.
 *
 * No modo DIRETO (arquivo .mp4/.m3u8 cadastrado pelo admin) tudo isso é real:
 * posição, duração, buffer e retomada exata vêm do <video>.
 */

/** Intervalo de gravação do progresso. */
const SAVE_INTERVAL = 15_000

/** Tempo sem interação até a nossa UI sumir. */
const UI_HIDE_MS = 5_000

/**
 * Tempo máximo para o iframe do provedor carregar antes de avisar.
 *
 * Contamos a partir da montagem do iframe: se o evento `load` não chegou nesse
 * prazo, mostramos o aviso com "Tentar de novo". Não trocamos de provedor —
 * existe um só.
 */
const SERVER_TIMEOUT_MS = 5_000

/** Tick do contador de tempo decorrido no modo embed. */
const EMBED_TICK_MS = 1_000

interface SourceOption {
  id: string
  label: string
  url: string
  mode: 'direct' | 'embed'
  verified?: boolean | null
}

export function PlayerPage() {
  const { id } = useParams<{ id: string }>()
  const [params] = useSearchParams()
  const navigate = useNavigate()
  const location = useLocation()
  const { user, loading: authLoading } = useAuth()
  const { saveProgress, progressFor } = useHistory()

  const askedType = params.get('type') as 'movie' | 'tv' | null
  const season = Number(params.get('season') ?? 1)
  const episode = Number(params.get('episode') ?? 1)

  const [ready, setReady] = useState(false)
  const [sources, setSources] = useState<SourceOption[]>([])
  /**
   * Qual item da cadeia está tocando agora.
   *
   * O servidor devolve uma CADEIA ordenada (`sources`). Começamos no 0 e só
   * avançamos quando a reprodução falha DE VERDADE — nunca por pausa, buffering
   * normal ou troca de episódio. Ver `advanceSource`.
   */
  const [sourceIndex, setSourceIndex] = useState(0)
  const [notFound, setNotFound] = useState(false)
  const [auth, setAuth] = useState<PlaybackAuth | null>(null)
  const [authChecking, setAuthChecking] = useState(true)
  const [authAttempt, setAuthAttempt] = useState(0)

  const videoRef = useRef<HTMLVideoElement>(null)
  const hlsRef = useRef<Hls | null>(null)
  const stageRef = useRef<HTMLDivElement>(null)
  const lastSave = useRef(0)
  const embedElapsed = useRef(0)
  const fromStart = params.get('from') === 'start'

  const [playing, setPlaying] = useState(false)
  const [current, setCurrent] = useState(0)
  const [duration, setDuration] = useState(0)
  const [buffered, setBuffered] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  /** Nossa UI (voltar, título, tela cheia, trocar servidor). */
  const [showUi, setShowUi] = useState(true)
  const [uiPoke, setUiPoke] = useState(0)

  /**
   * Suspende o auto-hide enquanto a pessoa interage com a barra de progresso.
   *
   * Sem isto, arrastar/segurar a barra por mais de 5 s fazia a barra sumir no
   * meio do seek — o pedido explícito é "não esconder enquanto o usuário
   * estiver interagindo com a barra de progresso".
   */
  const [holdUi, setHoldUi] = useState(false)

  /** Tela cheia real do contêiner. */
  const [isFullscreen, setIsFullscreen] = useState(false)

  /**
   * Tempo decorrido no modo embed, em estado (não só em ref).
   *
   * O iframe do provedor é de outra origem: não dá para ler `currentTime` nem
   * `duration` dele. O que dá para fazer é contar o tempo visível e mostrar
   * isso na nossa barra — é o único número honesto que temos nesse modo.
   */
  const [embedTime, setEmbedTime] = useState(0)

  /** O iframe do provedor já disparou `load`? */
  const [frameLoaded, setFrameLoaded] = useState(false)
  /** O aviso "não está rodando" foi acionado (automático ou pelo cliente). */
  const [stalled, setStalled] = useState(false)
  /**
   * O vídeo está PAUSADO?
   *
   * Só é observável no modo direto (`<video>` nosso). No modo embed o player é
   * de outra origem e não expõe `paused` — nesse caso o card nunca aparece, e
   * isso é honesto: não inventamos um estado que não conseguimos ler.
   */
  const [paused, setPaused] = useState(false)

  /**
   * LIMITE DE QUALIDADE DO PLANO (decidido no servidor).
   *
   * `quality.max_height` é o teto em pixels. O servidor já filtra o manifesto
   * mestre no proxy; aqui aplicamos a SEGUNDA barreira no hls.js
   * (`autoLevelCapping`) — cobre fonte que não passa pelo nosso proxy.
   */
  const [quality, setQuality] = useState<PlaybackAuth['quality'] | null>(null)
  /** Altura REAL da faixa em uso (do hls.js ou do <video>), em pixels. */
  const [activeHeight, setActiveHeight] = useState(0)

  // ── Login obrigatório ────────────────────────────────────────────────────
  useEffect(() => {
    if (authLoading || user) return
    navigate('/login', {
      replace: true,
      state: { from: `${location.pathname}${location.search}` },
    })
  }, [authLoading, user, navigate, location.pathname, location.search])

  const catalogHit = useMemo(
    () => (ready ? getById(id ?? '') : undefined),
    [ready, id, authAttempt],
  )
  const type: 'movie' | 'tv' =
    askedType === 'movie' || askedType === 'tv' ? askedType : (catalogHit?.type ?? 'movie')

  const title = useMemo<Title | undefined>(() => {
    if (!ready) return undefined
    const found = getById(id ?? '', type)
    if (found) return found
    if (auth?.allowed && auth.title) {
      return {
        id: String(auth.title.tmdb_id),
        tmdb_id: auth.title.tmdb_id,
        title: auth.title.title,
        description: '',
        poster_url: '',
        backdrop_url: '',
        video_url: '',
        vote_average: null,
        popularity: 0,
        release_date: '',
        category: '',
        language: '',
        quality: auth.title.quality ?? '',
        type,
        media_type: type,
        year: '',
        duration: null,
      }
    }
    return undefined
  }, [ready, id, type, auth])

  useEffect(() => {
    loadCatalog().then(() => setReady(true))
  }, [])

  // ── Autorização no servidor ──────────────────────────────────────────────
  useEffect(() => {
    if (!ready || !id || !user) return
    let cancelled = false

    setAuthChecking(true)
    setAuth(null)
    setSources([])
    setSourceIndex(0)
    setError(null)
    setNotFound(false)
    setStalled(false)
    setQuality(null)
    setActiveHeight(0)

    authorizePlayback({
      tmdbId: id,
      season: type === 'tv' ? season : undefined,
      episode: type === 'tv' ? episode : undefined,
    }).then((result) => {
      if (cancelled) return
      setAuth(result)
      setAuthChecking(false)
      setQuality(result.quality ?? null)

      if (result.allowed) {
        /**
         * A fonte. Existe UM player (MegaEmbed), então o servidor manda um item
         * em `sources`. Se por algum motivo só vier `source`, montamos a lista
         * com ela — o player nunca fica sem fonte.
         */
        const list: SourceOption[] =
          result.sources && result.sources.length
            ? result.sources
            : result.source
              ? [
                  {
                    id: 'megaembed',
                    label: 'MegaEmbed',
                    url: result.source.url,
                    mode: result.source.mode,
                    verified: null,
                  },
                ]
              : []

        setSources(list)
        setLoading(true)
      } else {
        setLoading(false)
        if (result.reason === 'not_in_catalog') setNotFound(true)
      }
    })

    return () => {
      cancelled = true
    }
  }, [ready, id, type, season, episode, authAttempt, user])

  const source = sources[sourceIndex] ?? null
  const isEmbed = source?.mode === 'embed'

  /**
   * Troca para a próxima fonte da cadeia — SÓ em falha real.
   *
   * Chamado por: `onError` do <video> (manifesto inválido, 404, codec), rejeição
   * de `play()`, e o vigia de tempo do iframe. NÃO é chamado por pausa, por
   * `waiting` (buffering normal) nem por troca de episódio.
   *
   * Se não houver próxima, mostra o aviso honesto — nunca inventa uma fonte.
   */
  function advanceSource(reason: string) {
    setSourceIndex((i) => {
      const nextIndex = i + 1
      if (nextIndex < sources.length) {
        // Há alternativa: remonta o player na próxima fonte, sem alarde.
        setFrameLoaded(false)
        setLoading(true)
        setError(null)
        setStalled(false)
        return nextIndex
      }
      // Fim da cadeia: é aqui que dizemos a verdade ao cliente.
      setLoading(false)
      setStalled(true)
      if (import.meta.env.DEV) console.warn('[player] cadeia esgotada:', reason)
      return i
    })
  }

  // ── <video> nativo (modo direto) ─────────────────────────────────────────
  useEffect(() => {
    if (!source || source.mode !== 'direct') return
    const video = videoRef.current
    if (!video) return

    setLoading(true)
    setError(null)

    const isHls = /\.m3u8(\?|#|$)/i.test(source.url)

    /**
     * TETO DE QUALIDADE DO PLANO — segunda barreira no hls.js.
     *
     * O servidor já filtra o manifesto mestre no proxy, então normalmente o
     * hls.js nem vê as faixas acima do plano. Mas se a fonte NÃO passar pelo
     * nosso proxy (arquivo cadastrado em outro host), o manifesto chega
     * completo — e é aqui que o limite é aplicado de verdade no cliente:
     * `autoLevelCapping` trava o nível máximo que o hls.js pode escolher.
     *
     * `maxHeight` 0 = sem teto (não deveria acontecer; o servidor sempre manda).
     */
    const maxHeight = quality?.max_height ?? 0

    if (isHls && !video.canPlayType('application/vnd.apple.mpegurl')) {
      if (Hls.isSupported()) {
        const hls = new Hls({ enableWorker: true, lowLatencyMode: false })
        hlsRef.current = hls
        hls.loadSource(source.url)
        hls.attachMedia(video)

        /**
         * Aplica a PREFERÊNCIA assim que o manifesto é lido.
         *
         * `levels` só existe depois de MANIFEST_PARSED. Escolhemos o índice da
         * MAIOR faixa cuja altura cabe na preferência do plano e travamos ali.
         *
         * Se NENHUMA faixa couber (ex.: título só tem 4K e o plano é Básico),
         * travamos na MELHOR disponível — nunca no nível 0. A resolução do
         * plano é uma preferência, não uma limitação: o play não pode travar
         * por falta da resolução preferencial (regra de 2026-12-01).
         */
        hls.on(Hls.Events.MANIFEST_PARSED, () => {
          if (!maxHeight || !hls.levels?.length) return
          let capIndex = -1
          let bestHeight = 0
          hls.levels.forEach((lvl, i) => {
            const h = lvl.height || 0
            if (h > 0 && h <= maxHeight && h >= bestHeight) {
              bestHeight = h
              capIndex = i
            }
          })
          if (capIndex < 0) {
            // Nada na faixa do plano: a melhor disponível, nunca a mais baixa.
            let topIndex = 0
            let topHeight = 0
            hls.levels.forEach((lvl, i) => {
              const h = lvl.height || 0
              if (h > topHeight) {
                topHeight = h
                topIndex = i
              }
            })
            capIndex = topIndex
          }
          hls.autoLevelCapping = capIndex
        })

        // Qualidade REAL em uso — o que o selo do player mostra.
        hls.on(Hls.Events.LEVEL_SWITCHED, (_e, data) => {
          const lvl = hls.levels?.[data.level]
          if (lvl?.height) setActiveHeight(lvl.height)
        })

        hls.on(Hls.Events.ERROR, (_e, data) => {
          if (data.fatal) {
            setError('Não foi possível carregar o vídeo. Tente outro servidor.')
            setLoading(false)
          }
        })
      } else {
        setError('Seu navegador não suporta este formato de vídeo.')
        setLoading(false)
        return
      }
    } else {
      video.src = source.url
    }

    const saved = fromStart ? null : progressFor(String(title?.tmdb_id ?? ''))
    if (saved && saved.position_seconds > 5) {
      const onMeta = () => {
        if (video.duration && saved.position_seconds < video.duration - 10) {
          video.currentTime = saved.position_seconds
        }
        video.removeEventListener('loadedmetadata', onMeta)
      }
      video.addEventListener('loadedmetadata', onMeta)
    }

    return () => {
      hlsRef.current?.destroy()
      hlsRef.current = null
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [source, quality?.max_height])

  /**
   * QUALIDADE EM USO — leitura do <video>.
   *
   * Cobre o HLS nativo (Safari) e o MP4, onde não há `LEVEL_SWITCHED` do
   * hls.js. `videoHeight` é a altura REAL do quadro decodificado — é o número
   * honesto para o selo do player.
   */
  useEffect(() => {
    if (source?.mode !== 'direct') return
    const v = videoRef.current
    if (!v) return
    const read = () => {
      if (v.videoHeight) setActiveHeight(v.videoHeight)
    }
    read()
    v.addEventListener('loadedmetadata', read)
    v.addEventListener('resize', read)
    return () => {
      v.removeEventListener('loadedmetadata', read)
      v.removeEventListener('resize', read)
    }
  }, [source])

  // ── Progresso: modo direto ───────────────────────────────────────────────
  useEffect(() => {
    if (!user || !title || source?.mode !== 'direct') return
    const timer = setInterval(() => {
      const v = videoRef.current
      if (!v || v.paused || !v.duration) return
      if (Date.now() - lastSave.current < SAVE_INTERVAL) return
      lastSave.current = Date.now()
      void saveProgress({
        title,
        season: type === 'tv' ? season : null,
        episode: type === 'tv' ? episode : null,
        position: v.currentTime,
        duration: v.duration,
      })
    }, 5000)
    return () => clearInterval(timer)
  }, [user, title, source, type, season, episode, saveProgress])

  // ── Progresso: modo embed (tempo decorrido, declarado) ───────────────────
  useEffect(() => {
    if (!user || !title || source?.mode !== 'embed') return

    embedElapsed.current = 0
    setEmbedTime(0)
    const tick = setInterval(() => {
      if (document.visibilityState === 'visible') {
        embedElapsed.current += EMBED_TICK_MS / 1000
        setEmbedTime(embedElapsed.current)
      }
    }, EMBED_TICK_MS)

    const save = setInterval(() => {
      if (embedElapsed.current < 5) return
      void saveProgress({
        title,
        season: type === 'tv' ? season : null,
        episode: type === 'tv' ? episode : null,
        position: embedElapsed.current,
        duration: 0,
      })
    }, SAVE_INTERVAL)

    return () => {
      clearInterval(tick)
      clearInterval(save)
      if (embedElapsed.current >= 5) {
        void saveProgress({
          title,
          season: type === 'tv' ? season : null,
          episode: type === 'tv' ? episode : null,
          position: embedElapsed.current,
          duration: 0,
        })
      }
    }
  }, [user, title, source, type, season, episode, saveProgress])

  // ── Salva ao sair ────────────────────────────────────────────────────────
  useEffect(() => {
    return () => {
      const v = videoRef.current
      if (v && title && v.currentTime > 5 && v.duration) {
        void saveProgress({
          title,
          season: type === 'tv' ? season : null,
          episode: type === 'tv' ? episode : null,
          position: v.currentTime,
          duration: v.duration,
        })
      }
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [title, type, season, episode])

  // ── Mantém o cliente dentro do MovieFlix ─────────────────────────────────
  useEffect(() => {
    function reclaim() {
      try {
        window.focus()
      } catch {
        /* alguns navegadores recusam sem gesto do usuário */
      }
    }
    window.addEventListener('blur', reclaim)
    document.addEventListener('visibilitychange', reclaim)
    return () => {
      window.removeEventListener('blur', reclaim)
      document.removeEventListener('visibilitychange', reclaim)
    }
  }, [])

  // ── Auto-hide da UI ──────────────────────────────────────────────────────
  /*
    ── O DEFEITO QUE ISTO CORRIGE ────────────────────────────────────────────
    Antes as dependências eram `[showUi, current, playing, uiPoke]`. O `current`
    muda a cada `timeupdate` do <video> — cerca de 4 vezes por segundo. Cada
    mudança recriava o `setTimeout`, então o relógio de 5 s NUNCA chegava ao
    fim enquanto o filme rodava: a barra ficava permanentemente sobre a imagem.
    Era exatamente o "elementos da interface ficam aparecendo sobre o filme".

    Agora só `showUi` e `uiPoke` reiniciam o relógio. `uiPoke` é incrementado
    por `pokeUi()` a cada interação real (toque, tecla, clique na barra), que é
    o único evento que deve adiar o auto-hide.

    `holdUi` suspende o auto-hide enquanto a pessoa arrasta/segura a barra de
    progresso — sem isso a barra sumiria no meio de um seek.
  */
  useEffect(() => {
    if (!showUi || holdUi) return
    const timer = setTimeout(() => setShowUi(false), UI_HIDE_MS)
    return () => clearTimeout(timer)
  }, [showUi, uiPoke, holdUi])

  const pokeUi = useCallback(() => {
    setShowUi(true)
    setUiPoke((n) => n + 1)
  }, [])

  // ── Tela cheia real ──────────────────────────────────────────────────────
  useEffect(() => {
    function onChange() {
      /*
        O estado do botão tem de corresponder ao estado REAL da tela cheia.

        A tela cheia pode estar em dois elementos diferentes: no
        `document.documentElement` (quando o clique em "Assistir" já entrou em
        tela cheia, antes do player montar) ou no nosso `.player-stage` (quando
        acionada daqui). Antes só o segundo contava, então o player abria em
        tela cheia e o estado dizia que não estava.
      */
      setIsFullscreen(isDocumentFullscreen())
    }
    document.addEventListener('fullscreenchange', onChange)
    document.addEventListener('webkitfullscreenchange', onChange as EventListener)
    return () => {
      document.removeEventListener('fullscreenchange', onChange)
      document.removeEventListener('webkitfullscreenchange', onChange as EventListener)
    }
  }, [])

  /**
   * TELA CHEIA AUTOMÁTICA AO ABRIR O PLAYER.
   *
   * O clique em "Assistir" já chamou `enterFullscreenNow()` de forma síncrona,
   * dentro do gesto — e como a navegação do React Router não recarrega o
   * documento, o player NASCE em tela cheia. Aqui só sincronizamos o estado.
   *
   * Se o navegador não tem tela cheia de elemento (iOS antigo) ou recusou, a
   * intenção registrada em `sessionStorage` é consumida e caímos no modo
   * imersivo por CSS: `.player-page` já é `position: fixed; inset: 0`, então o
   * resultado visual é o mesmo — só o vídeo na tela, sem barra do site.
   */
  useEffect(() => {
    const href = `${location.pathname}${location.search}`
    if (!consumeAutoFullscreen(href)) return
    setIsFullscreen(true)
    setShowUi(false)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  /**
   * Entra/sai da tela cheia no NOSSO contêiner.
   *
   * `requestFullscreen` precisa de gesto do usuário — é chamado direto do
   * clique, sem await antes. Se o navegador recusar (WebView antigo, iOS sem
   * suporte a elemento), caímos num modo "pseudo-tela-cheia" por CSS: o
   * contêiner já é `position: fixed; inset: 0`, então basta esconder a UI e
   * marcar o estado — o vídeo continua preenchendo a tela.
   */
  const toggleFullscreen = useCallback(async () => {
    /*
      SAIR é o caso que importa agora.

      O player abre em tela cheia sozinho, então este botão só existe para
      SAIR. A tela cheia pode estar no `documentElement` (entrada automática)
      ou no `.player-stage` — os dois são encerrados aqui.
    */
    if (isDocumentFullscreen()) {
      await exitFullscreenNow()
      setIsFullscreen(false)
      setShowUi(false)
      return
    }

    const el = stageRef.current
    if (!el) return

    try {
      if (el.requestFullscreen) await el.requestFullscreen()
      else {
        const elAny = el as HTMLElement & {
          webkitRequestFullscreen?: () => Promise<void> | void
        }
        if (elAny.webkitRequestFullscreen) await elAny.webkitRequestFullscreen()
      }
      setIsFullscreen(true)
    } catch {
      // API indisponível ou recusada: alterna o modo CSS.
      setIsFullscreen((v) => !v)
    }
    setShowUi(false)
  }, [])

  /**
   * SAÍDA DA TELA CHEIA PELA TECLA.
   *
   * Em tela cheia a nossa barra fica escondida (é o requisito: só o vídeo), o
   * que deixa o botão X inalcançável. O navegador já oferece Escape nativo, mas
   * nem todo WebView entrega o evento — então tratamos aqui também, e o estado
   * é sincronizado pelo `fullscreenchange`.
   */
  useEffect(() => {
    function onKey(e: KeyboardEvent) {
      if (e.key !== 'Escape') return
      const doc = document as Document & { webkitFullscreenElement?: Element | null }
      if (!document.fullscreenElement && !doc.webkitFullscreenElement) return
      e.preventDefault()
      void toggleFullscreen()
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [toggleFullscreen])

  /**
   * Vigia de 5 segundos.
   *
   * Existe UM player. Se o iframe não disparar `load` nesse prazo, mostramos o
   * aviso com "Tentar de novo" — não há para onde trocar, e inventar um segundo
   * provedor seria justamente o que o proprietário pediu para não existir.
   *
   * Se o iframe carregou, não fazemos nada: o provedor pode exigir um toque em
   * "Assistir" antes de tocar, e mexer na tela nesse momento arrancaria o vídeo
   * de quem estava prestes a assistir.
   */
  useEffect(() => {
    if (!isEmbed || !source) return
    const timer = setTimeout(() => {
      if (frameLoaded) return
      // O iframe não carregou no prazo: é falha real, então tenta a próxima
      // fonte da cadeia. Se não houver, `advanceSource` mostra o aviso.
      advanceSource('embed_timeout')
    }, SERVER_TIMEOUT_MS)
    return () => clearTimeout(timer)
  }, [isEmbed, source, frameLoaded])

  // ── Atalhos de teclado / controle remoto ─────────────────────────────────
  /**
   * UM comando por toque.
   *
   * O mouse virtual saiu junto com o player azul: ele existia só para clicar na
   * UI do provedor, que não existe mais. Sem ele, cada tecla tem exatamente um
   * efeito — nada de "segurar OK liga o cursor" competindo com "OK pausa".
   *
   *   OK / Enter / Espaço  → pausa e despausa
   *   ←                    → retrocede 10 s
   *   →                    → avança 10 s
   *   Escape               → sai da tela cheia, ou do player
   */
  useEffect(() => {
    const isOk = (key: string) =>
      key === ' ' ||
      key === 'k' ||
      key === 'Enter' ||
      key === 'MediaPlayPause' ||
      key === 'MediaPlay' ||
      key === 'MediaPause'

    function onKeyDown(e: KeyboardEvent) {
      if (e.key === 'Escape') {
        // Em tela cheia, Escape sai da tela cheia (o navegador já faz isso);
        // fora dela, sai do player.
        if (!document.fullscreenElement) navigate(-1)
        return
      }
      pokeUi()

      if (isOk(e.key)) {
        e.preventDefault()
        // `e.repeat` filtra o auto-repeat do controle: segurar OK não alterna
        // pausa dezenas de vezes.
        if (!e.repeat) void togglePlay()
        return
      }

      if (e.key === 'ArrowLeft' || e.key === 'MediaRewind') {
        e.preventDefault()
        const v = videoRef.current
        if (v) v.currentTime = Math.max(0, v.currentTime - 10)
        return
      }

      if (e.key === 'ArrowRight' || e.key === 'MediaFastForward') {
        e.preventDefault()
        const v = videoRef.current
        if (v) v.currentTime = Math.min(v.duration || 0, v.currentTime + 10)
        return
      }
    }

    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  async function togglePlay() {
    const v = videoRef.current
    if (!v) return
    if (v.paused) {
      try {
        await v.play()
      } catch {
        // Rejeição de play() pode ser bloqueio de autoplay (não é falha de
        // fonte) ou mídia quebrada. Só trocamos de fonte se o elemento já
        // reportou erro; caso contrário pedimos o toque, como antes.
        if (v.error) advanceSource('play_rejected')
        else setError('O navegador bloqueou a reprodução automática. Toque em play.')
      }
    } else {
      v.pause()
    }
  }

  function seekTo(ratio: number) {
    const v = videoRef.current
    if (!v || !v.duration) return
    v.currentTime = Math.max(0, Math.min(v.duration, ratio * v.duration))
  }

  const next = title && type === 'tv' ? nextEpisode(title, season, episode) : null
  const prev = title && type === 'tv' ? prevEpisode(title, season, episode) : null

  /**
   * Vai para um episódio (anterior ou próximo).
   *
   * `replace: false` de propósito: o histórico do navegador guarda a troca, e o
   * botão Voltar devolve o episódio que estava tocando — é o que o cliente
   * espera depois de pular um episódio sem querer.
   */
  function goToEpisode(ep: { season: number; episode: number }) {
    navigate(`/assistir/${title?.tmdb_id}?type=tv&season=${ep.season}&episode=${ep.episode}`)
  }

  /**
   * FALTA POUCO PARA ACABAR?
   *
   * O pedido é que os botões de episódio apareçam "com um tempinho de
   * antecedência antes de o episódio acabar". 15 s é o suficiente para a pessoa
   * ver o botão, decidir e agir antes do corte — e não tão cedo que atrapalhe.
   *
   * Só é calculável no modo DIRETO: no embed o `<video>` é de outra origem e
   * não expõe `duration`. Ali os botões ficam sempre visíveis na barra, sem
   * destaque de "quase acabando" — não inventamos um tempo que não sabemos.
   */
  const nearEnd = duration > 0 && duration - current <= 15 && duration - current > 0

  const pct = duration ? (current / duration) * 100 : 0
  const bufPct = duration ? (buffered / duration) * 100 : 0

  if (authLoading || !user) {
    return (
      <div className="player-page">
        <div className="player-spinner" />
      </div>
    )
  }

  if (authChecking) {
    return (
      <div className="player-page">
        <div className="player-spinner" />
      </div>
    )
  }

  if (auth && !auth.allowed) {
    return (
      <PlaybackGate
        auth={auth}
        titleName={title?.title}
        onRetry={() => setAuthAttempt((n) => n + 1)}
        backTo={id ? `/titulo/${type}/${id}` : '/'}
      />
    )
  }

  if (notFound) {
    return (
      <div className="player-page">
        <div className="player-error">
          <div className="player-error-card">
            <h3>Título não encontrado</h3>
            <p>Este conteúdo não está no catálogo.</p>
            <Link to="/" className="btn btn--primary">
              Voltar ao início
            </Link>
          </div>
        </div>
      </div>
    )
  }

  return (
    <div className={`player-page ${isFullscreen ? 'is-fullscreen' : ''}`}>
      <div className="player-stage" ref={stageRef}>
        {/*
          SENSOR DE TOQUE.

          Só existe quando a nossa UI está ESCONDIDA. É ele que devolve os
          controles ao primeiro toque. Com a UI visível ele não existe, então o
          toque no meio da tela vai direto para o player do provedor (play,
          pause, barra) — é o que mantém o iframe utilizável.
        */}
        {!showUi && !isEmbed && (
          <button
            type="button"
            className="player-sensor"
            aria-label="Mostrar controles"
            onClick={() => pokeUi()}
          />
        )}

        {/*
          SENSOR DO MODO EMBED — só uma faixa no rodapé.

          No embed o toque no meio da tela precisa chegar ao iframe (é assim que
          o cliente dá play/pause no player do provedor). Por isso o sensor aqui
          não cobre a tela: é uma faixa fina no rodapé, que devolve a nossa barra
          sem roubar o clique do vídeo.
        */}
        {!showUi && isEmbed && (
          <button
            type="button"
            className={`player-sensor ${isFullscreen ? '' : 'player-sensor--strip'}`}
            aria-label="Mostrar controles"
            onClick={() => pokeUi()}
          />
        )}

        {source?.mode === 'direct' && (
          <video
            ref={videoRef}
            playsInline
            autoPlay
            crossOrigin="anonymous"
            onPlay={() => {
              setPlaying(true)
              setPaused(false)
              setLoading(false)
            }}
            onPause={() => {
              setPlaying(false)
              setPaused(true)
            }}
            onWaiting={() => setLoading(true)}
            onPlaying={() => setLoading(false)}
            onCanPlay={() => setLoading(false)}
            onTimeUpdate={(e) => setCurrent(e.currentTarget.currentTime)}
            onDurationChange={(e) => setDuration(e.currentTarget.duration || 0)}
            onProgress={(e) => {
              const v = e.currentTarget
              if (v.buffered.length) setBuffered(v.buffered.end(v.buffered.length - 1))
            }}
            onEnded={() => {
              if (next) {
                navigate(
                  `/assistir/${title?.tmdb_id}?type=tv&season=${next.season}&episode=${next.episode}`,
                )
              }
            }}
            onError={() => {
              // Falha real de mídia (manifesto inválido, 404, codec): tenta a
              // próxima fonte da cadeia antes de mostrar erro ao cliente.
              advanceSource('video_error')
            }}
          />
        )}

        {source?.mode === 'embed' && (
          /*
            O iframe do provedor.

            `key` = URL: se a URL mudar (outro título, outro episódio), o iframe
            é REMONTADO em vez de só trocar o `src`. Sem isso o navegador mantém
            o documento antigo e a troca não tem efeito visível.

            SEM `sandbox` — E ISSO É O CONSERTO.

            O MegaEmbed recusa rodar dentro de um iframe com o atributo
            `sandbox`. Ele detecta a restrição e mostra, no lugar do vídeo:

              "Sandbox Detectada — este reprodutor de vídeo foi bloqueado
               porque o seu iframe está rodando sob restrições estritas de
               sandbox. Isso impede a execução das APIs do MegaEmbed."

            Era exatamente isso que o cliente via: NENHUM título abria, porque
            o defeito não era por título — era UM atributo nosso, aplicado a
            todos. O `sandbox` entrou no commit 53f3f76 e derrubou a reprodução
            inteira.

            O que continua valendo sem `sandbox`:
              • o iframe é de OUTRA origem — não lê nosso DOM, cookies nem
                storage; a política de origem do navegador já isola;
              • `allow` não inclui popups nem top-navigation;
              • `referrerPolicy="origin"` mantém o Referer que o provedor exige.

            `referrerPolicy="origin"` é obrigatório — o provedor só entrega o
            player quando recebe o Referer do site que o incorporou.
          */
          <iframe
            key={source.url}
            src={source.url}
            title={title?.title ?? 'Player'}
            allow="autoplay; fullscreen; encrypted-media; picture-in-picture"
            allowFullScreen
            referrerPolicy="origin"
            onLoad={() => {
              setFrameLoaded(true)
              setLoading(false)
            }}
          />
        )}

        {loading && source?.mode === 'direct' && (
          <div className="player-center">
            <div className="player-spinner" />
          </div>
        )}

        {/*
          AVISO "NÃO ESTÁ RODANDO".

          Aparece quando o iframe não carregou em 5 s. Existe UM player, então o
          aviso oferece "Tentar de novo" e "Voltar" — nunca um segundo provedor.
        */}
        {stalled && (
          <div className="player-error">
            <div className="player-error-card">
              <h3>O vídeo não está rodando</h3>
              <p>O player não respondeu agora. Tente novamente em instantes.</p>
              <div className="inline" style={{ justifyContent: 'center' }}>
                <button
                  className="btn btn--outline"
                  onClick={() => {
                    setStalled(false)
                    setFrameLoaded(false)
                    // Recomeça a cadeia do topo: a falha pode ter sido passageira.
                    setSourceIndex(0)
                    setUiPoke((n) => n + 1)
                  }}
                >
                  Tentar de novo
                </button>
                <button className="btn btn--ghost" onClick={() => navigate(-1)}>
                  Voltar
                </button>
              </div>
            </div>
          </div>
        )}

        {error && (
          <div className="player-error">
            <div className="player-error-card">
              <h3>Não foi possível reproduzir</h3>
              <p>{error}</p>
              <div className="inline" style={{ justifyContent: 'center' }}>
                <button className="btn btn--outline" onClick={() => navigate(-1)}>
                  Voltar
                </button>
              </div>
            </div>
          </div>
        )}

        {/*
        {/*
          MODO EMBED — NENHUM overlay nosso.

          O player azul (iframe de outra origem) desenha a própria interface,
          incluindo o botão de tela cheia. Qualquer elemento nosso por cima
          disputa o clique: era isso que fazia o botão de tela cheia do
          provedor só receber foco (a borda azul) e não executar a ação — o
          clique morria na nossa camada, que cobre a tela inteira.

          Sem overlay, o clique chega ao iframe e a tela cheia do provedor
          funciona. A saída continua disponível por Escape e pelo botão
          Voltar do navegador/aparelho.
        */}
        {/*
          CARD DE PAUSA.

          Pedido do proprietário: ao pausar, aparece no meio da tela um card
          com capa, título e descrição; ao despausar, ele some e o vídeo
          continua de onde parou.

          Só existe no modo DIRETO. No modo embed o `<video>` é de outra origem
          e o navegador não expõe `paused` — não há como saber que o cliente
          pausou lá dentro. Mostrar o card ali seria adivinhar.

          `pointer-events: none` no card: ele é informativo, não um botão. Se
          capturasse o toque, o primeiro toque para despausar morreria nele —
          exatamente o tipo de camada que atrapalha o player.
        */}
        {paused && source?.mode === 'direct' && (
          <div className="player-pause-card" aria-live="polite">
            {title?.poster_url ? (
              <img className="player-pause-poster" src={title.poster_url} alt="" />
            ) : null}
            <div className="player-pause-body">
              <div className="player-pause-kicker">
                {type === 'tv' ? `Temporada ${season} · Episódio ${episode}` : 'Pausado'}
              </div>
              <h2 className="player-pause-title">{title?.title}</h2>
              {title?.description ? (
                <p className="player-pause-desc">{title.description}</p>
              ) : null}
              <div className="player-pause-hint">Toque para continuar</div>
            </div>
          </div>
        )}

        <div className={`player-overlay ${showUi ? 'visible' : ''}`}>
          {!isEmbed && (
          <div className="player-top">
            <button className="player-btn" onClick={() => navigate(-1)} aria-label="Voltar">
              <ArrowLeft size={20} />
            </button>
            <div className="player-top-info">
              <div className="player-top-title">{title?.title}</div>
              <div className="player-top-sub">
                {type === 'tv' ? `Temporada ${season} · Episódio ${episode}` : title?.year}
                {title?.quality ? ` · ${title.quality}` : ''}
                {title?.dublado_ptbr ? ' · Dublado (pt-BR)' : ''}
              </div>
              {/*
                SELO DE QUALIDADE — o que está tocando e o teto do plano.

                Só no modo DIRETO: no embed o <video> é de outra origem e não
                sabemos a resolução real. Mostrar ali seria adivinhar.

                `activeHeight` é a altura REAL do quadro (hls.js ou <video>).
                Quando o plano limita (`capped`), o selo diz até onde vai —
                é o pedido explícito: "indicação de que o plano permite até
                aquela resolução".
              */}
              {!isEmbed && quality ? (
                <div className="player-quality" aria-live="polite">
                  <span className="player-quality-badge">
                    {activeHeight > 0 ? `${activeHeight}p` : quality.label}
                  </span>
                  {quality.capped ? (
                    <span className="player-quality-plan">
                      Plano {quality.plan_name} · até {quality.label}
                    </span>
                  ) : (
                    <span className="player-quality-plan">Qualidade máxima</span>
                  )}
                </div>
              ) : null}
            </div>

            <div className="player-top-actions">
              <button
                className="player-btn"
                onClick={() => void toggleFullscreen()}
                aria-label={isFullscreen ? 'Sair da tela cheia' : 'Tela cheia'}
                title={isFullscreen ? 'Sair da tela cheia' : 'Tela cheia'}
              >
                {isFullscreen ? <XIcon size={20} /> : <FullscreenIcon size={20} />}
              </button>
            </div>
          </div>
          )}

          {/*
            BARRA DO MODO EMBED.

            O iframe do provedor é de outra origem: não dá para ler
            `currentTime`/`duration` dele, nem acionar o pause dele por código.
            O que dá para fazer — e é o que o cliente pediu — é ter UMA barra
            nossa, com o tempo decorrido, e a tela cheia acionada pelo NOSSO
            lado (o botão do provedor é recusado em silêncio quando algum elo
            da cadeia de iframes não delega `fullscreen`).
          */}
          {isEmbed && (
            <div className="player-bottom">
              <div className="progress-track progress-track--indeterminate" aria-hidden="true">
                <div className="progress-fill" style={{ width: '100%', opacity: 0.25 }} />
              </div>

              {/*
                SEM BOTÃO DE TELA CHEIA.

                O proprietário pediu para tirar o botão branco: o player já
                entra em tela cheia sozinho ao clicar em "Assistir", então o
                botão não tem função de ENTRADA. Fica só o tempo decorrido.

                A SAÍDA continua disponível: Escape, o botão Voltar do
                navegador/aparelho, e o ✕ que aparece no canto quando a pessoa
                toca a tela em tela cheia.
              */}
              <div className="player-controls" style={{ marginTop: 14 }}>
                <span className="player-time">
                  {formatTime(embedTime)} / --:--
                </span>

                {/*
                  EPISÓDIO ANTERIOR / PRÓXIMO — MODO EMBED.

                  Aqui NÃO há "quase acabando": o `<video>` é de outra origem e
                  não expõe `duration`, então não existe um instante honesto
                  para calcular os últimos 15 s. Os botões ficam sempre
                  visíveis na barra, sem destaque. Inventar um tempo seria
                  mentir para o cliente.

                  Pelo mesmo motivo o AVANÇO AUTOMÁTICO não funciona no embed:
                  o navegador não nos entrega o evento `ended` de um `<video>`
                  de outra origem. Ele funciona no modo direto (MP4/HLS), no
                  app Android e na TV — onde o player é nosso.
                */}
                {type === 'tv' && (
                  <>
                    <button
                      className="player-btn player-btn--ep"
                      onClick={() => prev && goToEpisode(prev)}
                      disabled={!prev}
                      aria-label="Episódio anterior"
                      title={prev ? `T${prev.season} E${prev.episode}` : 'Primeiro episódio'}
                    >
                      <SkipBack size={17} />
                      <span className="player-btn-label">Ep. anterior</span>
                    </button>
                    <button
                      className="player-btn player-btn--ep"
                      onClick={() => next && goToEpisode(next)}
                      disabled={!next}
                      aria-label="Próximo episódio"
                      title={next ? `T${next.season} E${next.episode}` : 'Último episódio'}
                    >
                      <SkipForward size={17} />
                      <span className="player-btn-label">Próximo ep.</span>
                    </button>
                  </>
                )}
              </div>
            </div>
          )}

          {/*
            BOTÃO DE SAIR DA TELA CHEIA.

            Só existe em tela cheia, e só aparece quando a pessoa toca a tela
            (o auto-hide de 5 s o esconde de novo). Não é o botão branco que o
            proprietário pediu para remover: é discreto, no canto, e serve
            apenas para SAIR — sem ele, quem está no celular não teria como
            voltar ao modo normal.
          */}
          {isFullscreen && (
            <button
              type="button"
              className={`player-exit ${showUi ? 'visible' : ''}`}
              onClick={() => void toggleFullscreen()}
              aria-label="Sair da tela cheia"
              title="Sair da tela cheia"
            >
              <XIcon size={20} />
            </button>
          )}

          {source?.mode === 'direct' && (
            <div className="player-bottom">
              <div
                className="progress-track"
                onClick={(e) => {
                  const rect = e.currentTarget.getBoundingClientRect()
                  seekTo((e.clientX - rect.left) / rect.width)
                  pokeUi()
                }}
                /*
                  Segurar/arrastar a barra suspende o auto-hide. `onPointerDown`
                  liga o `holdUi`; soltar (ou cancelar) desliga e reinicia o
                  relógio de 5 s. Sem isto a barra sumia no meio do seek.
                */
                onPointerDown={() => {
                  setHoldUi(true)
                  pokeUi()
                }}
                onPointerUp={() => {
                  setHoldUi(false)
                  pokeUi()
                }}
                onPointerCancel={() => {
                  setHoldUi(false)
                  pokeUi()
                }}
                onPointerLeave={() => setHoldUi(false)}
                role="slider"
                aria-label="Progresso"
                aria-valuemin={0}
                aria-valuemax={100}
                aria-valuenow={Math.round(pct)}
                tabIndex={0}
              >
                <div className="progress-buffer" style={{ width: `${bufPct}%` }} />
                <div className="progress-fill" style={{ width: `${pct}%` }} />
                <div className="progress-knob" style={{ left: `${pct}%` }} />
              </div>

              <div className="player-controls" style={{ marginTop: 14 }}>
                <button
                  className="player-btn player-btn--main"
                  onClick={togglePlay}
                  aria-label={playing ? 'Pausar' : 'Reproduzir'}
                >
                  {playing ? <PauseIcon size={22} /> : <PlayIcon size={22} />}
                </button>
                <button
                  className="player-btn"
                  onClick={() => {
                    const v = videoRef.current
                    if (v) v.currentTime = Math.max(0, v.currentTime - 10)
                  }}
                  aria-label="Voltar 10 segundos"
                >
                  <SkipBack size={19} />
                </button>
                <button
                  className="player-btn"
                  onClick={() => {
                    const v = videoRef.current
                    if (v) v.currentTime = Math.min(v.duration || 0, v.currentTime + 10)
                  }}
                  aria-label="Avançar 10 segundos"
                >
                  <SkipForward size={19} />
                </button>

                {/*
                  EPISÓDIO ANTERIOR / PRÓXIMO.

                  Só em série (`type === 'tv'`). O botão fica DESABILITADO quando
                  não existe episódio naquela direção — nunca inventamos um
                  destino. `nearEnd` destaca o "próximo" nos últimos 15 s, que é
                  o "tempinho de antecedência" pedido.
                */}
                {type === 'tv' && (
                  <>
                    <button
                      className="player-btn player-btn--ep"
                      onClick={() => prev && goToEpisode(prev)}
                      disabled={!prev}
                      aria-label="Episódio anterior"
                      title={prev ? `T${prev.season} E${prev.episode}` : 'Primeiro episódio'}
                    >
                      <SkipBack size={17} />
                      <span className="player-btn-label">Ep. anterior</span>
                    </button>
                    <button
                      className={`player-btn player-btn--ep ${nearEnd ? 'player-btn--next-hint' : ''}`}
                      onClick={() => next && goToEpisode(next)}
                      disabled={!next}
                      aria-label="Próximo episódio"
                      title={next ? `T${next.season} E${next.episode}` : 'Último episódio'}
                    >
                      <SkipForward size={17} />
                      <span className="player-btn-label">Próximo ep.</span>
                    </button>
                  </>
                )}

                <span className="player-time">
                  {formatTime(current)} / {formatTime(duration)}
                </span>
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  )
}
