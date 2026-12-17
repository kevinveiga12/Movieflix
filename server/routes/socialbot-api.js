import { Router } from 'express'
import crypto from 'node:crypto'
import { resolveSession } from '../lib/socialbot-store.js'
import {
  addHistory,
  decryptToken,
  encryptToken,
  isWithinScheduleWindow,
  matchesKeyword,
  mutate,
  newId,
  normalizeKeyword,
  nowIso,
  publicAccount,
  readData,
  scheduleMoment,
} from '../lib/socialbot-data.js'
import {
  GraphError,
  createMediaContainer,
  fetchComments,
  fetchMedia,
  fetchProfile,
  publishContainer,
  replyToComment,
  sendPrivateReply,
  subscribeComments,
  waitContainerReady,
} from '../lib/socialbot-graph.js'

/**
 * ── API DO MOVIEFLIX SOCIAL BOT PRO ──────────────────────────────────────────
 *
 * Montada em `/api/socialbot` (mesmo prefixo do login). Todas as rotas abaixo
 * exigem a sessão do login próprio (Bearer). O webhook da Meta é a única rota
 * pública e é autenticado por assinatura HMAC.
 *
 * Rotas:
 *   GET    /instagram/account            → conta conectada (sem token)
 *   POST   /instagram/connect            → salva sessão OAuth (token cifrado)
 *   POST   /instagram/disconnect
 *   POST   /instagram/sync               → perfil real + contagens
 *   GET    /instagram/posts              → publicações reais (paginação)
 *   POST   /instagram/refresh-token
 *   GET/POST/PUT/DELETE /automations
 *   GET/POST/PUT/DELETE /queues          → fila de até 50 mídias
 *   POST   /queues/:id/start|pause|resume|cancel
 *   POST   /queues/:id/process-next      → processa UM item (idempotente)
 *   GET/POST/PUT/DELETE /schedules
 *   GET    /history
 *   POST   /webhook/instagram            → público, assinatura HMAC
 */

const router = Router()

function bearer(req) {
  const h = req.headers.authorization ?? ''
  return h.startsWith('Bearer ') ? h.slice(7).trim() : null
}

async function requireSession(req, res, next) {
  try {
    const token = bearer(req)
    if (!token) return res.status(401).json({ error: 'Sessão ausente.' })
    const session = await resolveSession(token)
    if (!session) return res.status(401).json({ error: 'Sessão inválida ou expirada.' })
    req.socialbot = session
    next()
  } catch (e) {
    next(e)
  }
}

router.use(requireSession)

// ── Conta do Instagram ───────────────────────────────────────────────────────

async function activeAccount(data) {
  const list = Object.values(data.accounts).sort((a, b) =>
    String(b.connectedAt).localeCompare(String(a.connectedAt)),
  )
  return list[0] ?? null
}

router.get('/instagram/account', async (_req, res, next) => {
  try {
    const data = await readData()
    const acc = await activeAccount(data)
    res.set('Cache-Control', 'no-store')
    res.json({ account: publicAccount(acc) })
  } catch (e) {
    next(e)
  }
})

router.post('/instagram/connect', async (req, res, next) => {
  try {
    const { accessToken, igUserId, username, profilePictureUrl, expiresAtMs } = req.body ?? {}
    if (!accessToken || !igUserId) {
      return res.status(400).json({ error: 'Sessão do Instagram incompleta.' })
    }
    const saved = await mutate((data) => {
      const id = newId('acc')
      const acc = {
        id,
        igUserId: String(igUserId),
        username: String(username ?? ''),
        name: null,
        profilePictureUrl: profilePictureUrl ?? null,
        followersCount: null,
        followsCount: null,
        mediaCount: null,
        tokenEnc: encryptToken(accessToken),
        connectedAt: nowIso(),
        expiresAt: Number(expiresAtMs ?? 0),
        tokenStatus: 'valid',
        permissions: [],
        lastSyncAt: null,
        lastSyncError: null,
      }
      data.accounts[id] = acc
      addHistory(data, {
        account: acc.username,
        operation: 'instagram_connect',
        result: 'SUCESSO',
        status: 'CONNECTED',
        externalId: acc.igUserId,
      })
      return acc
    })
    // Assina o webhook de comentários da conta profissional. Só marcamos
    // `webhookSubscribed: true` quando a Graph API confirma; em falha guardamos
    // o motivo e a rota /instagram/subscribe permite nova tentativa.
    let webhookSubscribed = false
    let webhookError = null
    try {
      const sub = await subscribeComments(saved.igUserId, accessToken)
      webhookSubscribed = sub.success === true
      if (!webhookSubscribed) webhookError = 'A Meta não confirmou a inscrição.'
    } catch (e) {
      webhookError = e instanceof Error ? e.message : 'Falha ao assinar o webhook.'
    }
    const withSub = await mutate((d) => {
      const a = d.accounts[saved.id]
      if (!a) return saved
      a.webhookSubscribed = webhookSubscribed
      a.webhookError = webhookError
      a.webhookSubscribedAt = webhookSubscribed ? nowIso() : null
      return a
    })

    res.set('Cache-Control', 'no-store')
    res.json({ account: publicAccount(withSub), webhookSubscribed })
  } catch (e) {
    next(e)
  }
})

