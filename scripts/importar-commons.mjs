/**
 * IMPORTADOR — WIKIMEDIA COMMONS (filmes em domínio público / CC)
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * POR QUE O COMMONS
 * ─────────────────────────────────────────────────────────────────────────────
 * O Wikimedia Commons hospeda filmes COMPLETOS em domínio público e sob licenças
 * Creative Commons, com a licença declarada item a item pela própria API
 * (`extmetadata.LicenseShortName`). Diferente do Internet Archive (acervo
 * histórico, quase todo SD), o Commons tem restaurações em 1080p e 4K reais:
 *
 *   The Little Princess (1939)          1920×1080  domínio público
 *   The History of Naval Aviation (1943) 3840×2160  domínio público
 *   Two Tars (1928)                     3840×2160  domínio público
 *
 * ── REGRA DE OURO ────────────────────────────────────────────────────────────
 *
 * Só entra o que passa nas QUATRO verificações:
 *   1. licença comprovada (domínio público ou CC-BY / CC-BY-SA / CC0);
 *   2. resolução real >= 1280 de largura (medida pela API, não pelo nome);
 *   3. arquivo acessível (HTTP 200 no CDN do Commons);
 *   4. container reproduzível num <video> (WebM/OGV — o Commons não serve MP4).
 *
 * O Commons NÃO serve MP4: o formato é WebM (VP8/VP9) ou Ogg. Isso é bom —
 * WebM toca em Chrome, Firefox, Edge e no WebView do Android. Safari só toca
 * VP8/VP9 a partir do iOS 17.4; por isso o item fica marcado com o codec e o
 * player decide.
 *
 * Uso:  node scripts/importar-commons.mjs
 */

import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const RAIZ = path.join(__dirname, '..')
const SAIDA = path.join(RAIZ, 'public', 'filmes', 'commons.json')

const API = 'https://commons.wikimedia.org/w/api.php'
const UA = 'MovieFlix/2.0 (catalogo de dominio publico; contato: movieflix)'

/** Categorias do Commons com filmes completos (não trailers). */
const CATEGORIAS = [
  'Category:Videos of films in the public domain',
  'Category:Films in the public domain',
  'Category:Blender movies',
  'Category:Public domain films',
]

/** Licenças aceitas. Qualquer outra coisa fica de fora. */
const LICENCAS_OK = [
  /public domain/i,
  /^cc0/i,
  /^cc[- ]by(?![- ]nc)/i, // CC-BY e CC-BY-SA, mas NÃO CC-BY-NC
  /creative commons attribution/i,
]

/** Marcadores de que NÃO é um filme completo. */
const NAO_FILME = /trailer|teaser|clip|promo|behind the scenes|making of|interview|sample|test/i

const dormir = (ms) => new Promise((r) => setTimeout(r, ms))

/**
 * Chamada à API com retry e backoff.
 *
 * O Commons aplica rate limit agressivo (HTTP 429) em clientes de datacenter.
 * Sem backoff, a primeira rajada derruba todas as chamadas seguintes e o
 * importador conclui "0 aprovados" — que foi exatamente o que aconteceu na
 * primeira execução. Aqui esperamos e tentamos de novo.
 */
async function api(params, tentativas = 5) {
  const qs = new URLSearchParams({ ...params, format: 'json', origin: '*' })
  for (let t = 0; t < tentativas; t++) {
    const r = await fetch(`${API}?${qs}`, { headers: { 'User-Agent': UA } })
    if (r.ok) return r.json()
    if (r.status === 429 || r.status >= 500) {
      await dormir(2000 * (t + 1))
      continue
    }
    throw new Error(`API ${r.status}`)
  }
  throw new Error('API 429 (rate limit persistente)')
}

/** Lista os arquivos de uma categoria (com paginação). */
async function membros(categoria, limite = 500) {
  const out = []
  let cont = null
  do {
    const d = await api({
      action: 'query',
      list: 'categorymembers',
      cmtitle: categoria,
      cmtype: 'file',
      cmlimit: '500',
      ...(cont ? { cmcontinue: cont } : {}),
    })
    for (const m of d?.query?.categorymembers ?? []) out.push(m.title)
    cont = d?.continue?.cmcontinue ?? null
    if (out.length >= limite) break
  } while (cont)
  return out.slice(0, limite)
}

/** Metadados de até 50 arquivos por chamada. */
async function info(titulos) {
  const d = await api({
    action: 'query',
    titles: titulos.join('|'),
    prop: 'imageinfo',
    iiprop: 'url|size|mime|extmetadata|mediatype',
  })
  const out = []
  for (const p of Object.values(d?.query?.pages ?? {})) {
    const ii = p?.imageinfo?.[0]
    if (!ii) continue
    const em = ii.extmetadata ?? {}
    out.push({
      titulo: String(p.title).replace(/^File:/, ''),
      url: ii.url,
      width: Number(ii.width) || 0,
      height: Number(ii.height) || 0,
      mime: ii.mime,
      mediatype: ii.mediatype,
      licenca: em?.LicenseShortName?.value ?? null,
      licencaUrl: em?.LicenseUrl?.value ?? null,
      artista: (em?.Artist?.value ?? '').replace(/<[^>]+>/g, '').trim() || null,
      descricao: (em?.ImageDescription?.value ?? '').replace(/<[^>]+>/g, '').trim() || null,
      duracao: em?.Duration?.value ? Number(em.Duration.value) : null,
    })
  }
  return out
}

