import { Router } from 'express'
import rateLimit from 'express-rate-limit'
import { bearer, resolveUser, accessState } from '../lib/entitlement.js'
import { probeTitleQuality } from '../lib/quality-probe.js'
import {
  qualityForAccess,
  selectVariantForPlan,
  qualityLabelForHeight,
  maxHeightForPlan,
} from '../lib/video-quality.js'

/**
 * QUALIDADE REAL DO TÍTULO — o que a sinopse mostra.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * O QUE ESTE ENDPOINT RESOLVE
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * A sinopse precisa dizer "QUALIDADE DO VÍDEO: 1080p" — e esse número tem de ser
 * o da versão que o sistema REALMENTE vai reproduzir para aquele plano, não o
 * que o fornecedor escreveu no nome do arquivo.
 *
 * O caminho é o mesmo da reprodução:
 *
 *   1. resolve a fonte do título (o mesmo `resolveDirectStreamDetailed` que o
 *      player usa);
 *   2. lê o manifesto mestre da fonte e extrai as variantes REAIS
 *      (`#EXT-X-STREAM-INF:...RESOLUTION=WxH`);
 *   3. escolhe a variante pela preferência do plano (720p / 1080p / 4K), com
 *      fallback para a melhor disponível;
 *   4. devolve o rótulo da altura ESCOLHIDA.
 *
 * Se não for possível verificar com segurança (fonte sem manifesto, host fora,
 * timeout), devolve `verified: false` e o rótulo neutro "Qualidade não
 * verificada" — nunca um chute.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * CACHE
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * A sondagem faz uma requisição HTTP ao CDN do provedor. A sinopse é aberta
 * muitas vezes, então o resultado é guardado em memória por 10 minutos, por
 * título+episódio. O cache guarda as VARIANTES (dado objetivo da fonte), não a
 * escolha — a escolha depende do plano e é recalculada a cada pedido, para que
 * um upgrade/downgrade apareça na hora.
 */

const router = Router()

const limiter = rateLimit({
  windowMs: 60_000,
  limit: 90,
  standardHeaders: 'draft-7',
  legacyHeaders: false,
  message: { error: 'Muitas consultas. Aguarde um instante.' },
})

/**
 * GET /api/quality/:tmdbId?season=&episode=
 *
 * Público (não exige login): a sinopse é visível antes de entrar. Não devolve
 * URL de stream nem dado sensível — só a resolução.
 *
 * Resposta:
 *   {
 *     verified: boolean,
 *     label: "1080p" | "4K" | "720p" | "Qualidade não verificada",
 *     height: number,          // altura escolhida (0 = desconhecida)
 *     available: [720, 1080],  // alturas reais que a fonte oferece
 *     plan: { code, name, preferred_height },
 *     reason: string|null,
 *   }
 */
router.get('/quality/:tmdbId', limiter, async (req, res, next) => {
  try {
    const tmdbId = String(req.params.tmdbId ?? '').trim()
    if (!/^\d+$/.test(tmdbId)) {
      return res.status(400).json({ error: 'ID inválido.' })
    }

    const season = req.query.season != null ? Number(req.query.season) : null
    const episode = req.query.episode != null ? Number(req.query.episode) : null

    /**
     * Plano do usuário — quando há sessão.
     *
     * Sem sessão (visitante na sinopse), usamos o piso (Básico/720p): é o que
     * um visitante veria ao entrar sem plano. Não é uma promessa de acesso, é
     * só a resolução que a sinopse mostra antes do login.
     */
    let access = null
    const token = bearer(req)
    if (token) {
      const resolved = await resolveUser(token)
      if (!resolved.error) access = accessState(resolved.user)
    }

    const quality = qualityForAccess(access)
    const planCode = quality.plan_code ?? 'basico'

    const probe = await probeTitleQuality({ tmdbId, season, episode })

    if (!probe.ok || !probe.isMaster || !probe.variants.length) {
      /**
       * Não foi possível verificar com segurança.
       *
       * Devolvemos o rótulo NEUTRO — o pedido é explícito: não inventar uma
       * qualidade. `available` fica vazio porque não sabemos.
       */
      return res.json({
        verified: false,
        label: 'Qualidade não verificada',
        height: 0,
        available: [],
        plan: {
          code: quality.plan_code,
          name: quality.plan_name,
          preferred_height: maxHeightForPlan(planCode),
        },
        reason: probe.reason ?? 'unverified',
      })
    }

    const chosen = selectVariantForPlan(probe.variants, planCode)
    const height = chosen?.height ?? 0
    const available = [...new Set(probe.variants.map((v) => v.height).filter((h) => h > 0))].sort(
      (a, b) => a - b,
    )

    res.json({
      verified: height > 0,
      label: qualityLabelForHeight(height),
      height,
      available,
      plan: {
        code: quality.plan_code,
        name: quality.plan_name,
        preferred_height: maxHeightForPlan(planCode),
      },
      reason: null,
    })
  } catch (e) {
    next(e)
  }
})

export { router as qualityRouter }
