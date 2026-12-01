#!/usr/bin/env node
/**
 * IMPORTADOR DE ALTA RESOLUÇÃO — Internet Archive (1080p / 1440p / 4K)
 * ══════════════════════════════════════════════════════════════════════════
 *
 * POR QUE ESTE SCRIPT EXISTE (e não basta o importar-internet-archive.mjs)
 * ──────────────────────────────────────────────────────────────────────────
 * O importador anterior varre `feature_films` e `classic_tv`. Medi 4 coleções
 * com ffprobe (scripts/sondar-resolucao-archive.mjs) e o resultado real foi:
 *
 *   opensource_movies   max=1920p   >=1080p: 3 de 6
 *   moviesandfilms      max=480p    >=1080p: 0 de 5
 *   feature_films       max=480p    >=1080p: 0 de 5
 *   classic_tv          max=480p    >=1080p: 0 de 6
 *   prelinger           max=480p    >=1080p: 0 de 6
 *
 * Ou seja: o acervo histórico é SD por natureza (digitalizações antigas). O
 * Full HD e o 4K estão em `opensource_movies`, que tem 428 mil itens e nunca
 * foi varrido. É este script que varre.
 *
 * ── REGRAS (o que entra e o que não entra) ────────────────────────────────
 *
 *   1. LICENÇA OBRIGATÓRIA. `licenseurl` de domínio público ou Creative
 *      Commons. Sem licença declarada, o item é descartado — estar no Archive
 *      não significa que possa ser exibido.
 *
 *   2. RESOLUÇÃO MEDIDA, NÃO DECLARADA. `ffprobe` roda direto na URL e lê a
 *      altura real do quadro decodificado. O campo `height` do metadado do
 *      Archive não é usado: ele é declarado pelo uploader e mente.
 *
 *   3. ORIENTAÇÃO. Exigimos paisagem (width > height). Um celular filmando em
 *      pé entrega height=1920 e width=1080 — isso é "1080p" no nome e não é
 *      Full HD horizontal. Fica de fora.
 *
 *   4. DURAÇÃO. Exigimos >= 300 s. Filme ou episódio, não clipe de 20 s.
 *
 *   5. NÃO INVENTA. Item que o ffprobe não decodificou não é gravado, ponto.
 *
 * Uso:
 *   node scripts/importar-alta-resolucao.mjs [quantos_aprovar] [--min=1080] [--dry]
 */
import fs from 'node:fs'
import path from 'node:path'
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'

const execFileAsync = promisify(execFile)

const UA = 'MovieFlix/1.0 (catalogo licenciado; contato@movieflix.velixir.run)'
const ALVO = Number(process.argv[2]) || 120
const DRY = process.argv.includes('--dry')
const MIN_ARG = process.argv.find((a) => a.startsWith('--min='))
const ALTURA_MINIMA = MIN_ARG ? Number(MIN_ARG.split('=')[1]) : 1080
const SAIDA = './public/filmes/internet-archive-hd.json'

/** Quantos itens examinar no máximo (guarda contra varredura infinita). */
const MAX_EXAMINAR = Number(process.env.MAX_EXAMINAR) || 1400

/** Concorrência do ffprobe — 1 CPU, então poucas em paralelo. */
const PARALELO = 4

const LICENCAS_OK = [
  /creativecommons\.org\/publicdomain/i,
  /creativecommons\.org\/licenses\/(by|by-sa|by-nd|by-nc|by-nc-sa|by-nc-nd)\//i,
  /creativecommons\.org\/licenses\/publicdomain/i,
  /publicdomain\/mark/i,
  /publicdomain\/zero/i,
]

const FORMATOS = {
  'h.264 hd': 100,
  'h.264 ia': 100,
  'h.264': 95,
  matroska: 90,
  mpeg4: 70,
  webm: 60,
  '512kb mpeg4': 30,
  'ogg video': 20,
}

function log(...a) {
  console.log(...a)
}

async function fetchJson(url, ms = 30000) {
  const c = new AbortController()
  const t = setTimeout(() => c.abort(), ms)
  try {
    const r = await fetch(url, { signal: c.signal, headers: { 'User-Agent': UA } })
    if (!r.ok) throw new Error(`HTTP ${r.status}`)
    return await r.json()
  } finally {
    clearTimeout(t)
  }
}

