package run.velixir.shortauto.auth

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import run.velixir.shortauto.BuildConfig
import run.velixir.shortauto.data.GoogleSession
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * OAuth 2.0 oficial do Google (PKCE, app instalado) + YouTube Data API v3.
 *
 * - Nunca ve a senha do Google: a pessoa digita na pagina do Google.
 * - Nao usa client secret (nao existe em app instalado).
 * - O access token e o refresh token ficam cifrados no aparelho (SessionStore).
 */
class AuthException(message: String) : Exception(message)

object GoogleAuth {

    const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
    const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
    const val YOUTUBE_API = "https://www.googleapis.com/youtube/v3"
    const val UPLOAD_API = "https://www.googleapis.com/upload/youtube/v3/videos"

    val SCOPES = listOf(
        "https://www.googleapis.com/auth/youtube.upload",
        "https://www.googleapis.com/auth/youtube.readonly",
    )

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    /** Client ID efetivo: o digitado no app tem prioridade sobre o do build. */
    fun clientId(settingsClientId: String): String =
        settingsClientId.trim().ifBlank { BuildConfig.GOOGLE_CLIENT_ID.trim() }

    fun newCodeVerifier(): String {
        val bytes = ByteArray(64)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun codeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    fun newState(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun authorizeUrl(
        clientId: String,
        state: String,
        codeChallenge: String,
        redirectUri: String,
    ): String {
        if (clientId.isBlank()) {
            throw AuthException(
                "Client ID do Google nao configurado. Abra Configuracoes e cole o Client ID " +
                    "(tipo Aplicativo para computador) do seu projeto no Google Cloud.",
            )
        }
        return Uri.parse(AUTH_ENDPOINT).buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("redirect_uri", redirectUri)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", SCOPES.joinToString(" "))
            .appendQueryParameter("code_challenge", codeChallenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state)
            .appendQueryParameter("access_type", "offline")
            .appendQueryParameter("prompt", "consent")
            .appendQueryParameter("include_granted_scopes", "true")
            .build()
            .toString()
    }

    /** Troca o `code` por tokens e busca o canal conectado. */
    suspend fun exchangeCode(
        clientId: String,
        code: String,
        codeVerifier: String,
        redirectUri: String,
    ): GoogleSession = withContext(Dispatchers.IO) {
        val form = "code=${enc(code)}" +
            "&client_id=${enc(clientId)}" +
            "&redirect_uri=${enc(redirectUri)}" +
            "&grant_type=authorization_code" +
            "&code_verifier=${enc(codeVerifier)}"
        val json = postForm(TOKEN_ENDPOINT, form)
        val access = json.optString("access_token")
        if (access.isBlank()) {
            throw AuthException(json.optString("error_description").ifBlank { "O Google nao devolveu um token." })
        }
        val expiresIn = json.optLong("expires_in", 3600L)
        val refresh = json.optString("refresh_token").takeIf { it.isNotBlank() }
        val channel = fetchChannel(access)
        GoogleSession(
            accessToken = access,
            refreshToken = refresh,
            expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L,
            channelId = channel.first,
            channelTitle = channel.second,
            channelThumbnailUrl = channel.third,
        )
    }

    /** Renova o access token usando o refresh token. */
    suspend fun refresh(session: GoogleSession, clientId: String): GoogleSession? =
        withContext(Dispatchers.IO) {
            val rt = session.refreshToken ?: return@withContext null
            try {
                val form = "client_id=${enc(clientId)}" +
                    "&refresh_token=${enc(rt)}" +
                    "&grant_type=refresh_token"
                val json = postForm(TOKEN_ENDPOINT, form)
                val access = json.optString("access_token")
                if (access.isBlank()) return@withContext null
                val expiresIn = json.optLong("expires_in", 3600L)
                session.copy(
                    accessToken = access,
                    expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L,
                )
            } catch (_: Exception) {
                null
            }
        }

    /** Busca o canal do usuario autenticado (id, titulo, foto). */
    suspend fun fetchChannel(accessToken: String): Triple<String, String, String?> =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("$YOUTUBE_API/channels?part=snippet&mine=true")
                .header("Authorization", "Bearer $accessToken")
                .header("Accept", "application/json")
                .get()
                .build()
            val body = try {
                client.newCall(req).execute().use { res ->
                    val text = res.body?.string().orEmpty()
                    if (!res.isSuccessful) {
                        throw AuthException(parseError(text, res.code))
                    }
                    text
                }
            } catch (e: AuthException) {
                throw e
            } catch (e: Exception) {
                throw AuthException("Nao foi possivel falar com o YouTube (${e.javaClass.simpleName}).")
            }
            val json = JSONObject(body)
            val items = json.optJSONArray("items")
            if (items == null || items.length() == 0) {
                throw AuthException("Nenhum canal do YouTube encontrado nesta conta Google.")
            }
            val ch = items.getJSONObject(0)
            val snippet = ch.optJSONObject("snippet")
            val thumb = snippet?.optJSONObject("thumbnails")?.optJSONObject("default")?.optString("url")
            Triple(
                ch.optString("id"),
                snippet?.optString("title") ?: "Canal do YouTube",
                thumb?.takeIf { it.isNotBlank() },
            )
        }

    /** Verifica se o token ainda vale (chamada leve). */
    suspend fun verify(accessToken: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("$YOUTUBE_API/channels?part=id&mine=true")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            client.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    private fun postForm(url: String, form: String): JSONObject {
        val req = Request.Builder()
            .url(url)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .post(form.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()
        return try {
            client.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                val json = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
                if (!res.isSuccessful) {
                    throw AuthException(
                        json.optString("error_description").ifBlank {
                            json.optString("error").ifBlank { "Falha na autenticacao (${res.code})." }
                        },
                    )
                }
                json
            }
        } catch (e: AuthException) {
            throw e
        } catch (e: Exception) {
            throw AuthException("Sem conexao com o Google (${e.javaClass.simpleName}).")
        }
    }

    fun parseError(body: String, code: Int): String {
        return try {
            val json = JSONObject(body)
            val err = json.optJSONObject("error")
            val msg = err?.optString("message").orEmpty()
            if (msg.isNotBlank()) msg else "Erro do YouTube ($code)."
        } catch (_: Exception) {
            "Erro do YouTube ($code)."
        }
    }

    private fun enc(s: String): String = Uri.encode(s)
}
