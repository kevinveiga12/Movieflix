import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { useAuth } from '../context/AuthContext'
import { PasswordField } from '../components/PasswordField'
import { CheckIcon, KeyIcon, XIcon, UserIcon } from '../components/Icons'

/**
 * ── CONFIGURAÇÃO DO ACESSO DO SOCIAL BOT PRO ────────────────────────────────
 *
 * Página exclusiva do administrador MovieFlix. Define o usuário e a senha do
 * login próprio do app Android (POST /api/socialbot/login).
 *
 * O backend gera o hash scrypt (mesmo formato de scripts/socialbot-hash.mjs),
 * grava no store local e persiste SOCIALBOT_ADMIN_USER +
 * SOCIALBOT_ADMIN_PASSWORD_HASH na configuração de ambiente da Velixir.
 *
 * A senha em texto puro nunca é gravada, logada nem devolvida pelo servidor.
 */

interface AccessInfo {
  configured: boolean
  username: string | null
  updatedAt: string | null
  persistent: boolean
}

export function SocialBotAccessPage() {
  const { user, profile, loading, session } = useAuth()
  const token = session?.access_token

  const [info, setInfo] = useState<AccessInfo | null>(null)
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [success, setSuccess] = useState<string | null>(null)
  const [persistNote, setPersistNote] = useState<string | null>(null)
  const [approvalUrl, setApprovalUrl] = useState<string | null>(null)

  useEffect(() => {
    if (!token || !profile?.is_admin) return
    fetch('/api/admin/socialbot/access', {
      headers: { Authorization: `Bearer ${token}` },
      cache: 'no-store',
    })
      .then(async (r) => {
        const d = await r.json().catch(() => ({}))
        if (!r.ok) throw new Error(d.error ?? `Erro ${r.status}`)
        setInfo(d as AccessInfo)
        if (d.username) setUsername(d.username)
      })
      .catch((e) => setError((e as Error).message))
  }, [token, profile?.is_admin])

  async function onSubmit(e: React.FormEvent) {
    e.preventDefault()
    setError(null)
    setSuccess(null)
    setPersistNote(null)
    setApprovalUrl(null)

    if (password.length < 8) {
      setError('A senha precisa ter pelo menos 8 caracteres.')
      return
    }
    if (password !== confirmPassword) {
      setError('As senhas não conferem.')
      return
    }

    setBusy(true)
    try {
      const res = await fetch('/api/admin/socialbot/access', {
        method: 'POST',
        headers: {
          Authorization: `Bearer ${token}`,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({ username: username.trim(), password, confirmPassword }),
      })
      const d = await res.json().catch(() => ({}))
      if (!res.ok) throw new Error(d.error ?? `Erro ${res.status}`)

      setSuccess(
        `Acesso configurado para "${d.username}". O login do Social Bot PRO já está pronto para uso.`,
      )
      if (!d.persistent) {
        setPersistNote(
          d.persistError ??
            'A configuração vale neste servidor, mas não foi possível persistir na Velixir.',
        )
        if (d.approvalUrl) setApprovalUrl(d.approvalUrl)
      }
      setInfo((prev) => ({
        configured: true,
        username: d.username,
        updatedAt: d.updatedAt,
        persistent: Boolean(d.persistent),
      }))
      // Limpa os campos de senha da memória do componente.
      setPassword('')
      setConfirmPassword('')
    } catch (err) {
      setError((err as Error).message)
    } finally {
      setBusy(false)
    }
  }

  if (loading) {
    return (
      <div className="page">
        <div className="spinner-page">
          <div className="player-spinner" />
        </div>
      </div>
    )
  }

  if (!user) {
    return (
      <div className="page">
        <div className="empty">
          <div className="empty-icon">
            <UserIcon size={30} />
          </div>
          <h3>Entre para acessar o painel</h3>
          <p>Esta página exige uma conta com permissão de administrador.</p>
          <Link to="/login" className="btn btn--primary">
            Entrar
          </Link>
        </div>
      </div>
    )
  }

  if (!profile?.is_admin) {
    return (
      <div className="page">
        <div className="empty">
          <div className="empty-icon">
            <XIcon size={30} />
          </div>
          <h3>Acesso restrito</h3>
          <p>A permissão de administrador é verificada no servidor.</p>
          <Link to="/" className="btn btn--outline">
            Voltar ao início
          </Link>
        </div>
      </div>
    )
  }

  return (
    <div className="page" style={{ paddingTop: 32, maxWidth: 720 }}>
      <div className="section-head">
        <h1 className="section-title" style={{ fontSize: 'clamp(1.4rem,2.4vw,2rem)' }}>
          Configurar acesso do Social Bot
        </h1>
        <span className="badge badge--red">Administrador</span>
      </div>

      <div className="panel">
        <div className="panel-title">
          <KeyIcon size={18} /> Acesso do MovieFlix Social Bot PRO
        </div>
        <p className="panel-sub">
          Defina o usuário e a senha usados para entrar no aplicativo Android. A senha é
          convertida em hash scrypt no servidor e nunca é armazenada em texto puro.
        </p>

        {info?.configured && (
          <p className="muted" style={{ fontSize: '0.82rem', marginTop: 0 }}>
            Acesso atual: <strong>{info.username}</strong>
            {info.updatedAt
              ? ` · atualizado em ${new Date(info.updatedAt).toLocaleString('pt-BR')}`
              : ''}
            {info.persistent ? ' · persistido na Velixir' : ' · apenas neste servidor'}
          </p>
        )}

        {error && (
          <div className="alert alert--error" style={{ marginTop: 12 }}>
            {error}
          </div>
        )}
        {success && (
          <div className="alert alert--success" style={{ marginTop: 12 }}>
            <CheckIcon size={17} />
            <span>{success}</span>
          </div>
        )}
        {persistNote && (
          <div className="alert alert--error" style={{ marginTop: 12 }}>
            <span>
              {persistNote}
              {approvalUrl && (
                <>
                  {' '}
                  <a href={approvalUrl} target="_blank" rel="noreferrer">
                    Abrir aprovação na Velixir
                  </a>
                </>
              )}
            </span>
          </div>
        )}

        <form onSubmit={onSubmit} style={{ marginTop: 16 }}>
          <div className="field">
            <label htmlFor="sb-username">Usuário administrativo</label>
            <input
              id="sb-username"
              className="input"
              type="text"
              autoComplete="username"
              required
              minLength={3}
              maxLength={64}
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              placeholder="ex.: movieflixplaybr"
            />
          </div>

          <PasswordField
            id="sb-password"
            label="Senha nova"
            value={password}
            onChange={setPassword}
            autoComplete="new-password"
            hint="Mínimo de 8 caracteres."
          />

          <PasswordField
            id="sb-confirm"
            label="Confirmar senha"
            value={confirmPassword}
            onChange={setConfirmPassword}
            autoComplete="new-password"
          />

          <button
            className="btn btn--primary btn--lg"
            type="submit"
            disabled={busy}
            style={{ marginTop: 8 }}
          >
            {busy ? 'Gerando e salvando…' : 'GERAR E SALVAR ACESSO'}
          </button>
        </form>

        <p className="muted" style={{ marginTop: 16, marginBottom: 0, fontSize: '0.78rem' }}>
          Ao salvar, o servidor gera o hash scrypt, grava a configuração usada pelo login do
          Social Bot e confirma que a autenticação está pronta. A senha original não é
          armazenada, exibida em logs nem devolvida ao navegador.
        </p>
      </div>

      <div className="inline" style={{ marginTop: 16 }}>
        <Link to="/admin" className="btn btn--outline">
          ← Voltar ao painel
        </Link>
      </div>
    </div>
  )
}
