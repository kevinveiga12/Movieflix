package run.velixir.shortsuploader.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistencia cifrada (Android Keystore) das configuracoes, fila e historico.
 *
 * Nao guarda senha do Google: o login acontece no navegador embutido e a
 * sessao fica no cookie jar do WebView (gerenciado pelo proprio Android).
 */
class SessionStore(context: Context) {

    private val prefs: SharedPreferences? = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "shorts_uploader_encrypted",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (_: Throwable) {
        null
    }

    // ── Configuracoes ────────────────────────────────────────────────────────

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
            .apply()
    }

    // ── Fila persistida ──────────────────────────────────────────────────────

    fun loadQueue(): List<QueueItem> {
        val p = prefs ?: return emptyList()
        val raw = p.getString(KEY_QUEUE, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val v = o.optJSONObject("video") ?: return@mapNotNull null
                QueueItem(
                    video = VideoItem(
                        uri = v.optString("uri"),
                        displayName = v.optString("displayName"),
                        sizeBytes = v.optLong("sizeBytes"),
                        durationMs = v.optLong("durationMs"),
                    ),
                    status = try { ItemStatus.valueOf(o.optString("status", "PENDING")) } catch (_: Exception) { ItemStatus.PENDING },
                    progress = o.optInt("progress", -1),
                    error = o.optString("error").takeIf { it.isNotBlank() && it != "null" },
                    videoId = o.optString("videoId").takeIf { it.isNotBlank() && it != "null" },
                    title = o.optString("title").takeIf { it.isNotBlank() && it != "null" },
                    description = o.optString("description").takeIf { it.isNotBlank() && it != "null" },
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveQueue(items: List<QueueItem>) {
        val p = prefs ?: return
        val arr = JSONArray()
        items.forEach { it ->
            arr.put(JSONObject().apply {
                put("video", JSONObject().apply {
                    put("uri", it.video.uri)
                    put("displayName", it.video.displayName)
                    put("sizeBytes", it.video.sizeBytes)
                    put("durationMs", it.video.durationMs)
                })
                put("status", it.status.name)
                put("progress", it.progress)
                put("error", it.error ?: JSONObject.NULL)
                put("videoId", it.videoId ?: JSONObject.NULL)
                put("title", it.title ?: JSONObject.NULL)
                put("description", it.description ?: JSONObject.NULL)
            })
        }
        p.edit().putString(KEY_QUEUE, arr.toString()).apply()
    }

    // ── Historico ────────────────────────────────────────────────────────────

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
        const val KEY_TITLE = "default_title"
        const val KEY_DESC = "default_description"
        const val KEY_PRIVACY = "privacy"
        const val KEY_INTERVAL = "interval_seconds"
        const val KEY_CATEGORY = "category_id"
        const val KEY_SHORTS = "add_shorts"
        const val KEY_AUTOSTART = "auto_start"
        const val KEY_MAXQUEUE = "max_per_queue"
        const val KEY_QUEUE = "queue"
        const val KEY_HISTORY = "history"
    }
}
