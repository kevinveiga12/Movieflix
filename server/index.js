import express from 'express'
import cors from 'cors'
import helmet from 'helmet'
import compression from 'compression'
import rateLimit from 'express-rate-limit'
import dotenv from 'dotenv'
import fs from 'node:fs'
import path from 'node:path'
import { getHeapStatistics } from 'node:v8'
import { fileURLToPath } from 'node:url'
import { adminRouter } from './routes/admin.js'
import { adminExtrasRouter } from './routes/admin-extras.js'
import { catalogRouter } from './routes/catalog.js'
import { tmdbRouter } from './routes/tmdb.js'
import { accessRouter } from './routes/access.js'
import { qualityRouter } from './routes/quality.js'
import { profilesRouter } from './routes/profiles.js'
import { dbCatalogRouter } from './routes/db-catalog.js'
import { plansRouter } from './routes/plans.js'
import { appsRouter, publicAppsRouter } from './routes/apps.js'
import { streamRouter } from './routes/stream.js'
import megaembedRouter from './routes/megaembed.js'
// TV AO VIVO — módulo independente, acesso privado do proprietário por padrão.
import { liveTvRouter } from './routes/live-tv.js'
import { instagramRouter, instagramAdminRouter } from './routes/instagram.js'
import { socialbotRouter, socialbotAdminRouter } from './routes/socialbot.js'
import { socialbotApiRouter, handleInstagramWebhook, verifyInstagramWebhook } from './routes/socialbot-api.js'
import {
  socialbotMetaRouter,
  socialbotMetaAdminRouter,
} from './routes/socialbot-meta.js'
import { paymentsRouter, paymentsAdminRouter } from './routes/mercadopago-pay.js'
import { validateAccessToken } from './lib/mercadopago.js'
import { reconcilePending } from './lib/subscription-activation.js'
import { mercadopagoWebhookRouter } from './routes/mercadopago-webhook.js'
import { catalogStats, orphanSeasons, hasDbCatalog } from './lib/db-catalog.js'
import { confirmAllPendingEmails } from './lib/profile.js'
import { loadFreeTrialConfig } from './lib/free-trial-config.js'

dotenv.config()

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const app = express()
// A Velixir (e a maioria dos PaaS) injeta PORT e exige escuta em 0.0.0.0.
// O padrão 8080 é o que a Velixir usa quando PORT não está definida.
const PORT = Number(process.env.PORT ?? 8080)
const HOST = process.env.HOST ?? '0.0.0.0'

app.set('trust proxy', 1)

app.use(
  helmet({
    contentSecurityPolicy: false, // o frontend usa imagens do TMDB e iframes do provedor
    crossOriginEmbedderPolicy: false,
  }),
)
/**
 * Compressão — com uma exceção importante para a memória.
 *
 * `compression()` comprime cada resposta EM MEMÓRIA. O catálogo estático
 * (`/filmes/filmes.light.json` = 15 MB, `series.light.json` = 8 MB) é servido
 * por `express.static` e, sem filtro, cada download concorrente alocava um
 * buffer de gzip de vários MB. Numa home com vários visitantes simultâneos
 * isso somava dezenas de MB de pico e ajudava a estourar os 256 MB do plano.
 *
 * Esses arquivos já são servidos com `Cache-Control` e são baixados uma única
 * vez por sessão (o frontend guarda em cache), então o ganho de gzip não paga
 * o custo de memória. Deixamos o Express servi-los crus (sem recompressão por
 * requisição). Todo o resto continua comprimido normalmente.
 */
app.use(
  compression({
    // O catálogo é servido PRÉ-COMPRIMIDO (`.json.gz`, gerado no build) pela
    // rota abaixo. Recomprimir aqui seria desperdício de CPU e de memória —
    // exatamente o que causava o pico de RSS que derrubava o pod. Todo o resto
    // continua comprimido normalmente.
    filter(req, res) {
      if (res.getHeader('Content-Encoding')) return false
      return compression.filter(req, res)
    },
  }),
)
app.use(express.json({ limit: '2mb', verify: (req, _res, buf) => { req.rawBody = buf } }))

const allowedOrigins = (process.env.CORS_ORIGINS ?? '')
  .split(',')
  .map((s) => s.trim())
  .filter(Boolean)

app.use(
  cors({
    origin(origin, cb) {
      // Sem Origin = requisição server-to-server ou same-origin.
      if (!origin) return cb(null, true)
      if (allowedOrigins.length === 0) return cb(null, true)
      if (allowedOrigins.includes(origin)) return cb(null, true)
      return cb(new Error('Origem não permitida'))
    },
    credentials: true,
  }),
)

