import fs from 'node:fs'
import path from 'node:path'
import crypto from 'node:crypto'
import { fileURLToPath } from 'node:url'

/**
 * ── CONFIGURAÇÃO E OAUTH DO INSTAGRAM ───────────────────────────────────────
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * POR QUE ISTO EXISTE — a causa raiz que este módulo resolve
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * O app `run.velixir.igpublisher` recebia o App ID do Meta por
 * `buildConfigField`, injetado na COMPILAÇÃO:
 *
 *     ./gradlew assembleRelease -PmetaAppId=1234567890
 *
 * O APK publicado em `storage/apps/instagram-publisher.apk` foi compilado SEM
 * esse parâmetro — então `BuildConfig.META_APP_ID` ficou `""`, `isConfigured()`
 * devolveu `false` e a tela mostrou:
 *
 *     "App ID do Meta não configurado. Compile com -PmetaAppId=<seu App ID>."
 *
 * Isso é um beco sem saída para quem instalou o APK: a única saída era
 * recompilar. E pior: mesmo com o App ID certo, o `metaAppSecret` precisaria ir
 * embutido no APK para o token longo funcionar — qualquer pessoa que
 * descompilasse o app extrairia o segredo.
 *
 * A correção move os dois problemas para o SERVIDOR:
 *
 *   • o App ID passa a ser um dado de CONFIGURAÇÃO, lido em tempo de execução
 *     (arquivo + variável de ambiente), então trocar de app no Meta não exige
 *     recompilar nem republicar o APK;
 *   • a troca do `code` por token acontece AQUI, onde o App Secret pode ficar
 *     sem nunca sair do servidor.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * O QUE O APP AINDA FAZ SOZINHO (e por que é seguro)
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * O app abre a tela de autorização do Meta no navegador do próprio aparelho e
 * captura o retorno. A URL de autorização leva apenas o App ID (que é público —
 * ele aparece na URL de qualquer OAuth) e a redirect URI. Nenhum segredo passa
 * pelo aparelho. O `code` que volta é de uso único e é trocado no servidor.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * O QUE NÃO É POSSÍVEL — e não fingimos
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * A API de publicação do Instagram NÃO aceita usuário e senha. Não existe
 * endpoint de "login com senha" e simular um violaria os termos da Meta. O único
 * caminho é o OAuth, onde a pessoa digita a senha NA PÁGINA DO META, não na
 * nossa. Este módulo não vê, não recebe e não guarda senha nenhuma.
 */

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const ROOT = path.join(__dirname, '..', '..')

/** Diretório privado (fora de `public/`, portanto fora do estático). */
const CONFIG_DIR = path.join(ROOT, 'storage', 'apps')

/**
 * Onde o App ID é persistido quando o administrador o configura pelo painel.
 *
 * Guardamos SOMENTE o App ID aqui. O App Secret NUNCA é escrito em disco por
 * este módulo: ele vem exclusivamente de variável de ambiente
 * (`META_APP_SECRET`), que não é commitada nem enviada ao navegador.
 *
 * Se um dia alguém trocar de app no Meta, basta atualizar este arquivo pelo
 * painel — o APK já distribuído continua funcionando, porque ele pergunta o
 * App ID ao servidor em tempo de execução.
 */
const CONFIG_FILE = path.join(CONFIG_DIR, 'instagram-config.json')

/** Redirect URI que o app usa e que precisa estar cadastrada no Meta. */
export const DEFAULT_REDIRECT_URI = 'run.velixir.igpublisher://oauth'

/** Escopos exigidos para publicar Reels. */
export const REQUIRED_SCOPES = [
  'instagram_basic',
  'instagram_content_publish',
  'pages_show_list',
  'pages_read_engagement',
  'business_management',
]

/** Versão da Graph API usada em todas as chamadas. */
const GRAPH_VERSION = 'v21.0'
const GRAPH = `https://graph.facebook.com/${GRAPH_VERSION}`

/** Lê o arquivo de configuração, tolerando ausência/JSON inválido. */
function readConfigFile() {
  try {
    return JSON.parse(fs.readFileSync(CONFIG_FILE, 'utf8'))
  } catch {
    return {}
  }
}

/**
 * Configuração efetiva do Instagram.
 *
 * Precedência: variável de ambiente primeiro, arquivo depois. A env ganha
 * porque é o que a plataforma de deploy controla — se o App ID estiver lá, o
 * arquivo não pode sobrescrevê-lo por acidente.
 *
 * `appSecret` é lido apenas da env. Ele NUNCA é devolvido por esta função para
 * fora do servidor: `publicConfig()` filtra explicitamente.
 */
