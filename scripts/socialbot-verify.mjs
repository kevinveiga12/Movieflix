#!/usr/bin/env node
/**
 * Verifica que um hash gerado por `scripts/socialbot-hash.mjs` é aceito pelo
 * login do MovieFlix Social Bot PRO, sem gravar nada em disco.
 *
 * Uso:
 *   node scripts/socialbot-verify.mjs
 *   (digite a senha quando pedir; a digitação fica oculta)
 *
 *   read -rs -p "Senha: " PW; printf '%s' "$PW" | node scripts/socialbot-verify.mjs --stdin; unset PW
 *
 * Saída: "OK" se o hash confere com a senha, "FALHOU" caso contrário.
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

function verify(password, stored) {
  try {
    const parts = String(stored ?? '').split('$')
    if (parts.length !== 6 || parts[0] !== 'scrypt') return false
    const salt = Buffer.from(parts[4], 'hex')
    const expected = Buffer.from(parts[5], 'hex')
    if (!salt.length || !expected.length) return false
    const actual = crypto.scryptSync(String(password), salt, expected.length, {
      N: Number(parts[1]),
      r: Number(parts[2]),
      p: Number(parts[3]),
    })
    return actual.length === expected.length && crypto.timingSafeEqual(actual, expected)
  } catch {
    return false
  }
}

function check(password) {
  if (!password) {
    console.error('Nenhuma senha informada.')
    process.exit(1)
  }
  const hash = hashOf(password)
  const ok = verify(password, hash) && !verify(password + 'x', hash)
  console.log(ok ? 'OK' : 'FALHOU')
  process.exit(ok ? 0 : 1)
}

const arg = process.argv[2]

if (arg === '--stdin') {
  let data = ''
  process.stdin.setEncoding('utf8')
  process.stdin.on('data', (c) => { data += c })
  process.stdin.on('end', () => check(data.replace(/\r?\n$/, '')))
} else {
  const rl = readline.createInterface({ input: process.stdin, output: process.stdout, terminal: true })
  const muted = rl._writeToOutput ? rl._writeToOutput.bind(rl) : null
  rl._writeToOutput = function (s) {
    if (s.includes('\n') || s.includes('\r')) muted ? muted(s) : process.stdout.write(s)
  }
  process.stdout.write('Senha (digitação oculta): ')
  rl.question('', (answer) => {
    rl.close()
    process.stdout.write('\n')
    check(answer)
  })
}