// Limite global generoso; limites mais rígidos nas rotas sensíveis.
/*
  LIMITE GLOBAL — COM EXCEÇÃO PARA O STREAMING.

  O limite de 240 req/min por IP foi pensado para as rotas de API "de dados"
  (catálogo, perfis, pagamentos). Só que o proxy de vídeo passa por `/api`
  também, e um único espectador de TV ao vivo busca um segmento a cada ~2 s
  (≈30/min) MAIS o manifesto, as variantes e as chaves de criptografia. Com
  dois ou três aparelhos na mesma casa (mesmo IP), o contador estourava e o
  player morria com 429 no meio da transmissão — o sintoma era "o canal
  conecta e cai sozinho".

  Segmentos de vídeo não são um vetor de abuso relevante: cada requisição já
  exige ticket válido para aquele canal e só serve bytes de um host da
  allowlist. Por isso o streaming fica FORA do contador. As rotas de dados
  continuam limitadas como antes.
*/
const streamingPath = /^\/api\/(live-tv\/stream|stream|megaembed\/stream)\b/

app.use(
  '/api',
  rateLimit({
    windowMs: 60_000,
    limit: 240,
    standardHeaders: 'draft-7',
    legacyHeaders: false,
    // Não conta requisições de mídia (segmentos/manifestos HLS).
    skip: (req) => streamingPath.test(req.path) || streamingPath.test(req.originalUrl),
    message: { error: 'Muitas requisições. Tente novamente em instantes.' },
  }),
)

// Checagens de configuração expostas aqui para diagnosticar produção sem
// precisar de acesso ao painel. Mostra só SE a variável existe, nunca o valor.
app.get('/api/health', async (_req, res) => {
  const stats = hasDbCatalog ? await catalogStats() : null
  res.json({
    status: 'ok',
    service: 'movieflix',
    version: '2.0.0',
    startedAt: new Date(Date.now() - process.uptime() * 1000).toISOString(),
    uptimeSeconds: Math.round(process.uptime()),
    node: process.version,
    // Diagnóstico de memória — permite acompanhar o consumo em produção sem
    // acesso ao painel. `heapLimitMb` mostra o teto do V8 (--max-old-space-size).
    memory: (() => {
      const m = process.memoryUsage()
      const heap = getHeapStatistics()
      return {
        rssMb: Math.round(m.rss / 1048576),
        heapUsedMb: Math.round(m.heapUsed / 1048576),
        heapTotalMb: Math.round(m.heapTotal / 1048576),
        heapLimitMb: Math.round(heap.heap_size_limit / 1048576),
      }
    })(),
    config: {
      supabaseUrl: Boolean(process.env.SUPABASE_URL ?? process.env.VITE_SUPABASE_URL),
      supabaseAnon: Boolean(process.env.SUPABASE_ANON_KEY ?? process.env.VITE_SUPABASE_ANON_KEY),
      serviceRole: Boolean(process.env.SUPABASE_SERVICE_ROLE_KEY),
      tmdb: Boolean(process.env.TMDB_API_KEY),
    },
    catalog: stats,
  })
})

/**
 * GET /api/config — configuração pública do frontend.
 *
 * Existe para o build NÃO depender de variáveis `VITE_*`. O Vite resolve
 * `import.meta.env.VITE_*` em tempo de build; se a hospedagem não tiver essas
 * variáveis no momento do `npm run build`, o bundle sai quebrado. Aqui o
 * servidor entrega os valores que ele já tem em runtime, então trocar a chave
 * no painel passa a valer sem rebuild.
 *
 * Só a URL e a chave ANON saem daqui — ambas públicas por design e protegidas
 * por RLS. A SERVICE ROLE KEY nunca é exposta.
 */
app.get('/api/config', (_req, res) => {
  const supabaseUrl = process.env.SUPABASE_URL ?? process.env.VITE_SUPABASE_URL ?? null
  const supabaseAnonKey =
    process.env.SUPABASE_ANON_KEY ?? process.env.VITE_SUPABASE_ANON_KEY ?? null

  res.set('Cache-Control', 'no-store')
  res.json({
    supabaseUrl,
    supabaseAnonKey,
    configured: Boolean(supabaseUrl && supabaseAnonKey),
    whatsapp: {
      number: process.env.WHATSAPP_NUMBER ?? '5511943750307',
      display: process.env.WHATSAPP_DISPLAY ?? '(11) 94375-0307',
    },
  })
})

app.get('/api/health/catalog', async (_req, res) => {
  const [stats, orphans] = await Promise.all([catalogStats(), orphanSeasons()])
  res.json({ catalog: stats, orphanSeasons: orphans })
})

