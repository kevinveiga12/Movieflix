import { useEffect } from 'react'
import { useLocation, useNavigate, useNavigationType } from 'react-router-dom'
import { ehTelaDeTv } from './tv'

/**
 * NAVEGAÇÃO POR CONTROLE REMOTO — fileira/coluna.
 *
 * ═══════════════════════════════════════════════════════════════════════════
 * O PROBLEMA
 * ═══════════════════════════════════════════════════════════════════════════
 * A navegação anterior escolhia o vizinho mais próximo por distância. Ao
 * apertar ↓, o card da fileira seguinte mais próximo do centro da tela era o
 * PRIMEIRO — então o foco "voltava" para a coluna 1. O usuário queria:
 *
 *   coluna 3 da fileira 1 → ↓ → coluna 3 da fileira 2 → ↓ → coluna 3 da 3
 *   → ↑ → coluna 3 da fileira 2
 *
 * ═══════════════════════════════════════════════════════════════════════════
 * A SOLUÇÃO
 * ═══════════════════════════════════════════════════════════════════════════
 * • Fileiras são marcadas com [data-tv-row]; cards com [data-tv-card].
 * • ↑/↓ andam entre FILEIRAS mantendo a COLUNA (posição horizontal).
 * • A coluna desejada é lembrada (`ancoraX`), então voltar para cima
 *   restaura a posição original mesmo depois de passar por fileiras curtas.
 * • Fileira incompleta: cai no card válido mais próximo da coluna desejada
 *   (coluna 5 numa fileira de 3 → seleciona o 3º).
 * • ←/→ andam dentro da fileira.
 * • Fora de fileiras (menu, botões, campos) usa o fallback espacial.
 * • O foco é restaurado por [data-tv-id] ao VOLTAR (POP) e depois de um
 *   re-render que derrube o foco para o <body>.
 *
 * Só ativa em TV / TV Box (ver lib/tv.ts). Em celular e PC nada muda.
 */

const SELETOR_FOCAVEL = [
  'a[href]',
  'button:not([disabled])',
  'input:not([disabled]):not([type="hidden"])',
  'select:not([disabled])',
  'textarea:not([disabled])',
  'video',
  '[tabindex]:not([tabindex="-1"])',
  '[data-tv-focusable]',
].join(',')

type Direcao = 'up' | 'down' | 'left' | 'right'

let ancoraX: number | null = null
let ultimoCard: HTMLElement | null = null

function visivel(el: HTMLElement): boolean {
  const r = el.getBoundingClientRect()
  if (r.width === 0 || r.height === 0) return false
  const s = window.getComputedStyle(el)
  return s.visibility !== 'hidden' && s.display !== 'none' && s.opacity !== '0'
}

function candidatos(): HTMLElement[] {
  return Array.from(document.querySelectorAll<HTMLElement>(SELETOR_FOCAVEL)).filter(visivel)
}

function centro(el: Element) {
  const r = el.getBoundingClientRect()
  return { x: r.left + r.width / 2, y: r.top + r.height / 2, r }
}

interface Fileira {
  cards: HTMLElement[]
}

function cardDe(el: Element | null): HTMLElement | null {
  if (!el) return null
  return (el as HTMLElement).closest<HTMLElement>('[data-tv-card]')
}

/**
 * Fileiras visíveis. Um [data-tv-row] pode conter várias LINHAS visuais
 * (grades de catálogo/pesquisa): cada linha vira uma fileira própria.
 */
function fileiras(): Fileira[] {
  const porContainer = new Map<HTMLElement, HTMLElement[]>()

  for (const card of Array.from(document.querySelectorAll<HTMLElement>('[data-tv-card]')).filter(visivel)) {
    const row = card.closest<HTMLElement>('[data-tv-row]')
    if (!row) continue
    if (!porContainer.has(row)) porContainer.set(row, [])
    porContainer.get(row)!.push(card)
  }

  const lista: Fileira[] = []
  for (const [, cards] of porContainer) {
    const linhas = new Map<number, HTMLElement[]>()
    for (const card of cards) {
      const y = Math.round(centro(card).y / 8) * 8
      if (!linhas.has(y)) linhas.set(y, [])
      linhas.get(y)!.push(card)
    }
    for (const [, grupo] of linhas) {
      grupo.sort((a, b) => centro(a).x - centro(b).x)
      lista.push({ cards: grupo })
    }
  }

  lista.sort((a, b) => centro(a.cards[0]).y - centro(b.cards[0]).y)
  return lista
}

function indiceFileira(lista: Fileira[], card: HTMLElement): number {
  return lista.findIndex((f) => f.cards.includes(card))
}

function cardNaColuna(fileira: Fileira, x: number): HTMLElement | null {
  if (fileira.cards.length === 0) return null
  let melhor = fileira.cards[0]
  let melhorDist = Number.POSITIVE_INFINITY
  for (const card of fileira.cards) {
    const d = Math.abs(centro(card).x - x)
    if (d < melhorDist) {
      melhorDist = d
      melhor = card
    }
  }
  return melhor
}