/** Nova tentativa de assinar o webhook de comentários da conta conectada. */
router.post('/instagram/subscribe', async (_req, res, next) => {
  try {
    const data = await readData()
    const acc = await activeAccount(data)
    if (!acc) return res.status(404).json({ error: 'Nenhuma conta do Instagram conectada.' })
    const token = decryptToken(acc.tokenEnc)
    if (!token) return res.status(401).json({ error: 'Token da conta não pôde ser lido. Reconecte.' })

    let webhookSubscribed = false
    let webhookError = null
    try {
      const sub = await subscribeComments(acc.igUserId, token)
      webhookSubscribed = sub.success === true
      if (!webhookSubscribed) webhookError = 'A Meta não confirmou a inscrição.'
    } catch (e) {
      webhookError = e instanceof Error ? e.message : 'Falha ao assinar o webhook.'
    }
    const updated = await mutate((d) => {
      const a = d.accounts[acc.id]
      if (!a) return acc
      a.webhookSubscribed = webhookSubscribed
      a.webhookError = webhookError
      a.webhookSubscribedAt = webhookSubscribed ? nowIso() : null
      addHistory(d, {
        account: a.username,
        operation: 'webhook_subscribe',
        result: webhookSubscribed ? 'SUCESSO' : 'ERRO',
        status: webhookSubscribed ? 'SUBSCRIBED' : 'FAILED',
        error: webhookError,
      })
      return a
    })
    res.set('Cache-Control', 'no-store')
    res.json({ account: publicAccount(updated), webhookSubscribed, webhookError })
  } catch (e) {
    next(e)
  }
})

router.post('/instagram/disconnect', async (_req, res, next) => {
  try {
    await mutate((data) => {
      const acc = Object.values(data.accounts)[0]
      if (acc) {
        addHistory(data, {
          account: acc.username,
          operation: 'instagram_disconnect',
          result: 'SUCESSO',
          status: 'DISCONNECTED',
        })
      }
      data.accounts = {}
    })
    res.json({ ok: true })
  } catch (e) {
    next(e)
  }
})

router.post('/instagram/sync', async (_req, res, next) => {
  try {
    const data = await readData()
    const acc = await activeAccount(data)
    if (!acc) return res.status(404).json({ error: 'Nenhuma conta do Instagram conectada.' })
    const token = decryptToken(acc.tokenEnc)
    if (!token) return res.status(401).json({ error: 'Token da conta não pôde ser lido. Reconecte.' })

    try {
      const profile = await fetchProfile(acc.igUserId, token)
      const updated = await mutate((d) => {
        const a = d.accounts[acc.id]
        if (!a) return null
        a.username = profile.username || a.username
        a.name = profile.name
        a.profilePictureUrl = profile.profilePictureUrl
        a.followersCount = profile.followersCount
        a.followsCount = profile.followsCount
        a.mediaCount = profile.mediaCount
        a.lastSyncAt = nowIso()
        a.lastSyncError = null
        a.tokenStatus = 'valid'
        addHistory(d, {
          account: a.username,
          operation: 'instagram_sync',
          result: 'SUCESSO',
          status: 'SYNCED',
          externalId: a.igUserId,
        })
        return a
      })
      res.set('Cache-Control', 'no-store')
      res.json({ account: publicAccount(updated) })
    } catch (e) {
      const ge = e instanceof GraphError ? e : null
      const expired = ge?.metaCode === 190 || ge?.httpStatus === 401
      await mutate((d) => {
        const a = d.accounts[acc.id]
        if (a) {
          a.lastSyncError = e.message
          if (expired) a.tokenStatus = 'expired'
        }
        addHistory(d, {
          account: acc.username,
          operation: 'instagram_sync',
          result: 'ERRO',
          status: expired ? 'TOKEN_EXPIRED' : 'FAILED',
          httpStatus: ge?.httpStatus ?? null,
          metaCode: ge?.metaCode ?? null,
          error: e.message,
        })
      })
      res.status(expired ? 401 : 502).json({
        error: e.message,
        tokenExpired: expired,
      })
    }
  } catch (e) {
    next(e)
  }
})

