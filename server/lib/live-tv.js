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
const PRIORITY_PATH = join(here, '..', 'data', 'live-priority.json')

/**
 * CANAIS PRIORITÁRIOS VERIFICADOS
 *
 * `live-priority.json` é a lista curada dos canais que o pedido trata como
 * prioridade (Globo, Record, SBT, Band, RedeTV!, Cultura, Brasil, Record News,
 * Premiere, SporTV, ESPN). Cada entrada traz o resultado REAL do último teste
 * de reprodução — inclusive as que NÃO têm fonte, com o motivo escrito.
 *
 * Por que um arquivo separado: o `live-channels.json` é gerado por importação
 * automática (469 canais) e é reescrito inteiro a cada rodada. A curadoria
 * manual precisa sobreviver a isso, então mora em outro arquivo e é aplicada
 * por cima.
 */
let priorityCache = null
let priorityMtime = 0

function loadPriority() {
  let mtime = 0
  try {
    mtime = statSync(PRIORITY_PATH).mtimeMs
  } catch {
    return []
  }
  if (priorityCache && mtime === priorityMtime) return priorityCache

  try {
    const raw = JSON.parse(readFileSync(PRIORITY_PATH, 'utf8'))
    const list = Array.isArray(raw) ? raw : raw.channels || []
    priorityCache = list.map((c) => {
      /*
        CANAL PRIORITÁRIO COM TRANSMISSÃO OFICIAL NO YOUTUBE.

        Alguns canais prioritários (Record, SBT, Globo, Band, GloboNews, ESPN…)
        não têm HLS aberto, mas mantêm transmissão ao vivo pública no canal
        oficial do YouTube, com o embed habilitado pela própria emissora. Nesse
        caso o registro traz `kind: 'youtube'` + `youtubeHandle` em vez de `url`.

        `playable` é verdadeiro porque o canal PODE ser aberto — o servidor
        resolve o ID do vídeo ao vivo em `/api/live-tv/embed` e o cliente monta
        o iframe oficial. Se não houver transmissão no momento, o endpoint
        responde `live: false` e o player mostra "fora do ar" — nunca um erro.
      */
      const isYoutube = c.kind === 'youtube' && Boolean(c.youtubeHandle)
      return {
        id: c.id,
        name: c.name,
        category: c.category,
        logo: c.logo || '',
        description: c.note || '',
        url: c.url || '',
        hosts: Array.isArray(c.hosts) ? c.hosts : [],
        status: c.status,
        source: c.source || '',
        officialUrl: c.officialUrl || '',
        kind: isYoutube ? 'youtube' : undefined,
        youtubeHandle: isYoutube ? c.youtubeHandle : undefined,
        // Só abre o player quem tem URL (HLS) ou handle oficial (YouTube)
        // E passou no teste de reprodução.
        playable: isYoutube
          ? c.status === 'FUNCIONANDO' || c.status === 'aprovada'
          : Boolean(c.url) && c.status === 'FUNCIONANDO',
        priority: true,
      }
    })
    priorityMtime = mtime
    return priorityCache
  } catch {
    return []
  }
}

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
      status: c.status || 'aprovada',
      /*
        SÓ É REPRODUZÍVEL QUEM PASSOU NO ÚLTIMO TESTE REAL.

        Antes a regra era uma lista de exclusão: bastava ter URL e não estar
        marcado como "sem fonte" para abrir o player. Só que
        `TEMPORARIAMENTE INDISPONÍVEL` (manifesto 410/400, timeout) passava
        nessa regra — o card abria, o ExoPlayer tentava 3 vezes e o usuário
        ficava olhando uma tela preta com "Reconectando…". O canal está fora
        do ar; quem mentia era a nossa lista.

        Agora é lista de INCLUSÃO: só `FUNCIONANDO`, `FONTE ALTERNATIVA` e
        `aprovada` (os 4 canais curados, verificados à mão) abrem o player.
        Qualquer outro estado mostra o aviso honesto.
      */
      playable:
        Boolean(c.url) &&
        (c.status === 'FUNCIONANDO' ||
          c.status === 'FONTE ALTERNATIVA' ||
          c.status === 'aprovada'),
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
    /*
      CATEGORIAS DO CATÁLOGO BRASILEIRO (30/11/2026).

      O importador novo (`scripts/import-live-br.mjs`) classifica em
      "Religiosos" e "Educação e cultura" — dois grupos que existem de verdade
      na TV brasileira (17 e 8 canais na medição) e que antes caíam em
      "Variedades" por falta de mapeamento. Sem estas duas linhas, 25 canais
      apareciam no meio de um balde de 68 variedades.
    */
    Religiosos: 'religiosos',
    'Educação e cultura': 'educacao',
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
  { code: 'religiosos', label: 'Religiosos' },
  { code: 'educacao', label: 'Educação e cultura' },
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
 * CANAIS COM TRANSMISSÃO OFICIAL NO YOUTUBE (embed autorizado).
 *
 * ════════════════════════════════════════════════════════════════════════════
 * POR QUE ESTES CANAIS ENTRAM E COMO
 * ════════════════════════════════════════════════════════════════════════════
 *
 * Globo, Band, Record, SBT, CNN, Jovem Pan, TV Senado, Canal Gov e ESPN não
 * publicam HLS aberto — o sinal completo está atrás de DRM/assinatura. Mas
 * TODAS elas mantêm transmissão ao vivo pública e autorizada no canal oficial
 * do YouTube, com o player de embed habilitado pela própria emissora.
 *
 * Reproduzir por esse embed é distribuição autorizada: o vídeo é servido pelo
 * YouTube, dentro do iframe oficial, e a emissora recebe a audiência. Não é
 * relay pirata, não é engenharia reversa, não contorna DRM.
 *
 * `youtubeHandle` é o handle do canal oficial. O ID do vídeo ao vivo muda a
 * cada transmissão, então NÃO fixamos o ID: o servidor resolve o ID atual em
 * `/api/live-tv/embed?c=<id>` (ver server/lib/youtube-live.js), com cache de
 * 3 min, e confirma que o vídeo está realmente ao vivo antes de entregar.
 *
 * `playable: true` + `kind: 'youtube'` dizem ao cliente para montar o iframe
 * oficial em vez de pedir o proxy HLS. A reprodução continua DENTRO do
 * MovieFlix — nenhuma aba nova, nenhum redirecionamento.
 */