/** Busca identificadores de uma coleção, já filtrando por licença na query. */
async function buscar(colecao, rows, offset = 0) {
  const q = encodeURIComponent(
    `collection:${colecao} AND mediatype:movies AND licenseurl:*creativecommons*`,
  )
  const url =
    `https://archive.org/advancedsearch.php?q=${q}` +
    `&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=year` +
    `&sort%5B%5D=downloads+desc&rows=${rows}&page=${Math.floor(offset / rows) + 1}&output=json`
  const d = await fetchJson(url)
  return d?.response?.docs ?? []
}

function licencaAceita(m) {
  const bruto = String(m?.licenseurl ?? m?.license ?? '')
  if (!bruto) return null
  return LICENCAS_OK.some((re) => re.test(bruto)) ? bruto : null
}

function melhorArquivo(files) {
  let melhor = null
  for (const f of files ?? []) {
    const nome = String(f.name ?? '')
    if (!/\.(mp4|m4v|webm|ogv|mkv)$/i.test(nome)) continue
    const p = FORMATOS[String(f.format ?? '').toLowerCase()]
    if (!p) continue
    const cand = { nome, p, size: Number(f.size) || 0 }
    if (!melhor || cand.p > melhor.p || (cand.p === melhor.p && cand.size > melhor.size)) melhor = cand
  }
  return melhor
}

/**
 * Mede codec, dimensões E duração com uma única chamada ao ffprobe.
 *
 * A duração importa: um clipe de 15 s em 4K não é filme. O ffprobe devolve a
 * duração do container direto do cabeçalho.
 */
async function medir(url) {
  try {
    const { stdout } = await execFileAsync(
      'ffprobe',
      [
        '-v', 'error',
        '-select_streams', 'v:0',
        '-show_entries', 'stream=codec_name,width,height:format=duration',
        '-of', 'default=nw=1',
        '-rw_timeout', '20000000',
        url,
      ],
      { timeout: 65000, maxBuffer: 1 << 20 },
    )
    const txt = String(stdout)
    const g = (k) => Number((new RegExp(`^${k}=(.*)$`, 'm').exec(txt)?.[1] ?? '').trim()) || 0
    const codec = (new RegExp('^codec_name=(.*)$', 'm').exec(txt)?.[1] ?? '').trim()
    const w = g('width')
    const h = g('height')
    const dur = g('duration')
    if (!codec || !w || !h) return { ok: false, reason: 'sem_stream_de_video' }
    return { ok: true, codec, width: w, height: h, duration: Math.round(dur) }
  } catch (e) {
    return { ok: false, reason: 'ffprobe_falhou' }
  }
}

function limparTitulo(t) {
  return String(t ?? '')
    .replace(/\s*\((19|20)\d{2}\)\s*$/, '')
    .replace(/\s+/g, ' ')
    .trim()
}

function rotulo(h) {
  if (h >= 2160) return '2160p'
  if (h >= 1440) return '1440p'
  if (h >= 1080) return '1080p'
  if (h >= 720) return '720p'
  if (h >= 480) return '480p'
  return 'SD'
}

/** Roda as tarefas com concorrência limitada. */
async function emParalelo(itens, fn, n = PARALELO) {
  const res = new Array(itens.length)
  let i = 0
  await Promise.all(
    Array.from({ length: Math.min(n, itens.length) }, async () => {
      while (i < itens.length) {
        const idx = i++
        res[idx] = await fn(itens[idx], idx)
      }
    }),
  )
  return res
}

