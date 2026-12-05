package run.velixir.igpublisher.auth

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import run.velixir.igpublisher.BuildConfig
import run.velixir.igpublisher.data.IgSession
import java.util.concurrent.TimeUnit

/**
 * ── LOGIN OFICIAL NO INSTAGRAM ───────────────────────────────────────────────
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * O QUE É POSSÍVEL E O QUE NÃO É — sem inventar
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * A API de publicação do Instagram NÃO aceita usuário e senha. Não existe
 * endpoint de "login com senha" — e tentar simular um seria violar os termos e
 * quebrar no primeiro desafio de segurança. O caminho oficial é OAuth:
 *
 *   1. o app abre a tela de autorização do Meta no navegador;
 *   2. a usuária entra na PRÓPRIA conta e autoriza o app;
 *   3. o Meta devolve um `code` para `run.velixir.igpublisher://oauth`;
 *   4. o app troca o `code` por um token de acesso;
 *   5. o app descobre o `ig-user-id` da conta profissional.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * O QUE A USUÁRIA PRECISA FAZER UMA VEZ (não é código, é configuração)
 * ══════════════════════════════════════════════════════════════════════════════
 *
 *   1. Ter uma conta do Instagram PROFISSIONAL (Business ou Creator) —
 *      conta pessoal não publica pela API. Trocar é grátis no próprio app.
 *   2. Criar um app em developers.facebook.com, adicionar o produto
 *      "Instagram" e o caso de uso de publicação de conteúdo.
 *   3. Cadastrar `run.velixir.igpublisher://oauth` como URI de redirecionamento.
 *   4. Compilar com `-PmetaAppId=<seu App ID>`.
 *
 * Sem o App ID, o app abre e explica exatamente isso — não finge que logou.
 */
object InstagramAuth {

    /** URL de autorização. `instagram_business_content_publish` é o escopo de publicação. */
    fun authorizeUrl(): String {
        val appId = BuildConfig.META_APP_ID
        return Uri.parse("https://www.facebook.com/v21.0/dialog/oauth").buildUpon()
            .appendQueryParameter("client_id", appId)
            .appendQueryParameter("redirect_uri", BuildConfig.REDIRECT_URI)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter(
                "scope",
                "instagram_basic,instagram_content_publish,pages_show_list,pages_read_engagement,business_management",
            )
            .appendQueryParameter("state", "igpublisher")
            .build()
            .toString()
    }

    fun isConfigured(): Boolean = BuildConfig.META_APP_ID.isNotBlank()

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /**
     * Troca o `code` do retorno por uma sessão utilizável.
     *
     * Dois passos, ambos oficiais:
     *   • `oauth/access_token` → token de usuário;
     *   • `me/accounts` → páginas; a página ligada à conta do Instagram dá o
     *     `instagram_business_account.id`, que é o `ig-user-id` que a API de
     *     publicação exige.
     *
     * O token devolvido aqui é de curta duração; [exchangeForLongLived] o
     * estende para ~60 dias, para a sessão não morrer no dia seguinte.
     */
    suspend fun exchangeCode(context: Context, code: String): IgSession = withContext(Dispatchers.IO) {
        if (!isConfigured()) {
            throw AuthException(
                "App ID do Meta não configurado. Compile com -PmetaAppId=<seu App ID> " +
                    "(veja o guia em instagram-publisher/README.md).",
            )
        }

        val tokenUrl = Uri.parse("https://graph.facebook.com/v21.0/oauth/access_token").buildUpon()
            .appendQueryParameter("client_id", BuildConfig.META_APP_ID)
            .appendQueryParameter("redirect_uri", BuildConfig.REDIRECT_URI)
            .appendQueryParameter("code", code)
            .build()
            .toString()

        val shortToken = getJson(tokenUrl).optString("access_token")
        if (shortToken.isBlank()) throw AuthException("O Meta não devolveu o token de acesso.")

        val longLived = exchangeForLongLived(shortToken)
        val igUser = findInstagramBusinessAccount(longLived.token)

        IgSession(
            accessToken = longLived.token,
            igUserId = igUser.first,
            username = igUser.second,
            expiresAtMs = longLived.expiresAtMs,
        )
    }

    private data class LongToken(val token: String, val expiresAtMs: Long)

    /** Estende o token para ~60 dias. Se falhar, usa o curto (melhor que nada). */
    private fun exchangeForLongLived(shortToken: String): LongToken {
        return try {
            val url = Uri.parse("https://graph.facebook.com/v21.0/oauth/access_token").buildUpon()
                .appendQueryParameter("grant_type", "fb_exchange_token")
                .appendQueryParameter("client_id", BuildConfig.META_APP_ID)
                .appendQueryParameter("client_secret", BuildConfig.META_APP_SECRET)
                .appendQueryParameter("fb_exchange_token", shortToken)
                .build()
                .toString()
            val json = getJson(url)
            val token = json.optString("access_token").ifBlank { shortToken }
            val expiresIn = json.optLong("expires_in", 0L)
            LongToken(token, if (expiresIn > 0) System.currentTimeMillis() + expiresIn * 1000 else 0L)
        } catch (_: Exception) {
            LongToken(shortToken, 0L)
        }
    }

    /**
     * Descobre o `ig-user-id`.
     *
     * `me/accounts` lista as páginas do Facebook; cada página pode ter um
     * `instagram_business_account`. É esse id que a API de publicação usa.
     * Se não houver página com Instagram vinculado, a conta não pode publicar
     * por API — e dizemos isso em vez de falhar com um 400 sem explicação.
     */
    private fun findInstagramBusinessAccount(token: String): Pair<String, String> {
        val url = "https://graph.facebook.com/v21.0/me/accounts" +
            "?fields=name,instagram_business_account{id,username}&access_token=$token"
        val json = getJson(url)
        val data = json.optJSONArray("data") ?: throw AuthException(
            "Nenhuma página do Facebook encontrada. A publicação exige uma página com Instagram profissional vinculado.",
        )
        for (i in 0 until data.length()) {
            val page = data.optJSONObject(i) ?: continue
            val ig = page.optJSONObject("instagram_business_account") ?: continue
            val id = ig.optString("id")
            if (id.isNotBlank()) {
                return id to ig.optString("username", page.optString("name", ""))
            }
        }
        throw AuthException(
            "Nenhuma conta do Instagram profissional vinculada a uma página. " +
                "Converta o Instagram para Business/Creator e vincule a uma página do Facebook.",
        )
    }

    private fun getJson(url: String): JSONObject {
        val req = Request.Builder().url(url).get().build()
        client.newCall(req).execute().use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                val msg = try {
                    JSONObject(text).optJSONObject("error")?.optString("message").orEmpty()
                } catch (_: Exception) {
                    ""
                }
                throw AuthException(msg.ifBlank { "Falha na autenticação (HTTP ${res.code})." })
            }
            return JSONObject(text)
        }
    }
}

class AuthException(message: String) : Exception(message)
