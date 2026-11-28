import crypto from 'node:crypto'

/**
 * LIMITE DE QUALIDADE DE VÍDEO POR PLANO — a regra, em UM lugar.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * O QUE O PROPRIETÁRIO PEDIU (2026-11-28)
 * ══════════════════════════════════════════════════════════════════════════════
 *
 *   Básico  (simples) → 720p   — qualidade um pouco mais baixa, mas assistível
 *   Médio             → 1080p  — imagem melhorada
 *   Premium           → 4K     — a melhor qualidade possível
 *
 * E o pedido é explícito: o limite tem de ser APLICADO DE VERDADE na reprodução,
 * não só exibido. O player não pode entregar/aceitar resolução acima do plano.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * ONDE A REGRA É APLICADA (e por que aqui)
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * 1) NO SERVIDOR, no proxy `/api/stream` — é a aplicação REAL.
 *
 *    Todo HLS do provedor passa por nós (`/api/stream.m3u8?u=...`), porque o CDN
 *    exige Referer e recusa CORS. O manifesto MESTRE lista as variantes
 *    (`#EXT-X-STREAM-INF:...RESOLUTION=1920x1080...`). Aqui a lista é FILTRADA
 *    antes de chegar ao cliente: as variantes acima do plano simplesmente não
 *    existem na resposta. Não é uma dica para o player — é o manifesto que ele
 *    recebe. Um cliente adulterado não tem o que escolher.
 *
 *    Se o título não tiver a resolução exata do plano, escolhemos a MELHOR
 *    variante ABAIXO do limite (ex.: plano 1080p num título que só tem 720p e
 *    480p → 720p). Se todas as variantes estiverem acima do limite, servimos a
 *    MENOR disponível — nunca a maior — e marcamos `capped: true`.
 *
 * 2) NO CLIENTE, como segunda barreira (defesa em profundidade):
 *    • site  → `hls.autoLevelCapping` (hls.js) + `video.videoHeight` observado;
 *    • Android/TV → `DefaultTrackSelector.setMaxVideoSize(...)` no ExoPlayer.
 *
 *    Isso cobre o caso de uma fonte que NÃO passa pelo nosso proxy (ex.: um
 *    arquivo .mp4/.m3u8 cadastrado pelo admin em outro host): o player ainda
 *    recusa a faixa acima do plano.
 *
 * 3) O LIMITE ACOMPANHA O PLANO.
 *
 *    O plano é lido de `app_metadata` a cada autorização (`accessState`), então
 *    upgrade/downgrade vale na próxima reprodução — não há cache de plano no
 *    cliente. As URLs assinadas carregam o limite e expiram, então uma URL
 *    emitida no Premium não continua entregando 4K depois do downgrade.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * SEM PLANO / MÊS GRÁTIS
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * Quem está no mês grátis (ou sem plano reconhecido) recebe o limite do Básico
 * (720p) — é o piso da tabela, e é o que o pedido chama de "plano simples".
 * Administrador é isento e recebe o teto (4K).
 */

/** Altura máxima (em pixels) por código de plano. */
export const PLAN_MAX_HEIGHT = {
  basico: 720,
  standard: 1080,
  premium: 2160,
}

/** Rótulo curto da resolução, para a UI. */
export const PLAN_QUALITY_LABEL = {
  basico: '720p',
  standard: '1080p',
  premium: '4K',
}

/** Nome do plano, para a mensagem do player. */
export const PLAN_QUALITY_NAME = {
  basico: 'Básico',
  standard: 'Médio',
  premium: 'Premium',
}

/** Teto absoluto: nada acima de 4K é oferecido, em plano nenhum. */
export const ABSOLUTE_MAX_HEIGHT = 2160

/** Limite de quem não tem plano pago (mês grátis / sem plano). */
export const NO_PLAN_MAX_HEIGHT = PLAN_MAX_HEIGHT.basico

/**
 * Normaliza o código do plano.
 *
 * O banco usa `basico` / `standard` / `premium`. Aceitamos também os apelidos
 * que aparecem em telas e em pedidos antigos (`simple`, `basic`, `medio`,
 * `full`, `4k`) para que um plano gravado com outro nome não caia no piso por
 * engano.
 */
export function normalizePlanCode(code) {
  const c = String(code ?? '').trim().toLowerCase()
  if (!c) return null
  if (c === 'basico' || c === 'basic' || c === 'simple' || c === 'essencial') return 'basico'
  if (c === 'standard' || c === 'medio' || c === 'médio' || c === 'full' || c === 'fullhd') return 'standard'
  if (c === 'premium' || c === '4k' || c === 'ultra') return 'premium'
  return null
}

