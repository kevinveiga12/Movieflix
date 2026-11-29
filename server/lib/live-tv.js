/**
 * TV AO VIVO — catálogo de canais e controle de acesso.
 *
 * ════════════════════════════════════════════════════════════════════════════
 * MÓDULO INDEPENDENTE
 * ════════════════════════════════════════════════════════════════════════════
 *
 * Nada aqui toca o player de filmes/séries, o limite de qualidade, o catálogo
 * TMDB, o Supabase, planos, pagamentos ou autenticação. É um módulo à parte,
 * com rotas próprias (`/api/live-tv/*`) e player próprio no cliente.
 *
 * ════════════════════════════════════════════════════════════════════════════
 * ACESSO — PRIVADO POR PADRÃO
 * ════════════════════════════════════════════════════════════════════════════
 *
 * Estado inicial obrigatório: PRIVADO. Só o proprietário vê a aba e só ele
 * consegue abrir os canais. A liberação para assinantes é uma decisão do
 * servidor (`LIVE_TV_PUBLIC=true`), não do cliente — assim não é preciso
 * reconstruir os aplicativos para liberar.
 *
 * A identidade é conferida pelo E-MAIL do usuário autenticado, lido do
 * Supabase Auth (`auth.getUser(token)`), e NÃO de `profiles.is_admin`.
 *
 * Por quê: a política de RLS de `profiles` permite que o próprio usuário faça
 * UPDATE da sua linha, inclusive de `is_admin` (ver docs/MIGRACAO_RLS.sql,
 * ainda não aplicado). Se a TV ao vivo se apoiasse em `is_admin`, qualquer
 * pessoa poderia se promover a administrador e abrir os canais. O e-mail vem
 * do registro de Auth, que o usuário não edita por essa via.
 *
 * ════════════════════════════════════════════════════════════════════════════
 * FONTES — SÓ CANAIS PÚBLICOS/OFICIAIS
 * ════════════════════════════════════════════════════════════════════════════
 *
 * Todos os canais abaixo são emissoras públicas ou distribuições oficiais em
 * HLS aberto. Nenhum link privado, nenhum contorno de DRM, nenhuma playlist
 * de terceiros. Cada um foi testado (manifesto + segmento real) antes de
 * entrar aqui — ver `scripts/test-live-tv.mjs` e o relatório da entrega.
 */

import { readFileSync, statSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, join } from 'node:path'
import { createHmac, timingSafeEqual, randomBytes } from 'node:crypto'

const here = dirname(fileURLToPath(import.meta.url))
const CATALOG_PATH = join(here, '..', 'data', 'live-channels.json')

/**
 * CATÁLOGO IMPORTADO
 *
 * Os canais curados abaixo (4 emissoras oficiais) continuam sendo a base
 * verificada à mão. A eles somam-se os canais do arquivo
 * `server/data/live-channels.json`, gerado por `scripts/import-live-channels.mjs`,
 * que só grava o que reproduziu de verdade (manifesto + primeiro segmento).
 *
 * Por que somar em vez de substituir: os 4 curados têm URL oficial e
 * documentada; os importados vêm de playlists públicas e podem sair do ar a
 * qualquer momento. Manter os dois separados permite que uma importação ruim
 * não derrube os canais que já funcionavam.
 *
 * O arquivo é relido quando muda (mtime), então uma importação nova entra no
 * ar sem reiniciar o processo nem recompilar o app.
 */
let importedCache = null
let importedMtime = 0

function loadImported() {
  let mtime = 0
  try {
    mtime = statSync(CATALOG_PATH).mtimeMs
  } catch {
    return []
  }
  if (importedCache && mtime === importedMtime) return importedCache

  try {
    const raw = JSON.parse(readFileSync(CATALOG_PATH, 'utf8'))
    const list = Array.isArray(raw) ? raw : raw.channels || []
    importedCache = list.map((c) => ({
      id: c.id,
      name: c.name,
      // O catálogo usa rótulos ("Notícias"); o módulo usa códigos ("noticias").
      category: toCategoryCode(c.category),
      logo: c.logo || '',
      description: '',
      url: c.url,
      // A allowlist é o host da própria URL do canal. O proxy só busca ali.
      hosts: [safeHost(c.url)].filter(Boolean),
      status: 'aprovada',
      source: c.source || 'catálogo importado',
      imported: true,
    }))
    importedMtime = mtime
    return importedCache
  } catch {
    return []
  }
}