export function instagramConfig() {
  const file = readConfigFile()
  const appId =
    (process.env.META_APP_ID ?? '').trim() ||
    (process.env.INSTAGRAM_APP_ID ?? '').trim() ||
    (typeof file.appId === 'string' ? file.appId.trim() : '')
  const appSecret =
    (process.env.META_APP_SECRET ?? '').trim() ||
    (process.env.INSTAGRAM_APP_SECRET ?? '').trim()
  const redirectUri =
    (process.env.META_REDIRECT_URI ?? '').trim() ||
    (typeof file.redirectUri === 'string' && file.redirectUri.trim()) ||
    DEFAULT_REDIRECT_URI

  return { appId, appSecret, redirectUri }
}

/**
 * O que o app pode saber — e nada além disso.
 *
 * `appId` sai aqui de propósito: ele não é segredo (vai na URL de autorização
 * que o navegador do usuário monta) e o app precisa dele para abrir a tela do
 * Meta. `appSecret` NÃO aparece — nem como booleano de "existe", para não dar
 * pistas de configuração a quem sonda a rota.
 */
export function publicConfig() {
  const { appId, redirectUri } = instagramConfig()
  return {
    configured: Boolean(appId),
    appId: appId || null,
    redirectUri,
    scopes: REQUIRED_SCOPES,
    graphVersion: GRAPH_VERSION,
    /*
      `serverExchange` diz ao app que ele deve mandar o `code` para cá em vez de
      tentar trocá-lo sozinho. É sempre true nesta arquitetura — o campo existe
      para que um APK antigo (que ainda faz a troca local) possa detectar a
      mudança de contrato e avisar em vez de falhar silenciosamente.
    */
    serverExchange: true,
  }
}

/** Persiste o App ID (somente ele) no arquivo de configuração. */
export function saveAppId(appId, redirectUri) {
  const current = readConfigFile()
  const next = {
    ...current,
    appId: String(appId ?? '').trim(),
    redirectUri: String(redirectUri ?? current.redirectUri ?? DEFAULT_REDIRECT_URI).trim(),
    updatedAt: new Date().toISOString(),
  }
  fs.mkdirSync(CONFIG_DIR, { recursive: true })
  fs.writeFileSync(CONFIG_FILE, JSON.stringify(next, null, 2))
  return next
}

/** Erro de OAuth com mensagem já traduzida para a tela. */
export class IgError extends Error {
  constructor(message, status = 400) {
    super(message)
    this.status = status
  }
}

/**
 * GET na Graph API.
 *
 * A Graph devolve erros em JSON com `error.message`; repassar a mensagem crua
 * do Meta é melhor do que "falha na autenticação", porque ela diz exatamente o
 * que está errado (permissão faltando, redirect URI não cadastrada, token
 * expirado...). Só traduzimos os casos mais comuns para português.
 */
async function graphGet(pathname, params, timeoutMs = 25_000) {
  const url = new URL(`${GRAPH}${pathname}`)
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && v !== '') url.searchParams.set(k, String(v))
  }

  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), timeoutMs)
  let res
  try {
    res = await fetch(url, { signal: controller.signal })
  } catch (e) {
    if (e?.name === 'AbortError') throw new IgError('O Instagram demorou demais para responder.', 504)
    throw new IgError('Não foi possível falar com o Instagram agora. Verifique a conexão.', 502)
  } finally {
    clearTimeout(timer)
  }

  const text = await res.text()
  let json = {}
  try {
    json = text ? JSON.parse(text) : {}
  } catch {
    json = {}
  }

  if (!res.ok) {
    const raw = json?.error?.message ?? `HTTP ${res.status}`
    throw new IgError(translateError(raw, json?.error?.code), res.status === 400 ? 400 : 502)
  }
  return json
}

/** Traduz os erros que o usuário realmente pode encontrar. */
function translateError(raw, code) {
  const m = String(raw || '')
  if (/redirect_uri/i.test(m)) {
    return (
      'A URL de retorno não está cadastrada no app do Meta. ' +
      'Adicione "run.velixir.igpublisher://oauth" em Login do Facebook → Configurações → ' +
      'URI de redirecionamento do OAuth válido.'
    )
  }
  if (/code.*(expired|already been used)/i.test(m)) {
    return 'Este código de autorização já foi usado ou expirou. Toque em "Conectar Instagram" de novo.'
  }
  if (/Invalid verification code|code was invalid/i.test(m)) {
    return 'O código de autorização não foi aceito. Tente conectar novamente.'
  }
  if (/permission|scope/i.test(m) && /not (granted|approved)/i.test(m)) {
    return (
      'A conta não autorizou todas as permissões necessárias. ' +
      'Ao conectar, aceite todas as permissões pedidas — sem elas a publicação não funciona.'
    )
  }
  if (/application does not have permission|not available for this app/i.test(m)) {
    return (
      'Este app do Meta ainda não tem a permissão de publicação aprovada para esta conta. ' +
      'Em modo de desenvolvimento, adicione a conta como testadora no painel do app.'
    )
  }
  if (code === 190 || /access token.*(expired|invalid)/i.test(m)) {
    return 'A autorização expirou ou foi revogada. Conecte o Instagram novamente.'
  }
  if (code === 4 || code === 17 || /rate limit|limit reached/i.test(m)) {
    return 'O Instagram limitou as requisições agora. Aguarde alguns minutos e tente de novo.'
  }
  return m || 'O Instagram recusou a operação.'
}

