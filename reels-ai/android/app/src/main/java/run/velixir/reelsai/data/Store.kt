package run.velixir.reelsai.data

import android.content.Context
import org.json.JSONArray
import run.velixir.reelsai.BuildConfig
import org.json.JSONObject

/** Persistencia local da fila, configuracoes e historico. */
object Store {
    private const val PREFS = "reels_ai_store"
    private const val KEY_QUEUE = "queue"
    private const val KEY_SETTINGS = "settings"
    private const val KEY_HISTORY = "history"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadQueue(c: Context): List<ReelItem> {
        val raw = prefs(c).getString(KEY_QUEUE, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ReelItem(
                    uri = o.optString("uri"),
                    name = o.optString("name"),
                    caption = o.optString("caption"),
                    status = runCatching { ReelStatus.valueOf(o.optString("status")) }
                        .getOrDefault(ReelStatus.QUEUED),
                    error = o.optString("error").ifBlank { null },
                    publishedAtMs = o.optLong("publishedAtMs"),
                    stage = o.optString("stage"),
                    captionTyped = o.optBoolean("captionTyped", false),
                    shareTapped = o.optBoolean("shareTapped", false),
                    attempts = o.optInt("attempts", 0),
                    lastAction = o.optString("lastAction"),
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveQueue(c: Context, items: List<ReelItem>) {
        val arr = JSONArray()
        items.forEach { it ->
            arr.put(
                JSONObject()
                    .put("uri", it.uri)
                    .put("name", it.name)
                    .put("caption", it.caption)
                    .put("status", it.status.name)
                    .put("error", it.error ?: "")
                    .put("publishedAtMs", it.publishedAtMs)
                    .put("stage", it.stage)
                    .put("captionTyped", it.captionTyped)
                    .put("shareTapped", it.shareTapped)
                    .put("attempts", it.attempts)
                    .put("lastAction", it.lastAction),
            )
        }
        prefs(c).edit().putString(KEY_QUEUE, arr.toString()).commit()
    }

    fun loadSettings(c: Context): ReelSettings {
        val raw = prefs(c).getString(KEY_SETTINGS, null) ?: return ReelSettings()
        return try {
            val o = JSONObject(raw)
            ReelSettings(
                intervalSeconds = o.optInt("intervalSeconds", 45),
                speed = o.optInt("speed", 1),
                recognitionMode = o.optString("recognitionMode", "visual"),
                pauseOnUnknown = o.optBoolean("pauseOnUnknown", true),
                notifications = o.optBoolean("notifications", true),
                defaultCaption = o.optString("defaultCaption", ""),
                aiEnabled = o.optBoolean("aiEnabled", true),
                aiEndpoint = o.optString("aiEndpoint", "https://api.openai.com/v1/chat/completions"),
                aiModel = o.optString("aiModel", "gpt-4o-mini"),
                aiApiKey = o.optString("aiApiKey", "").ifBlank { BuildConfig.OPENAI_API_KEY },
                aiVision = o.optBoolean("aiVision", true),
            )
        } catch (_: Exception) {
            ReelSettings()
        }
    }

    fun saveSettings(c: Context, s: ReelSettings) {
        val o = JSONObject()
            .put("intervalSeconds", s.intervalSeconds)
            .put("speed", s.speed)
            .put("recognitionMode", s.recognitionMode)
            .put("pauseOnUnknown", s.pauseOnUnknown)
            .put("notifications", s.notifications)
            .put("defaultCaption", s.defaultCaption)
            .put("aiEnabled", s.aiEnabled)
            .put("aiEndpoint", s.aiEndpoint)
            .put("aiModel", s.aiModel)
            .put("aiApiKey", s.aiApiKey)
            .put("aiVision", s.aiVision)
        prefs(c).edit().putString(KEY_SETTINGS, o.toString()).commit()
    }

    fun loadHistory(c: Context): List<ReelItem> {
        val raw = prefs(c).getString(KEY_HISTORY, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ReelItem(
                    uri = o.optString("uri"),
                    name = o.optString("name"),
                    caption = o.optString("caption"),
                    status = ReelStatus.PUBLISHED,
                    publishedAtMs = o.optLong("publishedAtMs"),
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addHistory(c: Context, item: ReelItem) {
        val list = loadHistory(c).toMutableList()
        list.add(0, item.copy(status = ReelStatus.PUBLISHED))
        val arr = JSONArray()
        list.take(200).forEach {
            arr.put(
                JSONObject()
                    .put("uri", it.uri)
                    .put("name", it.name)
                    .put("caption", it.caption)
                    .put("publishedAtMs", it.publishedAtMs),
            )
        }
        prefs(c).edit().putString(KEY_HISTORY, arr.toString()).apply()
    }
}