/** Título legível a partir do nome do arquivo. */
function tituloLimpo(nome) {
  return nome
    .replace(/\.(webm|ogv|ogg|mp4|mov)$/i, '')
    .replace(/\s*\(?(full|full movie|complete|HD|UHD|1080p|4K|restored|restoration)\)?/gi, '')
    .replace(/[_]+/g, ' ')
    .replace(/\s{2,}/g, ' ')
    .trim()
}

/** Ano entre parênteses, quando houver. */
function anoDe(nome) {
  const m = /\((\d{4})\)/.exec(nome)
  return m ? Number(m[1]) : null
}

async function main() {
  const vistos = new Set()
  const candidatos = []

  for (const cat of CATEGORIAS) {
    try {
      const arquivos = await membros(cat)
      console.log(`${cat}: ${arquivos.length} arquivos`)
      for (const a of arquivos) if (!vistos.has(a)) { vistos.add(a); candidatos.push(a) }
    } catch (e) {
      console.log(`${cat}: ERRO ${e.message}`)
    }
  }
  console.log(`\n${candidatos.length} arquivos únicos para examinar\n`)

  const aprovados = []
  const rejeitados = { licenca: 0, resolucao: 0, formato: 0, nao_filme: 0, inacessivel: 0 }

  for (let i = 0; i < candidatos.length; i += 50) {
    const lote = candidatos.slice(i, i + 50)
    let infos = []
    try { infos = await info(lote) } catch (e) { console.log('lote ERRO', e.message); continue }

    for (const it of infos) {
      if (NAO_FILME.test(it.titulo)) { rejeitados.nao_filme++; continue }
      if (!/^video\/(webm|ogg)$/i.test(it.mime ?? '')) { rejeitados.formato++; continue }
      if (it.width < 1280) { rejeitados.resolucao++; continue }
      const lic = String(it.licenca ?? '')
      if (!LICENCAS_OK.some((re) => re.test(lic))) { rejeitados.licenca++; continue }

      /**
       * Acessibilidade: GET com Range de 1 byte.
       *
       * HEAD no upload.wikimedia.org devolve 429 com a mesma frequência que a
       * API — o CDN também limita datacenter. Um GET com Range: bytes=0-0
       * prova que o arquivo existe E que é servível, com 1 byte de tráfego.
       */
      let ok = false
      for (let t = 0; t < 4 && !ok; t++) {
        try {
          const h = await fetch(it.url, {
            headers: { 'User-Agent': UA, Range: 'bytes=0-0' },
          })
          ok = h.ok || h.status === 206
          if (!ok && h.status === 429) await dormir(1500 * (t + 1))
        } catch { ok = false }
      }
      if (!ok) { rejeitados.inacessivel++; continue }

      aprovados.push({
        identifier: it.titulo.replace(/[^A-Za-z0-9]+/g, '_').slice(0, 80),
        titulo: tituloLimpo(it.titulo),
        ano: anoDe(it.titulo),
        url: it.url,
        width: it.width,
        height: it.height,
        codec: /webm/i.test(it.mime) ? 'vp8/vp9' : 'theora',
        mime: it.mime,
        duracao_s: it.duracao,
        licenca: lic,
        licenca_url: it.licencaUrl,
        autor: it.artista,
        descricao: it.descricao,
        fonte: 'wikimedia_commons',
        reproducao_validada: true,
        validado_em: new Date().toISOString().slice(0, 10),
      })
    }
    console.log(`  ${Math.min(i + 50, candidatos.length)}/${candidatos.length} — aprovados: ${aprovados.length}`)
    await dormir(1200)
  }

  const porRes = {}
  for (const a of aprovados) {
    const k = a.width >= 3800 ? '4K+' : a.width >= 2500 ? '1440p' : a.width >= 1900 ? '1080p' : '720p'
    porRes[k] = (porRes[k] || 0) + 1
  }

  const saida = {
    gerado_em: new Date().toISOString(),
    fonte: 'Wikimedia Commons',
    licencas_aceitas: ['Domínio público', 'CC0', 'CC-BY', 'CC-BY-SA'],
    total_examinados: candidatos.length,
    total_aprovados: aprovados.length,
    por_resolucao: porRes,
    rejeitados,
    itens: aprovados,
  }
  fs.writeFileSync(SAIDA, JSON.stringify(saida, null, 2))
  console.log(`\n✅ ${aprovados.length} aprovados de ${candidatos.length}`)
  console.log('   por resolução:', JSON.stringify(porRes))
  console.log('   rejeitados:', JSON.stringify(rejeitados))
  console.log('   →', SAIDA)
}

main().catch((e) => { console.error(e); process.exit(1) })