async function main() {
  log('═'.repeat(74))
  log(`IMPORTADOR ALTA RESOLUÇÃO — mínimo ${ALTURA_MINIMA}p medido por ffprobe`)
  log('═'.repeat(74))

  log('\n▸ Listando candidatos em opensource_movies…')
  const docs = []
  const LOTE = 100
  for (let off = 0; off < MAX_EXAMINAR; off += LOTE) {
    let lote = []
    try {
      lote = await buscar('opensource_movies', LOTE, off)
    } catch (e) {
      log(`  busca falhou em offset ${off}: ${e.message}`)
      break
    }
    if (!lote.length) break
    docs.push(...lote)
    if (docs.length >= MAX_EXAMINAR) break
  }
  log(`  ${docs.length} identificadores coletados`)

  const rej = { sem_licenca: 0, sem_arquivo: 0, nao_reproduz: 0, baixa_res: 0, vertical: 0, curto: 0 }
  let examinados = 0

  const aprovados = []
  const vistos = new Set()

  // Processa em blocos para não estourar memória e para ir gravando progresso.
  const BLOCO = 60
  for (let b = 0; b < docs.length && aprovados.length < ALVO; b += BLOCO) {
    const bloco = docs.slice(b, b + BLOCO)

    const metas = await emParalelo(
      bloco,
      async (doc) => {
        if (vistos.has(doc.identifier)) return null
        vistos.add(doc.identifier)
        try {
          const meta = await fetchJson(`https://archive.org/metadata/${encodeURIComponent(doc.identifier)}`, 25000)
          return { doc, meta }
        } catch {
          return null
        }
      },
      6,
    )

    const candidatos = []
    for (const item of metas) {
      if (!item) continue
      examinados++
      const m = item.meta?.metadata ?? {}
      const lic = licencaAceita(m)
      if (!lic) { rej.sem_licenca++; continue }
      const titulo = limparTitulo(m.title ?? item.doc.title)
      if (!titulo || titulo.length < 2) { rej.sem_arquivo++; continue }
      const arq = melhorArquivo(item.meta.files)
      if (!arq) { rej.sem_arquivo++; continue }
      candidatos.push({ doc: item.doc, m, lic, titulo, arq })
    }

    const medidos = await emParalelo(
      candidatos,
      async (c) => {
        const url = `https://archive.org/download/${encodeURIComponent(c.doc.identifier)}/${encodeURIComponent(c.arq.nome)}`
        const med = await medir(url)
        return { ...c, url, med }
      },
    )

    for (const c of medidos) {
      if (!c.med?.ok) { rej.nao_reproduz++; continue }
      if (c.med.height < ALTURA_MINIMA) { rej.baixa_res++; continue }
      // Paisagem obrigatória: vertical filmado no celular não é Full HD de cinema.
      if (c.med.width <= c.med.height) { rej.vertical++; continue }
      if (c.med.duration < 300) { rej.curto++; continue }

      aprovados.push({
        identifier: c.doc.identifier,
        titulo: c.titulo,
        ano: Number(c.m.year ?? c.doc.year) || null,
        tipo: 'movie',
        url: c.url,
        licenca: c.lic,
        codec: c.med.codec,
        width: c.med.width,
        height: c.med.height,
        duracao_s: c.med.duration,
        reproducao_validada: true,
        validado_em: new Date().toISOString(),
        fonte: 'internet_archive',
      })
      if (aprovados.length >= ALVO) break
    }

    process.stdout.write(
      `\r  bloco ${b / BLOCO + 1}: examinados=${examinados} aprovados=${aprovados.length} ` +
      `rej[res=${rej.baixa_res} vert=${rej.vertical} curto=${rej.curto} noplay=${rej.nao_reproduz}]   `,
    )
  }
  log('')

  const por = {}
  for (const a of aprovados) {
    const k = rotulo(a.height)
    por[k] = (por[k] || 0) + 1
  }

  log('\n' + '─'.repeat(74))
  log(`examinados:            ${examinados}`)
  log(`APROVADOS (>=${ALTURA_MINIMA}p):  ${aprovados.length}`)
  log(`  resolução abaixo:    ${rej.baixa_res}`)
  log(`  vertical/retrato:    ${rej.vertical}`)
  log(`  curto (<5 min):      ${rej.curto}`)
  log(`  não reproduziu:      ${rej.nao_reproduz}`)
  log(`  sem licença:         ${rej.sem_licenca}`)
  log(`  sem arquivo:         ${rej.sem_arquivo}`)
  log(`resoluções medidas:    ${JSON.stringify(por)}`)

  if (DRY) {
    log('\n(--dry: nada gravado)')
    for (const a of aprovados.slice(0, 10)) {
      log(`  ${a.height}p ${a.width}x${a.height} ${a.duracao_s}s  ${a.titulo}`)
    }
    return
  }

  fs.mkdirSync(path.dirname(SAIDA), { recursive: true })
  fs.writeFileSync(
    SAIDA,
    JSON.stringify(
      {
        gerado_em: new Date().toISOString(),
        fonte: 'internet_archive',
        colecao: 'opensource_movies',
        licencas: 'dominio_publico_e_creative_commons',
        altura_minima: ALTURA_MINIMA,
        criterio:
          'altura medida por ffprobe na URL, paisagem (w>h), duracao>=300s, licenca declarada',
        total: aprovados.length,
        por_resolucao: por,
        itens: aprovados,
      },
      null,
      2,
    ),
  )
  log(`\n✓ gravado em ${SAIDA}`)
}

main().catch((e) => {
  console.error('falhou:', e)
  process.exit(1)
})