app.use('/api/catalog', catalogRouter)
app.use('/api/tmdb', tmdbRouter)
// Distribuição dos aplicativos. O APK da TV só sai por /api/admin/apps/tv/download,
// atrás de requireAdmin — nunca como arquivo estático.
app.use('/api/apps', publicAppsRouter)
// O painel chama /api/admin/apps/tv. Este mount vem ANTES de /api/admin para
// que o router de apps trate a rota direto, sem passar duas vezes pelo
// requireAdmin (o adminRouter aplica requireAdmin em tudo que cai nele).
app.use('/api/admin/apps', appsRouter)
// Pagamentos do painel. Vem ANTES de /api/admin pelo mesmo motivo do apps:
// o router já aplica requireAdmin, e passar duas vezes seria redundante.
app.use('/api/admin/payments', paymentsAdminRouter)
// Configuração do Instagram (App ID) — mesma razão do apps/payments: o router
// já aplica requireAdmin e vem antes de /api/admin.
app.use('/api/admin/instagram', instagramAdminRouter)
// OAuth do Instagram (público). Não exige sessão: quem chama é o app Android
// antes de ter conta no MovieFlix, e a autenticação vem do `code` do Meta.
app.use('/api/instagram', instagramRouter)
// Login próprio do MovieFlix Social Bot PRO (usuário + senha, independente do
// Instagram). O admin fica atrás de requireAdmin e vem antes de /api/admin.
app.use('/api/socialbot', socialbotRouter)
// Integração oficial Meta/Instagram EXCLUSIVA do Social Bot PRO (OAuth próprio,
// webhook próprio, desautorização e exclusão de dados). Vem antes do router
// autenticado de dados para que as rotas públicas de OAuth/webhook respondam.
app.use('/api/socialbot', socialbotMetaRouter)
app.use('/api/admin/socialbot/meta', socialbotMetaAdminRouter)
// Webhook oficial de comentários do Instagram (público, autenticado por HMAC).
app.get('/api/socialbot/webhook/instagram', verifyInstagramWebhook)
app.post('/api/socialbot/webhook/instagram', handleInstagramWebhook)
// API de dados do Social Bot PRO (perfil, posts, automações, filas, agenda, histórico).
app.use('/api/socialbot', socialbotApiRouter)
app.use('/api/admin/socialbot', socialbotAdminRouter)
app.use('/api/admin', adminRouter)
// Período gratuito configurável + troca de plano com histórico. Mesmo prefixo
// e mesmo requireAdmin — para o frontend é como se sempre tivesse existido.
app.use('/api/admin', adminExtrasRouter)
app.use('/api/db', dbCatalogRouter)
app.use('/api/plans', plansRouter)
// Cobrança Pix (Mercado Pago). O webhook fica em /api/mercadopago/webhook e
// NÃO exige sessão: quem chama é o Mercado Pago, autenticado por assinatura.
app.use('/api/payments', paymentsRouter)
app.use('/api/mercadopago', mercadopagoWebhookRouter)
// Autorização de reprodução e assinatura (rotas /playback/authorize e /subscription).
// Proxy do stream direto (HLS). Fica ANTES do accessRouter porque não exige
// sessão: o player já autorizou o título, e o CDN do provedor não conhece
// cookie nosso. A allowlist de hosts é o que impede uso como proxy aberto.
app.use('/api', streamRouter)

app.use('/api', accessRouter)
// Qualidade REAL do título (para a sinopse). Público: a sinopse é visível antes
// do login. Não devolve URL de stream — só a resolução verificada.
app.use('/api', qualityRouter)
// Perfis da conta (limites por plano + perfil infantil).
app.use('/api/profiles', profilesRouter)

// Integração MegaEmbed. O router responde 404 quando MEGAEMBED_ENABLED não é
// 'true' — com a flag desligada (padrão) nada muda no player em produção.
app.use('/api/megaembed', megaembedRouter)

// TV AO VIVO. Router próprio, com autenticação e autorização por e-mail dentro
// dele — não passa pelo accessRouter nem pelo requireAdmin. Fica separado de
// propósito: nada aqui compartilha estado com filmes, séries ou pagamentos.
app.use('/api/live-tv', liveTvRouter)

// ── VYBE (projeto independente, montado em /vybe) ────────────────────────────
// O VYBE tem backend, banco SQLite, autenticação, rotas e frontend próprios.
// Aqui ele é apenas MONTADO no mesmo processo Express, em um subcaminho
// isolado — nenhuma rota, tabela ou variável do MovieFlix é compartilhada.
// Vem ANTES do frontend estático e do fallback SPA para que /vybe/* seja
// tratado pelo próprio VYBE e nunca caia no index.html do MovieFlix.
try {
  const { mountVybe } = await import('../vybe/server/src/mount.js')
  mountVybe(app, '/vybe')
  console.log('[MovieFlix] VYBE montado em /vybe')
} catch (e) {
  console.warn('[MovieFlix] VYBE não montado:', e?.message ?? e)
}