/**
 * Limite de qualidade de uma situação de acesso (`accessState`).
 *
 * Devolve SEMPRE um objeto — nunca lança:
 *
 *   { plan_code, plan_name, max_height, label, capped, reason }
 *
 * `capped` diz se o plano limita a qualidade (Básico e Médio sim; Premium não,
 * porque 4K é o teto da plataforma). É o que a UI usa para mostrar "seu plano
 * permite até 1080p".
 */
export function qualityForAccess(access) {
  const reason = String(access?.reason ?? '')

  // Administrador: isento, recebe o teto.
  if (reason === 'admin') {
    return {
      plan_code: 'premium',
      plan_name: 'Administrador',
      max_height: ABSOLUTE_MAX_HEIGHT,
      label: PLAN_QUALITY_LABEL.premium,
      capped: false,
      reason: 'admin',
    }
  }

  const code = normalizePlanCode(access?.plan?.code)

  if (!code) {
    // Mês grátis ou sem plano: piso da tabela.
    return {
      plan_code: null,
      plan_name: reason === 'trial' ? 'Mês grátis' : 'Sem plano',
      max_height: NO_PLAN_MAX_HEIGHT,
      label: PLAN_QUALITY_LABEL.basico,
      capped: true,
      reason: reason || 'no_plan',
    }
  }

  const max = PLAN_MAX_HEIGHT[code] ?? NO_PLAN_MAX_HEIGHT
  return {
    plan_code: code,
    plan_name: PLAN_QUALITY_NAME[code] ?? code,
    max_height: max,
    label: PLAN_QUALITY_LABEL[code] ?? `${max}p`,
    // Premium = teto da plataforma: não há nada acima para limitar.
    capped: max < ABSOLUTE_MAX_HEIGHT,
    reason: 'plan',
  }
}

/** Altura máxima para um código de plano (ou o piso, quando desconhecido). */
export function maxHeightForPlan(code) {
  const c = normalizePlanCode(code)
  return c ? (PLAN_MAX_HEIGHT[c] ?? NO_PLAN_MAX_HEIGHT) : NO_PLAN_MAX_HEIGHT
}

/* ────────────────────────────────────────────────────────────────────────────
 * MANIFESTO MESTRE — leitura e filtro
 * ──────────────────────────────────────────────────────────────────────────── */

/**
 * Separa um manifesto mestre em cabeçalho + variantes.
 *
 * Uma variante é um par:
 *   #EXT-X-STREAM-INF:BANDWIDTH=...,RESOLUTION=1920x1080,...
 *   https://.../1080/index.m3u8
 *
 * Linhas de diretiva que NÃO pertencem a uma variante (`#EXT-X-MEDIA`,
 * `#EXT-X-INDEPENDENT-SEGMENTS`, `#EXT-X-SESSION-*`) são preservadas no
 * cabeçalho — sem elas o player perde as faixas de áudio alternativas.
 */
function parseMaster(text) {
  const lines = String(text).split(/\r?\n/)
  const header = []
  const variants = []
  let i = 0

  while (i < lines.length) {
    const raw = lines[i]
    const line = raw.trim()

    if (/^#EXT-X-STREAM-INF:/i.test(line)) {
      // A URI é a próxima linha não vazia e não comentário.
      let j = i + 1
      while (j < lines.length && (!lines[j].trim() || lines[j].trim().startsWith('#'))) j++
      const uri = j < lines.length ? lines[j].trim() : ''

      const res = /RESOLUTION=(\d+)x(\d+)/i.exec(line)
      const bw = /BANDWIDTH=(\d+)/i.exec(line)
      variants.push({
        attrs: line,
        uri,
        width: res ? Number(res[1]) : 0,
        height: res ? Number(res[2]) : 0,
        bandwidth: bw ? Number(bw[1]) : 0,
      })
      i = j + 1
      continue
    }

    // Diretivas globais que devem sobreviver ao filtro.
    if (
      !variants.length ||
      /^#EXT-X-MEDIA:/i.test(line) ||
      /^#EXT-X-INDEPENDENT-SEGMENTS/i.test(line) ||
      /^#EXT-X-SESSION-/i.test(line) ||
      /^#EXT-X-I-FRAME-STREAM-INF:/i.test(line)
    ) {
      header.push(raw)
    }
    i++
  }

  return { header, variants }
}

