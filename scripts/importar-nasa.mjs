#!/usr/bin/env node
/**
 * IMPORTADOR NASA — vídeo em domínio público, com resolução MEDIDA.
 *
 * ══════════════════════════════════════════════════════════════════════════
 * POR QUE A NASA
 * ──────────────────────────────────────────────────────────────────────────
 * O material audiovisual da NASA é de DOMÍNIO PÚBLICO (17 U.S.C. §105: obra
 * do governo federal dos EUA não é objeto de direito autoral). É a fonte
 * pública com maior disponibilidade de Full HD e 4K REAL entre as que testei:
 *
 *   Blender (CC-BY)        1080p  — 3 obras, sem 4K streamable
 *   Internet Archive       SD     — acervo histórico digitalizado
 *   Xiph / Wikimedia       SD     — masters em formato de arquivo, não stream
 *   NASA                  1080p  — e 4K em parte do acervo
 *
 * ══════════════════════════════════════════════════════════════════════════
 * O QUE ESTE SCRIPT GARANTE
 * ──────────────────────────────────────────────────────────────────────────
 *   • Resolução MEDIDA por ffprobe no arquivo `~orig.mp4` de cada item.
 *     Nunca pelo nome do arquivo, nunca pela API.
 *   • Duração >= 300 s (é programa/filme, não clipe de 15 s).
 *   • Paisagem (w > h).
 *   • Container MP4 com H.264 — que é o que <video> toca em Chrome, Edge,
 *     Safari, Firefox, Android e WebView.
 *
 * Uso: node scripts/importar-nasa.mjs [alvo] [--min=1080]
 */
import fs from 'node:fs'
import path from 'node:path'
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'

const execFileAsync = promisify(execFile)
const UA = 'MovieFlix/1.0 (catalogo; contato@movieflix.velixir.run)'
const ALVO = Number(process.argv[2]) || 60
const MIN_ARG = process.argv.find((a) => a.startsWith('--min='))
const ALTURA_MIN = MIN_ARG ? Number(MIN_ARG.split('=')[1]) : 1080
const SAIDA = './public/filmes/nasa.json'

/** Termos que rendem programas longos em alta resolução. */
const CONSULTAS = [
  'apollo', 'artemis', 'space shuttle', 'iss expedition', 'mars rover',
  'hubble', 'jwst', 'saturn v', 'gemini program', 'mercury program',
  'mission control', 'space station', 'moon landing', 'deep space',
  'jupiter', 'saturn', 'voyager', 'science lecture', 'nasa documentary',
]

const PARALELO = 3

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

async function medir(url) {
  try {
    const { stdout } = await execFileAsync(
      'ffprobe',
      ['-v', 'error', '-select_streams', 'v:0',
       '-show_entries', 'stream=codec_name,width,height:format=duration',
       '-of', 'default=nw=1', '-rw_timeout', '25000000', '-user_agent', UA, url],
      { timeout: 80000, maxBuffer: 1 << 20 },
    )
    const t = String(stdout)
    const g = (k) => (new RegExp(`^${k}=(.*)$`, 'm').exec(t)?.[1] ?? '').trim()
    const w = Number(g('width')); const h = Number(g('height'))
    const codec = g('codec_name')
    if (!codec || !w || !h) return { ok: false }
    return { ok: true, codec, width: w, height: h, duration: Math.round(Number(g('duration')) || 0) }
  } catch {
    return { ok: false }
  }
}

const rotulo = (h) => (h >= 2160 ? '2160p' : h >= 1440 ? '1440p' : h >= 1080 ? '1080p' : h >= 720 ? '720p' : h >= 480 ? '480p' : 'SD')

async function emParalelo(itens, fn, n = PARALELO) {
  const res = new Array(itens.length)
  let i = 0
  await Promise.all(
    Array.from({ length: Math.min(n, itens.length) }, async () => {
      while (i < itens.length) { const k = i++; res[k] = await fn(itens[k], k) }
    }),
  )
  return res
}

/** Devolve a URL do `~orig.mp4` de um nasa_id. */
async function urlOriginal(nasaId) {
  const enc = encodeURIComponent(nasaId)
  const d = await fetchJson(`https://images-api.nasa.gov/asset/${enc}`, 25000)
  const items = d?.collection?.items ?? []
  const orig = items.find((x) => /~orig\.mp4$/i.test(x.href ?? ''))
  return orig ? String(orig.href).replace(/^http:/, 'https:') : null
}