// Frontend estático (build do Vite)
const dist = path.join(__dirname, '..', 'dist')

/**
 * ── CATÁLOGO PRÉ-COMPRIMIDO ────────────────────────────────────────────────
 *
 * `filmes.light.json` tem 15 MB e `series.light.json` 8 MB. Servidos crus, o
 * app ficava 15–20 s na tela de skeleton: o download sozinho levava ~13 s.
 *
 * O build grava ao lado de cada JSON um `.json.gz` (nível 9). Aqui o arquivo
 * comprimido é entregue direto do disco quando o cliente aceita gzip — sem
 * comprimir por requisição, então não há custo de CPU nem pico de memória.
 * Resultado medido: 15 MB → ~1,4 MB (≈10× menor).
 *
 * `Vary: Accept-Encoding` mantém caches intermediários corretos, e o
 * `Cache-Control` longo evita rebaixar o catálogo a cada visita.
 */
const CATALOG_DIR = path.join(dist, 'filmes')
app.get(/^\/filmes\/[A-Za-z0-9._-]+\.json$/, (req, res, next) => {
  const name = path.basename(req.path)
  const gz = path.join(CATALOG_DIR, `${name}.gz`)
  const acceptsGzip = /\bgzip\b/i.test(req.headers['accept-encoding'] ?? '')
  if (!acceptsGzip || !fs.existsSync(gz)) return next()
  res.set('Content-Type', 'application/json; charset=UTF-8')
  res.set('Content-Encoding', 'gzip')
  res.set('Vary', 'Accept-Encoding')
  res.set('Cache-Control', 'public, max-age=86400, stale-while-revalidate=604800')
  res.sendFile(gz)
})

// Catálogo estático com cache longo (o conteúdo só muda em novo build).
app.use(
  '/filmes',
  express.static(CATALOG_DIR, {
    maxAge: '7d',
    index: false,
    redirect: false,
    setHeaders(res) {
      res.set('Cache-Control', 'public, max-age=604800, stale-while-revalidate=604800')
    },
  }),
)

// redirect:false evita que /filmes (rota SPA) colida com a pasta public/filmes
// e devolva 301 em vez do index.html.
app.use(express.static(dist, { maxAge: '1h', index: false, redirect: false }))

// SPA fallback — tudo que não é /api vai para o index.html
app.get(/^(?!\/api).*/, (_req, res) => {
  res.sendFile(path.join(dist, 'index.html'), (err) => {
    if (err) res.status(404).json({ error: 'Frontend não compilado. Rode `npm run build`.' })
  })
})

// Tratamento centralizado de erros — nunca vaza stack em produção.
app.use((err, _req, res, _next) => {
  console.error('[MovieFlix] erro:', err?.message ?? err)
  const status = err?.status ?? 500
  res.status(status).json({
    error: status === 500 ? 'Erro interno do servidor.' : err.message,
  })
})

