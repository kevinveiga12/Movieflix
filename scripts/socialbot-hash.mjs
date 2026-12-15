#!/usr/bin/env node
/**
 * Gera o hash de senha para o login do MovieFlix Social Bot PRO.
 *
 * Uso:
 *   node scripts/socialbot-hash.mjs "minha-senha-forte"
 *
 * Copie a saída para a variável de ambiente SOCIALBOT_ADMIN_PASSWORD_HASH do
 * servidor. A senha em texto puro NÃO deve ser gravada em lugar nenhum.
 *
 * O formato é o mesmo que `server/lib/socialbot-store.js` verifica:
 *   scrypt$<N>$<r>$<p>$<saltHex>$<hashHex>
 */
import crypto from 'node:crypto'

const password = process.argv[2]
if (!password) {
  console.error('Uso: node scripts/socialbot-hash.mjs "<senha>"')
  process.exit(1)
}
if (password.length < 8) {
  console.error('A senha precisa ter pelo menos 8 caracteres.')
  process.exit(1)
}

const N = 16384
const r = 8
const p = 1
const salt = crypto.randomBytes(16)
const hash = crypto.scryptSync(password, salt, 64, { N, r, p })
console.log(`scrypt$${N}$${r}$${p}$${salt.toString('hex')}$${hash.toString('hex')}`)
