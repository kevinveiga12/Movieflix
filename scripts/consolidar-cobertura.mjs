/**
 * Consolida os .jsonl de auditoria em `public/filmes/cobertura-real.json`.
 *
 * Separado do auditor porque o auditor roda por horas e este passo é instantâneo:
 * dá para regerar o arquivo do painel a qualquer momento, com o que já foi medido,
 * sem reiniciar a medição.
 */
import fs from 'node:fs'

function ler(arquivo) {
  const mapa = {}
  if (!fs.existsSync(arquivo)) return mapa
  for (const linha of fs.readFileSync(arquivo, 'utf8').split('\n')) {
    if (!linha.trim()) continue
    try {
      const d = JSON.parse(linha)
      if (d?.id) mapa[String(d.id)] = d
    } catch { /* linha truncada: ignora */ }
  }
  return mapa
}

function contar(mapa) {
  const c = {}
  for (const v of Object.values(mapa)) {
    const k = v.classe ?? 'nao_medido'
    c[k] = (c[k] || 0) + 1
  }
  return c
}

const filmes = ler('tmp/audit-filmes.jsonl')
const series = ler('tmp/audit-series.jsonl')

const saida = {
  gerado_em: new Date().toISOString(),
  metodo: 'resolucao lida do segmento de inicializacao HLS (caixa tkhd), nao do nome do arquivo',
  filmes,
  series,
  resumo: { filmes: contar(filmes), series: contar(series) },
}

fs.writeFileSync('public/filmes/cobertura-real.json', JSON.stringify(saida))
console.log('filmes medidos:', Object.keys(filmes).length, '· series:', Object.keys(series).length)
console.log('resumo filmes:', JSON.stringify(saida.resumo.filmes))
console.log('resumo series:', JSON.stringify(saida.resumo.series))
console.log('tamanho:', (fs.statSync('public/filmes/cobertura-real.json').size / 1024).toFixed(0), 'KB')