app.listen(PORT, HOST, () => {
  console.log(`[MovieFlix] servidor em http://${HOST}:${PORT}`)

  /**
   * Carrega a duração do período gratuito do arquivo de configuração.
   *
   * `accessState()` é síncrona e roda em todo pedido de reprodução, então o
   * valor fica em cache. Carregar aqui garante que o painel e o gate usem o
   * MESMO número desde o primeiro pedido — e que o padrão seja 7 dias, não 30.
   */
  loadFreeTrialConfig()
    .then((cfg) => console.log('[MovieFlix] período gratuito:', cfg.days, 'dias'))
    .catch((e) => console.warn('[MovieFlix] período gratuito (padrão 7):', e?.message ?? e))
  // Diagnóstico de configuração no boot — mostra só SE existe, nunca o valor.
  console.log(
    '[MovieFlix] config:',
    JSON.stringify({
      supabaseUrl: Boolean(process.env.SUPABASE_URL ?? process.env.VITE_SUPABASE_URL),
      supabaseAnon: Boolean(process.env.SUPABASE_ANON_KEY ?? process.env.VITE_SUPABASE_ANON_KEY),
      serviceRole: Boolean(process.env.SUPABASE_SERVICE_ROLE_KEY),
      tmdb: Boolean(process.env.TMDB_API_KEY),
      mpAccessToken: Boolean(process.env.MP_ACCESS_TOKEN),
      mpWebhookSecret: Boolean(process.env.MP_WEBHOOK_SECRET),
    }),
  )

  // ── Validação do Access Token do Mercado Pago ─────────────────────────────
  //
  // `Boolean(MP_ACCESS_TOKEN)` só prova que a variável existe. Um token
  // revogado, de outra conta ou truncado na hora de colar no painel também
  // "existe" — e o cliente só descobriria ao tentar pagar. Aqui fazemos uma
  // chamada SOMENTE DE LEITURA (`GET /users/me`) e registramos o veredito.
  //
  // Roda em background para não atrasar o health check, e nunca imprime o
  // token: só ok/falha, o modo e o site_id público da conta.
  if (process.env.MP_ACCESS_TOKEN) {
    validateAccessToken()
      .then((r) => {
        if (r.ok) {
          console.log(
            '[MovieFlix] Mercado Pago: token ACEITO ·',
            JSON.stringify({ mode: r.mode, site: r.siteId, country: r.countryId, testUser: r.isTestUser }),
          )
        } else {
          console.warn('[MovieFlix] Mercado Pago: token RECUSADO ·', r.reason, '· status', r.status ?? '-', '· mode', r.mode)
        }
      })
      .catch((e) => console.warn('[MovieFlix] Mercado Pago: falha ao validar token ·', e?.message))
  } else {
    console.warn('[MovieFlix] Mercado Pago: MP_ACCESS_TOKEN ausente — Pix desativado')
  }

  // ── Reconciliação periódica de Pix pendentes ──────────────────────────────
  //
  // O webhook é o caminho principal, mas depende de o Mercado Pago conseguir
  // alcançar o servidor. Se a notificação se perder (deploy no meio, timeout,
  // firewall), o cliente pagaria e ficaria sem acesso — o pior desfecho.
  //
  // `reconcilePending` varre os pagamentos pendentes das últimas 24h e consulta
  // cada um na API oficial. É idempotente: `markApplied` só estende a assinatura
  // uma vez, então rodar isto junto com o webhook não duplica nada.
  //
  // Desligue com PIX_RECONCILE_INTERVAL_MS=0 se precisar.
  const reconcileMs = Number(process.env.PIX_RECONCILE_INTERVAL_MS ?? 5 * 60_000)
  if (Number.isFinite(reconcileMs) && reconcileMs > 0 && process.env.MP_ACCESS_TOKEN) {
    const runReconcile = async () => {
      try {
        const results = await reconcilePending({ maxAgeHours: 24, limit: 25 })
        const activated = results.filter((r) => r.activated)
        if (activated.length > 0) {
          console.log(
            '[MovieFlix] reconciliação Pix:',
            activated.length,
            'ativado(s) de',
            results.length,
            'pendente(s)',
          )
        }
      } catch (e) {
        console.warn('[MovieFlix] reconciliação Pix falhou:', e?.message ?? e)
      }
    }
    // Primeira passada depois de 60 s (deixa o boot terminar), depois no intervalo.
    setTimeout(runReconcile, 60_000).unref?.()
    setInterval(runReconcile, reconcileMs).unref?.()
    console.log(`[MovieFlix] reconciliação Pix ativa a cada ${Math.round(reconcileMs / 1000)}s`)
  }

  // ── Aprovação das contas antigas ──────────────────────────────────────────
  //
  // O projeto nasceu com "Confirm email" ligado e o SMTP padrão do Supabase não
  // entrega para destinatários arbitrários. Toda conta criada antes da correção
  // ficou presa em `email_not_confirmed` e não conseguia entrar.
  //
  // A política do MovieFlix 2.0 é não exigir confirmação de e-mail, então
  // liberamos as contas existentes uma vez, no boot. A operação é idempotente
  // (só toca em quem ainda está pendente) e preserva ID, senha, perfil,
  // favoritos e histórico — grava apenas `email_confirmed_at`.
  //
  // Roda em background para não atrasar o health check. Desligue com
  // AUTO_CONFIRM_EMAILS=false se algum dia quiser voltar a exigir confirmação.
  if (process.env.AUTO_CONFIRM_EMAILS !== 'false') {
    ;(async () => {
      try {
        const result = await confirmAllPendingEmails()
        if (result.error) {
          console.warn('[MovieFlix] aprovação de contas:', result.error)
          return
        }
        console.log(
          `[MovieFlix] contas verificadas: ${result.scanned} · confirmadas agora: ${result.confirmed} · falhas: ${result.failed}`,
        )
      } catch (e) {
        console.warn('[MovieFlix] aprovação de contas falhou:', e?.message ?? e)
      }
    })()
  }
})
