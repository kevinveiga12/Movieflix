import { execFileSync } from 'node:child_process'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'

const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'sb-'))
process.env.MOVIEFLIX_DATA_DIR = dir
process.env.SOCIALBOT_ADMIN_USER = 'movieflixplaybr'
process.env.SOCIALBOT_ADMIN_PASSWORD_HASH = execFileSync(
  process.execPath,
  ['scripts/socialbot-hash.mjs', '--stdin'],
  { input: 'teste-senha-123', encoding: 'utf8' },
).trim()

const m = await import('../server/lib/socialbot-store.js')
await m.ensureBootstrapUser()
console.log('auth ok:', !!(await m.authenticate('movieflixplaybr', 'teste-senha-123')))
console.log('auth wrong:', !!(await m.authenticate('movieflixplaybr', 'errada')))
console.log('auth other user:', !!(await m.authenticate('outro', 'teste-senha-123')))
fs.rmSync(dir, { recursive: true, force: true })
