/**
 * TV AO VIVO — catálogo e proxy de reprodução.
 *
 *   GET /api/live/channels?category=&q=&limit=&offset=
 *   GET /api/live/categories
 *   GET /api/live/play/:id            → redireciona para o proxy
 *   GET /api/live/hls/:id             → manifesto reescrito
 *   GET /api/live/seg/:id?u=<rel>     → segmento
 *
 * POR QUE O PROXY EXISTE (e por que ele é por ID):
 *
 *   O player do celular não consegue buscar o m3u8 direto por dois motivos:
 *   CORS (a maioria dos CDNs de IPTV não manda `Access-Control-Allow-Origin`)
 *   e Referer/User-Agent (vários exigem um UA de player). Servindo pelo nosso
 *   domínio, a origem passa a ser a nossa e o UA é o nosso.
 *
 *   O cliente manda `id`, nunca URL. O servidor resolve a URL no catálogo.
 *   Sem isso a rota seria um proxy aberto — qualquer um poderia pedir
 *   `?u=http://169.254.169.254/` e ler metadados da instância (SSRF).
 *
 *   Os segmentos vêm com `u` relativo, mas ele é validado contra o manifesto
 *   do próprio canal: só passa se estiver na mesma origem do manifesto.
 */
import { Router } from 'express'
import { Readable } from 'node:stream'
import {
  allChannels,
  channelById,
  filterChannels,
  categoryCounts,
  catalogMeta,
  LIVE_CATEGORIES,
} from '../lib/live-catalog.js'

export const liveRouter = Router()

const UA =
  'Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36'

const OPEN_TIMEOUT_MS = 12_000

/** GET /api/live/categories */
liveRouter.get('/live/categories', (_req, res) => {
  res.json({ categories: LIVE_CATEGORIES, counts: categoryCounts(), meta: catalogMeta() })
})

/** GET /api/live/channels */
liveRouter.get('/live/channels', (req, res) => {
  const { category, q, limit, offset } = req.query
  const { total, items } = filterChannels({
    category: typeof category === 'string' ? category : 'Todos',
    q: typeof q === 'string' ? q : '',
    limit: Number(limit) || 0,
    offset: Number(offset) || 0,
  })
  // O cliente não precisa da URL de origem — ele reproduz por /api/live/hls/:id.
  res.json({
    total,
    items: items.map((c) => ({
      id: c.id,
      name: c.name,
      logo: c.logo || '',
      category: c.category,
      country: c.country,
      open: c.open === true,
    })),
    meta: catalogMeta(),
  })
})

/** GET /api/live/channel/:id — detalhe de um canal. */
liveRouter.get('/live/channel/:id', (req, res) => {
  const c = channelById(req.params.id)
  if (!c) return res.status(404).json({ error: 'channel_not_found' })
  res.json({
    id: c.id,
    name: c.name,
    logo: c.logo || '',
    category: c.category,
    country: c.country,
    open: c.open === true,
    source: c.source,
  })
})

function originOf(u) {
  try {
    const x = new URL(u)
    return `${x.protocol}//${x.host}`
  } catch {
    return null
  }
}

/**
 * Reescreve as URIs de um manifesto para passarem por /api/live/seg/:id.
 * Absolutas e relativas viram `?u=<absoluta>`; o servidor valida a origem.
 */
function rewrite(text, baseUrl, id) {
  const base = baseUrl.replace(/[^/]*$/, '')
  return text
    .split('\n')
    .map((line) => {
      const t = line.trim()
      if (!t || t.startsWith('#')) return line
      let abs
      try {
        abs = new URL(t, base).toString()
      } catch {
        return line
      }
      return `/api/live/seg/${encodeURIComponent(id)}?u=${encodeURIComponent(abs)}`
    })
    .join('\n')
}

async function fetchUpstream(url, range) {
  const ctrl = new AbortController()
  const timer = setTimeout(() => ctrl.abort(), OPEN_TIMEOUT_MS)
  try {
    const r = await fetch(url, {
      signal: ctrl.signal,
      redirect: 'follow',
      headers: {
        'User-Agent': UA,
        Accept: '*/*',
        ...(range ? { Range: range } : {}),
      },
    })
    return r
  } finally {
    clearTimeout(timer)
  }
}

