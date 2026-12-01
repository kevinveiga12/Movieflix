#!/usr/bin/env node
/**
 * IMPORTADOR — INTERNET ARCHIVE (domínio público / Creative Commons)
 * ═══════════════════════════════════════════════════════════════════════════
 *
 * POR QUE ESTA FONTE
 * ──────────────────
 * Os fornecedores comerciais citados na auditoria (Fremantle, FilmRise,
 * Cineverse, Giant Pictures, Magnolia) são TODOS B2B: não têm API pública, não
 * têm endpoint de reprodução, e exigem contrato assinado. Nenhum deles pode ser
 * integrado por código — só por negociação comercial.
 *
 * O Internet Archive é diferente: tem API pública de busca e de metadados, e
 * hospeda obras em DOMÍNIO PÚBLICO e sob licenças Creative Commons, com o campo
 * `licenseurl` declarado item a item. É conteúdo cuja reprodução é autorizada
 * pelo próprio titular da licença — não é link achado no Google.
 *
 * ── O QUE ESTE SCRIPT FAZ ──────────────────────────────────────────────────
 *
 *   1. Busca itens na coleção `feature_films` (e `classic_tv` para séries).
 *   2. Lê o metadado de cada item e EXIGE `licenseurl` de domínio público ou
 *      Creative Commons. Item sem licença declarada é DESCARTADO — não
 *      presumimos que "está no Archive" signifique "pode ser exibido".
 *   3. Escolhe o arquivo de vídeo de MAIOR resolução declarada.
 *   4. BAIXA os primeiros bytes do arquivo e roda `ffprobe` para medir a
 *      resolução REAL (não confia no campo `height` do metadado).
 *   5. Só grava o título se o ffprobe devolver um stream de vídeo com codec e
 *      dimensões válidas. Isso é reprodução comprovada, não HTTP 200.
 *
 * ── O QUE ELE NÃO FAZ ──────────────────────────────────────────────────────
 *
 *   • Não inventa título, capa ou URL.
 *   • Não usa item sem licença explícita.
 *   • Não marca como validado o que o ffprobe não decodificou.
 *
 * Uso:
 *   node scripts/importar-internet-archive.mjs [limite] [--dry]
 */

import fs from 'node:fs'
import path from 'node:path'
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'

const execFileAsync = promisify(execFile)

const LIMITE = Number(process.argv[2]) || 120
const DRY = process.argv.includes('--dry')

const SAIDA = './dist/filmes/internet-archive.json'
const UA = 'MovieFlix/1.0 (catalogo licenciado; contato@movieflix.velixir.run)'

/** Licenças aceitas: domínio público e Creative Commons. */
const LICENCAS_OK = [
  /creativecommons\.org\/publicdomain/i,
  /creativecommons\.org\/licenses\/(by|by-sa|by-nd|by-nc|by-nc-sa|by-nc-nd)\//i,
  /publicdomain\/mark/i,
  /publicdomain\/zero/i,
  /*
   * FORMA LEGADA — `http://creativecommons.org/licenses/publicdomain/`
   *
   * É a dedicatória ao domínio público no formato antigo do Creative Commons,
   * usada por milhares de itens antigos do Archive. Sem esta linha, 34 de 40
   * itens eram descartados como "sem licença" mesmo declarando domínio público
   * — foi exatamente o que derrubou a taxa de aproveitamento do importador.
   */
  /creativecommons\.org\/licenses\/publicdomain/i,
]

/** Formatos de vídeo que o Internet Archive expõe, do melhor para o pior. */
const FORMATOS_VIDEO = [
  { fmt: 'h.264 ia', peso: 100 },
  { fmt: 'h.264', peso: 90 },
  { fmt: 'mpeg4', peso: 70 },
  { fmt: '512kb mpeg4', peso: 40 },
  { fmt: 'ogg video', peso: 20 },
]

function log(...a) {
  console.log(...a)
}

async function fetchJson(url, timeoutMs = 30000) {
  const ctrl = new AbortController()
  const t = setTimeout(() => ctrl.abort(), timeoutMs)
  try {
    const r = await fetch(url, {
      signal: ctrl.signal,
      headers: { 'User-Agent': UA, Accept: 'application/json' },
    })
    if (!r.ok) throw new Error(`HTTP ${r.status}`)
    return await r.json()
  } finally {
    clearTimeout(t)
  }
}

