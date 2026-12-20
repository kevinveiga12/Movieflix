package run.velixir.shortauto.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistencia cifrada (Android Keystore) da sessao Google e das configuracoes.
 *
 * O access token e o refresh token sao credenciais: ficam em
 * EncryptedSharedPreferences (AES-256-GCM). Se o Keystore falhar, a sessao
 * simplesmente nao persiste — nunca cai para texto claro.
 */
class SessionStore(context: Context) {

    private val prefs: SharedPreferences? = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "shorts_auto_encrypted",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (_: Throwable) {
        null
    }

    // ── Sessao ──────────────────────────────────────────────────────────────

    fun loadSession(): GoogleSession? {
        val p = prefs ?: return null
        val token = p.getString(KEY_TOKEN, null) ?: return null
        val channelId = p.getString(KEY_CHANNEL_ID, null) ?: return null
        return GoogleSession(
            accessToken = token,
            refreshToken = p.getString(KEY_REFRESH, null),
            expiresAtMs = p.getLong(KEY_EXPIRES, 0L),
            channelId = channelId,
            channelTitle = p.getString(KEY_CHANNEL_TITLE, null) ?: "Canal do YouTube",
            channelThumbnailUrl = p.getString(KEY_CHANNEL_THUMB, null),
            email = p.getString(KEY_EMAIL, null),
        )
    }

    fun saveSession(session: GoogleSession) {
        val p = prefs ?: return
        p.edit()
            .putString(KEY_TOKEN, session.accessToken)
            .putString(KEY_REFRESH, session.refreshToken)
            .putLong(KEY_EXPIRES, session.expiresAtMs)
            .putString(KEY_CHANNEL_ID, session.channelId)
            .putString(KEY_CHANNEL_TITLE, session.channelTitle)
            .putString(KEY_CHANNEL_THUMB, session.channelThumbnailUrl)
            .putString(KEY_EMAIL, session.email)
            .apply()
    }

    fun clearSession() {
        prefs?.edit()
            ?.remove(KEY_TOKEN)
            ?.remove(KEY_REFRESH)
            ?.remove(KEY_EXPIRES)
            ?.remove(KEY_CHANNEL_ID)
            ?.remove(KEY_CHANNEL_TITLE)
            ?.remove(KEY_CHANNEL_THUMB)
            ?.remove(KEY_EMAIL)
            ?.apply()
    }

    // ── Configuracoes ───────────────────────────────────────────────────────

    fun loadSettings(): PublishSettings {
        val p = prefs ?: return PublishSettings()
        return PublishSettings(
            defaultTitle = p.getString(KEY_TITLE, PublishSettings.DEFAULT_TITLE) ?: PublishSettings.DEFAULT_TITLE,
            defaultDescription = p.getString(KEY_DESC, PublishSettings.DEFAULT_DESCRIPTION)
                ?: PublishSettings.DEFAULT_DESCRIPTION,
            privacy = p.getString(KEY_PRIVACY, "public") ?: "public",
            intervalSeconds = p.getInt(KEY_INTERVAL, 60),
            categoryId = p.getString(KEY_CATEGORY, "22") ?: "22",
            addShortsHashtag = p.getBoolean(KEY_SHORTS, true),
            autoStart = p.getBoolean(KEY_AUTOSTART, false),
            maxPerQueue = p.getInt(KEY_MAXQUEUE, 0),
            googleClientId = p.getString(KEY_CLIENT_ID, "") ?: "",
        )
    }

    fun saveSettings(s: PublishSettings) {
        val p = prefs ?: return
        p.edit()
            .putString(KEY_TITLE, s.defaultTitle)
            .putString(KEY_DESC, s.defaultDescription)
            .putString(KEY_PRIVACY, s.privacy)
            .putInt(KEY_INTERVAL, s.intervalSeconds)
            .putString(KEY_CATEGORY, s.categoryId)
            .putBoolean(KEY_SHORTS, s.addShortsHashtag)
            .putBoolean(KEY_AUTOSTART, s.autoStart)
            .putInt(KEY_MAXQUEUE, s.maxPerQueue)
            .putString(KEY_CLIENT_ID, s.googleClientId)
            .apply()
    }

    // ── Historico ───────────────────────────────────────────────────────────

    fun loadHistory(): List<HistoryEntry> {
        val p = prefs ?: return emptyList()
        val raw = p.getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                HistoryEntry(
                    videoName = o.optString("videoName"),
                    videoId = o.optString("videoId"),
                    title = o.optString("title"),
                    publishedAtMs = o.optLong("publishedAtMs"),
                    privacy = o.optString("privacy"),
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addHistory(entry: HistoryEntry) {
        val p = prefs ?: return
        val list = (listOf(entry) + loadHistory()).take(200)
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(JSONObject().apply {
                put("videoName", e.videoName)
                put("videoId", e.videoId)
                put("title", e.title)
                put("publishedAtMs", e.publishedAtMs)
                put("privacy", e.privacy)
            })
        }
        p.edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    fun clearHistory() {
        prefs?.edit()?.remove(KEY_HISTORY)?.apply()
    }

    private companion object {
        const val KEY_TOKEN = "access_token"
        const val KEY_REFRESH = "refresh_token"
        const val KEY_EXPIRES = "expires_at"
        const val KEY_CHANNEL_ID = "channel_id"
        const val KEY_CHANNEL_TITLE = "channel_title"
        const val KEY_CHANNEL_THUMB = "channel_thumb"
        const val KEY_EMAIL = "email"
        const val KEY_TITLE = "default_title"
        const val KEY_DESC = "default_description"
        const val KEY_PRIVACY = "privacy"
        const val KEY_INTERVAL = "interval_seconds"
        const val KEY_CATEGORY = "category_id"
        const val KEY_SHORTS = "add_shorts"
        const val KEY_AUTOSTART = "auto_start"
        const val KEY_MAXQUEUE = "max_per_queue"
        const val KEY_CLIENT_ID = "google_client_id"
        const val KEY_HISTORY = "history"
    }
}