const YOUTUBE_CHANNELS = [
  {
    id: 'tv-senado-yt',
    name: 'TV Senado',
    category: 'noticias',
    logo: 'https://yt3.googleusercontent.com/iVAmyh_VO7bzOOiR-kZL_uWLdX1cb5UJ8Pe1l1OCRiIvcT4GaYYg3_lz-fsSEn367kDILwtlig=s320-c-k-c0x00ffffff-no-rj',
    description: 'TV Senado — sessões, comissões e programação do Senado Federal, ao vivo.',
    playable: true,
    kind: 'youtube',
    youtubeHandle: '@tvsenado',
    status: 'aprovada',
    source: 'TV Senado (canal oficial no YouTube — embed autorizado)',
  },
  {
    id: 'canal-gov-yt',
    name: 'Canal Gov',
    category: 'noticias',
    logo: 'https://yt3.googleusercontent.com/x4z0ZuhvPPSrUqYhWIpwhAEbtVL1oTXwG52AYl-ju9Qhs7fLY2qbU-EzH7YA6Xkxl0Nk7td5=s320-c-k-c0x00ffffff-no-rj',
    description: 'Canal Gov — programação oficial do Governo Federal, ao vivo.',
    playable: true,
    kind: 'youtube',
    youtubeHandle: '@canalgov',
    status: 'aprovada',
    source: 'Canal Gov (canal oficial no YouTube — embed autorizado)',
  },
  {
    id: 'record-news-yt',
    name: 'Record News',
    category: 'noticias',
    logo: 'https://yt3.googleusercontent.com/HCLS0suaZ1ZqXvIzGsxElF0RKkonHsd7LqMsgJOoJhtHcrj2sS61NYSciv7okzmIQ5Fj9gRyZA=s320-c-k-c0x00ffffff-no-rj',
    description: 'Record News — jornalismo 24 horas, ao vivo.',
    playable: true,
    kind: 'youtube',
    youtubeHandle: '@recordnews',
    status: 'aprovada',
    source: 'Record News (canal oficial no YouTube — embed autorizado)',
  },
  {
    id: 'sbt-news-yt',
    name: 'SBT News',
    category: 'noticias',
    logo: 'https://yt3.googleusercontent.com/3_uPF3ufjORBgR9Ii_4XoSw92CeIWI2FabiuH-kXT321ykNrWC0bmpdsmm7bdzlynDiX3Qx2ZQ=s320-c-k-c0x00ffffff-no-rj',
    description: 'SBT News — jornalismo do SBT, ao vivo.',
    playable: true,
    kind: 'youtube',
    youtubeHandle: '@sbtnews',
    status: 'aprovada',
    source: 'SBT News (canal oficial no YouTube — embed autorizado)',
  },
  {
    id: 'cnn-brasil-yt',
    name: 'CNN Brasil',
    category: 'noticias',
    logo: 'https://yt3.googleusercontent.com/5YL-zwHIAMhDZkRYCxzcPJBI4UwN5cuthbsYdtaqvWelN1xer6VtAurbBtf6XVG7wrevPs_0=s320-c-k-c0x00ffffff-no-rj',
    description: 'CNN Brasil — notícias 24 horas, ao vivo.',
    playable: true,
    kind: 'youtube',
    youtubeHandle: '@cnnbrasil',
    status: 'aprovada',
    source: 'CNN Brasil (canal oficial no YouTube — embed autorizado)',
  },
  {
    id: 'jovem-pan-news-yt',
    name: 'Jovem Pan News',
    category: 'noticias',
    logo: 'https://yt3.googleusercontent.com/ceWsIRiUn75sLwoPwHZgsIzwmjBJd_SzaHkyS3h1pXZ3hDQ6orkYvm8UL66yaF7SQdRpGHZGWQ=s320-c-k-c0x00ffffff-no-rj',
    description: 'Jovem Pan News — jornalismo e debates, ao vivo.',
    playable: true,
    kind: 'youtube',
    youtubeHandle: '@jovempannews',
    status: 'aprovada',
    source: 'Jovem Pan News (canal oficial no YouTube — embed autorizado)',
  },
  /*
    GloboNews e TV Globo NÃO estão nesta lista.

    Elas vivem em `server/data/live-priority.json`, que é a última palavra do
    catálogo. Manter as duas cópias aqui criava DUPLICATA na interface: o
    usuário via "GloboNews" duas vezes e "TV Globo" duas vezes, e as duas
    versões mostravam "fora do ar" ao mesmo tempo — parecia que o canal estava
    quebrado em dobro. Uma entrada por canal, só na lista de prioridade.
  */
  {
    id: 'band-jornalismo-yt',
    name: 'BandNews TV',
    category: 'noticias',
    logo: 'https://yt3.googleusercontent.com/qqad5hNhAtWZblXQwSFFki_sqD0xied7pUw3con6MAsAenTbt0ZF6r0lqP3BCl8ZWQw_PyyOKA=s320-c-k-c0x00ffffff-no-rj',
    description: 'BandNews TV / Band Jornalismo — notícias da Band, ao vivo.',
    playable: true,
    kind: 'youtube',
    youtubeHandle: '@BandJornalismo',
    status: 'aprovada',
    source: 'Band Jornalismo (canal oficial no YouTube — embed autorizado)',
  },
  {
    id: 'espn-brasil-yt',
    name: 'ESPN Brasil',
    category: 'esportes',
    logo: 'https://yt3.googleusercontent.com/atSFp-_qcwnDISOTP77d1_noGzZ0fQ-ogLumFMNzdDJVWbJwueHbDeeSAezGe0gKgf9zmx8YgQ=s320-c-k-c0x00ffffff-no-rj',
    description: 'ESPN Brasil — programação esportiva oficial no YouTube quando ao vivo.',
    playable: true,
    kind: 'youtube',
    youtubeHandle: '@ESPNBrasil',
    status: 'aprovada',
    source: 'ESPN Brasil (canal oficial no YouTube — embed autorizado)',
  },
  {
    id: 'redetv-yt',
    name: 'RedeTV!',
    category: 'abertos',
    logo: 'https://yt3.googleusercontent.com/CTFU2P7tW43punwV3olirWyw_I5tKS1YzMe6JfeBmWw09ipCy_6GW2uE9EjX8T63pgLIsiJdBpA=s320-c-k-c0x00ffffff-no-rj',
    description: 'RedeTV! — transmissões oficiais no YouTube quando ao vivo.',
    playable: true,
    kind: 'youtube',
    youtubeHandle: '@redetv',
    status: 'aprovada',
    source: 'RedeTV! (canal oficial no YouTube — embed autorizado)',
  },
  {
    id: 'tv-cultura-yt',
    name: 'TV Cultura',
    category: 'variedades',
    logo: 'https://yt3.googleusercontent.com/qYagKsPfABygo6iadsT5w03ix8jqNd7Q8taB9TsvyEcvsSz5fg9WmTKBdgtW49bL6jEq-BjX1g=s320-c-k-c0x00ffffff-no-rj',
    description: 'TV Cultura — transmissões oficiais no YouTube quando ao vivo.',
    playable: true,
    kind: 'youtube',
    youtubeHandle: '@tvcultura',
    status: 'aprovada',
    source: 'TV Cultura (canal oficial no YouTube — embed autorizado)',
  },
]

