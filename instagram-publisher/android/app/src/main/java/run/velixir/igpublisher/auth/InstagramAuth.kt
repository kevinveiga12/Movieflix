package run.velixir.igpublisher.auth

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import run.velixir.igpublisher.BuildConfig
import run.velixir.igpublisher.data.IgSession
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * ── LOGIN OFICIAL NO INSTAGRAM ──────────────────────────────────────────────
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * O QUE MUDOU — e por que a mudança era indispensável
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * ANTES: o App ID do Meta era injetado na COMPILAÇÃO
 * (`-PmetaAppId=...` → `buildConfigField`). O APK publicado no painel foi
 * compilado sem esse parâmetro, então `META_APP_ID` era `""` e a tela travava em:
 *
 *     "App ID do Meta não configurado. Compile com -PmetaAppId=<seu App ID>."
 *
 * Para quem já instalou o APK isso era um beco sem saída: só recompilando. E a
 * extensão do token para ~60 dias também precisava do App Secret, que não pode
 * ficar num APK — qualquer um que descompilasse o app o extrairia.
 *
 * AGORA: esta classe pergunta a configuração ao SERVIDOR do MovieFlix
 * (`GET /api/instagram/config`, público) e manda o `code` para o servidor trocar
 * (`POST /api/instagram/exchange`). Consequências reais:
 *
 *   • trocar de app no Meta não exige recompilar nem republicar o APK;
 *   • o App Secret nunca entra no aparelho — ele existe só como variável de
 *     ambiente do servidor;
 *   • qualquer APK já distribuído passa a funcionar, porque nada é fixado no
 *     binário.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * O QUE CONTINUA IMPOSSÍVEL — sem fingir
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * A API de publicação do Instagram NÃO tem login por usuário e senha. Não existe
 * endpoint para isso, e simular um violaria os termos da Meta e quebraria no
 * primeiro desafio de segurança. O caminho é OAuth: a pessoa digita a senha na
 * PÁGINA DO META, no navegador, e o app só recebe um `code` de uso único.
 * Esta classe nunca vê, nunca recebe e nunca guarda senha.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * SEGURANÇA
 * ══════════════════════════════════════════════════════════════════════════════
 *
 *   • `state` aleatório de 32 bytes por tentativa (antes era o literal fixo
 *     "igpublisher", que não protegia contra CSRF nenhum). Guardado no aparelho e
 *     conferido no retorno; se não bater, o `code` é descartado.
 *   • O token só é gravado via [run.velixir.igpublisher.data.SessionStore], que
 *     cifra com chave do Android Keystore.
 *   • Nenhuma chamada usa HTTP puro: só HTTPS, verificado pelo OkHttp.
 */

/** Configuração que o servidor entrega. Nunca contém segredo. */
data class RemoteConfig(
    val configured: Boolean,
    val appId: String?,
    val redirectUri: String,
    val scopes: List<String>,
    val graphVersion: String,
)

class AuthException(message: String) : Exception(message)

object InstagramAuth {

    /**
     * Base do servidor do MovieFlix.
     *
     * Compilada a partir de `-PserverUrl`, com o padrão de produção. Isso não é
     * configuração crítica: o app é distribuído pelo painel do próprio
     * MovieFlix, então o endereço de produção é o correto por definição. Se um
     * dia houver build de homologação, basta `-PserverUrl=https://...`.
     */
    val serverBase: String = BuildConfig.SERVER_URL.trimEnd('/')

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()

    // ── Configuração remota ──────────────────────────────────────────────────

