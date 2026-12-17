package run.velixir.socialbotpro.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import run.velixir.socialbotpro.BuildConfig
import run.velixir.socialbotpro.auth.SocialBotAuth
import java.util.concurrent.TimeUnit

/**
 * ── CLIENTE DA INTEGRAÇÃO OFICIAL META / INSTAGRAM DO SOCIAL BOT PRO ─────────
 *
 * Fala com as rotas EXCLUSIVAS do Social Bot PRO:
 *
 *   GET  /api/socialbot/instagram/config
 *   GET  /api/socialbot/instagram/oauth/authorize?state=…   (aberta no navegador)
 *   POST /api/socialbot/instagram/oauth/claim               { ticket, state }
 *   POST /api/socialbot/instagram/oauth/session             { accessToken }
 *   POST /api/socialbot/instagram/oauth/refresh             { accessToken }
 *   GET  /api/socialbot/meta/account
 *   POST /api/socialbot/meta/account/connect
 *   POST /api/socialbot/meta/account/disconnect
 *   POST /api/socialbot/meta/account/sync
 *   GET  /api/socialbot/meta/account/permissions
 *   GET  /api/socialbot/meta/account/posts
 *   GET  /api/socialbot/meta/comments?mediaId=…
 *   POST /api/socialbot/meta/comments/{id}/reply
 *   GET  /api/socialbot/meta/messages/conversations
 *   GET  /api/socialbot/meta/messages/conversations/{id}
 *   POST /api/socialbot/meta/messages/send
 *   POST /api/socialbot/meta/publish/container
 *   GET  /api/socialbot/meta/publish/container/{id}
 *   POST /api/socialbot/meta/publish/container/{id}/publish
 *   GET  /api/socialbot/meta/insights/account
 *   GET  /api/socialbot/meta/insights/media/{id}
 *   POST /api/socialbot/meta/webhook/subscribe
 *   GET  /api/socialbot/meta/webhook/subscriptions
 *   GET  /api/socialbot/meta/diagnostics
 *
 * Nenhum App Secret, token permanente ou credencial administrativa existe aqui.
 * O token do Instagram é guardado cifrado no backend; o app só recebe a sessão
 * no momento do claim e a envia de volta para conectar a conta.
 */
class MetaApiException(message: String, val httpStatus: Int = 0, val metaCode: Int? = null) : Exception(message)

object SocialBotMetaApi {

    private val base = BuildConfig.SERVER_URL.trimEnd('/')
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun token(context: Context): String =
        SocialBotAuth.savedToken(context) ?: throw MetaApiException("Sessão expirada. Entre novamente.", 401)

