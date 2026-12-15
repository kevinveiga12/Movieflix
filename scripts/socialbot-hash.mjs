#!/usr/bin/env node
/**
 * Gera o hash de senha para o login do MovieFlix Social Bot PRO.
 *
 * Uso (recomendado — a senha NÃO aparece na tela, no histórico nem em `ps`):
 *   node scripts/socialbot-hash.mjs
 *   (digite a senha quando pedir; a digitação fica oculta)
 *
 * Uso por pipe (também sem eco):
 *   read -rs -p "Senha: " PW; printf '%s' "$PW" | node scripts/socialbot-hash.mjs --stdin; unset PW
 *
 * Uso direto (NÃO recomendado: o argumento fica no histórico do shell):
 *   node scripts/socialbot-hash.mjs "minha-senha-forte"
 *
 * Copie a saída para a variável de ambiente SOCIALBOT_ADMIN_PASSWORD_HASH do
 * servidor. A senha em texto puro NÃO deve ser gravada em lugar nenhum.
 *
 * O formato é o mesmo que `server/lib/socialbot-store.js` verifica:
 *   scrypt$<N>$<r>$<p>$<saltHex>$<hashHex>
 */
import crypto from 'node:crypto'
import readline from 'node:readline'

const N = 16384
const r = 8
const p = 1

function hashOf(password) {
  const salt = crypto.randomBytes(16)
  const hash = crypto.scryptSync(password, salt, 64, { N, r, p })
  return `scrypt$${N}$${r}$${p}$${salt.toString('hex')}$${hash.toString('hex')}`
}

function fail(msg) {
  console.error(msg)
  process.exit(1)
}

function emit(password) {
  if (!password) fail('Nenhuma senha informada.')
  if (password.length < 8) fail('A senha precisa ter pelo menos 8 caracteres.')
  console.log(hashOf(password))
}

const arg = process.argv[2]

if (arg === '--stdin') {
  let data = ''
  process.stdin.setEncoding('utf8')
  process.stdin.on('data', (c) => { data += c })
  process.stdin.on('end', () => emit(data.replace(/\r?\n$/, '')))
} else if (arg) {
  emit(arg)
} else {
  // Prompt interativo com eco desligado.
  const rl = readline.createInterface({ input: process.stdin, output: process.stdout, terminal: true })
  const muted = rl._writeToOutput ? rl._writeToOutput.bind(rl) : null
  rl._writeToOutput = function (s) {
    if (s.includes('\n') || s.includes('\r')) muted ? muted(s) : process.stdout.write(s)
  }
  process.stdout.write('Senha (digitação oculta): ')
  rl.question('', (answer) => {
    rl.close()
    process.stdout.write('\n')
    emit(answer)
  })
}
