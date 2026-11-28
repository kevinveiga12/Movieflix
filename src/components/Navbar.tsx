import { Link, useLocation, useNavigate } from 'react-router-dom'
import { useEffect, useState } from 'react'
import { useAuth } from '../context/AuthContext'
import { fetchLiveAccess } from '../lib/liveTv'
import { SearchIcon, HomeIcon, FilmIcon, TvIcon, HeartIcon, ClockIcon, UserIcon, DownloadIcon } from './Icons'

const LINKS = [
  { to: '/', label: 'Início', icon: HomeIcon },
  { to: '/filmes', label: 'Filmes', icon: FilmIcon },
  { to: '/series', label: 'Séries', icon: TvIcon },
  { to: '/favoritos', label: 'Favoritos', icon: HeartIcon },
  { to: '/historico', label: 'Histórico', icon: ClockIcon },
  { to: '/planos', label: 'Planos', icon: UserIcon },
]

/**
 * Aba da TV ao vivo.
 *
 * Só entra na lista quando o SERVIDOR diz que este usuário pode ver. A
 * pergunta é feita uma vez por sessão (e de novo quando a conta muda).
 *
 * Isto é interface, não segurança: quem digitar /tv-ao-vivo na barra de
 * endereço cai na página, que também consulta o servidor e recusa. E as rotas
 * de canais e de vídeo devolvem 403 sem autorização.
 */
function useLiveTvVisible() {
  const { user } = useAuth()
  const [visible, setVisible] = useState(false)

  useEffect(() => {
    let cancelled = false
    if (!user) {
      setVisible(false)
      return
    }
    fetchLiveAccess()
      .then((a) => {
        if (!cancelled) setVisible(Boolean(a?.allowed))
      })
      .catch(() => {
        if (!cancelled) setVisible(false)
      })
    return () => {
      cancelled = true
    }
  }, [user?.id])

  return visible
}

export function Navbar() {
  const { pathname } = useLocation()
  const navigate = useNavigate()
  const { user, profile } = useAuth()
  const [scrolled, setScrolled] = useState(false)
  const liveVisible = useLiveTvVisible()

  // A aba da TV ao vivo entra depois de Séries, e só para quem tem acesso.
  const links = liveVisible
    ? [
        ...LINKS.slice(0, 3),
        { to: '/tv-ao-vivo', label: 'TV ao vivo', icon: TvIcon },
        ...LINKS.slice(3),
      ]
    : LINKS

  useEffect(() => {
    const onScroll = () => setScrolled(window.scrollY > 24)
    onScroll()
    window.addEventListener('scroll', onScroll, { passive: true })
    return () => window.removeEventListener('scroll', onScroll)
  }, [])

  const isHome = pathname === '/'
  const transparent = isHome && !scrolled

  const initial = (profile?.name || user?.email || '?').trim().charAt(0).toUpperCase()

  return (
    <>
      <nav className={`nav ${transparent ? 'nav--transparent' : ''}`}>
        <Link to="/" className="nav-brand" aria-label="MovieFlix — início">
          <img src="/icon-192.png" alt="" />
          <span className="brand-word">MovieFlix</span>
        </Link>

        <div className="nav-links">
          {links.map((l) => (
            <Link
              key={l.to}
              to={l.to}
              className={`nav-link ${pathname === l.to ? 'active' : ''}`}
            >
              {l.label}
            </Link>
          ))}
        </div>

        <div className="nav-actions">
          <button
            className="icon-btn"
            onClick={() => navigate('/pesquisa')}
            aria-label="Pesquisar"
            title="Pesquisar"
          >
            <SearchIcon size={20} />
          </button>
          <Link to="/baixar-app" className="icon-btn" aria-label="Baixar apps" title="Baixar apps">
            <DownloadIcon size={19} />
          </Link>
          {user ? (
            <Link to="/perfil" className="avatar-btn" aria-label="Minha conta" title="Minha conta">
              {initial}
            </Link>
          ) : (
            <Link to="/login" className="btn btn--primary btn--sm">
              Entrar
            </Link>
          )}
        </div>
      </nav>

      <nav className="mobile-nav" aria-label="Navegação principal">
        {links.map((l) => {
          const Icon = l.icon
          return (
            <Link key={l.to} to={l.to} className={pathname === l.to ? 'active' : ''}>
              <Icon size={20} />
              <span>{l.label}</span>
            </Link>
          )
        })}
        <Link to={user ? '/perfil' : '/login'} className={pathname === '/perfil' ? 'active' : ''}>
          <UserIcon size={20} />
          <span>{user ? 'Conta' : 'Entrar'}</span>
        </Link>
      </nav>
    </>
  )
}
