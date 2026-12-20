package run.velixir.shortauto.publish

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import run.velixir.shortauto.auth.GoogleAuth
import run.velixir.shortauto.data.GoogleSession
import run.velixir.shortauto.data.HistoryEntry
import run.velixir.shortauto.data.ItemStatus
import run.velixir.shortauto.data.PublishSettings
import run.velixir.shortauto.data.QueueItem
import run.velixir.shortauto.data.SessionStore
import run.velixir.shortauto.data.VideoItem
import java.io.File

/**
 * Motor da fila — vive fora da tela (escopo proprio + PublishService).
 *
 * - publica um por vez, com intervalo configuravel entre videos;
 * - pausa/continua/cancela;
 * - falha nao interrompe a fila; retry so dos que falharam;
 * - fila persistida em disco (sobrevive a fechar o app);
 * - historico de publicacoes.
 */
object QueueEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var appContext: Context? = null
    private var job: Job? = null
    private var store: SessionStore? = null

    private val _queue = MutableStateFlow<List<QueueItem>>(emptyList())
    val queue: StateFlow<List<QueueItem>> = _queue.asStateFlow()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    private var settings: PublishSettings = PublishSettings()
    private var session: GoogleSession? = null

    var onStateChanged: ((List<QueueItem>, Boolean) -> Unit)? = null

    fun attach(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        store = SessionStore(context.applicationContext)
        settings = store?.loadSettings() ?: PublishSettings()
        _history.value = store?.loadHistory() ?: emptyList()
        restore()
    }

    fun updateSettings(s: PublishSettings) {
        settings = s
        store?.saveSettings(s)
    }

    fun currentSettings(): PublishSettings = settings

    // ── Persistencia ────────────────────────────────────────────────────────

    private fun file(): File? {
        val ctx = appContext ?: return null
        return File(ctx.filesDir, "shorts-queue.json")
    }

    private fun persist() {
        val f = file() ?: return
        try {
            val arr = JSONArray()
            _queue.value.forEach { item ->
                arr.put(JSONObject().apply {
                    put("uri", item.video.uri)
                    put("name", item.video.displayName)
                    put("size", item.video.sizeBytes)
                    put("duration", item.video.durationMs)
                    put("status", item.status.name)
                    put("progress", item.progress)
                    put("error", item.error ?: JSONObject.NULL)
                    put("videoId", item.videoId ?: JSONObject.NULL)
                    put("title", item.title ?: JSONObject.NULL)
                    put("description", item.description ?: JSONObject.NULL)
                })
            }
            f.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }

    private fun restore() {
        val f = file() ?: return
        if (!f.exists()) return
        try {
            val arr = JSONArray(f.readText())
            val items = ArrayList<QueueItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val status = runCatching {
                    ItemStatus.valueOf(o.optString("status", "PENDING"))
                }.getOrDefault(ItemStatus.PENDING)
                val recovered = if (status == ItemStatus.UPLOADING) ItemStatus.FAILED else status
                val error = if (recovered == ItemStatus.FAILED && o.isNull("error")) {
                    "Interrompido quando o app foi fechado. Toque em \"Repetir os que falharam\"."
                } else if (o.isNull("error")) null else o.optString("error")
                items.add(
                    QueueItem(
                        video = VideoItem(
                            uri = o.optString("uri"),
                            displayName = o.optString("name"),
                            sizeBytes = o.optLong("size"),
                            durationMs = o.optLong("duration"),
                        ),
                        status = recovered,
                        progress = o.optInt("progress", -1),
                        error = error,
                        videoId = if (o.isNull("videoId")) null else o.optString("videoId"),
                        title = if (o.isNull("title")) null else o.optString("title"),
                        description = if (o.isNull("description")) null else o.optString("description"),
                    ),
                )
            }
            _queue.value = items
        } catch (_: Exception) {
        }
    }

    // ── Operacoes ───────────────────────────────────────────────────────────

    fun setQueue(items: List<QueueItem>) {
        _queue.value = items
        persist()
        notifyChanged()
    }

    fun clear() {
        if (_running.value) return
        _queue.value = emptyList()
        persist()
        notifyChanged()
    }

    fun clearMessage() {
        _message.value = null
    }

    fun postMessage(text: String) {
        _message.value = text
    }

    fun clearHistory() {
        store?.clearHistory()
        _history.value = emptyList()
    }

    private fun notifyChanged() {
        onStateChanged?.invoke(_queue.value, _running.value)
    }

    fun start(s: GoogleSession, s2: PublishSettings) {
        if (_running.value) return
        if (_queue.value.isEmpty()) {
            _message.value = "A fila esta vazia."
            return
        }
        session = s
        settings = s2
        _paused.value = false
        _running.value = true
        notifyChanged()

        job = scope.launch {
            val ctx = appContext ?: return@launch
            val uploader = YouTubeUploader(ctx, s)
            try {
                while (isActive) {
                    if (_paused.value) {
                        delay(500)
                        continue
                    }
                    val idx = PublishQueue.nextPendingIndex(_queue.value)
                    if (idx < 0) break

                    val item = _queue.value[idx]
                    _queue.value = PublishQueue.markUploading(_queue.value, idx)
                    persist()
                    notifyChanged()

                    try {
                        val title = PublishQueue.effectiveTitle(
                            settings.defaultTitle, item.title, settings.addShortsHashtag,
                        )
                        val desc = PublishQueue.effectiveDescription(
                            settings.defaultDescription, item.description, settings.addShortsHashtag,
                        )
                        val videoId = uploader.upload(
                            videoUri = item.video.uri,
                            title = title,
                            description = desc,
                            privacy = settings.privacy,
                            categoryId = settings.categoryId,
                            onProgress = { pct ->
                                _queue.value = PublishQueue.markProgress(_queue.value, idx, pct)
                                notifyChanged()
                            },
                        )
                        _queue.value = PublishQueue.markPublished(_queue.value, idx, videoId)
                        val entry = HistoryEntry(
                            videoName = item.video.displayName,
                            videoId = videoId,
                            title = title,
                            publishedAtMs = System.currentTimeMillis(),
                            privacy = settings.privacy,
                        )
                        store?.addHistory(entry)
                        _history.value = store?.loadHistory() ?: _history.value
                    } catch (e: PublishException) {
                        _queue.value = PublishQueue.markFailed(_queue.value, idx, e.message ?: "Erro")
                    } catch (e: Exception) {
                        _queue.value = PublishQueue.markFailed(
                            _queue.value, idx, e.message ?: "Falha inesperada",
                        )
                    }
                    persist()
                    notifyChanged()

                    // Intervalo entre publicacoes (configuravel)
                    val hasMore = PublishQueue.nextPendingIndex(_queue.value) >= 0
                    if (hasMore && settings.intervalSeconds > 0) {
                        var waited = 0
                        while (waited < settings.intervalSeconds && isActive) {
                            if (!_paused.value) waited++
                            delay(1000)
                        }
                    }
                }
            } finally {
                _running.value = false
                _paused.value = false
                persist()
                notifyChanged()
            }
        }
    }

    fun pause() {
        if (_running.value) {
            _paused.value = true
            notifyChanged()
        }
    }

    fun resume() {
        if (_running.value) {
            _paused.value = false
            notifyChanged()
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _running.value = false
        _paused.value = false
        // Itens que estavam enviando voltam a PENDING para poderem ser retomados
        _queue.value = _queue.value.map {
            if (it.status == ItemStatus.UPLOADING) it.copy(status = ItemStatus.PENDING, progress = -1) else it
        }
        persist()
        notifyChanged()
    }

    fun retryFailed(s: GoogleSession, s2: PublishSettings) {
        if (_running.value) return
        if (!PublishQueue.hasFailed(_queue.value)) {
            _message.value = "Nenhum item falhou."
            return
        }
        _queue.value = PublishQueue.retryFailed(_queue.value)
        persist()
        start(s, s2)
    }
}