router.get('/instagram/posts', async (req, res, next) => {
  try {
    const data = await readData()
    const acc = await activeAccount(data)
    if (!acc) return res.status(404).json({ error: 'Nenhuma conta do Instagram conectada.' })
    const token = decryptToken(acc.tokenEnc)
    if (!token) return res.status(401).json({ error: 'Token da conta não pôde ser lido. Reconecte.' })
    const limit = Math.min(Math.max(Number(req.query.limit) || 12, 1), 50)
    const after = typeof req.query.after === 'string' && req.query.after ? req.query.after : null
    try {
      const result = await fetchMedia(acc.igUserId, token, { limit, after })
      res.set('Cache-Control', 'no-store')
      res.json(result)
    } catch (e) {
      const ge = e instanceof GraphError ? e : null
      await mutate((d) => {
        addHistory(d, {
          account: acc.username,
          operation: 'instagram_posts',
          result: 'ERRO',
          httpStatus: ge?.httpStatus ?? null,
          metaCode: ge?.metaCode ?? null,
          error: e.message,
        })
      })
      res.status(ge?.metaCode === 190 ? 401 : 502).json({ error: e.message })
    }
  } catch (e) {
    next(e)
  }
})

router.post('/instagram/refresh-token', async (_req, res, next) => {
  try {
    const data = await readData()
    const acc = await activeAccount(data)
    if (!acc) return res.status(404).json({ error: 'Nenhuma conta do Instagram conectada.' })
    const token = decryptToken(acc.tokenEnc)
    if (!token) return res.status(401).json({ error: 'Token da conta não pôde ser lido. Reconecte.' })
    const { refreshToken } = await import('../lib/instagram.js')
    try {
      const refreshed = await refreshToken(token)
      const updated = await mutate((d) => {
        const a = d.accounts[acc.id]
        if (!a) return null
        a.tokenEnc = encryptToken(refreshed.accessToken)
        a.expiresAt = refreshed.expiresAtMs || a.expiresAt
        a.tokenStatus = 'valid'
        addHistory(d, {
          account: a.username,
          operation: 'instagram_refresh_token',
          result: 'SUCESSO',
          status: 'REFRESHED',
        })
        return a
      })
      res.json({ account: publicAccount(updated) })
    } catch (e) {
      res.status(502).json({ error: e.message })
    }
  } catch (e) {
    next(e)
  }
})

// ── Automações ───────────────────────────────────────────────────────────────

function sanitizeAutomation(body, existing = null) {
  const keywords = Array.isArray(body.keywords)
    ? body.keywords.map((k) => normalizeKeyword(k)).filter(Boolean)
    : existing?.keywords ?? []
  return {
    id: existing?.id ?? newId('auto'),
    name: String(body.name ?? existing?.name ?? '').trim(),
    type: String(body.type ?? existing?.type ?? 'comment_reply'),
    enabled: body.enabled !== undefined ? Boolean(body.enabled) : existing?.enabled ?? false,
    keywords: [...new Set(keywords)],
    matchMode: body.matchMode === 'contains' ? 'contains' : existing?.matchMode ?? 'word',
    replyText: String(body.replyText ?? existing?.replyText ?? '').trim(),
    privateReplyText: String(body.privateReplyText ?? existing?.privateReplyText ?? '').trim(),
    templateId: body.templateId ?? existing?.templateId ?? null,
    intervalSeconds: Number(body.intervalSeconds ?? existing?.intervalSeconds ?? 60),
    startTime: String(body.startTime ?? existing?.startTime ?? '08:00'),
    endTime: String(body.endTime ?? existing?.endTime ?? '22:00'),
    daysOfWeek: String(body.daysOfWeek ?? existing?.daysOfWeek ?? '1,2,3,4,5,6,7'),
    maxTasks: Number(body.maxTasks ?? existing?.maxTasks ?? 20),
    createdAt: existing?.createdAt ?? nowIso(),
    updatedAt: nowIso(),
  }
}