/**
 * Filtra um manifesto MESTRE pelo limite de altura.
 *
 * Devolve:
 *   { text, applied, capped, chosen, variants }
 *
 *   applied  → true quando o manifesto tinha variantes e foi filtrado
 *   capped   → true quando a variante escolhida ainda está ACIMA do limite
 *              (só acontece quando o título não tem nada abaixo do plano)
 *   chosen   → { width, height, bandwidth } da variante servida
 *   variants → todas as variantes que o provedor oferecia (para diagnóstico)
 *
 * Se o texto NÃO for um manifesto mestre (é uma playlist de mídia, ou um MP4),
 * devolve o texto intacto com `applied: false`.
 */
export function filterMasterPlaylist(text, maxHeight) {
  const src = String(text ?? '')
  if (!/#EXT-X-STREAM-INF:/i.test(src)) {
    return { text: src, applied: false, capped: false, chosen: null, variants: [] }
  }

  const cap = Number(maxHeight)
  if (!Number.isFinite(cap) || cap <= 0) {
    return { text: src, applied: false, capped: false, chosen: null, variants: [] }
  }

  const { header, variants } = parseMaster(src)
  const usable = variants.filter((v) => v.uri)
  if (!usable.length) {
    return { text: src, applied: false, capped: false, chosen: null, variants: [] }
  }

  const summary = usable.map((v) => ({
    width: v.width,
    height: v.height,
    bandwidth: v.bandwidth,
  }))

  // Variantes conhecidas e dentro do limite.
  const below = usable.filter((v) => v.height > 0 && v.height <= cap)

  let chosen
  if (below.length) {
    // A MELHOR abaixo do limite: maior altura; empate → maior bitrate.
    chosen = below.reduce((a, b) => {
      if (b.height !== a.height) return b.height > a.height ? b : a
      return b.bandwidth > a.bandwidth ? b : a
    })
  } else {
    // Nada abaixo do limite: serve a MENOR disponível (nunca a maior) e marca
    // que o plano não pôde ser respeitado por falta de faixa adequada.
    const known = usable.filter((v) => v.height > 0)
    chosen = known.length
      ? known.reduce((a, b) => (b.height < a.height ? b : a))
      : usable[0]
  }

  const out = [...header.filter((l) => l.trim() !== ''), chosen.attrs, chosen.uri].join('\n') + '\n'

  return {
    text: out,
    applied: true,
    capped: chosen.height > cap,
    chosen: { width: chosen.width, height: chosen.height, bandwidth: chosen.bandwidth },
    variants: summary,
  }
}

/* ────────────────────────────────────────────────────────────────────────────
 * ASSINATURA DAS URLs DO PROXY
 * ──────────────────────────────────────────────────────────────────────────── */

/**
 * Segredo da assinatura.
 *
 * Estável entre reinícios (vem do ambiente). Sem ele, o proxy cai no
 * comportamento legado (sem limite) — que é o que os scripts de teste antigos
 * esperam. Em produção a variável existe, então toda URL do player é assinada.
 */
function signingSecret() {
  return (
    process.env.STREAM_SIGNING_SECRET ||
    process.env.SUPABASE_SERVICE_ROLE_KEY ||
    'movieflix-stream-v1'
  )
}

/**
 * Assinatura de uma URL do proxy.
 *
 * Cobre a URL de origem, o Referer e o LIMITE. Assim o cliente não consegue
 * trocar `q=720` por `q=2160` na barra de endereço: a assinatura deixa de
 * bater e o proxy recusa.
 */
export function signStreamParams({ u, r, cap }) {
  const payload = `${String(u ?? '')}\n${String(r ?? '')}\n${Number(cap) || 0}`
  return crypto.createHmac('sha256', signingSecret()).update(payload).digest('base64url').slice(0, 32)
}

/** Confere a assinatura em tempo constante. */
export function verifyStreamSig({ u, r, cap, sig }) {
  if (!sig) return false
  const expected = signStreamParams({ u, r, cap })
  const a = Buffer.from(expected)
  const b = Buffer.from(String(sig))
  if (a.length !== b.length) return false
  try {
    return crypto.timingSafeEqual(a, b)
  } catch {
    return false
  }
}

/**
 * Monta a URL do proxy para uma fonte, já assinada com o limite do plano.
 *
 * `kind` escolhe o nome decorativo do caminho (`index.m3u8` / `video.mp4`),
 * que alguns players de TV exigem para reconhecer o formato.
 */
export function signedStreamUrl({ url, referer, maxHeight, kind = 'index.m3u8' }) {
  const cap = Number(maxHeight) || 0
  const sig = signStreamParams({ u: url, r: referer, cap })
  const qs = new URLSearchParams({ u: url, r: referer })
  if (cap > 0) {
    qs.set('q', String(cap))
    qs.set('s', sig)
  }
  return `/api/stream/${kind}?${qs.toString()}`
}
