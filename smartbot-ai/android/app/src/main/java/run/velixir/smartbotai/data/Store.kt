package run.velixir.smartbotai.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import run.velixir.smartbotai.engine.KnowledgeBase
import run.velixir.smartbotai.engine.TaskKind

/**
 * Persistência local em SharedPreferences (JSON). Nada sai do aparelho.
 * Guarda: tarefas configuradas, histórico de execuções, base de conhecimento,
 * modelos de mensagem e rascunhos de conteúdo.
 */
data class TaskConfig(
    val id: String,
    val kind: TaskKind,
    val name: String,
    val target: String = "",
    val message: String = "",
    val quantity: Int = 1,
    val intervalSeconds: Int = 15,
    val scheduledAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
)

data class HistoryEntry(
    val id: String,
    val taskName: String,
    val kind: String,
    val target: String,
    val detail: String,
    val status: String,
    val at: Long,
)

data class MessageTemplate(val id: String, val name: String, val body: String)

data class ContentDraft(
    val id: String,
    val title: String,
    val caption: String,
    val hashtags: String,
    val videoUri: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

class Store(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("smartbot_ai", Context.MODE_PRIVATE)

    fun tasks(): List<TaskConfig> {
        val arr = JSONArray(prefs.getString("tasks", "[]"))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            TaskConfig(
                id = o.optString("id"),
                kind = runCatching { TaskKind.valueOf(o.optString("kind")) }.getOrDefault(TaskKind.OPEN_HOME),
                name = o.optString("name"),
                target = o.optString("target"),
                message = o.optString("message"),
                quantity = o.optInt("quantity", 1),
                intervalSeconds = o.optInt("intervalSeconds", 15),
                scheduledAt = o.optLong("scheduledAt", 0L),
                createdAt = o.optLong("createdAt", 0L),
            )
        }
    }

    fun saveTasks(list: List<TaskConfig>) {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(JSONObject().apply {
                put("id", t.id); put("kind", t.kind.name); put("name", t.name)
                put("target", t.target); put("message", t.message)
                put("quantity", t.quantity); put("intervalSeconds", t.intervalSeconds)
                put("scheduledAt", t.scheduledAt); put("createdAt", t.createdAt)
            })
        }
        prefs.edit().putString("tasks", arr.toString()).apply()
    }

    fun history(): List<HistoryEntry> {
        val arr = JSONArray(prefs.getString("history", "[]"))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            HistoryEntry(
                o.optString("id"), o.optString("taskName"), o.optString("kind"),
                o.optString("target"), o.optString("detail"), o.optString("status"), o.optLong("at"),
            )
        }
    }

    fun addHistory(e: HistoryEntry) {
        val list = (listOf(e) + history()).take(300)
        val arr = JSONArray()
        list.forEach { h ->
            arr.put(JSONObject().apply {
                put("id", h.id); put("taskName", h.taskName); put("kind", h.kind)
                put("target", h.target); put("detail", h.detail); put("status", h.status); put("at", h.at)
            })
        }
        prefs.edit().putString("history", arr.toString()).apply()
    }

    fun clearHistory() { prefs.edit().putString("history", "[]").apply() }

    /** Timestamps das ações recentes (para o Guard valer entre execuções). */
    fun recentActions(): List<Long> {
        val arr = JSONArray(prefs.getString("recent_actions", "[]"))
        return (0 until arr.length()).map { arr.optLong(it, 0L) }.filter { it > 0L }
    }

    fun saveRecentActions(list: List<Long>) {
        val cutoff = System.currentTimeMillis() - 86_400_000L
        val arr = JSONArray()
        list.filter { it >= cutoff }.takeLast(200).forEach { arr.put(it) }
        prefs.edit().putString("recent_actions", arr.toString()).apply()
    }

    fun knowledge(): KnowledgeBase {
        val o = JSONObject(prefs.getString("kb", "{}"))
        val faqArr = o.optJSONArray("faq") ?: JSONArray()
        val faq = (0 until faqArr.length()).map { i ->
            val f = faqArr.getJSONObject(i)
            f.optString("q") to f.optString("a")
        }
        return KnowledgeBase(
            appName = o.optString("appName", "MovieFlix"),
            features = o.optString("features", "Filmes, séries, canais e conteúdo infantil."),
            bioLink = o.optString("bioLink", ""),
            downloadLink = o.optString("downloadLink", ""),
            installInstructions = o.optString("installInstructions", ""),
            faq = faq,
        )
    }

    fun saveKnowledge(kb: KnowledgeBase) {
        val faqArr = JSONArray()
        kb.faq.forEach { faqArr.put(JSONObject().apply { put("q", it.first); put("a", it.second) }) }
        val o = JSONObject().apply {
            put("appName", kb.appName); put("features", kb.features)
            put("bioLink", kb.bioLink); put("downloadLink", kb.downloadLink)
            put("installInstructions", kb.installInstructions); put("faq", faqArr)
        }
        prefs.edit().putString("kb", o.toString()).apply()
    }

    fun templates(): List<MessageTemplate> {
        val arr = JSONArray(prefs.getString("templates", "[]"))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            MessageTemplate(o.optString("id"), o.optString("name"), o.optString("body"))
        }
    }

    fun saveTemplates(list: List<MessageTemplate>) {
        val arr = JSONArray()
        list.forEach { t -> arr.put(JSONObject().apply { put("id", t.id); put("name", t.name); put("body", t.body) }) }
        prefs.edit().putString("templates", arr.toString()).apply()
    }

    fun drafts(): List<ContentDraft> {
        val arr = JSONArray(prefs.getString("drafts", "[]"))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ContentDraft(
                o.optString("id"), o.optString("title"), o.optString("caption"),
                o.optString("hashtags"), o.optString("videoUri"), o.optLong("createdAt"),
            )
        }
    }

    fun saveDrafts(list: List<ContentDraft>) {
        val arr = JSONArray()
        list.forEach { d ->
            arr.put(JSONObject().apply {
                put("id", d.id); put("title", d.title); put("caption", d.caption)
                put("hashtags", d.hashtags); put("videoUri", d.videoUri); put("createdAt", d.createdAt)
            })
        }
        prefs.edit().putString("drafts", arr.toString()).apply()
    }
}