function safeHost(u) {
  try {
    return new URL(u).hostname
  } catch {
    return null
  }
}

/** Rótulo do catálogo → código de categoria do módulo. */
function toCategoryCode(label) {
  const map = {
    Brasil: 'abertos',
    'Canais abertos': 'abertos',
    Esportes: 'esportes',
    // Futebol, Filmes, Séries e Música ganharam código próprio: antes caíam em
    // esportes/entretenimento/variedades, e o usuário que pedia "Futebol"
    // recebia uma lista de 150 canais de esporte genérico.
    Futebol: 'futebol',
    'Notícias': 'noticias',
    Filmes: 'filmes',
    'Séries': 'series',
    Infantil: 'infantis',
    'Documentários': 'documentarios',
    'Música': 'musica',
    Variedades: 'variedades',
    entretenimento: 'entretenimento',
  }
  return map[label] || 'variedades'
}

/** E-mails com acesso à TV ao vivo. Hoje: só o proprietário. */
const OWNER_EMAILS = ['veigakevin71@gmail.com']

/**
 * Modo público.
 *
 * `LIVE_TV_PUBLIC=true` libera para qualquer assinante. Qualquer outro valor
 * (ou ausência) mantém PRIVADO. A leitura é feita a cada requisição, então
 * mudar a variável na hospedagem e reiniciar basta — sem rebuild dos apps.
 */
export function isLiveTvPublic() {
  return String(process.env.LIVE_TV_PUBLIC ?? '').trim().toLowerCase() === 'true'
}

/** E-mail normalizado do usuário, ou null. */
export function normalizeEmail(email) {
  const e = String(email ?? '').trim().toLowerCase()
  return e || null
}

/** O e-mail pertence ao proprietário? */
export function isOwnerEmail(email) {
  const e = normalizeEmail(email)
  return Boolean(e) && OWNER_EMAILS.includes(e)
}

/**
 * Decide o acesso a partir do usuário JÁ VALIDADO pelo Supabase.
 *
 * Devolve `{ allowed, mode, reason }`. `mode` é o estado do recurso
 * (`private` | `public`), que o cliente usa para decidir se mostra a aba.
 */
export function accessFor(user) {
  const mode = isLiveTvPublic() ? 'public' : 'private'
  const email = normalizeEmail(user?.email)

  if (!email) return { allowed: false, mode, reason: 'sem_email' }
  if (isOwnerEmail(email)) return { allowed: true, mode, reason: 'owner' }
  if (mode === 'public') return { allowed: true, mode, reason: 'public' }
  return { allowed: false, mode, reason: 'privado' }
}

/**
 * Categorias da TV ao vivo.
 *
 * A lista é fixa e completa (não só as que têm canal hoje) para que a
 * interface não precise mudar quando um canal novo entrar numa categoria
 * vazia. Categoria sem canal simplesmente não é desenhada.
 */
export const LIVE_CATEGORIES = [
  { code: 'abertos', label: 'Canais abertos' },
  { code: 'esportes', label: 'Esportes' },
  { code: 'futebol', label: 'Futebol' },
  { code: 'noticias', label: 'Notícias' },
  { code: 'filmes', label: 'Filmes' },
  { code: 'series', label: 'Séries' },
  { code: 'entretenimento', label: 'Entretenimento' },
  { code: 'documentarios', label: 'Documentários' },
  { code: 'musica', label: 'Música' },
  { code: 'infantis', label: 'Infantil' },
  { code: 'variedades', label: 'Variedades' },
]