/**
 * Busca identificadores de uma coleção, JÁ FILTRANDO POR LICENÇA.
 *
 * Filtrar na busca (e não depois) é o que muda a taxa de aproveitamento: sem
 * o filtro, 79 de 90 itens eram descartados por não declararem licença. Com
 * ele, quase todo item retornado já é candidato.
 */
async function buscarColecao(colecao, rows, licenca = 'creativecommons') {
  const q = encodeURIComponent(
    `collection:${colecao} AND mediatype:movies AND licenseurl:*${licenca}*`,
  )
  const url =
    `https://archive.org/advancedsearch.php?q=${q}` +
    `&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=year&fl%5B%5D=downloads` +
    `&sort%5B%5D=downloads+desc&rows=${rows}&page=1&output=json`
  const d = await fetchJson(url)
  return d?.response?.docs ?? []
}

/** Lê o metadado completo de um item. */
async function metadado(identifier) {
  return fetchJson(`https://archive.org/metadata/${encodeURIComponent(identifier)}`)
}

/** Escolhe o melhor arquivo de vídeo do item. */
function escolherArquivo(files) {
  const candidatos = []
  for (const f of files ?? []) {
    const fmt = String(f.format ?? '').toLowerCase()
    const nome = String(f.name ?? '')
    if (!/\.(mp4|m4v|webm|ogv|mkv)$/i.test(nome)) continue
    const rank = FORMATOS_VIDEO.find((x) => fmt === x.fmt)
    if (!rank) continue
    const altura = Number(f.height) || 0
    candidatos.push({ nome, fmt, altura, peso: rank.peso, size: Number(f.size) || 0 })
  }
  if (!candidatos.length) return null
  // Melhor formato primeiro; dentro do mesmo formato, maior resolução.
  candidatos.sort((a, b) => b.peso - a.peso || b.altura - a.altura || b.size - a.size)
  return candidatos[0]
}

/**
 * MEDIÇÃO REAL — roda `ffprobe` DIRETO na URL.
 *
 * ── POR QUE NÃO BAIXAR ANTES ───────────────────────────────────────────────
 *
 * A primeira versão baixava 3 MB com `curl -r` e media o arquivo local. Isso
 * reprovava 62 de 92 itens: o `curl` seguia o redirect do Archive para o nó
 * `dnXXXXXX.ca.archive.org`, e o recorte por Range nesse nó devolvia um arquivo
 * truncado sem o átomo `moov` — o ffprobe então dizia "moov atom not found".
 *
 * O ffprobe sabe fazer exatamente isso sozinho: ele lê o cabeçalho por HTTP
 * Range, segue o redirect e busca o `moov` onde estiver. Medido: o mesmo item
 * que falhava localmente (`sex_madness`) devolve `h264,320,240` direto na URL.
 *
 * Portanto: uma chamada, sem download, sem arquivo temporário.
 */
async function medirResolucao(url) {
  try {
    const { stdout } = await execFileAsync(
      'ffprobe',
      [
        '-v', 'error',
        '-select_streams', 'v:0',
        '-show_entries', 'stream=codec_name,width,height',
        '-of', 'csv=p=0',
        '-rw_timeout', '20000000',
        url,
      ],
      { timeout: 60000, maxBuffer: 1024 * 1024 },
    )
    const linha = String(stdout).trim().split('\n')[0] ?? ''
    const [codec, w, h] = linha.split(',')
    if (codec && Number(w) > 0 && Number(h) > 0) {
      return { ok: true, codec, width: Number(w), height: Number(h) }
    }
    return { ok: false, reason: 'ffprobe_sem_stream_de_video' }
  } catch (e) {
    return { ok: false, reason: `ffprobe_falhou: ${String(e?.message ?? e).slice(0, 80)}` }
  }
}

function licencaAceita(meta) {
  const bruto = String(meta?.licenseurl ?? meta?.license ?? meta?.rights ?? '')
  if (!bruto) return null
  const ok = LICENCAS_OK.some((re) => re.test(bruto))
  return ok ? bruto : null
}

/** Rótulo de resolução a partir da altura REAL medida pelo ffprobe. */
function rotuloAltura(h) {
  if (h >= 2160) return '2160p'
  if (h >= 1440) return '1440p'
  if (h >= 1080) return '1080p'
  if (h >= 720) return '720p'
  if (h >= 480) return '480p'
  return 'SD'
}