router.get('/automations', async (_req, res, next) => {
  try {
    const data = await readData()
    res.json({ automations: Object.values(data.automations) })
  } catch (e) {
    next(e)
  }
})

router.post('/automations', async (req, res, next) => {
  try {
    const a = sanitizeAutomation(req.body ?? {})
    if (!a.name) return res.status(400).json({ error: 'Informe o nome da automação.' })
    await mutate((d) => {
      d.automations[a.id] = a
    })
    res.status(201).json({ automation: a })
  } catch (e) {
    next(e)
  }
})

router.put('/automations/:id', async (req, res, next) => {
  try {
    const data = await readData()
    const existing = data.automations[req.params.id]
    if (!existing) return res.status(404).json({ error: 'Automação não encontrada.' })
    const a = sanitizeAutomation(req.body ?? {}, existing)
    await mutate((d) => {
      d.automations[a.id] = a
    })
    res.json({ automation: a })
  } catch (e) {
    next(e)
  }
})

router.delete('/automations/:id', async (req, res, next) => {
  try {
    await mutate((d) => {
      delete d.automations[req.params.id]
    })
    res.json({ ok: true })
  } catch (e) {
    next(e)
  }
})

// ── Filas de publicação ──────────────────────────────────────────────────────

const MAX_QUEUE_ITEMS = 50

function sanitizeQueue(body, existing = null) {
  const items = Array.isArray(body.items)
    ? body.items.slice(0, MAX_QUEUE_ITEMS).map((it, idx) => ({
        id: it.id ?? newId('item'),
        order: Number(it.order ?? idx),
        mediaUrl: String(it.mediaUrl ?? '').trim(),
        mediaType: ['REELS', 'STORIES', 'IMAGE'].includes(it.mediaType) ? it.mediaType : 'IMAGE',
        isVideo: Boolean(it.isVideo),
        caption: String(it.caption ?? ''),
        status: it.status ?? 'PENDING',
        containerId: it.containerId ?? null,
        mediaId: it.mediaId ?? null,
        error: it.error ?? null,
        attempts: Number(it.attempts ?? 0),
        completedAt: it.completedAt ?? null,
      }))
    : existing?.items ?? []
  return {
    id: existing?.id ?? newId('queue'),
    name: String(body.name ?? existing?.name ?? 'Fila de publicação').trim(),
    captionMode: body.captionMode === 'varied' ? 'varied' : existing?.captionMode ?? 'single',
    singleCaption: String(body.singleCaption ?? existing?.singleCaption ?? ''),
    captionBank: Array.isArray(body.captionBank)
      ? body.captionBank.slice(0, 10).map((c) => String(c))
      : existing?.captionBank ?? [],
    status: existing?.status ?? 'PENDING',
    currentIndex: existing?.currentIndex ?? 0,
    createdAt: existing?.createdAt ?? nowIso(),
    updatedAt: nowIso(),
    items,
  }
}

router.get('/queues', async (_req, res, next) => {
  try {
    const data = await readData()
    res.json({ queues: Object.values(data.queues) })
  } catch (e) {
    next(e)
  }
})

router.post('/queues', async (req, res, next) => {
  try {
    if (Array.isArray(req.body?.items) && req.body.items.length > MAX_QUEUE_ITEMS) {
      return res.status(400).json({ error: `A fila aceita no máximo ${MAX_QUEUE_ITEMS} mídias.` })
    }
    const q = sanitizeQueue(req.body ?? {})
    if (q.items.length === 0) return res.status(400).json({ error: 'Adicione ao menos uma mídia.' })
    await mutate((d) => {
      d.queues[q.id] = q
    })
    res.status(201).json({ queue: q })
  } catch (e) {
    next(e)
  }
})

router.put('/queues/:id', async (req, res, next) => {
  try {
    const data = await readData()
    const existing = data.queues[req.params.id]
    if (!existing) return res.status(404).json({ error: 'Fila não encontrada.' })
    const q = sanitizeQueue(req.body ?? {}, existing)
    await mutate((d) => {
      d.queues[q.id] = q
    })
    res.json({ queue: q })
  } catch (e) {
    next(e)
  }
})