/**
 * Todos os canais: os curados primeiro, depois os importados.
 *
 * Curados na frente porque são os de URL oficial — se um importado tiver o
 * mesmo id, o curado ganha.
 */
export function allLiveChannels() {
  const curated = [...CURATED_CHANNELS, ...YOUTUBE_CHANNELS, ...OFFICIAL_ONLY_CHANNELS]
  const imported = loadImported()
  const priority = loadPriority()

  /*
    PRECEDÊNCIA — CORREÇÃO DO CANAL "SOMBREADO".

    Antes: curados sempre ganhavam. Só que `record` e `tv-cultura` existem nas
    duas listas: o curado é `playable: false` (só site oficial) e o importado
    tem HLS que reproduz de verdade. O curado sombreava o importado, então o
    Record aparecia como "site oficial" mesmo havendo stream funcionando — e
    quem tentasse tocar recebia 400 `uri_invalida`, porque o canal curado não
    tem `url`.

    Agora: um curado SEM link direto cede lugar a um importado COM link
    direto. Curado com link direto continua ganhando (é URL oficial
    documentada). Assim não perdemos a curadoria nem escondemos um canal que
    funciona.
  */
  const importedById = new Map(imported.filter((c) => c.id).map((c) => [c.id, c]))

  const merged = curated.map((c) => {
    if (c.playable === false) {
      const alt = importedById.get(c.id)
      if (alt && alt.url) {
        importedById.delete(c.id)
        return alt
      }
    }
    return c
  })

  const seen = new Set(merged.map((c) => c.id))
  const extra = [...importedById.values()].filter((c) => c.id && !seen.has(c.id))
  const base = [...merged, ...extra]

  /*
    PRIORITÁRIOS POR CIMA DE TUDO.

    A lista curada de prioridade é a última palavra: se ela diz que o Record
    reproduz, é a URL dela que vale; se diz que o Premiere não tem fonte, o
    canal aparece como indisponível mesmo que uma importação automática tenha
    achado algo que responde 200 mas não entrega mídia.

    Os prioritários vão para a FRENTE da lista — é o que o usuário procura
    primeiro ao abrir a TV ao vivo.
  */
  if (priority.length === 0) return base

  const priorityById = new Map(priority.map((c) => [c.id, c]))
  const rest = base.filter((c) => !priorityById.has(c.id))
  return [...priority, ...rest]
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
    /*
      ESQUEMA: https sempre; http só se o host estiver na allowlist do canal.

      Antes era `if (u.protocol !== 'https:') return false` — e isso excluía
      ESPN, ESPN 3, ESPN 4 e Jovem Pan News, que só publicam HLS em
      `http://<ip>:<porta>`. A defesa contra SSRF nunca foi o esquema: é o
      conjunto de hosts, que vem do manifesto do canal e não do cliente.
    */
    if (u.protocol !== 'https:' && u.protocol !== 'http:') return false
    return channel.hosts.includes(u.hostname)
  } catch {
    return false
  }
}

