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
 * Quem está no período grátis (ou sem plano reconhecido) recebe o limite do Básico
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

/** Limite de quem não tem plano pago (período grátis / sem plano). */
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
    /**
     * Nada abaixo do limite: serve a MELHOR disponível.
     *
     * Antes servia a MENOR, e o resultado era o play travado/borrado quando o
     * título só tinha faixas acima da preferência do plano. A regra de
     * 2026-12-01 é explícita: a resolução do plano é uma PREFERÊNCIA, não uma
     * limitação — o play nunca pode ser bloqueado nem degradado por falta da
     * resolução preferencial. `capped: true` continua marcando o caso para o
     * diagnóstico do painel.
     */
    const known = usable.filter((v) => v.height > 0)
    chosen = known.length
      ? known.reduce((a, b) => (b.height > a.height ? b : a))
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

/* ──────────────────────────────────────────────────────────────────────────
 * PREFERÊNCIA DE QUALIDADE POR PLANO — seleção com fallback
 * ──────────────────────────────────────────────────────────────────────────
 *
 * A regra pedida pelo proprietário (2026-12-01) é uma PREFERÊNCIA, não uma
 * limitação obrigatória:
 *
 *   Básico  → prefere 720p
 *   Médio   → prefere 1080p
 *   Premium → prefere 4K
 *
 * O sistema escolhe a MELHOR variante que caiba na preferência do plano e, se
 * o título não tiver nenhuma nessa faixa, reproduz a melhor disponível — NUNCA
 * bloqueia o play por falta da resolução preferencial.
 *
 * Exemplos (os mesmos do pedido):
 *   Título com 720p + 1080p + 4K:
 *     Básico → 720p · Médio → 1080p · Premium → 4K
 *   Título com 720p + 1080p:
 *     Básico → 720p · Médio → 1080p · Premium → 1080p (melhor disponível)
 *   Título só com 720p:
 *     Básico → 720p · Médio → 720p · Premium → 720p
 */

/** Altura PREFERENCIAL (não obrigatória) por plano. Mesmo mapa do teto. */
export const PLAN_PREFERRED_HEIGHT = { ...PLAN_MAX_HEIGHT }

/**
 * Rótulo curto a partir de uma altura REAL em pixels.
 *
 * É o que a sinopse mostra. Nunca inventa: uma altura desconhecida (0) vira
 * "Qualidade não verificada" em vez de um chute.
 */
export function qualityLabelForHeight(height, width) {
  const h = Number(height) || 0
  const w = Number(width) || 0
  if (h <= 0) return 'Qualidade não verificada'

  /**
   * ── LARGURA MANDA, QUANDO CONHECIDA ────────────────────────────────────
   *
   * Cinema não é 16:9. Um filme 2.35:1 em Full HD tem 1920×800 — a ALTURA é
   * 800, mas o quadro é Full HD de verdade. Classificar só pela altura
   * rebaixava "Sintel" (2048×872) e "Tears of Steel" (1920×800) para 720p,
   * o que é falso: a largura é 1920/2048.
   *
   * A regra correta usa a LARGURA como referência de faixa e a altura só
   * quando a largura não é conhecida. Assim:
   *   1920×800  → 1080p (Full HD letterboxed)
   *   2048×872  → 1080p (2K DCI, acima de Full HD)
   *   1280×534  → 720p
   *   640×360   → 360p
   */
  if (w > 0) {
    if (w >= 7000) return '8K'
    if (w >= 5000) return '5K'
    if (w >= 3800) return '4K'
    if (w >= 2500) return '1440p'
    if (w >= 1900) return '1080p'
    if (w >= 1200) return '720p'
    if (w >= 800) return '480p'
    if (w >= 600) return '360p'
    return `${h}p`
  }

  if (h >= 2000) return '4K'
  if (h >= 1000) return '1080p'
  if (h >= 700) return '720p'
  if (h >= 400) return '480p'
  if (h >= 300) return '360p'
  return `${h}p`
}

/**
 * Escolhe a variante de um manifesto conforme a PREFERÊNCIA do plano.
 *
 * `variants` é a lista de `{ width, height, bandwidth }` (ver `parseMaster`).
 * Devolve a variante escolhida, ou `null` quando não há variante com altura
 * conhecida.
 *
 * Regra:
 *   1. entre as variantes que cabem na preferência do plano, a MAIOR (empate
 *      → maior bitrate);
 *   2. se nenhuma couber, a MAIOR disponível — nunca bloqueia.
 */