router.delete('/queues/:id', async (req, res, next) => {
  try {
    await mutate((d) => {
      delete d.queues[req.params.id]
    })
    res.json({ ok: true })
  } catch (e) {
    next(e)
  }
})

router.post('/queues/:id/:action', async (req, res, next) => {
  try {
    const { id, action } = req.params
    if (!['start', 'pause', 'resume', 'cancel'].includes(action)) {
      return res.status(400).json({ error: 'Ação inválida.' })
    }
    const updated = await mutate((d) => {
      const q = d.queues[id]
      if (!q) return null
      if (action === 'start') {
        q.status = 'RUNNING'
        q.currentIndex = q.items.findIndex((i) => i.status === 'PENDING' || i.status === 'FAILED')
        if (q.currentIndex < 0) q.currentIndex = 0
      } else if (action === 'pause') {
        if (q.status === 'RUNNING') q.status = 'PAUSED'
      } else if (action === 'resume') {
        if (q.status === 'PAUSED') q.status = 'RUNNING'
      } else if (action === 'cancel') {
        q.status = 'CANCELED'
      }
      q.updatedAt = nowIso()
      return q
    })
    if (!updated) return res.status(404).json({ error: 'Fila não encontrada.' })
    res.json({ queue: updated })
  } catch (e) {
    next(e)
  }
})

/**
 * Processa UM item da fila. O app chama esta rota em loop enquanto a fila
 * estiver RUNNING. A rota é idempotente: item já COMPLETED nunca é publicado
 * de novo; item em PROCESSING é retomado pelo containerId salvo.
 */
router.post('/queues/:id/process-next', async (req, res, next) => {
  try {
    const data = await readData()
    const q = data.queues[req.params.id]
    if (!q) return res.status(404).json({ error: 'Fila não encontrada.' })
    if (q.status !== 'RUNNING') return res.json({ queue: q, done: false, reason: 'not_running' })

    const acc = await activeAccount(data)
    if (!acc) return res.status(404).json({ error: 'Nenhuma conta do Instagram conectada.' })
    const token = decryptToken(acc.tokenEnc)
    if (!token) return res.status(401).json({ error: 'Token da conta não pôde ser lido. Reconecte.' })

    const idx = q.items.findIndex((i) => i.status === 'PENDING' || i.status === 'PROCESSING' || i.status === 'FAILED')
    if (idx < 0) {
      const finished = await mutate((d) => {
        const qq = d.queues[q.id]
        qq.status = 'COMPLETED'
        qq.updatedAt = nowIso()
        addHistory(d, {
          account: acc.username,
          operation: 'queue_completed',
          result: 'SUCESSO',
          status: 'COMPLETED',
          externalId: qq.id,
        })
        return qq
      })
      return res.json({ queue: finished, done: true })
    }

    const item = q.items[idx]
    if (item.status === 'COMPLETED') return res.json({ queue: q, done: false })

    // Marca PROCESSING antes de chamar a Meta (retomada segura).
    await mutate((d) => {
      const qq = d.queues[q.id]
      qq.currentIndex = idx
      qq.items[idx].status = 'PROCESSING'
      qq.items[idx].attempts = (qq.items[idx].attempts ?? 0) + 1
      qq.updatedAt = nowIso()
    })

    try {
      let containerId = item.containerId
      if (!containerId) {
        const created = await createMediaContainer(acc.igUserId, token, {
          mediaType: item.mediaType,
          mediaUrl: item.mediaUrl,
          caption: item.caption,
          isVideo: item.isVideo,
        })
        containerId = created.containerId
        await mutate((d) => {
          d.queues[q.id].items[idx].containerId = containerId
        })
      }
      const ready = await waitContainerReady(containerId, token)
      if (!ready.ready) {
        throw new GraphError('O Instagram ainda está processando a mídia. Tente novamente.', {
          httpStatus: 202,
          metaCode: 'IN_PROGRESS',
        })
      }
      const published = await publishContainer(acc.igUserId, token, containerId)
      const updated = await mutate((d) => {
        const qq = d.queues[q.id]
        qq.items[idx].status = 'COMPLETED'
        qq.items[idx].mediaId = published.mediaId
        qq.items[idx].error = null
        qq.items[idx].completedAt = nowIso()
        qq.updatedAt = nowIso()
        addHistory(d, {
          account: acc.username,
          operation: 'publish_media',
          result: 'SUCESSO',
          status: 'PUBLISHED',
          externalId: published.mediaId,
          detail: `Fila ${qq.name} · item ${idx + 1}/${qq.items.length}`,
        })
        return qq
      })
      res.json({ queue: updated, done: false, published: published.mediaId })
    } catch (e) {
      const ge = e instanceof GraphError ? e : null
      const retryable = ge?.httpStatus === 202 || ge?.metaCode === 'IN_PROGRESS'
      const updated = await mutate((d) => {
        const qq = d.queues[q.id]
        qq.items[idx].status = retryable ? 'PENDING' : 'FAILED'
        qq.items[idx].error = e.message
        qq.updatedAt = nowIso()
        if (!retryable) {
          qq.status = 'PAUSED'
          addHistory(d, {
            account: acc.username,
            operation: 'publish_media',
            result: 'ERRO',
            status: 'FAILED',
            httpStatus: ge?.httpStatus ?? null,
            metaCode: ge?.metaCode ?? null,
            error: e.message,
            detail: `Fila ${qq.name} · item ${idx + 1}/${qq.items.length}`,
          })
        }
        return qq
      })
      res.status(retryable ? 202 : 502).json({ queue: updated, error: e.message, retryable })
    }
  } catch (e) {
    next(e)
  }
})