/* ══════════════════════════════════════════════════════════════════════════
 * ALLOWLIST DINÂMICA — A CORREÇÃO DO "CONECTANDO…" INFINITO
 * ══════════════════════════════════════════════════════════════════════════
 *
 * O BUG: a allowlist era só `channel.hosts`, ou seja, o host da URL do
 * manifesto. Só que 47 dos 469 canais servem o manifesto num host e os
 * SEGMENTOS em outro (CDN de borda, S3, field59, fkwi, maissbt…). O proxy
 * reescrevia a URI do segmento para `/api/live-tv/stream?u=<outro host>`,
 * `isAllowedLiveHost` recusava com 403, o hls.js via erro fatal, tentava 3
 * vezes e desistia — e o usuário ficava em "Conectando a <canal>…" para
 * sempre. O canal estava no ar; quem o quebrava era a nossa allowlist.
 *
 * A CORREÇÃO: o manifesto é a fonte de verdade sobre onde os segmentos
 * moram. Buscamos o manifesto UMA vez (do host já confiável do canal),
 * extraímos todos os hosts que ele referencia — variantes, segmentos, chaves
 * e `URI="…"` — e passamos a aceitá-los para AQUELE canal. O resultado fica
 * em cache por 10 min.
 *
 * Por que isso não abre buraco de SSRF: os hosts aceitos não vêm do cliente,
 * vêm do manifesto servido por um host que já estava na allowlist curada. O
 * cliente continua sem poder pedir host arbitrário — `u` só passa se estiver
 * no conjunto derivado do manifesto daquele canal específico.
 */