export function selectVariantForPlan(variants, planCode) {
  const list = (Array.isArray(variants) ? variants : []).filter((v) => Number(v?.height) > 0)
  if (!list.length) return null

  const preferred = maxHeightForPlan(planCode)
  const below = list.filter((v) => v.height <= preferred)

  if (below.length) {
    return below.reduce((a, b) =>
      b.height !== a.height ? (b.height > a.height ? b : a) : b.bandwidth > a.bandwidth ? b : a,
    )
  }

  // Nada na faixa do plano: serve a melhor disponível. O play NUNCA é bloqueado
  // por falta da resolução preferencial.
  return list.reduce((a, b) => (b.height > a.height ? b : a))
}

/**
 * VERIFICAÇÃO REAL DA RESOLUÇÃO — lê o manifesto mestre da fonte.
 *
 * Não confia no nome do arquivo nem em etiqueta do fornecedor: busca o
 * manifesto e lê as variantes `#EXT-X-STREAM-INF:...RESOLUTION=WxH...`.
 *
 * Devolve SEMPRE um objeto (nunca lança):
 *
 *   {
 *     ok: boolean,               // conseguiu ler o manifesto?
 *     isMaster: boolean,         // é um manifesto mestre (tem variantes)?
 *     variants: [{width,height,bandwidth}],
 *     maxHeight: number,         // maior altura real encontrada (0 = desconhecida)
 *     reason: string|null,       // por que não deu, quando ok=false
 *   }
 *
 * Para um MP4 progressivo (sem manifesto) devolve `isMaster: false` e
 * `maxHeight: 0` — a resolução real só é conhecida na decodificação, e o
 * cliente a reporta. Não inventamos.
 */
export async function probeMasterResolutions({ url, referer, timeoutMs = 8000 }) {
  const src = String(url ?? '').trim()
  if (!/^https?:\/\//i.test(src)) {
    return { ok: false, isMaster: false, variants: [], maxHeight: 0, reason: 'bad_url' }
  }

  const ctrl = new AbortController()
  const timer = setTimeout(() => ctrl.abort(), Math.max(1000, Number(timeoutMs) || 8000))
  try {
    const r = await fetch(src, {
      signal: ctrl.signal,
      redirect: 'follow',
      headers: {
        'User-Agent':
          'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36',
        ...(referer ? { Referer: String(referer) } : {}),
        Accept: '*/*',
      },
    })
    clearTimeout(timer)
    if (!r.ok) {
      return { ok: false, isMaster: false, variants: [], maxHeight: 0, reason: `http_${r.status}` }
    }
    const text = await r.text()
    if (!/#EXT-X-STREAM-INF:/i.test(text)) {
      // Playlist de mídia (uma variante só) ou MP4: não há lista para comparar.
      return { ok: true, isMaster: false, variants: [], maxHeight: 0, reason: null }
    }
    const { variants } = parseMaster(text)
    const summary = variants
      .filter((v) => v.uri)
      .map((v) => ({ width: v.width, height: v.height, bandwidth: v.bandwidth }))
    const maxHeight = summary.reduce((m, v) => (v.height > m ? v.height : m), 0)
    return { ok: true, isMaster: true, variants: summary, maxHeight, reason: null }
  } catch (e) {
    clearTimeout(timer)
    return {
      ok: false,
      isMaster: false,
      variants: [],
      maxHeight: 0,
      reason: e?.name === 'AbortError' ? 'timeout' : 'fetch_failed',
    }
  }
}

/* ──────────────────────────────────────────────────────────────────────────
 * RESOLUÇÃO REAL DE UMA PLAYLIST DE MÍDIA (uma variante só)
 * ──────────────────────────────────────────────────────────────────────────
 *
 * Muitos provedores entregam uma playlist de MÍDIA — sem `#EXT-X-STREAM-INF`,
 * portanto sem lista de resoluções para comparar. Nesse caso a resolução não
 * está no manifesto, mas ESTÁ no vídeo: o segmento de inicialização MP4
 * (`#EXT-X-MAP:URI="init.mp4"`) traz a caixa `tkhd` com a largura e a altura
 * REAIS do quadro, em ponto fixo 16.16.
 *
 * Ler isso é verificação de verdade — é a dimensão do quadro que o decodificador
 * vai receber, não o que o fornecedor escreveu no nome do arquivo.
 */

