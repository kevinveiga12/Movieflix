import fs from 'node:fs'
const cat = JSON.parse(fs.readFileSync('src_prod/server/data/live-channels.json', 'utf8'))
const list = Array.isArray(cat) ? cat : cat.channels
const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36'

const sample = list.filter((c) =>
  ['sbt-interior', 'sbt-nacional', 'sbt-news', 'record', 'cnn-brasil', 'nickelodeon', 'globo', 'band'].includes(c.id),
)

for (const c of sample) {
  try {
    const res = await fetch(c.url, { headers: { 'User-Agent': UA } })
    const t = await res.text()
    const lines = t.split('\n').map((l) => l.trim()).filter((l) => l && !l.startsWith('#'))
    const hosts = new Set()
    lines.slice(0, 6).forEach((u) => {
      try { hosts.add(new URL(u, c.url).hostname) } catch {}
    })
    const chHost = new URL(c.url).hostname
    const mismatch = [...hosts].filter((h) => h !== chHost)
    console.log(c.id.padEnd(16), 'canal:', chHost)
    console.log('   segmentos:', [...hosts].join(', ') || '(nenhum)')
    console.log('   MISMATCH:', mismatch.length ? 'SIM -> ' + mismatch.join(',') : 'nao')
  } catch (e) {
    console.log(c.id, 'ERRO', e.message)
  }
}