const HOST_CACHE_TTL_MS = 10 * 60 * 1000
const hostCache = new Map() // channelId -> { hosts:Set, at:number }

const PROBE_UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'

/** Extrai todos os hostnames referenciados por uma playlist HLS. */
function hostsInPlaylist(text, baseUrl) {
  const out = new Set()
  const add = (raw) => {
    try {
      const u = new URL(raw, baseUrl)
      /*
        Aceita http E https. Antes só https entrava, e os canais que servem
        segmentos em `http://<ip>:<porta>` (ESPN, Jovem Pan News) ficavam com
        a allowlist incompleta — o manifesto abria e o primeiro segmento dava
        403 `host_not_allowed`, que o player mostrava como "canal fora do ar".
      */
      if (u.protocol === 'https:' || u.protocol === 'http:') out.add(u.hostname)
    } catch {
      /* URI inválida: ignora */
    }
  }
  for (const rawLine of text.split('\n')) {
    const line = rawLine.trim()
    if (!line) continue
    if (line.startsWith('#')) {
      // #EXT-X-KEY:URI="…", #EXT-X-MEDIA:URI="…", #EXT-X-MAP:URI="…"
      const re = /URI="([^"]+)"/g
      let m
      while ((m = re.exec(line)) !== null) add(m[1])
      continue
    }
    add(line)
  }
  return out
}