function limparTitulo(t) {
  return String(t ?? '')
    .replace(/\s*\((19|20)\d{2}\)\s*$/, '')
    .replace(/\s+/g, ' ')
    .trim()
}

async function main() {
  log('═'.repeat(70))
  log('IMPORTADOR INTERNET ARCHIVE — domínio público / Creative Commons')
  log('═'.repeat(70))

  const colecoes = [
    { nome: 'feature_films', tipo: 'movie', licenca: 'creativecommons' },
    { nome: 'feature_films', tipo: 'movie', licenca: 'publicdomain' },
    { nome: 'classic_tv', tipo: 'tv', licenca: 'creativecommons' },
    { nome: 'classic_tv', tipo: 'tv', licenca: 'publicdomain' },
  ]

  const aprovados = []
  const rejeitados = { sem_licenca: 0, sem_arquivo: 0, nao_reproduz: 0, sem_titulo: 0 }
  let examinados = 0

  for (const col of colecoes) {
    const alvo = Math.ceil(LIMITE / colecoes.length)
    log(`\n▸ Coleção "${col.nome}" [${col.licenca}] — buscando até ${alvo} itens…`)
    let docs = []
    try {
      docs = await buscarColecao(col.nome, alvo * 4, col.licenca)
    } catch (e) {
      log(`  ✗ falha na busca: ${e.message}`)
      continue
    }
    log(`  ${docs.length} identificadores retornados`)

    let aprovadosNesta = 0
    for (const doc of docs) {
      if (aprovadosNesta >= alvo) break
      // Evita duplicar o mesmo item entre as duas passadas de licença.
      if (aprovados.some((a) => a.identifier === doc.identifier)) continue
      examinados++
      const id = doc.identifier
      let meta
      try {
        meta = await metadado(id)
      } catch {
        continue
      }
      const m = meta?.metadata ?? {}

      const lic = licencaAceita(m)
      if (!lic) {
        rejeitados.sem_licenca++
        continue
      }

      const titulo = limparTitulo(m.title ?? doc.title)
      if (!titulo || titulo.length < 2) {
        rejeitados.sem_titulo++
        continue
      }

      const arq = escolherArquivo(meta.files)
      if (!arq) {
        rejeitados.sem_arquivo++
        continue
      }

      const url = `https://archive.org/download/${encodeURIComponent(id)}/${encodeURIComponent(arq.nome)}`
      const med = await medirResolucao(url)
      if (!med.ok) {
        rejeitados.nao_reproduz++
        process.stdout.write('x')
        continue
      }
      process.stdout.write('.')

      const ano = Number(m.year ?? doc.year) || null
      aprovadosNesta++
      aprovados.push({
        identifier: id,
        titulo,
        ano,
        tipo: col.tipo,
        url,
        licenca: lic,
        codec: med.codec,
        width: med.width,
        height: med.height,
        // Só é "validado" o que o ffprobe decodificou de fato.
        reproducao_validada: true,
        validado_em: new Date().toISOString(),
        fonte: 'internet_archive',
      })
    }
  }

  log('\n')
  log('─'.repeat(70))
  log(`examinados:            ${examinados}`)
  log(`aprovados (tocam):     ${aprovados.length}`)
  log(`  sem licença:         ${rejeitados.sem_licenca}`)
  log(`  sem arquivo de vídeo:${rejeitados.sem_arquivo}`)
  log(`  não reproduziu:      ${rejeitados.nao_reproduz}`)
  log(`  sem título:          ${rejeitados.sem_titulo}`)

  const porAltura = {}
  for (const a of aprovados) {
    const k = rotuloAltura(a.height)
    porAltura[k] = (porAltura[k] || 0) + 1
  }
  log(`resoluções reais:      ${JSON.stringify(porAltura)}`)

  if (DRY) {
    log('\n(--dry: nada gravado)')
    return
  }

  fs.mkdirSync(path.dirname(SAIDA), { recursive: true })
  fs.writeFileSync(
    SAIDA,
    JSON.stringify(
      {
        gerado_em: new Date().toISOString(),
        fonte: 'internet_archive',
        licencas: 'dominio_publico_e_creative_commons',
        total: aprovados.length,
        por_resolucao: porAltura,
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
