/**
 * ── PERSISTÊNCIA DE VARIÁVEIS DE AMBIENTE NA VELIXIR ────────────────────────
 *
 * O painel administrativo precisa gravar `SOCIALBOT_ADMIN_USER` e
 * `SOCIALBOT_ADMIN_PASSWORD_HASH` de forma que sobreviva a um redeploy.
 *
 * O container da Velixir é efêmero: `server/data/socialbot.json` (o arquivo do
 * store) some quando o pod é recriado. A fonte da verdade persistente é a
 * configuração de ambiente do app na Velixir, que o processo lê no boot.
 *
 * A Velixir expõe uma API pública (`https://velixir.net/api/v1`) autenticada
 * por `X-API-Key`. O endpoint de escrita é:
 *
 *   PUT /api/v1/apps/{appId}/env/{key}
 *   body: { value, isSecret, redeploy }
 *
 * Verificado em 2026-12-15 contra a API real: responde 200 e a variável passa a
 * aparecer em `GET /api/v1/apps/{appId}/env`. `redeploy: false` grava sem
 * reiniciar o pod — o valor entra em vigor no próximo deploy, e por isso o
 * chamador TAMBÉM grava no store local para o login valer imediatamente.
 *
 * Sem `MOVIEFLIX_VELIXIR_KEY` + `MOVIEFLIX_APP_ID` no ambiente, a persistência
 * externa fica indisponível e o chamador deve dizer isso com honestidade (o
 * acesso continua valendo no processo atual, mas não sobrevive a um redeploy).
 */

const VELIXIR_API = 'https://velixir.net/api/v1'

export function velixirEnvConfigured() {
  return Boolean(
    String(process.env.MOVIEFLIX_VELIXIR_KEY ?? '').trim() &&
      String(process.env.MOVIEFLIX_APP_ID ?? '').trim(),
  )
}

/**
 * Grava (ou atualiza) uma variável de ambiente do app na Velixir.
 *
 * Nunca lança: devolve `{ ok, status, error }` para o chamador decidir o que
 * mostrar. O valor NUNCA é logado.
 */
export async function setVelixirEnv(key, value, { isSecret = false } = {}) {
  const apiKey = String(process.env.MOVIEFLIX_VELIXIR_KEY ?? '').trim()
  const appId = String(process.env.MOVIEFLIX_APP_ID ?? '').trim()
  if (!apiKey || !appId) {
    return { ok: false, status: 0, error: 'Persistência na Velixir não configurada.' }
  }
  try {
    const res = await fetch(`${VELIXIR_API}/apps/${encodeURIComponent(appId)}/env/${encodeURIComponent(key)}`, {
      method: 'PUT',
      headers: {
        'X-API-Key': apiKey,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({ value: String(value), isSecret: Boolean(isSecret), redeploy: false }),
    })
    const body = await res.json().catch(() => null)
    if (!res.ok) {
      return { ok: false, status: res.status, error: `Velixir respondeu ${res.status}${body ? `: ${JSON.stringify(body).slice(0, 200)}` : ''}` }
    }
    // 202 = a Velixir exige aprovação humana (acontece ao ALTERAR uma variável
    // secreta já existente). Nada foi gravado ainda.
    if (res.status === 202 || body?.approvalRequired) {
      return {
        ok: false,
        status: res.status,
        approvalRequired: true,
        approvalUrl: body?.approvalUrl ?? null,
        error: body?.summary ?? 'A Velixir exige aprovação para alterar esta variável.',
      }
    }
    return { ok: true, status: res.status, error: null }
  } catch (e) {
    return { ok: false, status: 0, error: `Falha ao falar com a Velixir: ${e.message}` }
  }
}
