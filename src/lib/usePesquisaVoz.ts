import { useCallback, useEffect, useRef, useState } from 'react'

/**
 * PESQUISA E DIGITAÇÃO POR VOZ.
 *
 * Estratégia — prioriza o que o sistema já oferece, sem reinventar:
 *  1. Web Speech API (SpeechRecognition / webkitSpeechRecognition). É o
 *     reconhecimento NATIVO do Android/Chrome/WebView. Em Android TV e Google
 *     TV, quando o controle tem microfone, o próprio sistema faz o
 *     reconhecimento e devolve o texto — não precisamos de serviço externo.
 *  2. Sem a API (TVs antigas, WebView sem suporte), avisamos claramente que o
 *     dispositivo não é compatível. A busca por texto continua normal.
 *
 * Privacidade: nada é gravado nem enviado por este código. O áudio é tratado
 * pelo reconhecedor do próprio sistema operacional, sob as permissões dele.
 * O microfone só é pedido quando o usuário aperta o botão de voz.
 */

type Reconhecimento = {
  lang: string
  continuous: boolean
  interimResults: boolean
  maxAlternatives: number
  start: () => void
  stop: () => void
  abort: () => void
  onresult: ((e: any) => void) | null
  onerror: ((e: any) => void) | null
  onend: (() => void) | null
  onstart: (() => void) | null
}

function obterConstrutor(): (new () => Reconhecimento) | null {
  if (typeof window === 'undefined') return null
  const w = window as unknown as {
    SpeechRecognition?: new () => Reconhecimento
    webkitSpeechRecognition?: new () => Reconhecimento
  }
  return w.SpeechRecognition ?? w.webkitSpeechRecognition ?? null
}

export function vozDisponivel(): boolean {
  return obterConstrutor() !== null
}

export interface EstadoVoz {
  disponivel: boolean
  ouvindo: boolean
  erro: string | null
  texto: string
  iniciar: () => void
  parar: () => void
  limparErro: () => void
}

export function usePesquisaVoz(opcoes?: {
  idioma?: string
  onResultado?: (texto: string) => void
}): EstadoVoz {
  const idioma = opcoes?.idioma ?? 'pt-BR'
  const [disponivel] = useState<boolean>(() => vozDisponivel())
  const [ouvindo, setOuvindo] = useState(false)
  const [erro, setErro] = useState<string | null>(null)
  const [texto, setTexto] = useState('')
  const recRef = useRef<Reconhecimento | null>(null)
  const onResultadoRef = useRef(opcoes?.onResultado)
  onResultadoRef.current = opcoes?.onResultado

  useEffect(() => {
    return () => {
      try {
        recRef.current?.abort()
      } catch {
        /* ignora */
      }
    }
  }, [])

  const iniciar = useCallback(() => {
    const Construtor = obterConstrutor()
    if (!Construtor) {
      setErro('Este dispositivo não oferece reconhecimento de voz. Use a busca por texto.')
      return
    }

    setErro(null)
    setTexto('')

    try {
      const rec = new Construtor()
      rec.lang = idioma
      rec.continuous = false
      rec.interimResults = true
      rec.maxAlternatives = 1

      rec.onstart = () => setOuvindo(true)

      rec.onresult = (e: any) => {
        let finalTxt = ''
        let parcial = ''
        for (let i = e.resultIndex; i < e.results.length; i++) {
          const r = e.results[i]
          if (r.isFinal) finalTxt += r[0].transcript
          else parcial += r[0].transcript
        }
        const atual = (finalTxt || parcial).trim()
        if (atual) setTexto(atual)
        if (finalTxt.trim()) onResultadoRef.current?.(finalTxt.trim())
      }

      rec.onerror = (e: any) => {
        const codigo = e?.error ?? ''
        if (codigo === 'not-allowed' || codigo === 'service-not-allowed') {
          setErro('Permissão de microfone negada. Autorize o microfone para usar a voz.')
        } else if (codigo === 'no-speech') {
          setErro('Nenhuma fala detectada. Tente novamente.')
        } else if (codigo === 'audio-capture') {
          setErro('Nenhum microfone encontrado neste dispositivo.')
        } else if (codigo === 'network') {
          setErro('O reconhecimento de voz precisa de conexão. Verifique a internet.')
        } else {
          setErro('Não foi possível reconhecer a fala. Tente novamente.')
        }
        setOuvindo(false)
      }

      rec.onend = () => setOuvindo(false)

      recRef.current = rec
      rec.start()
    } catch {
      setErro('Não foi possível iniciar o microfone neste dispositivo.')
      setOuvindo(false)
    }
  }, [idioma])

  const parar = useCallback(() => {
    try {
      recRef.current?.stop()
    } catch {
      /* ignora */
    }
    setOuvindo(false)
  }, [])

  const limparErro = useCallback(() => setErro(null), [])

  return { disponivel, ouvindo, erro, texto, iniciar, parar, limparErro }
}

/**
 * Interpreta comandos de voz em linguagem natural e devolve o termo de busca.
 *   "Pesquisar Vingadores"   → "Vingadores"
 *   "Filmes de ação"         → "ação"
 *   "Séries de suspense"     → "suspense"
 *   "Filmes de 2026"         → "2026"
 *   "Filmes com Tom Cruise"  → "Tom Cruise"
 */
export function interpretarComandoVoz(fala: string): { termo: string; tipo?: 'movie' | 'tv' } {
  let t = fala.trim()
  const original = t
  t = t.replace(/^(ok\s+google|ei\s+google|hey\s+google)[, ]*/i, '')

  let tipo: 'movie' | 'tv' | undefined
  if (/\bs[ée]ries?\b/i.test(t)) tipo = 'tv'
  else if (/\bfilmes?\b/i.test(t)) tipo = 'movie'

  t = t
    .replace(/^(pesquisar|pesquise|buscar|busque|procurar|procure|quero\s+(assistir|ver)|mostrar|mostre|abrir|abra)\s+/i, '')
    .replace(/^(filmes?|s[ée]ries?)\s+(de|do|da|com|sobre)\s+/i, '')
    .replace(/^(filmes?|s[ée]ries?)\s+/i, '')
    .replace(/^(de|do|da|com|sobre)\s+/i, '')
    .trim()

  if (!t) t = original
  return { termo: t, tipo }
}