/**
 * Hosts aceitos para um canal: os curados + os que o manifesto referencia.
 *
 * Nunca lança: se o manifesto não puder ser lido agora, devolve só os hosts
 * curados (o comportamento antigo) em vez de derrubar a requisição.
 */
export async function allowedHostsFor(channel) {
  if (!channel) return new Set()
  const base = new Set(channel.hosts ?? [])

  const cached = hostCache.get(channel.id)
  if (cached && Date.now() - cached.at < HOST_CACHE_TTL_MS) {
    return new Set([...base, ...cached.hosts])
  }

  const discovered = new Set()
  try {
    const ctrl = new AbortController()
    const timer = setTimeout(() => ctrl.abort(), 8000)
    /*
      Mesmo filtro de User-Agent do proxy: alguns servidores derrubam a conexão
      com o UA completo do Chrome. Sem o fallback, a descoberta de hosts falha
      e o canal fica preso na allowlist curada.
    */
    const fetchPlaylist = async (target) => {
      const opts = { signal: ctrl.signal, redirect: 'follow' }
      try {
        return await fetch(target, {
          ...opts,
          headers: { 'User-Agent': PROBE_UA, Accept: '*/*' },
        })
      } catch (e) {
        if (e?.name === 'AbortError') throw e
        return await fetch(target, {
          ...opts,
          headers: { 'User-Agent': 'Mozilla/5.0', Accept: '*/*' },
        })
      }
    }
    const res = await fetchPlaylist(channel.url)
    clearTimeout(timer)
    if (res.ok) {
      // O host final (após redirects) também é confiável: foi o próprio CDN
      // do canal que nos mandou para lá.
      try {
        discovered.add(new URL(res.url).hostname)
      } catch {
        /* ignore */
      }
      const text = await res.text()
      for (const h of hostsInPlaylist(text, res.url || channel.url)) discovered.add(h)

      // Master playlist: as variantes podem estar em outro host, e os
      // segmentos ficam no host da variante. Uma segunda leitura resolve.
      const variant = firstVariantUri(text, res.url || channel.url)
      if (variant) {
        try {
          const vres = await fetchPlaylist(variant)
          if (vres.ok) {
            discovered.add(new URL(vres.url).hostname)
            const vtext = await vres.text()
            for (const h of hostsInPlaylist(vtext, vres.url || variant)) discovered.add(h)
          }
        } catch {
          /* variante falhou: seguimos com o que já temos */
        }
      }
    }
  } catch {
    /* rede instável: cai no cache/base */
  }

  hostCache.set(channel.id, { hosts: discovered, at: Date.now() })
  return new Set([...base, ...discovered])
}

/** Primeira URI de variante de um master playlist (ou null). */
function firstVariantUri(text, baseUrl) {
  const lines = text.split('\n').map((l) => l.trim())
  for (let i = 0; i < lines.length; i++) {
    if (lines[i].startsWith('#EXT-X-STREAM-INF')) {
      for (let j = i + 1; j < lines.length; j++) {
        if (lines[j] && !lines[j].startsWith('#')) {
          try {
            return new URL(lines[j], baseUrl).toString()
          } catch {
            return null
          }
        }
      }
    }
  }
  return null
}

/** Limpa o cache de hosts (usado pelo diagnóstico e pelos testes). */
export function clearHostCache() {
  hostCache.clear()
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
    // 'youtube' → o cliente monta o iframe oficial (embed autorizado) em vez
    // de pedir o proxy HLS. O ID do vídeo é resolvido em /api/live-tv/embed.
    kind: c.kind || 'hls',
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