/**
 * Canais APROVADOS.
 *
 * `status` documenta o resultado do teste feito na entrega:
 *   'aprovada'  → manifesto e segmento responderam 200 com bytes reais
 *   'pendente'  → stream ativo, mas algo não pôde ser confirmado
 *
 * `hosts` é a allowlist do proxy: só estes domínios podem ser buscados por
 * `/api/live-tv/stream`. Sem isso a rota seria um proxy aberto (SSRF).
 */
const CURATED_CHANNELS = [
  {
    id: 'tv-brasil',
    name: 'TV Brasil',
    category: 'abertos',
    logo: 'https://upload.wikimedia.org/wikipedia/commons/thumb/9/9a/TV_Brasil_logo_2019.svg/320px-TV_Brasil_logo_2019.svg.png',
    description: 'Emissora pública federal (EBC). Jornalismo, cultura e esporte.',
    url: 'https://tvbrasil-stream.ebc.com.br/index.m3u8',
    hosts: ['tvbrasil-stream.ebc.com.br'],
    status: 'aprovada',
    source: 'EBC — Empresa Brasil de Comunicação (oficial)',
  },
  {
    id: 'canal-gov',
    name: 'Canal Gov',
    category: 'noticias',
    logo: 'https://upload.wikimedia.org/wikipedia/commons/thumb/8/8f/Canal_Gov_logo.svg/320px-Canal_Gov_logo.svg.png',
    description: 'Canal oficial do Governo Federal. Atos, entrevistas e cobertura.',
    url: 'https://canalgov-stream.ebc.com.br/index.m3u8',
    hosts: ['canalgov-stream.ebc.com.br'],
    status: 'aprovada',
    source: 'EBC — Empresa Brasil de Comunicação (oficial)',
  },
  {
    id: 'tv-camara',
    name: 'TV Câmara',
    category: 'noticias',
    logo: 'https://upload.wikimedia.org/wikipedia/commons/thumb/1/1a/TV_C%C3%A2mara_logo.png/320px-TV_C%C3%A2mara_logo.png',
    description: 'Canal da Câmara dos Deputados. Sessões, comissões e debates.',
    url: 'https://stream3.camara.gov.br/tv1/manifest.m3u8',
    hosts: ['stream3.camara.gov.br'],
    status: 'aprovada',
    source: 'Câmara dos Deputados (oficial, 1080p)',
  },
  {
    id: 'tv-cultura',
    name: 'TV Cultura',
    category: 'variedades',
    logo: 'https://upload.wikimedia.org/wikipedia/commons/thumb/6/6a/TV_Cultura_logo_2019.png/320px-TV_Cultura_logo_2019.png',
    description: 'Fundação Padre Anchieta. Cultura, educação e infantis.',
    url: 'https://player-tvcultura.stream.uol.com.br/live/tvcultura.m3u8',
    hosts: ['player-tvcultura.stream.uol.com.br'],
    status: 'aprovada',
    source: 'Fundação Padre Anchieta / UOL (oficial)',
  },
]

/**
 * CANAIS SEM LINK DIRETO — só player oficial.
 *
 * Globo, SBT, Record, Band e RedeTV! não publicam HLS aberto: o sinal existe
 * apenas dentro do player do site/app deles, protegido por DRM e por regra de
 * distribuição. O pedido é explícito: NÃO extrair, NÃO contornar. Então estes
 * canais entram no catálogo com `playable: false` e a URL da página oficial —
 * o cliente abre a emissora em vez de tentar tocar um stream que não existe.
 *
 * `officialUrl` é a página pública de programação/ao vivo da emissora, não um
 * link de vídeo. Nada aqui foi obtido por engenharia reversa.
 */