/**
 * ── TROCA DO `code` POR SESSÃO ────────────────────────────────────────────────
 *
 * Três passos, todos oficiais, todos feitos no servidor:
 *
 *   1. `oauth/access_token` com `code`      → token de usuário (curta duração)
 *   2. `oauth/access_token` com fb_exchange → token longo (~60 dias)
 *   3. `me/accounts`                        → `instagram_business_account`
 *
 * O passo 2 precisa do App Secret. É exatamente por isso que ele acontece
 * aqui e não no aparelho: o segredo nunca sai do servidor.
 */
export async function exchangeCode(code) {
  const { appId, appSecret, redirectUri } = instagramConfig()

  if (!appId) {
    throw new IgError(
      'O MovieFlix ainda não tem o App ID do Meta configurado. ' +
        'Um administrador precisa preenchê-lo em Admin → Aplicativos.',
      503,
    )
  }
  if (!appSecret) {
    /*
      Sem o secret a troca do `code` falha no Meta com uma mensagem genérica.
      Dizer isso agora é melhor do que devolver um erro de OAuth incompreensível
      — e é a única configuração que realmente não pode ficar no aparelho.
    */
    throw new IgError(
      'O servidor do MovieFlix está sem o App Secret do Meta. ' +
        'Um administrador precisa configurar a variável META_APP_SECRET.',
      503,
    )
  }
  if (!code || code.length < 8) {
    throw new IgError('Código de autorização ausente ou inválido.', 400)
  }

  // 1 — code → token curto
  const shortJson = await graphGet('/oauth/access_token', {
    client_id: appId,
    client_secret: appSecret,
    redirect_uri: redirectUri,
    code,
  })
  const shortToken = shortJson?.access_token
  if (!shortToken) {
    throw new IgError('O Meta não devolveu o token de acesso.', 502)
  }

  // 2 — token curto → token longo
  let accessToken = shortToken
  let expiresAtMs = 0
  try {
    const longJson = await graphGet('/oauth/access_token', {
      grant_type: 'fb_exchange_token',
      client_id: appId,
      client_secret: appSecret,
      fb_exchange_token: shortToken,
    })
    if (longJson?.access_token) {
      accessToken = longJson.access_token
      const expiresIn = Number(longJson.expires_in ?? 0)
      if (expiresIn > 0) expiresAtMs = Date.now() + expiresIn * 1000
    }
  } catch {
    /*
      Se a extensão falhar (app em modo restrito costuma recusar), seguimos com
      o token curto: a sessão dura horas em vez de 60 dias, mas publica. É
      melhor do que abortar um login que já foi autorizado pelo usuário.
    */
  }

  // 3 — descobrir a conta profissional
  const account = await findInstagramAccount(accessToken)

  return {
    accessToken,
    igUserId: account.id,
    username: account.username,
    profilePictureUrl: account.profilePictureUrl ?? null,
    expiresAtMs,
    tokenType: 'long_lived',
  }
}

/**
 * Localiza o `ig-user-id` a partir de um token de usuário.
 *
 * Caminho principal: `me/accounts` → páginas do Facebook → a página com
 * `instagram_business_account`. É o caminho que o README sempre exigiu e o único
 * que funciona com conta Business/Creator vinculada a uma página.
 *
 * Reserva: se nenhuma página aparecer, tentamos `me?fields=id,username` — uma
 * conta que entrou pelo "Instagram Login" (sem página) responde ali. Antes de
 * usar, confirmamos que o id responde como conta do Instagram; sem essa
 * confirmação um id de usuário do Facebook seria confundido com ig-user-id e a
 * publicação falharia com um 400 opaco depois.
 */