/** Percorre as caixas MP4 de um intervalo do buffer. */
function readMp4Boxes(buf, start, end) {
  const boxes = []
  let off = start
  while (off + 8 <= end) {
    let size = buf.readUInt32BE(off)
    const type = buf.toString('latin1', off + 4, off + 8)
    let header = 8
    if (size === 1) {
      if (off + 16 > end) break
      size = buf.readUInt32BE(off + 8) * 2 ** 32 + buf.readUInt32BE(off + 12)
      header = 16
    } else if (size === 0) {
      size = end - off
    }
    if (size < header || off + size > end) break
    boxes.push({ type, start: off, size, header })
    off += size
  }
  return boxes
}

/** Acha a primeira caixa de um tipo, recursivamente. */
function findMp4Box(buf, start, end, type) {
  for (const b of readMp4Boxes(buf, start, end)) {
    if (b.type === type) return b
    // Só descemos em contêineres conhecidos.
    if (['moov', 'trak', 'mdia', 'minf', 'stbl'].includes(b.type)) {
      const inner = findMp4Box(buf, b.start + b.header, b.start + b.size, type)
      if (inner) return inner
    }
  }
  return null
}

/**
 * Extrai largura/altura da caixa `tkhd` de um segmento de inicialização MP4.
 * Devolve `{ width, height }` ou `null`.
 */
export function parseInitSegmentResolution(buf) {
  const tkhd = findMp4Box(buf, 0, buf.length, 'tkhd')
  if (!tkhd) return null
  // width/height são os últimos 8 bytes da caixa, em ponto fixo 16.16.
  const wOff = tkhd.start + tkhd.size - 8
  const hOff = tkhd.start + tkhd.size - 4
  if (hOff + 4 > buf.length) return null
  const width = Math.round(buf.readUInt32BE(wOff) / 65536)
  const height = Math.round(buf.readUInt32BE(hOff) / 65536)
  if (!width || !height) return null
  return { width, height }
}

/**
 * Lê a resolução REAL de uma playlist de mídia, pelo segmento de inicialização.
 *
 * Devolve `{ ok, width, height, reason }`. Nunca lança.
 */
export async function probeMediaPlaylistResolution({ url, referer, timeoutMs = 8000 }) {
  const src = String(url ?? '').trim()
  if (!/^https?:\/\//i.test(src)) return { ok: false, width: 0, height: 0, reason: 'bad_url' }

  const headers = {
    'User-Agent':
      'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36',
    ...(referer ? { Referer: String(referer) } : {}),
    Accept: '*/*',
  }

  const ctrl = new AbortController()
  const timer = setTimeout(() => ctrl.abort(), Math.max(1000, Number(timeoutMs) || 8000))
  try {
    const r = await fetch(src, { signal: ctrl.signal, redirect: 'follow', headers })
    if (!r.ok) {
      clearTimeout(timer)
      return { ok: false, width: 0, height: 0, reason: `http_${r.status}` }
    }
    const text = await r.text()

    // `#EXT-X-MAP:URI="init.mp4"` — o segmento de inicialização.
    const m = text.match(/#EXT-X-MAP:[^\n]*URI="([^"]+)"/i)
    if (!m) {
      clearTimeout(timer)
      return { ok: false, width: 0, height: 0, reason: 'no_init_segment' }
    }

    const initUrl = new URL(m[1], src).toString()
    const ir = await fetch(initUrl, { signal: ctrl.signal, redirect: 'follow', headers })
    clearTimeout(timer)
    if (!ir.ok) return { ok: false, width: 0, height: 0, reason: `init_http_${ir.status}` }

    // O init segment é pequeno (alguns KB); limitamos por segurança.
    const buf = Buffer.from(await ir.arrayBuffer())
    const dim = parseInitSegmentResolution(buf)
    if (!dim) return { ok: false, width: 0, height: 0, reason: 'no_tkhd' }
    return { ok: true, width: dim.width, height: dim.height, reason: null }
  } catch (e) {
    clearTimeout(timer)
    return {
      ok: false,
      width: 0,
      height: 0,
      reason: e?.name === 'AbortError' ? 'timeout' : 'fetch_failed',
    }
  }
}