const OFFICIAL_ONLY_CHANNELS = [
  {
    id: 'globo',
    name: 'Globo',
    category: 'abertos',
    logo: 'https://upload.wikimedia.org/wikipedia/commons/thumb/4/4a/Globo_logo_2021.svg/320px-Globo_logo_2021.svg.png',
    description: 'Rede Globo. Sinal disponível apenas no Globoplay (oficial).',
    playable: false,
    officialUrl: 'https://globoplay.globo.com/ao-vivo/',
    status: 'pendente',
    source: 'Globo / Globoplay (oficial — sem HLS aberto)',
  },
  {
    id: 'sbt',
    name: 'SBT',
    category: 'abertos',
    logo: 'https://upload.wikimedia.org/wikipedia/commons/thumb/2/2b/SBT_logo_2014.svg/320px-SBT_logo_2014.svg.png',
    description: 'Sistema Brasileiro de Televisão. Sinal no SBT Vídeos (oficial).',
    playable: false,
    officialUrl: 'https://www.sbtvideos.com.br/ao-vivo',
    status: 'pendente',
    source: 'SBT (oficial — sem HLS aberto)',
  },
  {
    id: 'record',
    name: 'Record',
    category: 'abertos',
    logo: 'https://upload.wikimedia.org/wikipedia/commons/thumb/1/1c/Record_TV_logo_2016.svg/320px-Record_TV_logo_2016.svg.png',
    description: 'Record TV. Sinal no R7 Play (oficial).',
    playable: false,
    officialUrl: 'https://play.recordtv.com.br/ao-vivo',
    status: 'pendente',
    source: 'Record TV / R7 (oficial — sem HLS aberto)',
  },
  {
    id: 'band',
    name: 'Band',
    category: 'abertos',
    logo: 'https://upload.wikimedia.org/wikipedia/commons/thumb/8/8e/Bandeirantes_logo.svg/320px-Bandeirantes_logo.svg.png',
    description: 'Rede Bandeirantes. Sinal no Band.com.br (oficial).',
    playable: false,
    officialUrl: 'https://www.band.com.br/ao-vivo',
    status: 'pendente',
    source: 'Band (oficial — sem HLS aberto)',
  },
  {
    id: 'redetv',
    name: 'RedeTV!',
    category: 'abertos',
    logo: 'https://upload.wikimedia.org/wikipedia/commons/thumb/6/6f/RedeTV%21_logo.svg/320px-RedeTV%21_logo.svg.png',
    description: 'RedeTV!. Sinal no site oficial (oficial).',
    playable: false,
    officialUrl: 'https://www.redetv.uol.com.br/ao-vivo',
    status: 'pendente',
    source: 'RedeTV! (oficial — sem HLS aberto)',
  },
]

/**
 * Todos os canais: os curados primeiro, depois os importados.
 *
 * Curados na frente porque são os de URL oficial — se um importado tiver o
 * mesmo id, o curado ganha.
 */
export function allLiveChannels() {
  const curated = [...CURATED_CHANNELS, ...OFFICIAL_ONLY_CHANNELS]
  const seen = new Set(curated.map((c) => c.id))
  const extra = loadImported().filter((c) => c.id && !seen.has(c.id))
  return [...curated, ...extra]
}

/** Compatibilidade: quem importava LIVE_CHANNELS continua funcionando. */
export const LIVE_CHANNELS = new Proxy([], {
  get(_t, prop) {
    const list = allLiveChannels()
    if (prop === 'length') return list.length
    if (prop === Symbol.iterator) return list[Symbol.iterator].bind(list)
    if (prop === 'map') return list.map.bind(list)
    if (prop === 'filter') return list.filter.bind(list)
    if (prop === 'find') return list.find.bind(list)
    if (prop === 'slice') return list.slice.bind(list)
    if (prop === 'forEach') return list.forEach.bind(list)
    const idx = Number(prop)
    return Number.isInteger(idx) ? list[idx] : undefined
  },
})

/** Canal por id (ou null). */
export function findChannel(id) {
  return allLiveChannels().find((c) => c.id === id) ?? null
}

/**
 * O host da URL está na allowlist DESTE canal?
 *
 * Comparação exata de hostname (não `endsWith`): `evil-tvbrasil-stream.ebc.com.br`
 * não pode passar por `tvbrasil-stream.ebc.com.br`.
 */
export function isAllowedLiveHost(channel, url) {
  if (!channel) return false
  try {
    const u = new URL(url)
    if (u.protocol !== 'https:') return false
    return channel.hosts.includes(u.hostname)
  } catch {
    return false
  }
}

