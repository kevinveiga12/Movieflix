package run.velixir.socialbotpro.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import run.velixir.socialbotpro.BuildConfig
import run.velixir.socialbotpro.auth.SocialBotAuth
import java.util.concurrent.TimeUnit

/**
 * ── CLIENTE DA API DO SOCIAL BOT PRO ─────────────────────────────────────────
 *
 * Fala com as rotas /api/socialbot usando o token da sessão do login próprio.
 * Nenhuma chamada aqui inventa dados: o que a API devolve é o que a tela mostra.
 */
class ApiException(message: String, val httpStatus: Int = 0) : Exception(message)

object SocialBotApi {

    private val base = BuildConfig.SERVER_URL.trimEnd('/')
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun token(context: Context): String =
        SocialBotAuth.savedToken(context) ?: throw ApiException("Sessão expirada. Entre novamente.", 401)

    private suspend fun call(
        context: Context,
        method: String,
        path: String,
        body: JSONObject? = null,
    ): JSONObject = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url("$base$path")
            .header("Authorization", "Bearer ${token(context)}")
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
                throw ApiException(
                    json.optString("error").ifBlank { "Falha na operação (${res.code})." },
                    res.code,
                )
            }
            json
        }
    }

    /**
     * Troca o ticket de uso único do OAuth EXCLUSIVO do Social Bot PRO pela
     * sessão do Instagram. O endpoint é `/api/socialbot/instagram/oauth/claim`
     * (não usa o callback nem as rotas do MovieFlix).
     */
    suspend fun claimOAuth(context: Context, body: JSONObject): JSONObject =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("$base/api/socialbot/instagram/oauth/claim")
                .post(body.toString().toRequestBody(jsonType))
                .build()
            client.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                val json = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
                if (!res.isSuccessful) {
                    throw ApiException(json.optString("error").ifBlank { "Falha no OAuth (${res.code})." }, res.code)
                }
                json
            }
        }

    // ── Conta / perfil ───────────────────────────────────────────────────────

    suspend fun getAccount(context: Context): JSONObject? {
        val json = call(context, "GET", "/api/socialbot/meta/account")
        return json.optJSONObject("account")
    }

    suspend fun connectAccount(context: Context, session: JSONObject): JSONObject {
        val body = JSONObject()
            .put("accessToken", session.optString("accessToken"))
            .put("igUserId", session.optString("igUserId"))
            .put("username", session.optString("username"))
            .put("profilePictureUrl", session.optString("profilePictureUrl"))
            .put("expiresAtMs", session.optLong("expiresAtMs"))
        return call(context, "POST", "/api/socialbot/meta/account/connect", body).optJSONObject("account")
            ?: JSONObject()
    }

    suspend fun disconnectAccount(context: Context) {
        call(context, "POST", "/api/socialbot/meta/account/disconnect")
    }

    suspend fun syncAccount(context: Context): JSONObject {
        return call(context, "POST", "/api/socialbot/meta/account/sync").optJSONObject("account") ?: JSONObject()
    }

    suspend fun getPosts(context: Context, limit: Int = 12, after: String? = null): JSONObject {
        val q = if (after.isNullOrBlank()) "?limit=$limit" else "?limit=$limit&after=$after"
        return call(context, "GET", "/api/socialbot/meta/account/posts$q")
    }

    suspend fun refreshToken(context: Context): JSONObject {
        return call(context, "POST", "/api/socialbot/meta/account/refresh-token").optJSONObject("account") ?: JSONObject()
    }

    // ── Automações ───────────────────────────────────────────────────────────

    suspend fun listAutomations(context: Context): JSONArray =
        call(context, "GET", "/api/socialbot/automations").optJSONArray("automations") ?: JSONArray()

    suspend fun saveAutomation(context: Context, id: String?, body: JSONObject): JSONObject {
        val path = if (id.isNullOrBlank()) "/api/socialbot/automations" else "/api/socialbot/automations/$id"
        val method = if (id.isNullOrBlank()) "POST" else "PUT"
        return call(context, method, path, body).optJSONObject("automation") ?: JSONObject()
    }

    suspend fun deleteAutomation(context: Context, id: String) {
        call(context, "DELETE", "/api/socialbot/automations/$id")
    }

    // ── Filas ────────────────────────────────────────────────────────────────

    suspend fun listQueues(context: Context): JSONArray =
        call(context, "GET", "/api/socialbot/queues").optJSONArray("queues") ?: JSONArray()

    suspend fun saveQueue(context: Context, id: String?, body: JSONObject): JSONObject {
        val path = if (id.isNullOrBlank()) "/api/socialbot/queues" else "/api/socialbot/queues/$id"
        val method = if (id.isNullOrBlank()) "POST" else "PUT"
        return call(context, method, path, body).optJSONObject("queue") ?: JSONObject()
    }

    suspend fun deleteQueue(context: Context, id: String) {
        call(context, "DELETE", "/api/socialbot/queues/$id")
    }

    suspend fun queueAction(context: Context, id: String, action: String): JSONObject =
        call(context, "POST", "/api/socialbot/queues/$id/$action").optJSONObject("queue") ?: JSONObject()

    suspend fun processNext(context: Context, id: String): JSONObject =
        call(context, "POST", "/api/socialbot/queues/$id/process-next")

    // ── Agendamentos ─────────────────────────────────────────────────────────

    suspend fun listSchedules(context: Context): JSONArray =
        call(context, "GET", "/api/socialbot/schedules").optJSONArray("schedules") ?: JSONArray()

    suspend fun saveSchedule(context: Context, id: String?, body: JSONObject): JSONObject {
        val path = if (id.isNullOrBlank()) "/api/socialbot/schedules" else "/api/socialbot/schedules/$id"
        val method = if (id.isNullOrBlank()) "POST" else "PUT"
        return call(context, method, path, body).optJSONObject("schedule") ?: JSONObject()
    }

    suspend fun deleteSchedule(context: Context, id: String) {
        call(context, "DELETE", "/api/socialbot/schedules/$id")
    }

    // ── Histórico ────────────────────────────────────────────────────────────

    suspend fun listHistory(context: Context, limit: Int = 200): JSONArray =
        call(context, "GET", "/api/socialbot/history?limit=$limit").optJSONArray("history") ?: JSONArray()
}