    /** Busca a configuração. Lança [AuthException] com motivo legível. */
    suspend fun fetchConfig(): RemoteConfig = withContext(Dispatchers.IO) {
        val json = postOrGet("$serverBase/api/instagram/config", null, "GET")
        RemoteConfig(
            configured = json.optBoolean("configured", false),
            appId = json.optString("appId").takeIf { it.isNotBlank() && it != "null" },
            redirectUri = json.optString("redirectUri")
                .ifBlank { ConfigDefaults.REDIRECT_URI },
            scopes = json.optJSONArray("scopes")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
            } ?: ConfigDefaults.SCOPES,
            graphVersion = json.optString("graphVersion").ifBlank { "v21.0" },
        )
    }

    /**
     * Gera um `state` imprevisível para esta tentativa de login.
     *
     * 32 bytes de [SecureRandom] em base64url. Único por tentativa: um `state`
     * reutilizado não protege contra CSRF, porque um atacante poderia reaproveitar
     * o valor de um login anterior.
     */
    fun newState(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return android.util.Base64.encodeToString(
            bytes,
            android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP,
        )
    }

    /**
     * Monta a URL de autorização.
     *
     * ══════════════════════════════════════════════════════════════════════════
     * POR QUE O APP NÃO MONTA MAIS A URL DO META
     * ══════════════════════════════════════════════════════════════════════════
     *
     * A versão anterior montava `facebook.com/…/dialog/oauth` aqui, com
     * `redirect_uri = run.velixir.igpublisher://oauth`. A Meta recusa esse
     * esquema no diálogo web com erro 191 ("The domain of this URL isn't
     * included in the app's domains") — comprovado contra a Graph API real.
     *
     * Agora o app abre `/api/instagram/authorize?state=…` no navegador. O
     * servidor assina o `state` (o App Secret não existe no aparelho) e
     * redireciona para o Meta com o callback HTTPS. A Meta devolve no callback,
     * o servidor troca o código e o app recebe um TICKET no deep link.
     *
     * O `state` continua sendo gerado AQUI e guardado em memória: é ele que
     * prova, no retorno, que a resposta pertence a esta tentativa.
     */
    fun authorizeUrl(config: RemoteConfig, state: String): String {
        if (!config.configured) {
            throw AuthException(
                "O MovieFlix ainda não tem o App ID do Meta configurado. " +
                    "Um administrador precisa preenchê-lo em Admin → Aplicativos.",
            )
        }
        return Uri.parse("$serverBase/api/instagram/authorize")
            .buildUpon()
            .appendQueryParameter("state", state)
            .build()
            .toString()
    }

    /**
     * Resgata a sessão a partir do ticket entregue no deep link.
     *
     * O deep link NÃO traz token — só um ticket de uso único, válido por dois
     * minutos. Esta chamada é o que transforma o ticket em sessão, e ela exige
     * o `state` que o app gerou: um ticket copiado de outro aparelho não serve.
     */
    suspend fun claimSession(ticket: String, state: String): IgSession = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("ticket", ticket)
            .put("state", state)
            .toString()
        val json = postOrGet("$serverBase/api/instagram/claim", body, "POST")

        val token = json.optString("accessToken")
        val igUserId = json.optString("igUserId")
        if (token.isBlank() || igUserId.isBlank()) {
            throw AuthException("O servidor não devolveu uma sessão válida.")
        }
        IgSession(
            accessToken = token,
            igUserId = igUserId,
            username = json.optString("username"),
            profilePictureUrl = json.optString("profilePictureUrl").takeIf {
                it.isNotBlank() && it != "null"
            },
            expiresAtMs = json.optLong("expiresAtMs", 0L),
        )
    }

    // ── Troca do code (no servidor) ──────────────────────────────────────────

    /**
     * Envia o `code` ao servidor e recebe a sessão pronta.
     *
     * A troca acontece lá porque o passo de token longo exige o App Secret. Aqui
     * só trafega o `code` (uso único, já consumido na chamada) e volta o token.
     */
    suspend fun exchangeCode(code: String): IgSession = withContext(Dispatchers.IO) {
        val body = JSONObject().put("code", code).toString()
        val json = postOrGet("$serverBase/api/instagram/exchange", body, "POST")

        val token = json.optString("accessToken")
        val igUserId = json.optString("igUserId")
        if (token.isBlank() || igUserId.isBlank()) {
            throw AuthException("O servidor não devolveu uma sessão válida.")
        }
        IgSession(
            accessToken = token,
            igUserId = igUserId,
            username = json.optString("username"),
            profilePictureUrl = json.optString("profilePictureUrl").takeIf {
                it.isNotBlank() && it != "null"
            },
            expiresAtMs = json.optLong("expiresAtMs", 0L),
        )
    }

    /**
     * Pergunta ao servidor se a sessão ainda vale.
     *
     * Sem isso, a tela poderia mostrar "conectado" com um token revogado há
     * semanas e a fila inteira falharia com 401 no meio. Aqui o problema aparece
     * antes de qualquer publicação.
     *
     * Devolve `null` quando o token não vale mais; lança [AuthException] quando o
     * erro é de rede/servidor (caso em que NÃO devemos apagar a sessão).
     */
    suspend fun verifySession(session: IgSession): SessionCheck =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("accessToken", session.accessToken).toString()
            val res = call("$serverBase/api/instagram/session", body, "POST")
            val json = try {
                JSONObject(res.body)
            } catch (_: Exception) {
                JSONObject()
            }
            when {
                res.code == 401 || json.optBoolean("valid", false).not() && res.code < 500 -> {
                    SessionCheck.Invalid(json.optString("error").ifBlank {
                        "A autorização expirou ou foi revogada."
                    })
                }
                res.code >= 500 -> throw AuthException(
                    json.optString("error").ifBlank { "O servidor não respondeu (${res.code})." },
                )
                !res.ok -> SessionCheck.Invalid(json.optString("error").ifBlank { "Sessão inválida." })
                else -> SessionCheck.Valid(
                    username = json.optString("username", session.username),
                    profilePictureUrl = json.optString("profilePictureUrl").takeIf {
                        it.isNotBlank() && it != "null"
                    },
                )
            }
        }

    /** Renova o token longo (~60 dias). Falha silenciosa é aceitável aqui. */
    suspend fun refresh(session: IgSession): IgSession? = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().put("accessToken", session.accessToken).toString()
            val json = postOrGet("$serverBase/api/instagram/refresh", body, "POST")
            val token = json.optString("accessToken")
            if (token.isBlank()) return@withContext null
            session.copy(
                accessToken = token,
                expiresAtMs = json.optLong("expiresAtMs", 0L),
            )
        } catch (_: Exception) {
            null
        }
    }

    // ── HTTP ────────────────────────────────────────────────────────────────

    private data class RawResponse(val code: Int, val body: String) {
        val ok: Boolean get() = code in 200..299
    }

    /**
     * GET/POST que LANÇA em qualquer falha, com a mensagem que o servidor mandou.
     *
     * O servidor já traduz os erros do Meta para português (ver
     * `server/lib/instagram.js`), então repassar `error` dá à usuária o motivo
     * real — "URL de retorno não cadastrada", "permissão não aprovada" — em vez
     * de um "erro de rede" genérico.
     */
    private fun postOrGet(url: String, jsonBody: String?, method: String): JSONObject {
        val res = call(url, jsonBody, method)
        val json = try {
            JSONObject(res.body)
        } catch (_: Exception) {
            throw AuthException(
                if (res.code >= 500) "O servidor do MovieFlix não respondeu (${res.code})."
                else "Resposta inesperada do servidor (${res.code}).",
            )
        }
        if (!res.ok) {
            throw AuthException(
                json.optString("error").ifBlank { "Falha na conexão (${res.code})." },
            )
        }
        return json
    }

    private fun call(url: String, jsonBody: String?, method: String): RawResponse {
        val builder = Request.Builder().url(url).header("Accept", "application/json")
        if (method == "POST") {
            builder.post((jsonBody ?: "{}").toRequestBody(jsonType))
        } else {
            builder.get()
        }

        return try {
            client.newCall(builder.build()).execute().use { res ->
                RawResponse(res.code, res.body?.string().orEmpty())
            }
        } catch (e: Exception) {
            /*
              Falha de rede é DIFERENTE de falha de autenticação: aqui não
              sabemos nada sobre o token, então a sessão não pode ser apagada.
              A mensagem diz o endereço para facilitar o diagnóstico.
            */
            throw AuthException(
                "Não foi possível falar com o MovieFlix (${e.javaClass.simpleName}). " +
                    "Verifique a conexão e tente de novo.",
            )
        }
    }
}

/** Resultado da verificação de sessão. */
sealed class SessionCheck {
    data class Valid(val username: String, val profilePictureUrl: String?) : SessionCheck()
    data class Invalid(val reason: String) : SessionCheck()
}

/** Padrões usados quando o servidor não informa algum campo. */
object ConfigDefaults {
    const val REDIRECT_URI = "run.velixir.igpublisher://oauth"
    val SCOPES = listOf(
        "instagram_basic",
        "instagram_content_publish",
        "pages_show_list",
        "pages_read_engagement",
        "business_management",
    )
}