// ── Agendamentos ─────────────────────────────────────────────────────────────

function sanitizeSchedule(body, existing = null) {
  return {
    id: existing?.id ?? newId('sched'),
    name: String(body.name ?? existing?.name ?? 'Agendamento').trim(),
    automationId: body.automationId ?? existing?.automationId ?? null,
    queueId: body.queueId ?? existing?.queueId ?? null,
    mediaUrl: body.mediaUrl ?? existing?.mediaUrl ?? null,
    mediaType: body.mediaType ?? existing?.mediaType ?? null,
    caption: body.caption ?? existing?.caption ?? null,
    runAt: Number(body.runAt ?? existing?.runAt ?? Date.now()),
    status: existing?.status ?? 'PENDING',
    createdAt: existing?.createdAt ?? nowIso(),
    updatedAt: nowIso(),
  }
}

router.get('/schedules', async (_req, res, next) => {
  try {
    const data = await readData()
    res.json({ schedules: Object.values(data.schedules).sort((a, b) => a.runAt - b.runAt) })
  } catch (e) {
    next(e)
  }
})

router.post('/schedules', async (req, res, next) => {
  try {
    const s = sanitizeSchedule(req.body ?? {})
    const data = await readData()
    const dup = Object.values(data.schedules).find(
      (x) => x.runAt === s.runAt && x.automationId === s.automationId && x.queueId === s.queueId && x.status === 'PENDING',
    )
    if (dup) return res.status(409).json({ error: 'Já existe um agendamento igual pendente.' })
    await mutate((d) => {
      d.schedules[s.id] = s
    })
    res.status(201).json({ schedule: s })
  } catch (e) {
    next(e)
  }
})

router.put('/schedules/:id', async (req, res, next) => {
  try {
    const data = await readData()
    const existing = data.schedules[req.params.id]
    if (!existing) return res.status(404).json({ error: 'Agendamento não encontrado.' })
    const s = sanitizeSchedule(req.body ?? {}, existing)
    await mutate((d) => {
      d.schedules[s.id] = s
    })
    res.json({ schedule: s })
  } catch (e) {
    next(e)
  }
})

router.delete('/schedules/:id', async (req, res, next) => {
  try {
    await mutate((d) => {
      delete d.schedules[req.params.id]
    })
    res.json({ ok: true })
  } catch (e) {
    next(e)
  }
})

// ── Histórico ────────────────────────────────────────────────────────────────

router.get('/history', async (req, res, next) => {
  try {
    const data = await readData()
    let items = data.history
    if (req.query.result) items = items.filter((h) => h.result === req.query.result)
    if (req.query.operation) items = items.filter((h) => h.operation === req.query.operation)
    const limit = Math.min(Number(req.query.limit) || 200, 500)
    res.json({ history: items.slice(0, limit) })
  } catch (e) {
    next(e)
  }
})

// ── Webhook oficial de comentários ───────────────────────────────────────────

