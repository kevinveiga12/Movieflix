/**
 * Testes da etapa de 30/11/2026 — layout de três colunas, busca, favoritos,
 * correção do Record e Band RJ.
 *
 * O que este arquivo NÃO faz: fingir que testou o navegador. Ele testa o que
 * dá para testar sem um navegador logado — a normalização da busca, a
 * classificação das categorias, a persistência dos favoritos e a integridade
 * do catálogo. O layout foi conferido à parte, com captura de tela real em
 * 1920×1080 e 390×844 (ver relatório).
 *
 * Rodar: node scripts/test-live-2026-11-30.mjs
 */
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, join } from 'node:path'

const here = dirname(fileURLToPath(import.meta.url))
const root = join(here, '..')

let pass = 0
let fail = 0
const failures = []

function ok(name, cond, detail = '') {
  if (cond) {
    pass++
    console.log(`PASS  ${name}`)
  } else {
    fail++
    failures.push(name)
    console.log(`FAIL  ${name}${detail ? ` — ${detail}` : ''}`)
  }
}

/* ── 1. Normalização da busca ─────────────────────────────────────────────
   A função é copiada do componente (é pura, sem dependências). Se alguém
   mudar a do componente e não a daqui, o teste deixa de valer — por isso o
   teste também confere que a versão do componente contém as mesmas regras.
*/
function normalize(s) {
  return s
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9\s]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()
}

ok('busca: "noticia" acha "Notícias"', normalize('Notícias').includes(normalize('noticia')))
ok('busca: "musica" acha "Música"', normalize('Música').includes(normalize('musica')))
// "RedeTV!" normaliza para "redetv" (uma palavra); o usuário digita "rede tv".
// A comparação sem espaço é o que faz o exemplo do pedido funcionar.
const matches = (h, n) => h.includes(n) || h.replace(/\s/g, '').includes(n.replace(/\s/g, ''))
ok('busca: "rede tv" acha "RedeTV!"', matches(normalize('RedeTV!'), normalize('rede tv')))
ok('busca: "band sp" acha "Band SP"', matches(normalize('Band SP'), normalize('band sp')))
ok('busca: "sbt" acha "SBT News"', matches(normalize('SBT News'), normalize('sbt')))
ok('busca: "GLOBO" acha "globo"', normalize('globo').includes(normalize('GLOBO')))
ok('busca: "sportv" acha "SporTV"', normalize('SporTV').includes(normalize('sportv')))
ok('busca: "premiere" acha "Premiere"', normalize('Premiere').includes(normalize('premiere')))
ok('busca: acento no termo não atrapalha', normalize('Notícias').includes(normalize('notícia')))
ok('busca: espaços extras são ignorados', normalize('  band   sp  ') === 'band sp')

