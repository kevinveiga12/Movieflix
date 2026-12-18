package run.velixir.socialbotpro.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import run.velixir.socialbotpro.BuildConfig
import java.util.concurrent.TimeUnit

/**
 * ── LOGIN PRÓPRIO DO SOCIAL BOT PRO ─────────────────────────────────────────
 *
 * Usuário + senha validados no backend do MovieFlix (`/api/socialbot/login`).
 * Nada de OAuth, Google ou Instagram para entrar no dashboard. O token de
 * sessão é guardado cifrado (Android Keystore) e reutilizado nas chamadas.
 *
 * A senha NUNCA é gravada no aparelho. "Lembrar usuário" guarda só o nome.
 */
data class BotUser(val username: String, val role: String)

class BotAuthException(message: String) : Exception(message)

object SocialBotAuth {

    private val base = BuildConfig.SERVER_URL.trimEnd('/')
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private const val PREFS = "socialbot_auth_encrypted"
    private const val KEY_TOKEN = "session_token"
    private const val KEY_USER = "username"
    private const val KEY_ROLE = "role"
    private const val KEY_REMEMBER = "remember_user"
    private const val KEY_OAUTH_STATE = "oauth_state"

    private fun prefs(context: Context): SharedPreferences? = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            PREFS,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (_: Throwable) {
        null
    }

    fun savedToken(context: Context): String? = prefs(context)?.getString(KEY_TOKEN, null)

    /**
     * `state` aleatório do OAuth (CSRF). Guardado no aparelho para conferir o
     * retorno: um deep link com state diferente do que este app gerou é
     * descartado sem trocar o ticket.
     */
    fun newOAuthState(): String {
        val bytes = ByteArray(24)
        java.security.SecureRandom().nextBytes(bytes)
        return android.util.Base64.encodeToString(bytes, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
    }

    fun savePendingOAuthState(context: Context, state: String) {
        prefs(context)?.edit()?.putString(KEY_OAUTH_STATE, state)?.apply()
    }

    /** True enquanto o app espera o retorno do navegador (state ainda não consumido). */
    fun hasPendingOAuthState(context: Context): Boolean =
        !prefs(context)?.getString(KEY_OAUTH_STATE, null).isNullOrBlank()

    fun consumePendingOAuthState(context: Context, given: String): Boolean {
        val p = prefs(context) ?: return false
        val expected = p.getString(KEY_OAUTH_STATE, null) ?: return false
        p.edit()?.remove(KEY_OAUTH_STATE)?.apply()
        return expected == given
    }

    fun savedUser(context: Context): BotUser? {
        val p = prefs(context) ?: return null
        val token = p.getString(KEY_TOKEN, null) ?: return null
        val user = p.getString(KEY_USER, null) ?: return null
        return BotUser(user, p.getString(KEY_ROLE, null) ?: "admin")
    }

    fun rememberedUsername(context: Context): String? =
        prefs(context)?.getString(KEY_REMEMBER, null)

    fun saveSession(context: Context, token: String, user: BotUser, remember: Boolean) {
        prefs(context)?.edit()
            ?.putString(KEY_TOKEN, token)
            ?.putString(KEY_USER, user.username)
            ?.putString(KEY_ROLE, user.role)
            ?.apply {
                if (remember) putString(KEY_REMEMBER, user.username) else remove(KEY_REMEMBER)
            }
            ?.apply()
    }

    fun clearSession(context: Context) {
        val p = prefs(context) ?: return
        val remembered = p.getString(KEY_REMEMBER, null)
        p.edit().clear().apply()
        if (remembered != null) p.edit().putString(KEY_REMEMBER, remembered).apply()
    }

    suspend fun login(context: Context, username: String, password: String, remember: Boolean): BotUser =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("username", username.trim())
                .put("password", password)
                .toString()
                .toRequestBody(jsonType)

            val req = Request.Builder()
                .url("$base/api/socialbot/login")
                .post(body)
                .build()

            client.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                val json = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
                if (!res.isSuccessful) {
                    throw BotAuthException(
                        json.optString("error").ifBlank { "Falha no login (${res.code})." },
                    )
                }
                val token = json.optString("token")
                val userObj = json.optJSONObject("user")
                val user = BotUser(
                    username = userObj?.optString("username") ?: username.trim(),
                    role = userObj?.optString("role") ?: "admin",
                )
                if (token.isBlank()) throw BotAuthException("O servidor não devolveu uma sessão.")
                saveSession(context, token, user, remember)
                user
            }
        }

    suspend fun logout(context: Context) = withContext(Dispatchers.IO) {
        val token = savedToken(context)
        if (!token.isNullOrBlank()) {
            try {
                val req = Request.Builder()
                    .url("$base/api/socialbot/logout")
                    .header("Authorization", "Bearer $token")
                    .post("{}".toRequestBody(jsonType))
                    .build()
                client.newCall(req).execute().close()
            } catch (_: Exception) {
                // Logout local sempre acontece, mesmo sem rede.
            }
        }
        clearSession(context)
    }

    /** Revalida a sessão salva no servidor. */
    suspend fun validate(context: Context): BotUser? = withContext(Dispatchers.IO) {
        val token = savedToken(context) ?: return@withContext null
        try {
            val req = Request.Builder()
                .url("$base/api/socialbot/me")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                val json = JSONObject(res.body?.string().orEmpty())
                val u = json.optJSONObject("user") ?: return@withContext null
                BotUser(u.optString("username"), u.optString("role"))
            }
        } catch (_: Exception) {
            null
        }
    }
}