/**
 * GET /api/socialbot/webhook/instagram
 *
 * Verificação inicial do webhook pela Meta. A Meta chama esta URL com
 * `hub.mode=subscribe`, `hub.verify_token` e `hub.challenge`; devolvemos o
 * challenge em texto puro quando o token confere.
 *
 * A variável `META_WEBHOOK_VERIFY_TOKEN` precisa ser EXATAMENTE igual ao token
 * de verificação cadastrado no Meta Developers (Webhooks → Instagram → Verify
 * token). O valor nunca é logado nem devolvido.
 *
 * Rota PÚBLICA: fica montada antes de qualquer middleware de sessão.
 */
export function verifyInstagramWebhook(req, res) {
  const expected = (process.env.META_WEBHOOK_VERIFY_TOKEN ?? '').trim()
  if (!expected) {
    return res.status(503).json({ error: 'Webhook não configurado (META_WEBHOOK_VERIFY_TOKEN ausente).' })
  }

  const mode = String(req.query['hub.mode'] ?? '')
  const token = String(req.query['hub.verify_token'] ?? '')
  const challenge = String(req.query['hub.challenge'] ?? '')

  if (mode !== 'subscribe') {
    return res.status(400).json({ error: 'Modo de verificação inválido.' })
  }

  // Comparação em tempo constante sobre digests de tamanho fixo: o tamanho do
  // token informado não vaza informação sobre o esperado.
  const a = crypto.createHash('sha256').update(token).digest()
  const b = crypto.createHash('sha256').update(expected).digest()
  if (!crypto.timingSafeEqual(a, b)) {
    return res.status(403).json({ error: 'Token de verificação inválido.' })
  }

  res.set('Cache-Control', 'no-store')
  res.type('text/plain').status(200).send(challenge)
}

/**
 * POST /api/socialbot/webhook/instagram
 *
 * A Meta envia eventos de comentário aqui. A assinatura `X-Hub-Signature-256`
 * é validada com o App Secret. Para cada comentário novo, as automações do
 * tipo `comment_reply` habilitadas são avaliadas: palavra-chave normalizada,
 * janela de horário, limite e deduplicação. A resposta pública é enviada pela
 * API oficial; a resposta privada só é tentada quando configurada.
 */
