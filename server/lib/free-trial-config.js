import { readAdminConfig, writeAdminConfig } from './store.js'

/**
 * PERÍODO GRATUITO — a duração, em UM lugar, editável pelo painel.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * O QUE MUDOU (pedido do proprietário, 2026-12-01)
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * Antes o período gratuito era de 30 dias, fixo no código, em TRÊS lugares
 * diferentes (`entitlement.js`, `trial-claims.js`, `trial-codes.js`). Agora:
 *
 *   • o padrão é 7 dias;
 *   • o valor vive em `server/data/admin-config.json` (campo `free_trial_days`);
 *   • o painel administrativo lê e altera esse valor;
 *   • os três módulos leem daqui — não existe mais um "30" solto no código.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * POR QUE UM CACHE EM MEMÓRIA
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * `accessState()` (entitlement.js) é SÍNCRONA e chamada em toda autorização de
 * reprodução. Ler o arquivo a cada chamada seria I/O em caminho quente. Então o
 * valor é carregado uma vez no boot (`loadFreeTrialConfig`) e mantido em cache;
 * `setFreeTrialDays` atualiza o cache na mesma operação em que grava o arquivo,
 * de modo que a alteração vale imediatamente, sem reiniciar o servidor.
 *
 * O padrão (7) é o piso de segurança: se o arquivo não existir, estiver
 * corrompido ou o valor for inválido, o sistema usa 7 — nunca 30.
 */

/** Duração padrão do período gratuito, em dias. */
export const DEFAULT_FREE_TRIAL_DAYS = 7

/** Limites aceitos pelo painel. */
export const MIN_FREE_TRIAL_DAYS = 1
export const MAX_FREE_TRIAL_DAYS = 365

/** Cache do valor vigente. Começa no padrão até o boot carregar o arquivo. */
let cachedDays = DEFAULT_FREE_TRIAL_DAYS
let loaded = false

/**
 * Normaliza e valida um número de dias.
 * Devolve o inteiro válido, ou `null` quando fora da faixa / não numérico.
 */
export function normalizeFreeTrialDays(value) {
  if (value === null || value === undefined || value === '') return null
  const n = Math.round(Number(value))
  if (!Number.isFinite(n)) return null
  if (n < MIN_FREE_TRIAL_DAYS || n > MAX_FREE_TRIAL_DAYS) return null
  return n
}

/**
 * Duração vigente, em dias — SÍNCRONA.
 *
 * É esta função que `entitlement.js`, `trial-claims.js` e `trial-codes.js`
 * usam. Nunca lança: devolve o cache, que sempre tem um valor válido.
 */
export function getFreeTrialDays() {
  return cachedDays
}

/** Carrega o valor do arquivo para o cache. Chamado no boot do servidor. */
export async function loadFreeTrialConfig() {
  try {
    const config = await readAdminConfig()
    const n = normalizeFreeTrialDays(config?.free_trial_days)
    cachedDays = n ?? DEFAULT_FREE_TRIAL_DAYS
  } catch {
    cachedDays = DEFAULT_FREE_TRIAL_DAYS
  }
  loaded = true
  return freeTrialConfigState()
}

/**
 * Grava uma nova duração. Aplica no arquivo E no cache — a alteração vale na
 * hora, sem reiniciar o servidor.
 *
 * Devolve `{ ok: true, days }` ou `{ ok: false, error }`.
 */
export async function setFreeTrialDays(value) {
  const n = normalizeFreeTrialDays(value)
  if (n === null) {
    return {
      ok: false,
      error: `Informe um número de dias entre ${MIN_FREE_TRIAL_DAYS} e ${MAX_FREE_TRIAL_DAYS}.`,
    }
  }
  const config = await readAdminConfig()
  config.free_trial_days = n
  await writeAdminConfig(config)
  cachedDays = n
  return { ok: true, days: n }
}

/** Estado atual, para o painel e para o endpoint público de configuração. */
export function freeTrialConfigState() {
  return {
    days: cachedDays,
    default: DEFAULT_FREE_TRIAL_DAYS,
    min: MIN_FREE_TRIAL_DAYS,
    max: MAX_FREE_TRIAL_DAYS,
    loaded,
  }
}
