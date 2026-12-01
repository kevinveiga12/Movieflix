/**
 * MONITORAMENTO DE FONTES — detecta link quebrado antes do cliente.
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * O QUE ELE VERIFICA
 * ─────────────────────────────────────────────────────────────────────────────
 *
 * Para cada fonte aberta do catálogo (NASA, Internet Archive, Blender), faz uma
 * requisição de 1 byte (Range) e confere:
 *
 *   • HTTP 200/206  → acessível
 *   • 403 / 404     → quebrada (fonte removida ou bloqueada)
 *   • timeout       → instável
 *
 * Para as fontes do provedor (watchplay), resolve o stream e lê o init segment
 * — que é o que prova que o HLS ainda entrega vídeo, não só que a página abre.
 *
 * ── O QUE ELE NÃO FAZ ────────────────────────────────────────────────────────
 *
 * Não faz requisições abusivas: uma por fonte, com pausa entre lotes, e um
 * `Range: bytes=0-0` nas fontes abertas (1 byte de tráfego, não o filme).
 *
 * ── COMO USAR ────────────────────────────────────────────────────────────────
 *
 *   node scripts/monitorar-fontes.mjs            # relatório no terminal
 *   node scripts/monitorar-fontes.mjs --json     # grava tmp/monitoramento.json
 *
 * O resultado é um RELATÓRIO. Ele não altera o catálogo sozinho: uma fonte
 * marcada como quebrada precisa de decisão humana (ou de uma nova auditoria de
 * cobertura) antes de sair do ar — retirar automaticamente por uma falha
 * transitória de rede seria pior que o problema.
 */

import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { BLENDER_OPEN_MOVIES } from '../server/lib/open-sources.js'
import { resolveDirectStreamDetailed } from '../server/lib/stream-resolver.js'
import { probeMediaPlaylistResolution } from '../server/lib/video-quality.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const RAIZ = path.join(__dirname, '..')
const PUBLIC = path.join(RAIZ, 'public', 'filmes')
const UA = 'MovieFlix/2.0 (monitoramento de fontes)'
const dormir = (ms) => new Promise((r) => setTimeout(r, ms))

/** Lê os itens de um arquivo de fonte aberta. */
function itensDe(arquivo) {
  try {
    const d = JSON.parse(fs.readFileSync(path.join(PUBLIC, arquivo), 'utf8'))
    return Array.isArray(d?.itens) ? d.itens : []
  } catch {
    return []
  }
}

/** Confere se uma URL responde, com 1 byte de tráfego. */
async function checarUrl(url, tentativas = 3) {
  for (let t = 0; t < tentativas; t++) {
    try {
      const c = new AbortController()
      const timer = setTimeout(() => c.abort(), 15000)
      const r = await fetch(url, {
        signal: c.signal,
        headers: { 'User-Agent': UA, Range: 'bytes=0-0' },
      })
      clearTimeout(timer)
      if (r.ok || r.status === 206) return { ok: true, http: r.status }
      if (r.status === 429 || r.status >= 500) { await dormir(1500 * (t + 1)); continue }
      return { ok: false, http: r.status, motivo: `http_${r.status}` }
    } catch (e) {
      if (t === tentativas - 1) {
        return { ok: false, http: 0, motivo: e?.name === 'AbortError' ? 'timeout' : 'rede' }
      }
      await dormir(1000)
    }
  }
  return { ok: false, http: 0, motivo: 'esgotou_tentativas' }
}

async function main() {
  const fontes = [
    { nome: 'Blender', itens: BLENDER_OPEN_MOVIES.map((m) => ({ id: m.id, url: m.video_url })) },
    { nome: 'NASA', itens: itensDe('nasa.json').map((i) => ({ id: i.identifier, url: i.url })) },
    { nome: 'Internet Archive', itens: itensDe('internet-archive.json').map((i) => ({ id: i.identifier, url: i.url })) },
  ]

  const relatorio = { gerado_em: new Date().toISOString(), fontes: {}, quebradas: [] }

  for (const f of fontes) {
    let ok = 0
    const falhas = []
    for (const it of f.itens) {
      const r = await checarUrl(it.url)
      if (r.ok) ok++
      else {
        falhas.push({ id: it.id, url: it.url, motivo: r.motivo })
        relatorio.quebradas.push({ fonte: f.nome, id: it.id, motivo: r.motivo })
      }
      await dormir(120) // pausa: não martelar o servidor de terceiro
    }
    relatorio.fontes[f.nome] = { total: f.itens.length, acessiveis: ok, quebradas: falhas.length }
    console.log(`${f.nome}: ${ok}/${f.itens.length} acessíveis`)
  }

  // Amostra do provedor: 20 títulos espalhados, para saber se o HLS ainda entrega.
  const filmes = JSON.parse(fs.readFileSync(path.join(PUBLIC, 'filmes.light.json'), 'utf8'))
  const disp = JSON.parse(fs.readFileSync(path.join(PUBLIC, 'megaembed-disponibilidade.json'), 'utf8'))
  const allowed = new Set((disp.filmes ?? []).map(String))
  const pub = filmes.filter((x) => allowed.has(String(x.tmdb_id)))
  const passo = Math.max(1, Math.floor(pub.length / 20))
  let provOk = 0
  let provTotal = 0
  for (let i = 0; i < pub.length && provTotal < 20; i += passo) {
    provTotal++
    const r = await resolveDirectStreamDetailed({ tmdbId: String(pub[i].tmdb_id) })
    if (!r.stream) continue
    const p = await probeMediaPlaylistResolution({ url: r.stream.url, referer: r.stream.referer })
    if (p.ok) provOk++
  }
  relatorio.fontes['Provedor (amostra)'] = { total: provTotal, acessiveis: provOk, quebradas: provTotal - provOk }
  console.log(`Provedor (amostra): ${provOk}/${provTotal} entregando vídeo`)

  if (process.argv.includes('--json')) {
    fs.writeFileSync(path.join(RAIZ, 'tmp', 'monitoramento.json'), JSON.stringify(relatorio, null, 2))
    console.log('→ tmp/monitoramento.json')
  }
  if (relatorio.quebradas.length) {
    console.log(`\n⚠ ${relatorio.quebradas.length} fontes quebradas:`)
    for (const q of relatorio.quebradas.slice(0, 20)) console.log(`  ${q.fonte} · ${q.id} · ${q.motivo}`)
  } else {
    console.log('\n✅ nenhuma fonte aberta quebrada')
  }
}

main().catch((e) => { console.error(e); process.exit(1) })
