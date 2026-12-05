import { useEffect, useRef } from 'react'
import { useLocation, useNavigationType } from 'react-router-dom'

/**
 * RESTAURAÇÃO DE POSIÇÃO POR ROTA.
 *
 * O `ScrollToTop` antigo fazia `window.scrollTo(0,0)` em TODA troca de rota.
 * Isso quebrava o fluxo do controle remoto: catálogo → detalhes → player →
 * Voltar → detalhes → Voltar voltava para o TOPO do catálogo, perdendo a
 * fileira e a coluna onde a pessoa estava.
 *
 * Aqui a posição é guardada por rota (pathname + search, então categoria,
 * filtro e pesquisa continuam distintos) e devolvida quando o usuário VOLTA
 * (POP). Navegação nova continua começando no topo, como se espera.
 */
const PREFIXO = 'mf_scroll'

function chave(pathname: string, search: string) {
  return `${PREFIXO}:${pathname}${search}`
}

export function useScrollRestoration() {
  const location = useLocation()
  const navType = useNavigationType()
  const ultima = useRef<string | null>(null)

  // Salva a posição continuamente (throttle via rAF) da rota atual.
  useEffect(() => {
    const k = chave(location.pathname, location.search)
    ultima.current = k

    let pendente = false
    const salvar = () => {
      if (pendente) return
      pendente = true
      requestAnimationFrame(() => {
        pendente = false
        try {
          sessionStorage.setItem(k, String(window.scrollY))
        } catch {
          /* ignora */
        }
      })
    }

    window.addEventListener('scroll', salvar, { passive: true })
    return () => {
      window.removeEventListener('scroll', salvar)
      try {
        sessionStorage.setItem(k, String(window.scrollY))
      } catch {
        /* ignora */
      }
    }
  }, [location.pathname, location.search])

  // Ao voltar (POP), restaura a rolagem salva daquela rota.
  useEffect(() => {
    if (navType !== 'POP') {
      window.scrollTo({ top: 0, behavior: 'auto' })
      return
    }

    const k = chave(location.pathname, location.search)
    let salvo: string | null = null
    try {
      salvo = sessionStorage.getItem(k)
    } catch {
      salvo = null
    }
    if (salvo === null) return

    const y = Number(salvo)
    if (!Number.isFinite(y)) return

    // Reaplica algumas vezes enquanto o layout assenta (imagens lazy).
    let tentativas = 0
    const aplicar = () => {
      window.scrollTo({ top: y, behavior: 'auto' })
      tentativas += 1
      if (tentativas < 6) window.setTimeout(aplicar, 120)
    }
    const t = window.setTimeout(aplicar, 60)
    return () => window.clearTimeout(t)
  }, [location.pathname, location.search, navType])
}
