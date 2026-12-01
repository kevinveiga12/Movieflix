/**
 * TESTE — COBERTURA REAL DE QUALIDADE (os dois indicadores)
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * O que este teste protege:
 *
 *   1. Os dois indicadores existem e são INDEPENDENTES (A = 1080p+, B = 4K+).
 *   2. B nunca é maior que A — 4K é subconjunto de 1080p+.
 *   3. O denominador é o catálogo público INTEIRO (não encolhe).
 *   4. `nao_medidos` é contado separado de `cobertos` — "não medido" nunca
 *      vira "coberto".
 *   5. A classificação por largura respeita proporções de cinema (1920×800 é
 *      1080p, não 720p).
 *   6. A meta é comparada com honestidade: se não bate, `meta_atingida` é false.
 *
 * Uso:  node scripts/test-cobertura.mjs
 */

import { classePorLargura, coberturaGeral } from '../server/lib/cobertura.js'

let passou = 0
let falhou = 0

function ok(nome, cond, detalhe = '') {
  if (cond) { passou++; console.log(`  ✓ ${nome}`) }
  else { falhou++; console.log(`  ✗ ${nome}${detalhe ? ' — ' + detalhe : ''}`) }
}

console.log('\n═══ classificação por largura ═══')
ok('1920×800 é 1080p (cinema 2.35:1)', classePorLargura(1920) === '1080p+')
ok('2048×872 é 1080p', classePorLargura(2048) === '1080p+')
ok('3840×2160 é 4K', classePorLargura(3840) === '4k+')
ok('5952×2480 é 4K+', classePorLargura(5952) === '4k+')
ok('1280×720 NÃO é 1080p', classePorLargura(1280) === 'abaixo_1080p')
ok('1728×720 NÃO é 1080p', classePorLargura(1728) === 'abaixo_1080p')
ok('largura 0 é nao_medido', classePorLargura(0) === 'nao_medido')
ok('undefined é nao_medido', classePorLargura(undefined) === 'nao_medido')

console.log('\n═══ cobertura geral ═══')
const c = await coberturaGeral({ metaPercentual: 50 })

ok('tem indicador A', Boolean(c.indicador_a_1080p))
ok('tem indicador B', Boolean(c.indicador_b_4k))
ok('A e B são objetos distintos', c.indicador_a_1080p !== c.indicador_b_4k)
ok('B <= A (4K é subconjunto)', c.indicador_b_4k.titulos <= c.indicador_a_1080p.titulos,
  `B=${c.indicador_b_4k.titulos} A=${c.indicador_a_1080p.titulos}`)
ok('percentual B <= percentual A', c.indicador_b_4k.percentual <= c.indicador_a_1080p.percentual)

ok('denominador = filmes + séries', c.indicador_a_1080p.total === c.filmes.total + c.series.total,
  `${c.indicador_a_1080p.total} vs ${c.filmes.total}+${c.series.total}`)
ok('denominador não é zero', c.indicador_a_1080p.total > 0)
ok('catálogo de filmes preservado (>10000)', c.filmes.total > 10000, `total=${c.filmes.total}`)

ok('nao_medidos é campo separado', typeof c.filmes.nao_medidos === 'number')
ok('sem_fonte é campo separado', typeof c.filmes.sem_fonte === 'number')
ok('cobertos + abaixo + sem_fonte + nao_medidos = total',
  c.filmes.cobertos_1080p + c.filmes.abaixo_1080p + c.filmes.sem_fonte + c.filmes.nao_medidos === c.filmes.total,
  `${c.filmes.cobertos_1080p}+${c.filmes.abaixo_1080p}+${c.filmes.sem_fonte}+${c.filmes.nao_medidos} vs ${c.filmes.total}`)

ok('meta_percentual reflete o pedido', c.meta_percentual === 50)
ok('meta_atingida é booleano', typeof c.indicador_a_1080p.meta_atingida === 'boolean')
ok('meta_atingida coerente com o percentual',
  c.indicador_a_1080p.meta_atingida === (c.indicador_a_1080p.percentual >= 50),
  `pct=${c.indicador_a_1080p.percentual} meta=${c.indicador_a_1080p.meta_atingida}`)

ok('séries têm amostragem declarada', typeof c.series.amostragem === 'string' && c.series.amostragem.length > 0)
ok('episódios testados é numérico', typeof c.series.episodios_testados === 'number')

console.log('\n═══ números medidos agora ═══')
console.log(`  Indicador A (1080p+): ${c.indicador_a_1080p.titulos}/${c.indicador_a_1080p.total} = ${c.indicador_a_1080p.percentual}%`)
console.log(`  Indicador B (4K+):    ${c.indicador_b_4k.titulos}/${c.indicador_b_4k.total} = ${c.indicador_b_4k.percentual}%`)
console.log(`  Filmes: ${c.filmes.cobertos_1080p} 1080p+ · ${c.filmes.cobertos_4k} 4K+ · ${c.filmes.nao_medidos} não medidos`)
console.log(`  Séries: ${c.series.completas_1080p} completas 1080p+ · ${c.series.episodios_testados} episódios testados`)
console.log(`  Meta ${c.meta_percentual}%: ${c.indicador_a_1080p.meta_atingida ? 'ATINGIDA' : 'NÃO ATINGIDA'}`)

console.log(`\n${falhou === 0 ? '✅' : '❌'} ${passou} passou · ${falhou} falhou\n`)
process.exit(falhou === 0 ? 0 : 1)