function moverVertical(atual: HTMLElement, dir: 'up' | 'down'): HTMLElement | null {
  const card = cardDe(atual)
  if (!card) return null
  const lista = fileiras()
  const idx = indiceFileira(lista, card)
  if (idx === -1) return null
  const alvoIdx = dir === 'down' ? idx + 1 : idx - 1
  if (alvoIdx < 0 || alvoIdx >= lista.length) return null
  if (ancoraX === null) ancoraX = centro(card).x
  return cardNaColuna(lista[alvoIdx], ancoraX)
}

function moverHorizontal(atual: HTMLElement, dir: 'left' | 'right'): HTMLElement | null {
  const card = cardDe(atual)
  if (!card) return null
  const lista = fileiras()
  const idx = indiceFileira(lista, card)
  if (idx === -1) return null
  const cards = lista[idx].cards
  const pos = cards.indexOf(card)
  if (pos === -1) return null
  return (dir === 'right' ? cards[pos + 1] : cards[pos - 1]) ?? null
}

function melhorAlvoEspacial(atual: HTMLElement, dir: Direcao): HTMLElement | null {
  const origem = centro(atual)
  let melhor: HTMLElement | null = null
  let melhorCusto = Number.POSITIVE_INFINITY

  for (const el of candidatos()) {
    if (el === atual) continue
    const alvo = centro(el)
    const dx = alvo.x - origem.x
    const dy = alvo.y - origem.y
    const naDirecao =
      (dir === 'right' && alvo.r.left >= origem.r.right - 4) ||
      (dir === 'left' && alvo.r.right <= origem.r.left + 4) ||
      (dir === 'down' && alvo.r.top >= origem.r.bottom - 4) ||
      (dir === 'up' && alvo.r.bottom <= origem.r.top + 4)
    if (!naDirecao) continue
    const principal = dir === 'left' || dir === 'right' ? Math.abs(dx) : Math.abs(dy)
    const desvio = dir === 'left' || dir === 'right' ? Math.abs(dy) : Math.abs(dx)
    const custo = principal + desvio * 3
    if (custo < melhorCusto) {
      melhorCusto = custo
      melhor = el
    }
  }
  return melhor
}

function focar(el: HTMLElement) {
  if (!el.hasAttribute('tabindex') && !/^(A|BUTTON|INPUT|SELECT|TEXTAREA|VIDEO)$/.test(el.tagName)) {
    el.setAttribute('tabindex', '0')
  }
  el.focus({ preventScroll: true })
  el.classList.add('tv-focus')
  el.scrollIntoView({ block: 'center', inline: 'center', behavior: 'smooth' })
  const card = cardDe(el)
  if (card) ultimoCard = card
}

function limparFocoVisual() {
  document.querySelectorAll('.tv-focus').forEach((el) => el.classList.remove('tv-focus'))
}

function primeiroFocavel(): HTMLElement | null {
  const lista = candidatos()
  const naTela = lista.filter((el) => {
    const r = el.getBoundingClientRect()
    return r.top >= 0 && r.top < window.innerHeight
  })
  const conteudo = document.querySelector('main')
  if (conteudo) {
    const dentro = naTela.filter((el) => conteudo.contains(el))
    if (dentro.length > 0) return dentro[0]
  }
  return naTela[0] ?? lista[0] ?? null
}

function acaoDaTecla(e: KeyboardEvent): Direcao | 'ok' | 'back' | null {
  const k = e.key
  const c = e.keyCode || e.which
  if (k === 'ArrowUp' || k === 'Up' || c === 38) return 'up'
  if (k === 'ArrowDown' || k === 'Down' || c === 40) return 'down'
  if (k === 'ArrowLeft' || k === 'Left' || c === 37) return 'left'
  if (k === 'ArrowRight' || k === 'Right' || c === 39) return 'right'
  if (k === 'Enter' || k === 'OK' || k === 'Select' || c === 13 || c === 32 || c === 23) return 'ok'
  if (
    k === 'GoBack' ||
    k === 'BrowserBack' ||
    k === 'XF86Back' ||
    k === 'Escape' ||
    k === 'Backspace' ||
    c === 8 ||
    c === 27 ||
    c === 461 ||
    c === 10009 ||
    c === 166 ||
    c === 4
  )
    return 'back'
  return null
}

/* ───────────── memória de foco entre telas ───────────── */

const CHAVE_FOCO = 'mf_tv_foco'

function idDoCard(el: HTMLElement | null): string | null {
  if (!el) return null
  const card = cardDe(el) ?? el
  return card.getAttribute('data-tv-id') || card.getAttribute('href') || null
}

function salvarFoco(el: HTMLElement | null) {
  const id = idDoCard(el)
  if (!id) return
  try {
    sessionStorage.setItem(`${CHAVE_FOCO}:${location.pathname}${location.search}`, id)
  } catch {
    /* ignora */
  }
}

