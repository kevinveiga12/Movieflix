/**
 * ── TESTE DAS ROTAS DO INSTAGRAM ─────────────────────────────────────────────
 *
 * O pedido exige teste REAL, não simulação. Este arquivo sobe o servidor Express
 * de verdade (`server/index.js`) em uma porta livre e faz requisições HTTP reais
 * contra as rotas novas. Nada é mockado no caminho de `config`; nas rotas que
 * dependem do Meta, o que se verifica é a RESPOSTA HONESTA do servidor quando as
 * credenciais não existem — que é exatamente o caso deste ambiente e o caso que
 * antes produzia a mensagem enganosa "compile com -PmetaAppId".
 *
 * ── O QUE ELE PROVA ─────────────────────────────────────────────────────────
 *
 *   1. `GET /api/instagram/config` responde e NÃO vaza o App Secret;
 *   2. a forma da resposta bate com o que o app Android espera (appId,
 *      redirectUri, scopes, graphVersion, serverExchange);
 *   3. `POST /api/instagram/exchange` sem App ID responde 503 com mensagem
 *      acionável — não 200 fingindo sucesso;
 *   4. `POST /api/instagram/exchange` sem App Secret responde 503 dizendo qual
 *      variável falta;
 *   5. `POST /api/instagram/exchange` com code vazio responde 400;
 *   6. `POST /api/instagram/session` com token inexistente NÃO inventa validade;
 *   7. as rotas admin exigem autenticação (401 sem token);
 *   8. `PUT /api/admin/instagram/config` valida o formato do App ID;
 *   9. gravar um App ID de teste realmente muda o que `/api/instagram/config`
 *      devolve — provando que a configuração é de RUNTIME, não de build;
 *  10. nenhuma resposta contém campo com o segredo.
 *
 * O item 9 é o coração da correção: ele demonstra que trocar o App ID no servidor
 * altera o que o app recebe, sem recompilar nada.
 *
 * Uso: node scripts/test-instagram-oauth.mjs
 */
import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { spawn } from 'node:child_process'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const ROOT = path.join(__dirname, '..')
const CONFIG_FILE = path.join(ROOT, 'storage/apps/instagram-config.json')

let pass = 0
let fail = 0
function check(name, fn) {
  try {
    fn()
    console.log(`  OK    ${name}`)
    pass++
  } catch (e) {
    console.log(`  FALHA ${name} — ${e.message}`)
    fail++
  }
}
async function checkAsync(name, fn) {
  try {
    await fn()
    console.log(`  OK    ${name}`)
    pass++
  } catch (e) {
    console.log(`  FALHA ${name} — ${e.message}`)
    fail++
  }
}

/** Guarda o arquivo de configuração original para restaurar ao final. */
const hadConfig = fs.existsSync(CONFIG_FILE)
const originalConfig = hadConfig ? fs.readFileSync(CONFIG_FILE, 'utf8') : null

function restoreConfig() {
  try {
    if (hadConfig && originalConfig !== null) {
      fs.writeFileSync(CONFIG_FILE, originalConfig)
    } else if (!hadConfig && fs.existsSync(CONFIG_FILE)) {
      fs.unlinkSync(CONFIG_FILE)
    }
  } catch {
    /* nada a fazer */
  }
}

/**
 * Remove comentários de bloco e de linha, para checar CÓDIGO e não prosa.
 *
 * Sem isto, um comentário que EXPLICA por que o segredo não sai seria lido como
 * se o segredo estivesse saindo — o teste acusaria a própria documentação.
 */
