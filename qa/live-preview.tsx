/**
 * HARNESS DE VERIFICAÇÃO VISUAL — TV AO VIVO.
 *
 * Monta o componente REAL (`LiveTvPage`) com `fetch` mockado, para conferir
 * layout de cards, categorias e busca sem precisar de sessão Supabase.
 *
 * Não faz parte do app: fica em `qa/` e não é importado por nada em `src/`.
 */
import { createRoot } from 'react-dom/client'
import { MemoryRouter } from 'react-router-dom'
import { LiveTvPage } from '../src/pages/LiveTvPage'
import '../src/styles/global.css'

const CATEGORIES = [
  { code: 'abertos', label: 'Canais abertos' },
  { code: 'esportes', label: 'Esportes' },
  { code: 'futebol', label: 'Futebol' },
  { code: 'noticias', label: 'Notícias' },
  { code: 'filmes', label: 'Filmes' },
  { code: 'series', label: 'Séries' },
  { code: 'musica', label: 'Música' },
  { code: 'infantis', label: 'Infantil' },
  { code: 'documentarios', label: 'Documentários' },
  { code: 'variedades', label: 'Variedades' },
]

const LOGO = (t: string) =>
  `data:image/svg+xml;utf8,${encodeURIComponent(
    `<svg xmlns="http://www.w3.org/2000/svg" width="200" height="120"><rect width="200" height="120" fill="#1b1b22"/><text x="100" y="68" font-family="Arial" font-size="22" font-weight="bold" fill="#f4f4f6" text-anchor="middle">${t}</text></svg>`,
  )}`

const CHANNELS = [
  { id: 'sbt-interior', name: 'SBT Interior', category: 'abertos', logo: LOGO('SBT'), description: 'Afiliada SBT no interior paulista.', status: 'aprovada', source: 'catálogo importado', live: true, playable: true, officialUrl: '' },
  { id: 'record', name: 'Record', category: 'abertos', logo: LOGO('RECORD'), description: 'Record TV. Jornalismo e entretenimento.', status: 'aprovada', source: 'catálogo importado', live: true, playable: true, officialUrl: '' },
  { id: 'sbt-news', name: 'SBT News', category: 'noticias', logo: LOGO('SBT NEWS'), description: 'Jornalismo 24 horas do SBT.', status: 'aprovada', source: 'catálogo importado', live: true, playable: true, officialUrl: '' },
  { id: 'cnn-brasil', name: 'CNN Brasil', category: 'noticias', logo: LOGO('CNN'), description: 'Notícias nacionais e internacionais.', status: 'aprovada', source: 'catálogo importado', live: true, playable: true, officialUrl: '' },
  { id: 'nickelodeon', name: 'Nickelodeon', category: 'infantis', logo: LOGO('NICK'), description: 'Desenhos e programação infantil.', status: 'aprovada', source: 'catálogo importado', live: true, playable: true, officialUrl: '' },
  { id: 'red-bull-tv-br', name: 'Red Bull TV', category: 'esportes', logo: LOGO('RED BULL'), description: 'Esportes radicais e automobilismo.', status: 'aprovada', source: 'catálogo importado', live: true, playable: true, officialUrl: '' },
  { id: 'f1-channel', name: 'F1 Channel', category: 'futebol', logo: LOGO('F1'), description: 'Canal de automobilismo.', status: 'aprovada', source: 'catálogo importado', live: true, playable: true, officialUrl: '' },
  { id: 'filmrise', name: 'FilmRise', category: 'filmes', logo: LOGO('FILMRISE'), description: 'Filmes e séries gratuitos.', status: 'aprovada', source: 'catálogo importado', live: true, playable: true, officialUrl: '' },
  { id: 'tv-brasil', name: 'TV Brasil', category: 'abertos', logo: LOGO('TV BRASIL'), description: 'Emissora pública federal (EBC).', status: 'aprovada', source: 'EBC (oficial)', live: true, playable: true, officialUrl: '' },
  { id: 'globo', name: 'Globo', category: 'abertos', logo: LOGO('GLOBO'), description: 'Sinal apenas no Globoplay.', status: 'pendente', source: 'Globo (oficial)', live: true, playable: false, officialUrl: 'https://globoplay.globo.com/ao-vivo/' },
  { id: 'tv-cultura', name: 'TV Cultura', category: 'variedades', logo: LOGO('CULTURA'), description: 'Cultura, educação e infantis.', status: 'aprovada', source: 'Fundação Padre Anchieta', live: true, playable: true, officialUrl: '' },
  { id: 'discovery', name: 'Discovery', category: 'documentarios', logo: LOGO('DISCOVERY'), description: 'Natureza, ciência e história.', status: 'aprovada', source: 'catálogo importado', live: true, playable: true, officialUrl: '' },
]

const realFetch = window.fetch.bind(window)
window.fetch = async (input: RequestInfo | URL, init?: RequestInit) => {
  const url = typeof input === 'string' ? input : input.toString()
  if (url.includes('/api/live-tv/access')) {
    return new Response(
      JSON.stringify({ allowed: true, mode: 'public', reason: 'public', owner: false }),
      { status: 200, headers: { 'Content-Type': 'application/json' } },
    )
  }
  if (url.includes('/api/live-tv/channels')) {
    return new Response(
      JSON.stringify({ mode: 'public', categories: CATEGORIES, channels: CHANNELS }),
      { status: 200, headers: { 'Content-Type': 'application/json' } },
    )
  }
  return realFetch(input, init)
}

// Sessão falsa: o componente só olha `user?.id` para refazer o fetch.
const fakeSession = { access_token: 'preview' }
const origGetSession = (window as unknown as { __sb?: unknown }).__sb

createRoot(document.getElementById('root')!).render(
  <MemoryRouter>
    <LiveTvPage />
  </MemoryRouter>,
)

void fakeSession
void origGetSession
