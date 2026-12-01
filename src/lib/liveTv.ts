import { supabase } from './supabase'

/**
 * TV AO VIVO — cliente da API.
 *
 * Tudo passa pelo servidor: a lista de canais e o próprio vídeo. O cliente
 * NUNCA recebe a URL da emissora — só o caminho do proxy (`/api/live-tv/stream`),
 * que exige sessão autorizada em cada requisição.
 *
 * A autorização é decidida no servidor. Aqui só perguntamos "posso ver?" e
 * desenhamos a aba conforme a resposta. Esconder a aba no navegador não é a
 * proteção — é só a interface; quem protege é o 403 das rotas.
 */

export type LiveCategory = { code: string; label: string }

export type LiveChannel = {
  id: string
  name: string
  category: string
  logo: string
  description: string
  status: 'aprovada' | 'pendente'
  source: string
  live: boolean
  /** `false`: o canal só existe no site/app oficial da emissora. */
  playable: boolean
  /** Página pública da emissora, quando não há link direto. */
  officialUrl: string
  /**
   * 'hls'     → reproduz pelo proxy HLS (`/api/live-tv/stream`).
   * 'youtube' → transmissão oficial no YouTube; o player monta o iframe
   *             oficial via `/api/live-tv/embed` (embed autorizado).
   */
  kind?: 'hls' | 'youtube'
}

export type LiveAccess = {
  allowed: boolean
  mode: 'private' | 'public'
  reason: string
  owner: boolean
}

async function authHeader(): Promise<Record<string, string>> {
  const { data } = await supabase.auth.getSession()
  const token = data.session?.access_token
  return token ? { Authorization: `Bearer ${token}` } : {}
}

/**
 * O usuário pode ver a TV ao vivo?
 *
 * Devolve `null` quando não há sessão (visitante) — nesse caso a aba não
 * aparece. Um erro de rede também devolve `null`: preferimos esconder a aba a
 * mostrar uma aba que vai falhar ao abrir.
 */
export async function fetchLiveAccess(): Promise<LiveAccess | null> {
  try {
    const headers = await authHeader()
    if (!headers.Authorization) return null
    const res = await fetch('/api/live-tv/access', { headers })
    if (!res.ok) return null
    return (await res.json()) as LiveAccess
  } catch {
    return null
  }
}

export async function fetchLiveChannels(): Promise<{
  mode: string
  categories: LiveCategory[]
  channels: LiveChannel[]
}> {
  const headers = await authHeader()
  const res = await fetch('/api/live-tv/channels', { headers })
  if (!res.ok) {
    const body = (await res.json().catch(() => null)) as { error?: string } | null
    throw new Error(body?.error ?? 'Não foi possível carregar os canais.')
  }
  return res.json()
}

/**
 * URL do manifesto de um canal, para o player.
 *
 * O `ticket` é obrigatório: o hls.js busca o manifesto sem cabeçalho de
 * autorização, então sem `?t=` a rota respondia 401 e o canal não abria.
 * O ticket é pedido com a sessão em `fetchLiveTicket()`.
 */
export function liveStreamUrl(channelId: string, ticket: string): string {
  const c = encodeURIComponent(channelId)
  const t = encodeURIComponent(ticket)
  return `/api/live-tv/stream/index.m3u8?c=${c}&t=${t}`
}

/**
 * Ticket de reprodução de um canal (curto, preso ao canal).
 *
 * Pedido com a sessão; o player usa o valor em `?t=`. Sem isso o vídeo não
 * abre, porque o player de mídia não envia cabeçalho de autorização.
 */
export async function fetchLiveTicket(channelId: string): Promise<string> {
  const headers = await authHeader()
  const res = await fetch(`/api/live-tv/ticket?c=${encodeURIComponent(channelId)}`, { headers })
  if (!res.ok) {
    const body = (await res.json().catch(() => null)) as { error?: string } | null
    throw new Error(body?.error ?? 'Não foi possível autorizar este canal.')
  }
  const data = (await res.json()) as { ticket: string }
  return data.ticket
}

/**
 * Resolve o embed oficial de um canal cuja transmissão é no YouTube.
 *
 * Devolve `{ live, embedUrl }`. Quando `live` é `false`, o canal existe mas
 * não está transmitindo agora — o player mostra "fora do ar" em vez de um
 * iframe vazio. O vídeo é servido pelo YouTube (distribuição autorizada pela
 * emissora) e reproduz DENTRO do MovieFlix, no iframe oficial.
 */
export async function fetchLiveEmbed(
  channelId: string,
): Promise<{ live: boolean; embedUrl: string; videoId: string | null; title: string }> {
  const headers = await authHeader()
  const res = await fetch(`/api/live-tv/embed?c=${encodeURIComponent(channelId)}`, { headers })
  if (!res.ok) {
    const body = (await res.json().catch(() => null)) as { error?: string } | null
    throw new Error(body?.error ?? 'Não foi possível abrir este canal.')
  }
  return res.json()
}