function stripComments(src) {
  return src.replace(/\/\*[\s\S]*?\*\//g, '').replace(/^\s*\/\/.*$/gm, '')
}

console.log('\n=== Rotas do Instagram (OAuth + configuração) ===\n')

// ── Inspeção estática antes de subir o servidor ─────────────────────────────
const libSrc = fs.readFileSync(path.join(ROOT, 'server/lib/instagram.js'), 'utf8')
const routeSrc = fs.readFileSync(path.join(ROOT, 'server/routes/instagram.js'), 'utf8')
const indexSrc = fs.readFileSync(path.join(ROOT, 'server/index.js'), 'utf8')
const gradleSrc = fs.readFileSync(
  path.join(ROOT, 'instagram-publisher/android/app/build.gradle.kts'),
  'utf8',
)
const authSrc = fs.readFileSync(
  path.join(ROOT, 'instagram-publisher/android/app/src/main/java/run/velixir/igpublisher/auth/InstagramAuth.kt'),
  'utf8',
)

check('o App Secret é lido SOMENTE de variável de ambiente', () => {
  // O arquivo de config não pode conter appSecret — nem como chave de leitura.
  const cfgFn = libSrc.split('export function instagramConfig()')[1]?.split('export function publicConfig()')[0] ?? ''
  assert.match(cfgFn, /process\.env\.META_APP_SECRET/, 'deve ler META_APP_SECRET do ambiente')
  assert.ok(
    !/file\.appSecret/.test(cfgFn),
    'o secret NÃO pode ser lido do arquivo de configuração',
  )
})

check('publicConfig() não devolve o App Secret', () => {
  /*
    Checagem sobre o CÓDIGO, sem comentários: o bloco tem um comentário que cita
    `appSecret` de propósito (explicando por que ele não sai), e procurar a
    palavra crua acusaria a própria documentação.
  */
  const pubFn = stripComments(
    libSrc.split('export function publicConfig()')[1]?.split('export function saveAppId(')[0] ?? '',
  )
  assert.ok(!/appSecret/i.test(pubFn), 'publicConfig não pode referenciar appSecret')
  assert.match(pubFn, /appId/, 'publicConfig deve devolver o appId')
})

check('saveAppId grava apenas appId e redirectUri', () => {
  const saveFn = libSrc.split('export function saveAppId(')[1]?.split('export class IgError')[0] ?? ''
  assert.ok(!/appSecret/.test(saveFn), 'saveAppId não pode gravar o secret')
})

check('as rotas admin estão atrás de requireAdmin', () => {
  const adminRoutes = routeSrc.match(/instagramAdminRouter\.(get|put|post)\('[^']+',\s*requireAdmin/g) ?? []
  assert.ok(adminRoutes.length >= 3, `esperava 3 rotas admin protegidas, achei ${adminRoutes.length}`)
})

check('as rotas públicas NÃO montam requireAdmin', () => {
  /*
    Checagem rota por rota, sem olhar o `import` (que obviamente cita o nome do
    middleware). O que importa é que NENHUMA rota do `router` público passe o
    gate — o app Android chama essas rotas antes de ter conta no MovieFlix.
  */
  const withGate = routeSrc.match(/router\.(get|post|put)\(\s*'[^']+',\s*requireAdmin/g) ?? []
  assert.equal(
    withGate.length,
    0,
    `nenhuma rota pública pode ter requireAdmin (achei ${withGate.length}: ${withGate.join(', ')})`,
  )
  const publicRouteCount = (routeSrc.match(/router\.(get|post|put)\(\s*'\/config'|router\.(get|post|put)\(\s*'\/exchange'|router\.(get|post|put)\(\s*'\/session'|router\.(get|post|put)\(\s*'\/refresh'/g) ?? []).length
  assert.ok(publicRouteCount >= 4, `esperava 4 rotas públicas, achei ${publicRouteCount}`)
})

check('as rotas estão montadas em server/index.js', () => {
  assert.match(indexSrc, /app\.use\('\/api\/instagram',\s*instagramRouter\)/)
  assert.match(indexSrc, /app\.use\('\/api\/admin\/instagram',\s*instagramAdminRouter\)/)
  // O admin precisa vir ANTES de /api/admin para não passar duas vezes pelo gate.
  const idxAdminApps = indexSrc.indexOf("app.use('/api/admin/instagram'")
  const idxAdmin = indexSrc.indexOf("app.use('/api/admin', adminRouter)")
  assert.ok(idxAdminApps > 0 && idxAdminApps < idxAdmin, 'instagramAdminRouter deve vir antes de /api/admin')
})

check('o APK não contém mais App Secret embutido', () => {
  assert.ok(
    !/buildConfigField\("String", "META_APP_SECRET"/.test(gradleSrc),
    'META_APP_SECRET não pode mais ser um campo de build',
  )
  assert.match(gradleSrc, /buildConfigField\("String", "SERVER_URL"/, 'SERVER_URL deve existir')
})

check('o app busca a configuração no servidor (não no binário)', () => {
  assert.match(authSrc, /\/api\/instagram\/config/, 'deve chamar /api/instagram/config')
  assert.match(authSrc, /\/api\/instagram\/exchange/, 'deve chamar /api/instagram/exchange')
  assert.ok(
    !/BuildConfig\.META_APP_ID/.test(authSrc),
    'o app não pode mais usar o App ID compilado',
  )
})

check('o app usa state aleatório (CSRF), não um literal', () => {
  assert.match(authSrc, /SecureRandom/, 'deve gerar state com SecureRandom')
  assert.ok(
    !/appendQueryParameter\("state",\s*"igpublisher"\)/.test(authSrc),
    'o state não pode ser o literal fixo antigo',
  )
})

// ── Servidor real ───────────────────────────────────────────────────────────
/*
  Sobe `server/index.js` numa porta livre. O processo herda o ambiente sem
  META_APP_ID/META_APP_SECRET de propósito: queremos verificar o comportamento
  quando o administrador ainda não configurou nada — que é o estado atual e era
  exatamente o que gerava a mensagem enganosa no app.
*/
const PORT = 3900 + Math.floor(Math.random() * 90)
const child = spawn('node', ['server/index.js'], {
  cwd: ROOT,
  env: {
    ...process.env,
    PORT: String(PORT),
    NODE_ENV: 'production',
    META_APP_ID: '',
    META_APP_SECRET: '',
    // Sem Supabase real: requireAdmin responderá 503, que também é negativa.
    SUPABASE_URL: '',
    SUPABASE_SERVICE_ROLE_KEY: '',
    SUPABASE_ANON_KEY: '',
  },
  stdio: ['ignore', 'pipe', 'pipe'],
})

let serverLog = ''
child.stdout.on('data', (d) => (serverLog += d.toString()))
child.stderr.on('data', (d) => (serverLog += d.toString()))

const base = `http://127.0.0.1:${PORT}`

/*
  ── SEGUNDA INSTÂNCIA: com App Secret ──────────────────────────────────────

  O fluxo por callback assina o `state` com HMAC usando o App Secret. Sem um
  secret o servidor responde 503 em `/authorize` — que é o comportamento
  CORRETO e está coberto acima ("com App ID mas SEM secret → 503").

  Para exercitar o caminho feliz do redirecionamento precisamos de um servidor
  que TENHA um secret. Ele é um valor de teste, inventado aqui, usado só para
  assinar e verificar o `state` localmente: não é credencial do Meta e não vai a
  lugar nenhum. A troca real do `code` continua não sendo testada (exige o
  secret verdadeiro e um código emitido pelo Meta).
*/
const PORT2 = PORT + 100
const TEST_SECRET = 'segredo-de-teste-apenas-para-hmac-local'
const child2 = spawn('node', ['server/index.js'], {
  cwd: ROOT,
  env: {
    ...process.env,
    PORT: String(PORT2),
    NODE_ENV: 'production',
    META_APP_ID: '1111222233334444',
    META_APP_SECRET: TEST_SECRET,
    PUBLIC_BASE_URL: 'https://movieflix.velixir.run',
    SUPABASE_URL: '',
    SUPABASE_SERVICE_ROLE_KEY: '',
    SUPABASE_ANON_KEY: '',
  },
  stdio: ['ignore', 'pipe', 'pipe'],
})
child2.stdout.on('data', (d) => (serverLog += d.toString()))
child2.stderr.on('data', (d) => (serverLog += d.toString()))

const base2 = `http://127.0.0.1:${PORT2}`

/** Espera o servidor responder /api/health (ou desiste em 25 s). */
async function waitForServer() {
  const deadline = Date.now() + 25_000
  while (Date.now() < deadline) {
    try {
      const r = await fetch(`${base}/api/health`, { signal: AbortSignal.timeout(2000) })
      if (r.status < 500) return true
    } catch {
      /* ainda subindo */
    }
    await new Promise((res) => setTimeout(res, 400))
  }
  return false
}

async function req(pathname, { method = 'GET', token, body, redirect, baseUrl } = {}) {
  const headers = {}
  if (token) headers.Authorization = `Bearer ${token}`
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const res = await fetch((baseUrl ?? base) + pathname, {
    method,
    headers,
    body: body !== undefined ? JSON.stringify(body) : undefined,
    /*
      `redirect: 'manual'` é necessário para inspecionar o 302 de /authorize.
      Sem isso o fetch segue o redirecionamento até o facebook.com e o teste
      acabaria dependendo da rede externa.
    */
    redirect: redirect ?? 'follow',
  })
  const text = await res.text()
  let json = null
  try {
    json = JSON.parse(text)
  } catch {
    /* resposta não-JSON */
  }
  return { status: res.status, json, text, headers: res.headers }
}

const up = await waitForServer()

/** Espera a segunda instância (com secret) responder. */
async function waitForServer2() {
  const deadline = Date.now() + 25_000
  while (Date.now() < deadline) {
    try {
      const r = await fetch(`${base2}/api/health`, { signal: AbortSignal.timeout(2000) })
      if (r.status < 500) return true
    } catch {
      /* ainda subindo */
    }
    await new Promise((res) => setTimeout(res, 400))
  }
  return false
}

const up2 = await waitForServer2()
if (!up2) {
  console.log('  FALHA a segunda instância (com secret) não subiu em 25 s')
  console.log(serverLog.slice(-1500))
  child.kill('SIGKILL')
  child2.kill('SIGKILL')
  process.exit(1)
}

if (!up) {
  console.log('  FALHA o servidor não subiu em 25 s')
  console.log('        ---- log ----')
  console.log(serverLog.slice(-1500))
  child.kill('SIGKILL')
  process.exit(1)
}

// ── Getter público da configuração ──────────────────────────────────────────
await checkAsync('GET /api/instagram/config responde 200', async () => {
  const r = await req('/api/instagram/config')
  assert.equal(r.status, 200, `obtido ${r.status}`)
  assert.ok(r.json, 'deve ser JSON')
})

await checkAsync('config tem a forma que o app espera', async () => {
  const r = await req('/api/instagram/config')
  const j = r.json
  assert.equal(typeof j.configured, 'boolean', 'configured deve ser boolean')
  assert.ok('appId' in j, 'deve ter appId')
  assert.equal(typeof j.redirectUri, 'string', 'redirectUri deve ser string')
  assert.ok(Array.isArray(j.scopes), 'scopes deve ser array')
  assert.equal(typeof j.graphVersion, 'string', 'graphVersion deve ser string')
  assert.equal(j.serverExchange, true, 'serverExchange deve ser true')
  /*
    O redirect URI precisa ser o callback HTTPS. O esquema customizado foi
    abandonado porque a Meta o recusa com erro 191 no diálogo web — ver o bloco
    "REDIRECT URI" em server/lib/instagram.js.
  */
  assert.match(j.redirectUri, /^https:\/\//, 'redirectUri deve ser https')
  assert.match(j.redirectUri, /\/api\/instagram\/callback$/, 'deve terminar no callback')
  assert.equal(j.flow, 'server_callback', 'o app precisa saber que o fluxo é por callback')
})

await checkAsync('config NÃO vaza o App Secret', async () => {
  const r = await req('/api/instagram/config')
  const lower = r.text.toLowerCase()
  assert.ok(!lower.includes('secret'), 'a resposta não pode mencionar secret')
  assert.ok(!('appSecret' in r.json), 'não pode existir campo appSecret')
})

await checkAsync('sem App ID configurado, configured === false', async () => {
  // Garante estado limpo: se o arquivo existe de um teste anterior, o env vazio
  // ainda ganha (a precedência é env > arquivo, e o env está explicitamente '').
  const r = await req('/api/instagram/config')
  assert.equal(r.json.configured, false, 'sem App ID o app precisa saber que falta')
  assert.equal(r.json.appId, null, 'appId deve ser null, não string vazia')
})

// ── Rotas de OAuth: honestidade sem credenciais ─────────────────────────────
await checkAsync('exchange sem App ID → 503 com mensagem acionável', async () => {
  const r = await req('/api/instagram/exchange', {
    method: 'POST',
    body: { code: 'AQDtestecodedelongoenough123456' },
  })
  assert.equal(r.status, 503, `esperado 503, obtido ${r.status}`)
  assert.match(
    r.json.error,
    /App ID/i,
    'a mensagem precisa dizer que falta o App ID',
  )
  assert.ok(
    !/recompil|-PmetaAppId/i.test(r.json.error),
    'a mensagem NÃO pode mandar recompilar — o problema é de servidor',
  )
})

await checkAsync('exchange com code vazio → 400', async () => {
  const r = await req('/api/instagram/exchange', { method: 'POST', body: { code: '' } })
  assert.equal(r.status, 400, `esperado 400, obtido ${r.status}`)
})

await checkAsync('exchange sem body → 400', async () => {
  const r = await req('/api/instagram/exchange', { method: 'POST', body: {} })
  assert.equal(r.status, 400)
})

await checkAsync('session sem token → 400', async () => {
  const r = await req('/api/instagram/session', { method: 'POST', body: {} })
  assert.equal(r.status, 400, `esperado 400, obtido ${r.status}`)
})

await checkAsync('session com token inventado NÃO devolve valid:true', async () => {
  const r = await req('/api/instagram/session', {
    method: 'POST',
    body: { accessToken: 'token-completamente-inventado-123' },
  })
  /*
    O servidor vai falar com a Graph API. O resultado esperado é uma negativa:
    ou 401 (token inválido) ou 502 (sem rede até o Meta). O que NÃO pode
    acontecer é `valid: true` — isso significaria fingir uma sessão.
  */
  assert.notEqual(r.json?.valid, true, 'não pode declarar válida uma sessão inventada')
  assert.ok([400, 401, 502, 503].includes(r.status), `status inesperado ${r.status}`)
})

// ── Rotas administrativas: exigem autenticação ──────────────────────────────
await checkAsync('GET /api/admin/instagram/config sem token → 401', async () => {
  const r = await req('/api/admin/instagram/config')
  assert.equal(r.status, 401, `esperado 401, obtido ${r.status}`)
})

await checkAsync('PUT /api/admin/instagram/config sem token → 401', async () => {
  const r = await req('/api/admin/instagram/config', {
    method: 'PUT',
    body: { appId: '1234567890123456' },
  })
  assert.equal(r.status, 401)
})

await checkAsync('POST /api/admin/instagram/generate-state sem token → 401', async () => {
  const r = await req('/api/admin/instagram/generate-state', { method: 'POST' })
  assert.equal(r.status, 401)
})

// ── Configuração em RUNTIME: o coração da correção ──────────────────────────
/*
  Aqui provamos o ponto central: gravar o App ID em disco (o que o painel faz)
  MUDA o que `/api/instagram/config` devolve. Se isso funcionar, o app já
  instalado passa a funcionar sem recompilar — era exatamente o que faltava.
*/
await checkAsync('gravar App ID muda o que o app recebe (config é de runtime)', async () => {
  fs.mkdirSync(path.dirname(CONFIG_FILE), { recursive: true })
  fs.writeFileSync(
    CONFIG_FILE,
    JSON.stringify({ appId: '9876543210987654' }, null, 2),
  )
  const r = await req('/api/instagram/config')
  assert.equal(r.json.configured, true, 'depois de gravar, configured deve ser true')
  assert.equal(r.json.appId, '9876543210987654', 'o App ID deve ser o gravado')
})

await checkAsync('com App ID mas SEM secret → 503 dizendo qual variável falta', async () => {
  const r = await req('/api/instagram/exchange', {
    method: 'POST',
    body: { code: 'AQDtestecodedelongoenough123456' },
  })
  assert.equal(r.status, 503, `esperado 503, obtido ${r.status}`)
  assert.match(r.json.error, /META_APP_SECRET/, 'precisa nomear a variável que falta')
})

await checkAsync('trocar o App ID no servidor troca o valor entregue', async () => {
  fs.writeFileSync(
    CONFIG_FILE,
    JSON.stringify({ appId: '1111222233334444' }, null, 2),
  )
  const r = await req('/api/instagram/config')
  assert.equal(r.json.appId, '1111222233334444')
})

await checkAsync('o secret NUNCA aparece em nenhuma resposta pública', async () => {
  const r = await req('/api/instagram/config')
  assert.ok(!r.text.includes('client_secret'), 'não pode vazar client_secret')
  assert.ok(!r.text.toLowerCase().includes('appsecret'), 'não pode vazar appSecret')
})

// ── Validação do formato do App ID (lógica pura, sem auth) ──────────────────
check('validação de App ID rejeita formatos inválidos', () => {
  /*
    A validação real exige admin, então exercitamos a REGRA que o servidor usa.
    Manter a regex em um lugar só evita que o teste e o servidor divirjam.
  */
  const valid = (s) => /^\d{10,20}$/.test(String(s ?? '').trim())
  assert.equal(valid('1234567890123456'), true, '16 dígitos é válido')
  assert.equal(valid('1234567890'), true, '10 dígitos é válido')
  assert.equal(valid('12345'), false, '5 dígitos é inválido')
  assert.equal(valid('abc1234567890'), false, 'letras são inválidas')
  assert.equal(valid('1234 5678 9012'), false, 'espaços são inválidos')
  assert.equal(valid('123456789012345678901'), false, '21 dígitos é inválido')
})

check('a regex do servidor é a mesma do teste', () => {
  assert.match(routeSrc, /\^\\d\{10,20\}\$/, 'servidor deve usar a mesma faixa de 10–20 dígitos')
})

// ── Fluxo por callback HTTPS ────────────────────────────────────────────────
/*
  Estes testes cobrem o caminho que substituiu o deep link com `code`. O que se
  prova aqui é o que dá para provar SEM credenciais reais do Meta:

    • `/authorize` redireciona para o diálogo do Meta com o callback HTTPS;
    • o `state` que sai é assinado (não é o valor cru do app);
    • o callback recusa cancelamento, código ausente e state forjado;
    • o claim recusa ticket inexistente.

  O que NÃO se prova aqui: a troca real do `code` (exige App Secret válido e um
  código emitido pelo Meta) e a publicação de um Reel. Isso está declarado como
  não verificado no relatório.
*/

await checkAsync('GET /authorize sem state → 400', async () => {
  const r = await req('/api/instagram/authorize')
  assert.equal(r.status, 400, `esperado 400, obtido ${r.status}`)
})

await checkAsync('GET /authorize com state curto → 400', async () => {
  const r = await req('/api/instagram/authorize?state=abc')
  assert.equal(r.status, 400)
})

await checkAsync('GET /authorize redireciona para o diálogo do Meta', async () => {
  const appState = 'appstate-de-teste-1234567890abcdef'
  const r = await req(`/api/instagram/authorize?state=${encodeURIComponent(appState)}`, {
    redirect: 'manual',
    baseUrl: base2,
  })
  assert.equal(r.status, 302, `esperado 302, obtido ${r.status}`)
  const location = r.headers.get('location') ?? ''
  assert.match(location, /facebook\.com\/v[\d.]+\/dialog\/oauth/, 'deve ir ao diálogo do Meta')
  assert.match(location, /response_type=code/, 'deve pedir code')
  assert.match(location, /instagram_content_publish/, 'deve pedir a permissão de publicação')

  const url = new URL(location)
  const redirectUri = url.searchParams.get('redirect_uri') ?? ''
  assert.match(redirectUri, /^https:\/\//, 'redirect_uri deve ser https')
  assert.match(redirectUri, /\/api\/instagram\/callback$/, 'redirect_uri deve ser o callback')

  /*
    O `state` enviado ao Meta NÃO pode ser o valor cru do app: precisa carregar a
    assinatura HMAC. Sem isso, qualquer site poderia forjar um callback.
  */
  const state = url.searchParams.get('state') ?? ''
  assert.notEqual(state, appState, 'o state deve ser assinado, não o valor cru')
  assert.match(state, /\./, 'o state assinado tem payload.mac')
})

await checkAsync('callback com cancelamento do usuário → 400 e não conecta', async () => {
  const r = await req('/api/instagram/callback?error=access_denied&error_description=User+denied')
  assert.equal(r.status, 400, `esperado 400, obtido ${r.status}`)
  assert.match(r.text, /cancelada/i, 'deve dizer que a autorização foi cancelada')
})

await checkAsync('callback sem code → 400', async () => {
  const r = await req('/api/instagram/callback?state=abc.def')
  assert.equal(r.status, 400)
})

await checkAsync('callback com state forjado (CSRF) → 400', async () => {
  /*
    Um atacante que monte `?code=...&state=qualquercoisa` não pode ser aceito.
    O state precisa ter assinatura válida feita com o App Secret.
  */
  const r = await req('/api/instagram/callback?code=AQDfakecode1234567890&state=forjado.semassinatura')
  assert.equal(r.status, 400, `esperado 400, obtido ${r.status}`)
  assert.match(r.text, /não corresponde|inválid/i, 'deve recusar o state')
})

await checkAsync('claim com ticket inexistente → 400', async () => {
  const r = await req('/api/instagram/claim', {
    method: 'POST',
    body: { ticket: 'ticket-que-nao-existe', state: 'x' },
  })
  assert.equal(r.status, 400, `esperado 400, obtido ${r.status}`)
  assert.match(r.json.error, /expirou|usado/i, 'deve explicar que o ticket não vale')
})

await checkAsync('claim sem ticket → 400', async () => {
  const r = await req('/api/instagram/claim', { method: 'POST', body: {} })
  assert.equal(r.status, 400)
})

check('o callback devolve o deep link do app que iniciou o login', () => {
  /*
    O Social Bot PRO escuta `run.velixir.socialbotpro://oauth`; o Publicador de
    Reels escuta `run.velixir.igpublisher://oauth`. O callback precisa escolher
    pelo `client` assinado no state — antes devolvia sempre o do Publicador.
  */
  assert.match(libSrc, /CLIENT_DEEP_LINKS/, 'deve existir a allowlist de deep links')
  assert.match(libSrc, /socialbotpro:\/\/oauth/, 'deve mapear o deep link do Social Bot PRO')
  assert.match(libSrc, /igpublisher:\/\/oauth/, 'deve manter o deep link do Publicador')
  assert.match(routeSrc, /deepLinkFor\(client\)/, 'callbackPage deve usar deepLinkFor(client)')
  assert.match(routeSrc, /req\.query\.client/, '/authorize deve aceitar o parâmetro client')
})

check('o app Social Bot PRO envia client=socialbotpro no authorize', () => {
  const vm = fs.readFileSync(
    path.join(ROOT, 'socialbot-pro/android/app/src/main/java/run/velixir/socialbotpro/AppViewModel.kt'),
    'utf8',
  )
  assert.match(vm, /client=socialbotpro/, 'a URL de authorize deve levar client=socialbotpro')
  assert.match(vm, /SecureRandom|newOAuthState/, 'o state deve ser aleatório')
})

check('o callback usa GET (é o método que a Meta chama)', () => {
  assert.match(routeSrc, /router\.get\(\s*'\/callback'/, 'callback precisa ser GET')
})

check('o callback troca o code com o MESMO redirect_uri do authorize', () => {
  /*
    Se o redirect_uri do `authorize` divergir do usado na troca, o Meta recusa
    com "redirect_uri mismatch". Ambos vêm de `instagramConfig()`, e o teste
    garante que nenhum dos dois tem valor literal próprio.
  */
  assert.match(libSrc, /export async function exchangeCode/, 'exchangeCode deve existir')
  const exchangeBody = libSrc.slice(libSrc.indexOf('export async function exchangeCode'))
  assert.match(
    exchangeBody.slice(0, 1200),
    /redirect_uri:\s*redirectUri/,
    'a troca deve usar o redirectUri da configuração',
  )
})

check('nenhum token é escrito na página de retorno do callback', () => {
  const pageStart = routeSrc.indexOf('function callbackPage')
  const pageEnd = routeSrc.indexOf('const oauthLimiter')
  const page = routeSrc.slice(pageStart, pageEnd)
  assert.ok(page.length > 0, 'callbackPage deve existir')
  assert.ok(!/accessToken/.test(page), 'a página não pode conter accessToken')
  assert.match(page, /ticket=/, 'a página deve passar o ticket no deep link')
})

// ── Encerramento ────────────────────────────────────────────────────────────
restoreConfig()
for (const proc of [child, child2]) {
  try {
    proc.kill('SIGTERM')
  } catch {
    /* já morreu */
  }
}
await new Promise((res) => setTimeout(res, 500))
for (const proc of [child, child2]) {
  try {
    proc.kill('SIGKILL')
  } catch {
    /* já morreu */
  }
}

console.log(`\n${pass} passou, ${fail} falhou\n`)
process.exit(fail > 0 ? 1 : 0)