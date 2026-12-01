import fs from 'node:fs'

const f = JSON.parse(fs.readFileSync('./dist/filmes/filmes.light.json', 'utf8'))
const s = JSON.parse(fs.readFileSync('./dist/filmes/series.light.json', 'utf8'))
const arrF = Array.isArray(f) ? f : f.items || f.movies || []
const arrS = Array.isArray(s) ? s : s.items || s.series || []

console.log('filmes:', arrF.length, '| series:', arrS.length)

const c = {}
for (const t of arrF) {
  const q = t.quality || '(vazio)'
  c[q] = (c[q] || 0) + 1
}
console.log('qualidade declarada (filmes):', JSON.stringify(c))

const cs = {}
for (const t of arrS) {
  const q = t.quality || '(vazio)'
  cs[q] = (cs[q] || 0) + 1
}
console.log('qualidade declarada (series):', JSON.stringify(cs))

const comUrl = arrF.filter((t) => t.video_url).length
console.log('filmes com video_url:', comUrl, 'de', arrF.length)
console.log('exemplo:', JSON.stringify({ id: arrF[0].tmdb_id, q: arrF[0].quality, url: !!arrF[0].video_url }))