/** GET /api/live/hls/:id — manifesto (master ou media) reescrito. */
liveRouter.get('/live/hls/:id', async (req, res) => {
  const c = channelById(req.params.id)
  if (!c) return res.status(404).json({ error: 'channel_not_found' })

  try {
    const up = await fetchUpstream(c.url)
    if (!up.ok && up.status !== 206) {
      return res.status(502).json({ error: 'upstream', status: up.status })
    }
    const text = await up.text()
    if (!text.includes('#EXTM3U')) {
      return res.status(502).json({ error: 'not_a_playlist' })
    }
    res.setHeader('Content-Type', 'application/vnd.apple.mpegurl')
    res.setHeader('Access-Control-Allow-Origin', '*')
    res.setHeader('Cache-Control', 'no-store')
    return res.send(rewrite(text, c.url, c.id))
  } catch (err) {
    const aborted = err?.name === 'AbortError'
    return res.status(aborted ? 504 : 502).json({ error: aborted ? 'timeout' : 'proxy_failed' })
  }
})

/** GET /api/live/seg/:id?u=<absoluta> — segmento ou variante. */
liveRouter.get('/live/seg/:id', async (req, res) => {
  const c = channelById(req.params.id)
  if (!c) return res.status(404).json({ error: 'channel_not_found' })

  const raw = typeof req.query.u === 'string' ? req.query.u : ''
  if (!raw) return res.status(400).json({ error: 'missing_u' })

  // Só a mesma origem do manifesto do canal. Sem isso, `u` seria um proxy aberto.
  const want = originOf(raw)
  const allowed = originOf(c.url)
  if (!want || !allowed || want !== allowed) {
    return res.status(403).json({ error: 'origin_not_allowed' })
  }

  try {
    const up = await fetchUpstream(raw, req.headers.range ? String(req.headers.range) : undefined)
    if (!up.ok && up.status !== 206) {
      return res.status(502).json({ error: 'upstream', status: up.status })
    }

    const type = up.headers.get('content-type') || ''
    const isPlaylist = /mpegurl/i.test(type) || /\.m3u8(\?|$)/i.test(raw)

    res.setHeader('Access-Control-Allow-Origin', '*')
    res.setHeader('Accept-Ranges', 'bytes')

    if (isPlaylist) {
      const text = await up.text()
      res.setHeader('Content-Type', 'application/vnd.apple.mpegurl')
      res.setHeader('Cache-Control', 'no-store')
      return res.send(rewrite(text, raw, c.id))
    }

    const len = up.headers.get('content-length')
    if (len) res.setHeader('Content-Length', len)
    const cr = up.headers.get('content-range')
    if (cr) res.setHeader('Content-Range', cr)
    res.setHeader('Content-Type', /javascript|text\/plain/i.test(type) || !type ? 'video/mp2t' : type)
    res.setHeader('Cache-Control', 'public, max-age=60')
    res.status(up.status)

    if (!up.body) return res.end()
    const node = Readable.fromWeb(up.body)
    node.on('error', () => res.destroy())
    res.on('close', () => node.destroy())
    node.pipe(res)
  } catch (err) {
    if (res.headersSent) return res.destroy()
    const aborted = err?.name === 'AbortError'
    return res.status(aborted ? 504 : 502).json({ error: aborted ? 'timeout' : 'proxy_failed' })
  }
})

/** GET /api/live/health/:id — testa o canal agora (usado pelo painel e pelo importador). */
liveRouter.get('/live/health/:id', async (req, res) => {
  const c = channelById(req.params.id)
  if (!c) return res.status(404).json({ error: 'channel_not_found' })
  try {
    const up = await fetchUpstream(c.url)
    const text = up.ok ? await up.text() : ''
    res.json({ id: c.id, ok: up.ok && text.includes('#EXTM3U'), status: up.status })
  } catch {
    res.json({ id: c.id, ok: false, status: 0 })
  }
})

/** GET /api/live/stats — números do catálogo. */
liveRouter.get('/live/stats', (_req, res) => {
  const list = allChannels()
  res.json({
    ...catalogMeta(),
    byCategory: categoryCounts(),
    bySource: list.reduce((acc, c) => {
      acc[c.source] = (acc[c.source] || 0) + 1
      return acc
    }, {}),
  })
})
