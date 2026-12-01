import { useEffect, useState } from 'react'
import { CheckIcon, InfoIcon } from './Icons'

/**
 * PAINEL ADMINISTRATIVO — os dois blocos novos.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * POR QUE EM ARQUIVO SEPARADO
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * `AdminPage.tsx` já tem ~1.900 linhas. Estes dois blocos são independentes do
 * resto do painel e só conversam com o backend por `api()`, que é passado como
 * prop. Ficam aqui para não engordar ainda mais o arquivo existente nem
 * arriscar o que já funciona.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * O QUE CADA UM FAZ
 * ══════════════════════════════════════════════════════════════════════════════
 *
 *   FreeTrialTab      → consulta e altera a duração do período gratuito.
 *   PlanChangePanel   → mostra a assinatura do cliente e troca o plano, com
 *                       confirmação e histórico.
 *
 * Nenhum dos dois decide nada sozinho: a validação e a gravação são do backend
 * (`routes/admin-extras.js`). A tela só mostra o que o servidor devolveu.
 */

type Api = (path: string, init?: RequestInit) => Promise<Record<string, unknown>>

/* ──────────────────────────────────────────────────────────────────────────
 * PERÍODO GRÁTIS
 * ────────────────────────────────────────────────────────────────────────── */

export function FreeTrialTab({ api, onChanged, onError }: {
  api: Api
  onChanged: (msg: string) => Promise<void>
  onError: (msg: string) => void
}) {
  const [days, setDays] = useState<number | null>(null)
  const [draft, setDraft] = useState('')
  const [min, setMin] = useState(1)
  const [max, setMax] = useState(365)
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState<string | null>(null)

  useEffect(() => {
    let alive = true
    api('/free-trial')
      .then((r) => {
        if (!alive) return
        const d = Number(r.days)
        setDays(Number.isFinite(d) ? d : null)
        setDraft(String(Number.isFinite(d) ? d : ''))
        if (Number(r.min)) setMin(Number(r.min))
        if (Number(r.max)) setMax(Number(r.max))
      })
      .catch((e) => alive && onError((e as Error).message))
    return () => {
      alive = false
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  async function save(e: React.FormEvent) {
    e.preventDefault()
    setErr(null)
    const n = Number(draft)
    if (!Number.isFinite(n) || n < min || n > max) {
      setErr(`Informe um número de dias entre ${min} e ${max}.`)
      return
    }
    setBusy(true)
    try {
      const r = await api('/free-trial', {
        method: 'PUT',
        body: JSON.stringify({ days: Math.round(n) }),
      })
      const d = Number(r.days)
      setDays(Number.isFinite(d) ? d : null)
      setDraft(String(Number.isFinite(d) ? d : ''))
      await onChanged(String(r.message ?? 'Período gratuito atualizado.'))
    } catch (e2) {
      setErr((e2 as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const changed = days !== null && Number(draft) !== days

  return (
    <div className="panel">
      <div className="panel-title">Período gratuito</div>
      <p className="panel-sub">
        Duração do acesso gratuito concedido por código. O valor é aplicado pelo backend — vale
        imediatamente para todos os códigos gerados a partir de agora, sem reiniciar o servidor.
        Assinaturas pagas e códigos já emitidos não são afetados.
      </p>

      <div className="alert alert--info" style={{ marginBottom: 16 }}>
        <InfoIcon size={18} />
        <span>
          Configuração atual: <strong>{days === null ? '—' : `${days} dia${days === 1 ? '' : 's'}`}</strong>
        </span>
      </div>

      <form onSubmit={save} style={{ display: 'flex', gap: 10, flexWrap: 'wrap', alignItems: 'flex-end' }}>
        <div className="field" style={{ margin: 0, minWidth: 160 }}>
          <label htmlFor="free-trial-days">Duração (dias)</label>
          <input
            id="free-trial-days"
            className="input"
            type="number"
            min={min}
            max={max}
            step={1}
            value={draft}
            onChange={(e) => setDraft(e.target.value)}
          />
          <p className="field-hint">
            Entre {min} e {max} dias. O padrão do sistema é 7.
          </p>
        </div>

        <button className="btn btn--primary btn--sm" type="submit" disabled={busy || !changed}>
          <CheckIcon size={15} /> {busy ? 'Salvando…' : 'Salvar'}
        </button>

        {days !== null && Number(draft) !== days && (
          <button
            className="btn btn--ghost btn--sm"
            type="button"
            onClick={() => setDraft(String(days))}
            disabled={busy}
          >
            Desfazer
          </button>
        )}
      </form>

      {err && (
        <div className="alert alert--error" style={{ marginTop: 14 }}>
          <InfoIcon size={18} />
          <span>{err}</span>
        </div>
      )}
    </div>
  )
}

/* ──────────────────────────────────────────────────────────────────────────
 * TROCA DE PLANO DO CLIENTE
 * ────────────────────────────────────────────────────────────────────────── */

type Subscription = {
  kind: 'plan' | 'trial' | 'none'
  plan_code: string | null
  plan_name: string
  quality_label: string | null
  max_height: number | null
  started_at: string | null
  expires_at: string | null
  total_days: number
  used_days: number
  remaining_days: number
  expired: boolean
}

type HistoryEntry = {
  at: string
  admin_email: string | null
  from_plan: string | null
  to_plan: string
  mode: string
  remaining_days: number
  previous_expires_at: string | null
  new_expires_at: string
  total_days: number
}

const PLAN_LABEL: Record<string, string> = { basico: 'Básico', standard: 'Médio', premium: 'Premium' }

function fmtDate(iso: string | null) {
  if (!iso) return '—'
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? '—' : d.toLocaleDateString('pt-BR')
}

export function PlanChangePanel({ userId, api, onChanged, onError }: {
  userId: string
  api: Api
  onChanged: (msg: string) => Promise<void>
  onError: (msg: string) => void
}) {
  const [sub, setSub] = useState<Subscription | null>(null)
  const [history, setHistory] = useState<HistoryEntry[]>([])
  const [loading, setLoading] = useState(true)
  const [newPlan, setNewPlan] = useState('')
  const [mode, setMode] = useState<'full' | 'keep_remaining'>('full')
  const [confirming, setConfirming] = useState(false)
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState<string | null>(null)

  async function load() {
    setLoading(true)
    try {
      const r = (await api(`/users/${userId}/subscription`)) as {
        subscription?: Subscription
        history?: HistoryEntry[]
      }
      setSub(r.subscription ?? null)
      setHistory(r.history ?? [])
      if (r.subscription?.plan_code) setNewPlan(r.subscription.plan_code)
    } catch (e) {
      onError((e as Error).message)
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    void load()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [userId])

  /**
   * "Manter dias restantes" só faz sentido com período válido.
   * Assinatura vencida ou sem plano → a opção fica desabilitada, e o backend
   * também recusa (409) se alguém tentar por outro caminho.
   */
  const canKeep = Boolean(sub && sub.remaining_days > 0 && !sub.expired)

  async function apply() {
    setBusy(true)
    setErr(null)
    try {
      const r = (await api(`/users/${userId}/change-plan`, {
        method: 'POST',
        body: JSON.stringify({ plan_code: newPlan, mode, confirm: true }),
      })) as { message?: string; after?: Subscription }
      setConfirming(false)
      if (r.after) setSub(r.after)
      await load()
      await onChanged(String(r.message ?? 'Plano alterado.'))
    } catch (e) {
      setErr((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  if (loading) return <div className="skeleton" style={{ height: 90, marginTop: 12 }} />
  if (!sub) return null

  const previewExpires =
    mode === 'full'
      ? new Date(Date.now() + 30 * 86400000).toISOString()
      : sub.expires_at

  return (
    <div
      style={{
        flexBasis: '100%',
        borderTop: '1px solid rgba(255,255,255,.08)',
        paddingTop: 14,
        marginTop: 6,
      }}
    >
      <div className="panel-title" style={{ fontSize: '0.95rem', marginBottom: 8 }}>
        Assinatura do cliente
      </div>

      {/* ── Dados da assinatura ─────────────────────────────────────────── */}
      <div
        className="grid"
        style={{ gridTemplateColumns: 'repeat(auto-fit,minmax(120px,1fr))', gap: 10, marginBottom: 14 }}
      >
        {[
          ['Plano atual', sub.plan_name],
          ['Início', fmtDate(sub.started_at)],
          ['Vencimento', fmtDate(sub.expires_at)],
          ['Total de dias', String(sub.total_days)],
          ['Dias usados', String(sub.used_days)],
          ['Dias restantes', String(sub.remaining_days)],
        ].map(([label, value]) => (
          <div key={label} className="panel" style={{ padding: '10px 12px', margin: 0 }}>
            <div style={{ fontSize: '0.7rem', textTransform: 'uppercase', opacity: 0.6, letterSpacing: '.04em' }}>
              {label}
            </div>
            <div style={{ fontWeight: 700, marginTop: 2 }}>{value}</div>
          </div>
        ))}
      </div>

      {sub.quality_label && (
        <p className="field-hint" style={{ marginBottom: 12 }}>
          Qualidade prioritária deste plano: <strong>{sub.quality_label}</strong>
          {sub.max_height ? ` (até ${sub.max_height}p)` : ''} — sempre a melhor disponível no título.
        </p>
      )}

      {/* ── Formulário de troca ─────────────────────────────────────────── */}
      <div style={{ display: 'flex', gap: 10, flexWrap: 'wrap', alignItems: 'flex-end' }}>
        <div className="field" style={{ margin: 0, minWidth: 140 }}>
          <label htmlFor={`newplan-${userId}`}>Novo plano</label>
          <select
            id={`newplan-${userId}`}
            className="input"
            value={newPlan}
            onChange={(e) => {
              setNewPlan(e.target.value)
              setConfirming(false)
            }}
          >
            <option value="">Selecione…</option>
            <option value="basico">Básico (720p)</option>
            <option value="standard">Médio (1080p)</option>
            <option value="premium">Premium (4K)</option>
          </select>
        </div>

        <div className="field" style={{ margin: 0, minWidth: 240 }}>
          <label htmlFor={`mode-${userId}`}>Tipo de alteração</label>
          <select
            id={`mode-${userId}`}
            className="input"
            value={mode}
            onChange={(e) => {
              setMode(e.target.value as 'full' | 'keep_remaining')
              setConfirming(false)
            }}
          >
            <option value="full">Trocar plano e conceder 30 dias completos</option>
            <option value="keep_remaining" disabled={!canKeep}>
              Trocar plano mantendo os dias restantes
              {!canKeep ? ' (sem período válido)' : ''}
            </option>
          </select>
        </div>

        <button
          className="btn btn--primary btn--sm"
          type="button"
          disabled={!newPlan || busy}
          onClick={() => setConfirming(true)}
        >
          Revisar alteração
        </button>
      </div>

      {/* ── Confirmação ─────────────────────────────────────────────────── */}
      {confirming && (
        <div className="alert alert--info" style={{ marginTop: 14, alignItems: 'flex-start' }}>
          <InfoIcon size={18} />
          <div style={{ flex: 1 }}>
            <div style={{ fontWeight: 700, marginBottom: 6 }}>Confirmar alteração de plano</div>
            <div style={{ fontSize: '0.88rem', lineHeight: 1.7 }}>
              Plano anterior: <strong>{sub.plan_name}</strong>
              <br />
              Novo plano: <strong>{PLAN_LABEL[newPlan] ?? newPlan}</strong>
              <br />
              Tipo: <strong>
                {mode === 'full' ? 'Conceder 30 dias completos' : 'Manter os dias restantes'}
              </strong>
              <br />
              Dias restantes hoje: <strong>{sub.remaining_days}</strong>
              <br />
              Novo vencimento: <strong>{fmtDate(previewExpires)}</strong>
            </div>
            <div style={{ display: 'flex', gap: 8, marginTop: 12 }}>
              <button className="btn btn--primary btn--sm" onClick={() => void apply()} disabled={busy}>
                <CheckIcon size={15} /> {busy ? 'Aplicando…' : 'Confirmar'}
              </button>
              <button
                className="btn btn--ghost btn--sm"
                onClick={() => setConfirming(false)}
                disabled={busy}
              >
                Cancelar
              </button>
            </div>
          </div>
        </div>
      )}

      {err && (
        <div className="alert alert--error" style={{ marginTop: 12 }}>
          <InfoIcon size={18} />
          <span>{err}</span>
        </div>
      )}

      {/* ── Histórico ───────────────────────────────────────────────────── */}
      {history.length > 0 && (
        <details style={{ marginTop: 14 }}>
          <summary style={{ cursor: 'pointer', fontSize: '0.85rem', opacity: 0.8 }}>
            Histórico de alterações ({history.length})
          </summary>
          <div style={{ marginTop: 8, fontSize: '0.82rem', lineHeight: 1.8 }}>
            {history.map((h, i) => (
              <div key={`${h.at}-${i}`} style={{ borderTop: '1px solid rgba(255,255,255,.06)', paddingTop: 6 }}>
                <strong>{fmtDate(h.at)}</strong> — {PLAN_LABEL[h.from_plan ?? ''] ?? h.from_plan ?? 'sem plano'} →{' '}
                <strong>{PLAN_LABEL[h.to_plan] ?? h.to_plan}</strong> ·{' '}
                {h.mode === 'full' ? '30 dias completos' : `manteve ${h.remaining_days} dia(s)`} · vencimento{' '}
                {fmtDate(h.previous_expires_at)} → {fmtDate(h.new_expires_at)}
                {h.admin_email ? ` · por ${h.admin_email}` : ''}
              </div>
            ))}
          </div>
        </details>
      )}
    </div>
  )
}
