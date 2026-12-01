export type MediaType = 'movie' | 'tv'

export interface Title {
  id: string
  title: string
  description: string
  poster_url: string
  backdrop_url: string
  video_url: string
  vote_average: number | null
  popularity: number
  release_date: string
  category: string
  language: string
  quality: string
  type: MediaType
  media_type: MediaType
  tmdb_id: number
  year: string
  duration: number | null
  seasons?: number
  episodes?: number
  episodes_available?: string[]
  dublado_ptbr?: boolean
  /** Plano exigido para reproduzir: 'simple' | 'standard' | 'premium'. */
  required_plan?: string | null
  /** 'database' = cadastrado no painel e com fonte real; ausente = só metadados. */
  source?: 'database'
}

/**
 * Cobrança Pix devolvida por POST /api/payments/pix e GET /api/payments/:id/status.
 *
 * `qr_code` é o texto EMV do Pix (o "copia e cola"); `qr_code_base64` é a
 * imagem PNG em base64, pronta para `<img src="data:image/png;base64,...">`.
 * Ambos vêm do Mercado Pago — nunca são gerados no navegador.
 */
export interface PixCharge {
  payment_id: string
  status: string
  status_detail?: string | null
  amount_cents: number
  amount_label: string
  plan: { code: string; name: string }
  period: { code: string; label: string; days?: number }
  qr_code: string | null
  qr_code_base64: string | null
  expires_at: string | null
  approved?: boolean
  activated?: boolean
  plan_expires_at?: string | null
  reused?: boolean
}

export interface CardCharge {
  payment_id: string
  status: string
  status_detail?: string | null
  amount_cents: number
  amount_label: string
  plan: { code: string; name: string }
  period: { code: string; label: string; days?: number }
  approved: boolean
  activated: boolean
  plan_expires_at?: string | null
  card_last4?: string | null
  card_brand?: string | null
  message?: string
}

export interface PlanPeriod {
  code: '1m' | '3m' | '12m'
  label: string
  months: number
  /** Fração de desconto aplicada (0, 0.2, 0.5). */
  discount?: number
  price_cents: number
  price_label: string
  /** Valor cheio (mensal × meses), antes do desconto. */
  full_cents?: number
  full_label?: string
  /** Economia em relação ao valor cheio. */
  saved_cents?: number
  saved_label?: string
  /** 'monthly' | 'configured' | 'discount' */
  price_source: 'monthly' | 'configured' | 'discount' | 'derived'
  whatsapp_url: string
}

export interface Plan {
  id: string
  name: string
  code: string
  description: string | null
  price_cents: number
  price_label?: string
  features: string[] | null
  duration_days: number
  is_active: boolean
  whatsapp_url?: string
  /** Tabela por período: 1 mês / 3 meses / 1 ano. */
  periods?: PlanPeriod[]
}

export interface Subscription {
  id?: string
  user_id?: string
  plan_id?: string | null
  plan_code: string | null
  status: string
  expires_at: string | null
  active?: boolean
  plan_label?: string
  created_at?: string
  updated_at?: string
}

export interface DbEpisode {
  id: number
  season_id: number
  episode_number: number
  title: string | null
  description: string | null
  video_url: string | null
  duration_seconds: number | null
  thumbnail_url: string | null
}

export interface DbSeason {
  id: number
  season_number: number
  title: string | null
  poster_url: string | null
  episodes: DbEpisode[]
}

/** Resposta de POST /api/playback/authorize */
export interface PlaybackAuth {
  allowed: boolean
  title?: { tmdb_id: number; title: string; quality: string | null }
  reason?: 'unauthenticated' | 'no_subscription' | 'plan_too_low' | 'no_source' | 'not_in_catalog' | 'episode_not_found' | 'bad_request' | 'episode_required' | 'trial_expired' | 'trial_used' | 'trial_unknown' | 'account_disabled'
  /** Situação do período grátis / plano, decidida no servidor. */
  access?: {
    allowed: boolean
    reason: string
    trialEndsAt: string | null
    daysLeft: number | null
    plan: { code: string; expires_at: string } | null
  } | null
  message?: string
  source?: { url: string; label: string | null; mode: 'direct' | 'embed' }
  /**
   * Todas as opções de servidor para este título, já verificadas no servidor.
   *
   * `verified`:
   *   true  → a página do provedor tem player (m3u8/<video>/artplayer)
   *   false → a página não tem player (cloaking, 404, verificação)
   *   null  → não foi possível verificar (timeout) — tenta mesmo assim
   *
   * A lista vem ordenada: verificadas primeiro. O player começa pela primeira
   * e troca para a próxima quando o vídeo não começa.
   */
  sources?: Array<{
    id: string
    label: string
    url: string
    mode: 'direct' | 'embed'
    verified?: boolean | null
  }>
  plan?: { code: string | null; label: string; expires_at: string | null }
  /**
   * Limite de qualidade do plano, decidido no servidor.
   *
   * `max_height` é o teto em pixels (720 / 1080 / 2160). O player aplica como
   * segunda barreira (`hls.autoLevelCapping`) e mostra a qualidade em uso.
   * `capped` = o plano limita a qualidade (Básico e Médio).
   */
  quality?: {
    plan_code: string | null
    plan_name: string
    max_height: number
    label: string
    capped: boolean
    reason: string
  }
  /**
   * Resolução REAL que esta reprodução vai priorizar.
   *
   * Vem da leitura do manifesto da fonte (não do nome do arquivo). `null`
   * quando a fonte não é HLS direto ou não deu para verificar.
   */
  selected_quality?: TitleQuality | null
  requiredPlan?: string | null
  subscription?: { plan_code: string | null; status: string; expires_at: string | null } | null
}

/**
 * Qualidade REAL de um título, verificada no manifesto da fonte.
 *
 * `verified: false` significa "não foi possível verificar" — e nesse caso
 * `label` é o texto neutro "Qualidade não verificada". Nunca é um chute.
 */
export interface TitleQuality {
  verified: boolean
  label: string
  height: number
  available: number[]
  plan: { code: string | null; name: string; preferred_height: number }
  reason: string | null
}

export interface Profile {
  id: string
  email: string | null
  name: string | null
  avatar_url: string | null
  is_admin: boolean
  created_at: string
}

/**
 * Schema REAL do Supabase antigo (verificado por sondagem em 2026-11-17).
 * NÃO alterar o banco — o código se adapta a estas colunas.
 *
 * favorites:     id, user_id, media_type, title, tmdb_id, created_at
 * watch_history: id, user_id, media_type, title, poster_url, tmdb_id,
 *                position_seconds, duration_seconds, progress, episode_id, updated_at
 */
export interface FavoriteRow {
  id: string
  user_id: string
  tmdb_id: number | string
  media_type: MediaType
  title: string
  created_at: string
}

export interface HistoryRow {
  id: string
  user_id: string
  tmdb_id: number | string
  media_type: MediaType
  title: string
  poster_url: string | null
  position_seconds: number
  duration_seconds: number
  progress: number | null
  /** "temporada/episódio" para séries, null para filmes. */
  episode_id: string | null
  updated_at: string
}

export interface TmdbSearchResult {
  id: number
  media_type: MediaType
  title?: string
  name?: string
  overview?: string
  poster_path: string | null
  backdrop_path: string | null
  vote_average: number
  release_date?: string
  first_air_date?: string
}
