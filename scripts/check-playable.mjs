/**
 * Consistência entre `status` e `playable`.
 *
 * Regra: só abre o player quem passou no último teste real
 * (FUNCIONANDO ou FONTE ALTERNATIVA). Qualquer outro estado precisa
 * chegar ao cliente com playable=false, senão o usuário cai em tela preta.
 */
import { allLiveChannels, publicChannel } from '../server/lib/live-tv.js'

const OK = new Set(['FUNCIONANDO', 'FONTE ALTERNATIVA', 'aprovada'])
const pub = allLiveChannels().map(publicChannel)

const inconsistent = pub.filter((c) => c.playable && !OK.has(c.status))
const notPlayable = pub.filter((c) => !c.playable)

console.log('total de canais      :', pub.length)
console.log('reproduzíveis        :', pub.filter((c) => c.playable).length)
console.log('não reproduzíveis    :', notPlayable.length)
console.log('INCONSISTENTES       :', inconsistent.length)

for (const c of inconsistent) console.log('  ERRO', c.id, '|', c.status, '| playable=true')

console.log('\n--- não reproduzíveis ---')
for (const c of notPlayable) {
  console.log(' ', c.id.padEnd(28), c.status.padEnd(40), c.officialUrl ? 'site oficial' : 'sem url')
}

process.exit(inconsistent.length === 0 ? 0 : 1)