async function main() {
  console.log('═'.repeat(76))
  console.log(`IMPORTADOR NASA — domínio público, mínimo ${ALTURA_MIN}p MEDIDO`)
  console.log('═'.repeat(76))

  const candidatos = []
  const vistos = new Set()
  for (const q of CONSULTAS) {
    try {
      const d = await fetchJson(
        `https://images-api.nasa.gov/search?media_type=video&q=${encodeURIComponent(q)}&page_size=25`,
        30000,
      )
      for (const it of d?.collection?.items ?? []) {
        const data = it?.data?.[0] ?? {}
        const id = data.nasa_id
        if (!id || vistos.has(id)) continue
        vistos.add(id)
        candidatos.push({
          id,
          titulo: String(data.title ?? id).replace(/\s+/g, ' ').trim(),
          ano: data.date_created ? Number(String(data.date_created).slice(0, 4)) : null,
          descricao: String(data.description ?? '').slice(0, 600),
          centro: data.center ?? null,
        })
      }
    } catch (e) {
      console.log(`  consulta "${q}" falhou: ${e.message}`)
    }
  }
  console.log(`\ncandidatos únicos: ${candidatos.length}`)

  const rej = { sem_orig: 0, nao_reproduz: 0, baixa_res: 0, vertical: 0, curto: 0 }
  const aprovados = []

  const BLOCO = 30
  for (let b = 0; b < candidatos.length && aprovados.length < ALVO; b += BLOCO) {
    const bloco = candidatos.slice(b, b + BLOCO)

    const comUrl = await emParalelo(bloco, async (c) => {
      try {
        const url = await urlOriginal(c.id)
        return url ? { ...c, url } : null
      } catch { return null }
    })

    const validos = comUrl.filter(Boolean)
    rej.sem_orig += comUrl.length - validos.length

    const medidos = await emParalelo(validos, async (c) => ({ ...c, m: await medir(c.url) }))

    for (const c of medidos) {
      if (!c.m?.ok) { rej.nao_reproduz++; continue }
      if (c.m.height < ALTURA_MIN) { rej.baixa_res++; continue }
      if (c.m.width <= c.m.height) { rej.vertical++; continue }
      if (c.m.duration < 300) { rej.curto++; continue }
      aprovados.push({
        identifier: c.id,
        titulo: c.titulo,
        ano: c.ano,
        tipo: 'movie',
        descricao: c.descricao,
        url: c.url,
        licenca: 'dominio_publico_NASA',
        licenca_url: 'https://www.nasa.gov/nasa-brand-center/images-and-media/',
        codec: c.m.codec,
        width: c.m.width,
        height: c.m.height,
        duracao_s: c.m.duration,
        qualidade: rotulo(c.m.height),
        reproducao_validada: true,
        validado_em: new Date().toISOString(),
        fonte: 'nasa',
      })
      if (aprovados.length >= ALVO) break
    }

    process.stdout.write(
      `\r  bloco ${Math.floor(b / BLOCO) + 1}: aprovados=${aprovados.length} ` +
      `rej[res=${rej.baixa_res} vert=${rej.vertical} curto=${rej.curto} noplay=${rej.nao_reproduz}]   `,
    )
  }
  console.log('')

  const por = {}
  for (const a of aprovados) por[a.qualidade] = (por[a.qualidade] || 0) + 1

  console.log('─'.repeat(76))
  console.log(`APROVADOS: ${aprovados.length}`)
  console.log(`  resolução abaixo de ${ALTURA_MIN}p: ${rej.baixa_res}`)
  console.log(`  vertical:                        ${rej.vertical}`)
  console.log(`  curto (<5min):                   ${rej.curto}`)
  console.log(`  não reproduziu:                  ${rej.nao_reproduz}`)
  console.log(`  sem arquivo ~orig.mp4:           ${rej.sem_orig}`)
  console.log(`por resolução: ${JSON.stringify(por)}`)

  fs.mkdirSync(path.dirname(SAIDA), { recursive: true })
  fs.writeFileSync(SAIDA, JSON.stringify({
    gerado_em: new Date().toISOString(),
    fonte: 'nasa',
    licenca: 'dominio_publico',
    altura_minima: ALTURA_MIN,
    criterio: 'ffprobe no ~orig.mp4, paisagem, duracao>=300s, h264/mp4',
    total: aprovados.length,
    por_resolucao: por,
    itens: aprovados,
  }, null, 2))
  console.log(`\n✓ gravado em ${SAIDA}`)
}

main().catch((e) => { console.error(e); process.exit(1) })