export async function handleInstagramWebhook(req, res) {
  const secret = (process.env.META_APP_SECRET ?? '').trim() || (process.env.INSTAGRAM_APP_SECRET ?? '').trim()
  if (!secret) return res.status(503).json({ error: 'Webhook não configurado (META_APP_SECRET ausente).' })

  const signature = String(req.headers['x-hub-signature-256'] ?? '')
  const raw = req.rawBody ?? Buffer.from(JSON.stringify(req.body ?? {}))
  const expected = 'sha256=' + crypto.createHmac('sha256', secret).update(raw).digest('hex')
  const a = Buffer.from(signature)
  const b = Buffer.from(expected)
  if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) {
    return res.status(401).json({ error: 'Assinatura inválida.' })
  }

  // Só eventos do Instagram são processados.
  if (req.body?.object !== 'instagram') {
    return res.json({ ok: true, processed: 0, ignored: 'object' })
  }

  const entries = Array.isArray(req.body?.entry) ? req.body.entry : []
  const data = await readData()
  const acc = await activeAccount(data)
  if (!acc) return res.json({ ok: true, processed: 0 })

  const token = decryptToken(acc.tokenEnc)
  if (!token) return res.json({ ok: true, processed: 0 })

  const moment = scheduleMoment()
  let processed = 0

  for (const entry of entries) {
    // Evento de outra conta (não conectada) é ignorado.
    if (String(entry?.id ?? '') !== String(acc.igUserId)) continue

    for (const change of entry?.changes ?? []) {
      if (change?.field !== 'comments') {
        // A API oficial de gerenciamento de comentários não entrega mensagens
        // diretas por este webhook. Registramos a ocorrência (sem responder)
        // para que a tela do app possa ser honesta sobre o que não é suportado.
        if (change?.field === 'messages') {
          await mutate((d) => {
            addHistory(d, {
              account: acc.username,
              operation: 'message_event',
              result: 'IGNORADO',
              status: 'UNSUPPORTED',
              detail: 'Evento de mensagem não é suportado pela API oficial usada aqui.',
            })
          })
        }
        continue
      }
      const value = change?.value ?? {}
      const commentId = String(value.id ?? '')
      const text = String(value.text ?? '')
      const mediaId = String(value.media?.id ?? '')
      if (!commentId) continue

      // Comentário do próprio perfil nunca recebe resposta automática.
      const author = String(value.from?.username ?? '').toLowerCase()
      const ownUsername = String(acc.username ?? '').toLowerCase()
      if (author && ownUsername && author === ownUsername) continue

      // Reserva atômica: a checagem e a gravação acontecem dentro do mesmo
      // mutate (serializado), então dois webhooks simultâneos do mesmo
      // comentário não conseguem passar os dois. Um evento que FALHOU pode ser
      // ree tentado (até 3 tentativas) porque a Meta reenvia o webhook.
      const reservation = await mutate((d) => {
        const prior = d.webhookEvents.find((e) => e.commentId === commentId)
        if (prior && prior.status !== 'FAILED') return null
        if (prior && (prior.attempts ?? 0) >= 3) return null

        const automations = Object.values(d.automations).filter(
          (x) => x.enabled && x.type === 'comment_reply',
        )
        let matched = null
        for (const auto of automations) {
          if (!isWithinScheduleWindow(auto, moment)) continue
          if (!(auto.keywords ?? []).some((k) => matchesKeyword(text, k, auto.matchMode))) continue

          // Limite diário e intervalo mínimo entre execuções.
          const run = d.automationRuns[auto.id] ?? { dateKey: moment.dateKey, count: 0, lastAt: 0 }
          if (run.dateKey !== moment.dateKey) {
            run.dateKey = moment.dateKey
            run.count = 0
          }
          const maxTasks = Number(auto.maxTasks ?? 20)
          if (maxTasks > 0 && run.count >= maxTasks) continue
          const intervalMs = Math.max(0, Number(auto.intervalSeconds ?? 60)) * 1000
          if (run.lastAt && Date.now() - run.lastAt < intervalMs) continue

          matched = auto
          break
        }

        if (prior) {
          prior.attempts = (prior.attempts ?? 0) + 1
          prior.status = matched ? 'PROCESSING' : 'IGNORED'
          prior.matchedAutomationId = matched?.id ?? null
          prior.replied = false
        } else {
          d.webhookEvents.unshift({
            id: newId('wh'),
            commentId,
            mediaId,
            text,
            username: value.from?.username ?? null,
            receivedAt: nowIso(),
            matchedAutomationId: matched?.id ?? null,
            replied: false,
            attempts: 1,
            status: matched ? 'PROCESSING' : 'IGNORED',
          })
        }
        if (d.webhookEvents.length > 500) d.webhookEvents.length = 500

        if (matched) {
          const run = d.automationRuns[matched.id] ?? { dateKey: moment.dateKey, count: 0, lastAt: 0 }
          run.count = (run.dateKey === moment.dateKey ? run.count : 0) + 1
          run.dateKey = moment.dateKey
          run.lastAt = Date.now()
          d.automationRuns[matched.id] = run
        }
        return { matched }
      })

      if (!reservation) continue
      const matched = reservation.matched

      if (matched) {
        try {
          if (matched.replyText) {
            const r = await replyToComment(commentId, token, matched.replyText)
            await mutate((d) => {
              const ev = d.webhookEvents.find((e) => e.commentId === commentId)
              if (ev) {
                ev.replied = true
                ev.status = 'REPLIED'
              }
              addHistory(d, {
                account: acc.username,
                operation: 'comment_reply',
                result: 'SUCESSO',
                status: 'REPLIED',
                externalId: r.replyId,
                detail: `Comentário ${commentId} · automação ${matched.name}`,
              })
            })
          }
          if (matched.privateReplyText) {
            try {
              await sendPrivateReply(commentId, token, matched.privateReplyText)
            } catch (e) {
              await mutate((d) => {
                addHistory(d, {
                  account: acc.username,
                  operation: 'private_reply',
                  result: 'ERRO',
                  status: 'FAILED',
                  error: e.message,
                  detail: `Comentário ${commentId}`,
                })
              })
            }
          }
          processed++
        } catch (e) {
          const ge = e instanceof GraphError ? e : null
          await mutate((d) => {
            const ev = d.webhookEvents.find((e) => e.commentId === commentId)
            if (ev) ev.status = 'FAILED'
            addHistory(d, {
              account: acc.username,
              operation: 'comment_reply',
              result: 'ERRO',
              status: 'FAILED',
              httpStatus: ge?.httpStatus ?? null,
              metaCode: ge?.metaCode ?? null,
              error: e.message,
              detail: `Comentário ${commentId}`,
            })
          })
        }
      }
    }
  }
  res.json({ ok: true, processed })
}

export { router as socialbotApiRouter }