/**
 * Versão pública do canal (sem a URL direta — o cliente usa o proxy).
 *
 * `playable` diz ao cliente se há link direto reproduzível. Quando é `false`,
 * o canal só existe no site/app oficial da emissora: o cliente mostra o botão
 * "Abrir no site oficial" em vez de tentar tocar um stream que não existe.
 * `officialUrl` é a página pública da emissora — nunca um link extraído.
 */
export function publicChannel(c) {
  return {
    id: c.id,
    name: c.name,
    category: c.category,
    logo: c.logo,
    description: c.description,
    status: c.status,
    source: c.source,
    live: true,
    playable: c.playable !== false,
    officialUrl: c.officialUrl || '',
  }
}

/* ══════════════════════════════════════════════════════════════════════════
 * TICKET DE REPRODUÇÃO
 * ══════════════════════════════════════════════════════════════════════════
 *
 * POR QUE EXISTE
 *
 * O proxy exige sessão (`Authorization: Bearer <jwt>`). Só que NENHUM player
 * de vídeo manda esse header sozinho: o hls.js busca o manifesto com XHR sem
 * cabeçalho customizado, e o ExoPlayer idem. Resultado: a lista de canais
 * carregava (essa chamada é `fetch` nosso, com header) e o vídeo dava 401 —
 * a TV ao vivo simplesmente não abria.
 *
 * A saída NÃO é afrouxar a rota: é emitir um ticket curto, assinado com HMAC,
 * preso a UM canal. O cliente pede o ticket com a sessão (uma vez), e o player
 * usa `?t=<ticket>` em cada requisição — URL que qualquer player aceita.
 *
 * O ticket:
 *   - vale só para o canal que o emitiu (`c` entra na assinatura);
 *   - expira (padrão 6 h) — link copiado não serve para sempre;
 *   - não revela a URL da emissora nem o e-mail do usuário;
 *   - é verificado em tempo constante (timingSafeEqual).
 *
 * A allowlist de hosts continua valendo: o ticket autoriza QUEM, não PARA ONDE.
 */

/** Segredo do HMAC. Sem env, gera um por processo (invalida tickets no restart). */
let fallbackSecret = null
function ticketSecret() {
  const env = String(process.env.LIVE_TV_TICKET_SECRET ?? '').trim()
  if (env) return env
  if (!fallbackSecret) fallbackSecret = randomBytes(32).toString('hex')
  return fallbackSecret
}

/** Validade do ticket em segundos (padrão 6 h). */
export function ticketTtlSeconds() {
  const n = Number(process.env.LIVE_TV_TICKET_TTL ?? '')
  return Number.isFinite(n) && n > 0 ? Math.floor(n) : 6 * 60 * 60
}

function sign(payload) {
  return createHmac('sha256', ticketSecret()).update(payload).digest('base64url')
}

/**
 * Emite um ticket para um canal.
 * Formato: `<channelId>.<expEpochSeconds>.<hmac>`
 */
export function issueTicket(channelId) {
  const exp = Math.floor(Date.now() / 1000) + ticketTtlSeconds()
  const payload = `${channelId}.${exp}`
  return { ticket: `${payload}.${sign(payload)}`, expiresAt: exp * 1000 }
}

/**
 * O ticket é válido PARA ESTE canal e ainda não expirou?
 * Comparação em tempo constante; qualquer formato estranho é recusado.
 */
export function verifyTicket(ticket, channelId) {
  if (typeof ticket !== 'string' || !ticket) return false
  const parts = ticket.split('.')
  if (parts.length !== 3) return false
  const [tid, expStr, mac] = parts
  if (tid !== channelId) return false
  const exp = Number(expStr)
  if (!Number.isFinite(exp) || exp * 1000 < Date.now()) return false

  const expected = sign(`${tid}.${expStr}`)
  const a = Buffer.from(mac)
  const b = Buffer.from(expected)
  if (a.length !== b.length) return false
  try {
    return timingSafeEqual(a, b)
  } catch {
    return false
  }
}