    private suspend fun call(
        context: Context,
        method: String,
        path: String,
        body: JSONObject? = null,
        auth: Boolean = true,
    ): JSONObject = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url("$base$path")
        if (auth) builder.header("Authorization", "Bearer ${token(context)}")
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post((body?.toString() ?: "{}").toRequestBody(jsonType))
            "PUT" -> builder.put((body?.toString() ?: "{}").toRequestBody(jsonType))
            "DELETE" -> builder.delete()
            else -> builder.get()
        }
        client.newCall(builder.build()).execute().use { res ->
            val text = res.body?.string().orEmpty()
            val json = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
            if (!res.isSuccessful) {
                val code = if (json.has("metaCode") && !json.isNull("metaCode")) json.optInt("metaCode") else null
                throw MetaApiException(
                    json.optString("error").ifBlank { "Falha na operação (${res.code})." },
                    res.code,
                    code,
                )
            }
            json
        }
    }

    /** Configuração pública da integração (sem segredos). */
    suspend fun config(context: Context): JSONObject =
        call(context, "GET", "/api/socialbot/instagram/config", auth = false)

    /** URL de autorização do fluxo exclusivo do Social Bot PRO. */
    fun authorizeUrl(state: String): String =
        "$base/api/socialbot/instagram/oauth/authorize?state=$state"

    /** Troca o ticket de uso único pela sessão do Instagram. */
    suspend fun claimOAuth(context: Context, ticket: String, state: String): JSONObject =
        call(
            context,
            "POST",
            "/api/socialbot/instagram/oauth/claim",
            JSONObject().put("ticket", ticket).put("state", state),
            auth = false,
        )

    suspend fun verifySession(context: Context, accessToken: String): JSONObject =
        call(
            context,
            "POST",
            "/api/socialbot/instagram/oauth/session",
            JSONObject().put("accessToken", accessToken),
            auth = false,
        )

    suspend fun refreshToken(context: Context, accessToken: String): JSONObject =
        call(
            context,
            "POST",
            "/api/socialbot/instagram/oauth/refresh",
            JSONObject().put("accessToken", accessToken),
            auth = false,
        )

    // ── Conta ────────────────────────────────────────────────────────────────

    suspend fun getAccount(context: Context): JSONObject? =
        call(context, "GET", "/api/socialbot/meta/account").optJSONObject("account")

    suspend fun connectAccount(context: Context, session: JSONObject): JSONObject {
        val body = JSONObject()
            .put("accessToken", session.optString("accessToken"))
            .put("igUserId", session.optString("igUserId"))
            .put("username", session.optString("username"))
            .put("profilePictureUrl", session.optString("profilePictureUrl"))
            .put("expiresAtMs", session.optLong("expiresAtMs"))
            .put("authMode", session.optString("authMode", "facebook_login_for_business"))
        val perms = session.optJSONArray("permissions")
        if (perms != null) body.put("permissions", perms)
        return call(context, "POST", "/api/socialbot/meta/account/connect", body)
            .optJSONObject("account") ?: JSONObject()
    }

    suspend fun disconnectAccount(context: Context): JSONObject =
        call(context, "POST", "/api/socialbot/meta/account/disconnect")

    suspend fun syncAccount(context: Context): JSONObject =
        call(context, "POST", "/api/socialbot/meta/account/sync").optJSONObject("account") ?: JSONObject()

    suspend fun getPermissions(context: Context): JSONObject =
        call(context, "GET", "/api/socialbot/meta/account/permissions")

    suspend fun getPosts(context: Context, limit: Int = 12, after: String? = null): JSONObject {
        val q = if (after.isNullOrBlank()) "?limit=$limit" else "?limit=$limit&after=$after"
        return call(context, "GET", "/api/socialbot/meta/account/posts$q")
    }

    suspend fun refreshAccountToken(context: Context): JSONObject =
        call(context, "POST", "/api/socialbot/meta/account/refresh-token").optJSONObject("account") ?: JSONObject()

    // ── Comentários ──────────────────────────────────────────────────────────

    suspend fun getComments(context: Context, mediaId: String, limit: Int = 25, after: String? = null): JSONObject {
        val q = if (after.isNullOrBlank()) "?mediaId=$mediaId&limit=$limit" else "?mediaId=$mediaId&limit=$limit&after=$after"
        return call(context, "GET", "/api/socialbot/meta/comments$q")
    }

    suspend fun replyComment(context: Context, commentId: String, message: String): JSONObject =
        call(
            context,
            "POST",
            "/api/socialbot/meta/comments/$commentId/reply",
            JSONObject().put("message", message),
        )

    // ── Mensagens ────────────────────────────────────────────────────────────

    suspend fun getConversations(context: Context, limit: Int = 20, after: String? = null): JSONObject {
        val q = if (after.isNullOrBlank()) "?limit=$limit" else "?limit=$limit&after=$after"
        return call(context, "GET", "/api/socialbot/meta/messages/conversations$q")
    }

    suspend fun getMessages(context: Context, conversationId: String, limit: Int = 25, after: String? = null): JSONObject {
        val q = if (after.isNullOrBlank()) "?limit=$limit" else "?limit=$limit&after=$after"
        return call(context, "GET", "/api/socialbot/meta/messages/conversations/$conversationId$q")
    }

    suspend fun sendMessage(context: Context, recipientId: String, text: String): JSONObject =
        call(
            context,
            "POST",
            "/api/socialbot/meta/messages/send",
            JSONObject().put("recipientId", recipientId).put("text", text),
        )

    // ── Publicação ───────────────────────────────────────────────────────────

    suspend fun createContainer(context: Context, mediaUrl: String, mediaType: String, caption: String, isVideo: Boolean): JSONObject =
        call(
            context,
            "POST",
            "/api/socialbot/meta/publish/container",
            JSONObject()
                .put("mediaUrl", mediaUrl)
                .put("mediaType", mediaType)
                .put("caption", caption)
                .put("isVideo", isVideo),
        )

    suspend fun containerStatus(context: Context, containerId: String): JSONObject =
        call(context, "GET", "/api/socialbot/meta/publish/container/$containerId")

    suspend fun publishContainer(context: Context, containerId: String): JSONObject =
        call(context, "POST", "/api/socialbot/meta/publish/container/$containerId/publish")

    // ── Insights ─────────────────────────────────────────────────────────────

    suspend fun accountInsights(context: Context, metric: String? = null, period: String = "day"): JSONObject {
        val q = if (metric.isNullOrBlank()) "?period=$period" else "?metric=$metric&period=$period"
        return call(context, "GET", "/api/socialbot/meta/insights/account$q")
    }

    suspend fun mediaInsights(context: Context, mediaId: String, metric: String? = null): JSONObject {
        val q = if (metric.isNullOrBlank()) "" else "?metric=$metric"
        return call(context, "GET", "/api/socialbot/meta/insights/media/$mediaId$q")
    }

    // ── Webhook / diagnóstico ────────────────────────────────────────────────

    suspend fun subscribeWebhook(context: Context): JSONObject =
        call(context, "POST", "/api/socialbot/meta/webhook/subscribe")

    suspend fun webhookSubscriptions(context: Context): JSONObject =
        call(context, "GET", "/api/socialbot/meta/webhook/subscriptions")

    suspend fun diagnostics(context: Context): JSONObject =
        call(context, "GET", "/api/socialbot/meta/diagnostics")
}