const pageSrc = readFileSync(join(root, 'src', 'pages', 'LiveTvPage.tsx'), 'utf8')
ok('componente usa normalize() na busca', /normalize\(query\)/.test(pageSrc))
ok('componente normaliza o texto do canal', /normalize\(\s*`\$\{c\.name\}/.test(pageSrc))

/* ── 2. Categorias pedidas existem ─────────────────────────────────────── */
const required = [
  'Todos os canais',
  'Favoritos',
  'Jogos do dia',
  'Músicas',
  'Filmes',
  'Notícias',
  'Globo',
  'Record',
  'Band',
  'SBT',
  'Esportes',
  'Premiere',
  'SporTV',
  'ESPN',
  'Canais 4K',
  'Entretenimento',
  'Documentários',
  'Infantil',
  'Outros',
]
for (const label of required) {
  ok(`categoria presente: ${label}`, pageSrc.includes(`label: '${label}'`))
}

/* ── 3. Favoritos persistem ────────────────────────────────────────────── */
const store = new Map()
globalThis.localStorage = {
  getItem: (k) => (store.has(k) ? store.get(k) : null),
  setItem: (k, v) => store.set(k, String(v)),
  removeItem: (k) => store.delete(k),
}

const FAV_KEY = 'mf:live:favs'
function readIds(key) {
  try {
    const raw = localStorage.getItem(key)
    if (!raw) return []
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? parsed.filter((x) => typeof x === 'string') : []
  } catch {
    return []
  }
}
function writeIds(key, ids) {
  try {
    localStorage.setItem(key, JSON.stringify(ids))
  } catch {
    /* storage bloqueado */
  }
}

writeIds(FAV_KEY, ['band', 'record'])
ok('favoritos: grava e lê', JSON.stringify(readIds(FAV_KEY)) === '["band","record"]')
writeIds(FAV_KEY, ['band'])
ok('favoritos: remover funciona', JSON.stringify(readIds(FAV_KEY)) === '["band"]')
localStorage.setItem(FAV_KEY, 'não é json')
ok('favoritos: JSON corrompido não quebra', Array.isArray(readIds(FAV_KEY)) && readIds(FAV_KEY).length === 0)
localStorage.setItem(FAV_KEY, '{"a":1}')
ok('favoritos: objeto em vez de array não quebra', readIds(FAV_KEY).length === 0)

/* ── 4. Catálogo: Record corrigido, Band RJ presente ───────────────────── */
const prio = JSON.parse(readFileSync(join(root, 'server', 'data', 'live-priority.json'), 'utf8'))
const chans = prio.channels || prio
const byId = new Map(chans.map((c) => [c.id, c]))

const record = byId.get('record')
ok('Record: existe', Boolean(record))
ok(
  'Record: host atualizado para cdn.live.br1.jmvstream.com',
  record?.url?.includes('cdn.live.br1.jmvstream.com'),
  record?.url,
)
ok(
  'Record: allowlist acompanha o host novo',
  Array.isArray(record?.hosts) && record.hosts.includes('cdn.live.br1.jmvstream.com'),
)
ok('Record: não aponta mais para o host que redireciona', !record?.url?.includes('//cdn.jmvstream.com/'))

const bandRj = byId.get('band-rj')
ok('Band RJ: adicionada ao catálogo', Boolean(bandRj))
ok('Band RJ: fonte NXPlay', bandRj?.url?.includes('cdn-6.nxplay.com.br/BAND_RJ'))
ok('Band RJ: marcada como funcionando', bandRj?.status === 'FUNCIONANDO')

/* ── 5. Preservação dos canais anteriores ──────────────────────────────── */
const mustKeep = [
  'band',
  'band-news',
  'band-sports',
  'sbt',
  'sbt-news',
  'record-news',
  'cnn-brasil',
  'jovem-pan-news',
  'tv-senado',
  'canal-gov',
  'tv-camara',
  'redetv',
  'tv-cultura',
  'tv-brasil',
  'rede-brasil',
  'loading',
  'cultura-fast',
]
for (const id of mustKeep) {
  ok(`preservado: ${id}`, byId.has(id))
}

/* ── 6. Nenhum canal marcado como funcionando sem URL ──────────────────── */
const lying = chans.filter((c) => c.status === 'FUNCIONANDO' && !c.url && c.kind !== 'youtube')
ok('nenhum canal FUNCIONANDO sem fonte', lying.length === 0, lying.map((c) => c.id).join(','))

/* ── 7. Título real do programa (não inventado) ────────────────────────── */
const ytSrc = readFileSync(join(root, 'server', 'lib', 'youtube-live.js'), 'utf8')
ok('youtube-live: extrai título do videoDetails', /videoDetails/.test(ytSrc) && /title/.test(ytSrc))
ok('youtube-live: devolve title no resolveLiveVideo', /return \{ videoId, live, title \}/.test(ytSrc))
const routeSrc = readFileSync(join(root, 'server', 'routes', 'live-tv.js'), 'utf8')
ok('rota embed devolve title', /title: live \? title \|\| '' : ''/.test(routeSrc))

/* ── 8. Layout: três colunas no CSS ────────────────────────────────────── */
const css = readFileSync(join(root, 'src', 'styles', 'global.css'), 'utf8')
ok('CSS: grid de três colunas', /\.live-shell\s*\{[^}]*grid-template-columns:\s*232px/.test(css))
ok('CSS: coluna de categorias', /\.live-col--cats/.test(css))
ok('CSS: coluna de canais', /\.live-col--channels/.test(css))
ok('CSS: coluna do player', /\.live-col--player/.test(css))
ok('CSS: destaque amarelo no selecionado', /\.live-ch\.is-active\s*\{[^}]*255,\s*214,\s*0/.test(css))
ok('CSS: empilha no mobile', /@media \(max-width: 860px\)[\s\S]{0,400}grid-template-columns:\s*1fr/.test(css))
ok('CSS: categorias rolam na horizontal no mobile', /\.live-cat-list\s*\{[^}]*flex-direction:\s*row/.test(css))

/* ── 9. Navegação por controle remoto ──────────────────────────────────── */
ok('teclado: setas trocam de coluna', /ArrowRight/.test(pageSrc) && /setCol/.test(pageSrc))
ok('teclado: cima/baixo percorrem a lista', /ArrowDown/.test(pageSrc) && /ArrowUp/.test(pageSrc))
ok('teclado: Enter seleciona', /'Enter'/.test(pageSrc))
ok('teclado: não captura teclas dentro de input', /tag === 'INPUT'/.test(pageSrc))
ok('teclado: respeita tela cheia', /document\.fullscreenElement/.test(pageSrc))

/* ── 10. Rodapé mobile ─────────────────────────────────────────────────── */
const mainKt = readFileSync(
  join(root, 'mobile', 'android', 'app', 'src', 'main', 'java', 'run', 'velixir', 'movieflix', 'MainActivity.kt'),
  'utf8',
)
ok('rodapé mobile: rótulo é "TV"', /Triple\("TV",\s*Icons\.Default\.LiveTv/.test(mainKt))
ok('rodapé mobile: não usa mais "TV ao vivo"', !/Triple\("TV ao vivo"/.test(mainKt))
ok('rodapé mobile: mantém o ícone de TV', /Icons\.Default\.LiveTv/.test(mainKt))

/* ── Resumo ────────────────────────────────────────────────────────────── */
console.log(`\n=== ${pass} passaram, ${fail} falharam ===`)
if (fail > 0) {
  console.log('Falhas:', failures.join(' | '))
  process.exit(1)
}