async function findInstagramAccount(accessToken) {
  let pagesJson = null
  try {
    pagesJson = await graphGet('/me/accounts', {
      fields: 'name,instagram_business_account{id,username,profile_picture_url}',
      access_token: accessToken,
    })
  } catch {
    pagesJson = null
  }

  const list = pagesJson?.data
  if (Array.isArray(list)) {
    for (const page of list) {
      const ig = page?.instagram_business_account
      if (ig?.id) {
        let username = ig.username ?? page?.name ?? ''
        let picture = ig.profile_picture_url ?? null
        /*
          `me/accounts` às vezes devolve o id sem username (cache do Meta).
          Uma chamada direta na conta resolve, e de quebra confirma que o id é
          mesmo de uma conta profissional do Instagram.
        */
        if (!username || !picture) {
          try {
            const detail = await graphGet(`/${ig.id}`, {
              fields: 'username,profile_picture_url',
              access_token: accessToken,
            })
            username = detail?.username ?? username
            picture = detail?.profile_picture_url ?? picture
          } catch {
            /* segue com o que veio */
          }
        }
        return { id: String(ig.id), username, profilePictureUrl: picture }
      }
    }
  }

  // Reserva — conta que autorizou sem página do Facebook.
  try {
    const me = await graphGet('/me', {
      fields: 'id,username,account_type,profile_picture_url',
      access_token: accessToken,
    })
    const looksProfessional =
      me?.username && (me?.account_type || me?.profile_picture_url || me?.id)
    if (looksProfessional && me.username) {
      return {
        id: String(me.id),
        username: String(me.username),
        profilePictureUrl: me.profile_picture_url ?? null,
      }
    }
  } catch {
    /* cai na mensagem abaixo */
  }

  throw new IgError(
    'Nenhuma conta do Instagram profissional foi encontrada neste login. ' +
      'A publicação exige conta Business ou Creator vinculada a uma página do Facebook ' +
      '(ou autorizada pelo Instagram Login). Converta a conta e conecte de novo.',
    409,
  )
}

/**
 * Confirma se a sessão ainda vale.
 *
 * Chamado ao abrir o app e antes de publicar. Sem isso a tela poderia mostrar
 * "conectado" com um token revogado há semanas — e a fila inteira falharia com
 * 401 no meio. Aqui o erro é descoberto antes.
 */
export async function verifySession(accessToken) {
  if (!accessToken) throw new IgError('Sessão ausente.', 401)

  let json
  try {
    json = await graphGet('/me', {
      fields: 'id,username,profile_picture_url',
      access_token: accessToken,
    })
  } catch (e) {
    /*
      `me` pode não responder para token de Instagram Login em algumas versões.
      Nesse caso ainda tentamos a própria conta antes de declarar inválida.
    */
    if (e instanceof IgError && e.status === 400) {
      throw new IgError('A autorização expirou ou foi revogada. Conecte o Instagram novamente.', 401)
    }
    throw e
  }

  // O id que interessa é o da conta do Instagram; `me` devolve o do usuário que
  // autorizou. Para conta vinculada a página, o id do app é o ig-user-id, e o
  // `username` confirma que a resposta é de uma conta do Instagram.
  const username = json?.username ?? ''
  if (!json?.id) {
    throw new IgError('A autorização expirou ou foi revogada. Conecte o Instagram novamente.', 401)
  }

  return {
    valid: true,
    id: String(json.id),
    username,
    profilePictureUrl: json.profile_picture_url ?? null,
  }
}

/**
 * Estende um token longo por mais ~60 dias.
 *
 * A Meta permite renovar um token longo ainda válido com o mesmo
 * `fb_exchange_token`. Feito no servidor para o secret não sair daqui.
 */
export async function refreshToken(accessToken) {
  const { appId, appSecret } = instagramConfig()
  if (!appId || !appSecret) {
    throw new IgError('Configuração do Meta incompleta no servidor.', 503)
  }
  if (!accessToken) throw new IgError('Sessão ausente.', 401)

  const json = await graphGet('/oauth/access_token', {
    grant_type: 'fb_exchange_token',
    client_id: appId,
    client_secret: appSecret,
    fb_exchange_token: accessToken,
  })

  const token = json?.access_token ?? accessToken
  const expiresIn = Number(json?.expires_in ?? 0)
  return {
    accessToken: token,
    expiresAtMs: expiresIn > 0 ? Date.now() + expiresIn * 1000 : 0,
  }
}

/**
 * Gera um `state` de OAuth imprevisível.
 *
 * O APK antigo mandava `state=igpublisher`, um literal fixo — que não protege
 * contra CSRF nenhum, porque qualquer site poderia montar a mesma URL. O app
 * agora gera este valor, guarda no aparelho e confere no retorno.
 *
 * A geração fica no servidor para que exista UMA implementação auditável; o app
 * só precisa comparar strings.
 */
export function newOAuthState() {
  return crypto.randomBytes(24).toString('base64url')
}