function lerFocoSalvo(): string | null {
  try {
    return sessionStorage.getItem(`${CHAVE_FOCO}:${location.pathname}${location.search}`)
  } catch {
    return null
  }
}

function focarPorId(id: string): boolean {
  const alvo =
    document.querySelector<HTMLElement>(`[data-tv-id="${CSS.escape(id)}"]`) ??
    document.querySelector<HTMLElement>(`a[href="${CSS.escape(id)}"]`)
  if (alvo && visivel(alvo)) {
    focar(alvo)
    return true
  }
  return false
}

export function useTvNavigation() {
  const navigate = useNavigate()
  const location = useLocation()
  const navType = useNavigationType()
  const emTv = typeof window !== 'undefined' && ehTelaDeTv()

  useEffect(() => {
    if (!emTv) return
    limparFocoVisual()
    ancoraX = null

    const t = window.setTimeout(() => {
      const ativo = document.activeElement as HTMLElement | null
      if (ativo && ativo !== document.body && visivel(ativo)) return
      if (navType === 'POP') {
        const salvo = lerFocoSalvo()
        if (salvo && focarPorId(salvo)) return
      }
      const inicial = primeiroFocavel()
      if (inicial) focar(inicial)
    }, 400)
    return () => window.clearTimeout(t)
  }, [location.pathname, location.search, navType, emTv])

  useEffect(() => {
    if (!emTv) {
      document.documentElement.classList.remove('tv-nav')
      limparFocoVisual()
      return
    }
    document.documentElement.classList.add('tv-nav')

    const tizen = (window as unknown as { tizen?: { tvinputdevice?: { registerKey: (k: string) => void } } }).tizen
    try {
      tizen?.tvinputdevice?.registerKey('Back')
    } catch {
      /* ignora */
    }

    function onKeyDown(e: KeyboardEvent) {
      const acao = acaoDaTecla(e)
      if (!acao) return

      const ativo = document.activeElement as HTMLElement | null
      const digitando =
        !!ativo && (ativo.tagName === 'INPUT' || ativo.tagName === 'TEXTAREA' || ativo.isContentEditable)

      if (acao === 'back') {
        if (digitando && (e.key === 'Backspace' || e.keyCode === 8)) return
        e.preventDefault()
        if (window.history.length > 1) navigate(-1)
        else navigate('/')
        return
      }

      if (acao === 'ok') {
        if (!ativo || ativo === document.body) {
          const inicial = primeiroFocavel()
          if (inicial) {
            e.preventDefault()
            focar(inicial)
          }
          return
        }
        if (digitando) return
        if (ativo.tagName === 'A' || ativo.tagName === 'BUTTON' || ativo.hasAttribute('data-tv-focusable')) {
          e.preventDefault()
          ativo.click()
        }
        return
      }

      const dir = acao
      if (digitando && (dir === 'left' || dir === 'right')) return
      if (ativo?.tagName === 'SELECT') return

      if (!ativo || ativo === document.body || !visivel(ativo)) {
        const inicial = primeiroFocavel()
        if (inicial) {
          e.preventDefault()
          focar(inicial)
        }
        return
      }

      let alvo: HTMLElement | null = null
      if (dir === 'up' || dir === 'down') {
        alvo = moverVertical(ativo, dir)
      } else {
        alvo = moverHorizontal(ativo, dir)
        if (alvo) ancoraX = null
      }
      if (!alvo) alvo = melhorAlvoEspacial(ativo, dir)

      if (!alvo) {
        if (dir === 'down' || dir === 'up') {
          e.preventDefault()
          window.scrollBy({ top: dir === 'down' ? 300 : -300, behavior: 'smooth' })
        }
        return
      }

      e.preventDefault()
      e.stopPropagation()
      limparFocoVisual()
      focar(alvo)
    }

    function onFocusIn(e: FocusEvent) {
      limparFocoVisual()
      const alvo = e.target as HTMLElement | null
      if (alvo && alvo !== document.body) {
        alvo.classList.add('tv-focus')
        const card = cardDe(alvo)
        if (card) {
          ultimoCard = card
          salvarFoco(card)
        }
      }
    }

    function onFocusOut() {
      window.setTimeout(() => {
        const ativo = document.activeElement as HTMLElement | null
        if (ativo && ativo !== document.body) return
        if (ultimoCard && document.body.contains(ultimoCard) && visivel(ultimoCard)) {
          focar(ultimoCard)
        }
      }, 80)
    }

    window.addEventListener('keydown', onKeyDown, true)
    document.addEventListener('focusin', onFocusIn)
    document.addEventListener('focusout', onFocusOut)
    return () => {
      window.removeEventListener('keydown', onKeyDown, true)
      document.removeEventListener('focusin', onFocusIn)
      document.removeEventListener('focusout', onFocusOut)
      document.documentElement.classList.remove('tv-nav')
    }
  }, [navigate, emTv])
}
