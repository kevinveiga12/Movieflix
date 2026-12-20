package run.velixir.shortsuploader

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import run.velixir.shortsuploader.data.HistoryEntry
import run.velixir.shortsuploader.data.PublishSettings
import run.velixir.shortsuploader.data.QueueItem
import run.velixir.shortsuploader.data.SessionStore
import run.velixir.shortsuploader.data.VideoItem
import run.velixir.shortsuploader.publish.PublishQueue
import run.velixir.shortsuploader.publish.PublishService
import run.velixir.shortsuploader.publish.QueueEngine
import run.velixir.shortsuploader.web.StudioSession

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val store = SessionStore(app)

    private val _settings = MutableStateFlow(store.loadSettings())
    val settings: StateFlow<PublishSettings> = _settings.asStateFlow()

    private val _videos = MutableStateFlow<List<VideoItem>>(emptyList())
    val videos: StateFlow<List<VideoItem>> = _videos.asStateFlow()

    private val _selected = MutableStateFlow<Set<String>>(emptySet())
    val selected: StateFlow<Set<String>> = _selected.asStateFlow()

    private val _loggedIn = MutableStateFlow(StudioSession.isLoggedIn())
    val loggedIn: StateFlow<Boolean> = _loggedIn.asStateFlow()

    val queue: StateFlow<List<QueueItem>> = QueueEngine.queue
    val running: StateFlow<Boolean> = QueueEngine.running
    val paused: StateFlow<Boolean> = QueueEngine.paused
    val message: StateFlow<String?> = QueueEngine.message
    val history: StateFlow<List<HistoryEntry>> = QueueEngine.history

    init {
        QueueEngine.attach(app)
        QueueEngine.updateSettings(_settings.value)
    }

    fun onLoginError(reason: String) {
        QueueEngine.postMessage(reason)
    }

    fun refreshLoginState() {
        _loggedIn.value = StudioSession.isLoggedIn()
    }

    fun logout() {
        try {
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
            android.webkit.CookieManager.getInstance().flush()
        } catch (_: Exception) {
        }
        _loggedIn.value = false
        QueueEngine.postMessage("Sessao do YouTube removida.")
    }

    fun saveSettings(s: PublishSettings) {
        _settings.value = s
        store.saveSettings(s)
        QueueEngine.updateSettings(s)
    }

    /** Adiciona videos escolhidos pelo seletor nativo do Android (sem limite). */
    fun addPickedVideos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val app = getApplication<Application>()
        viewModelScope.launch {
            val added = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    try {
                        app.contentResolver.takePersistableUriPermission(
                            uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    } catch (_: Exception) {
                    }
                    var name: String = uri.lastPathSegment ?: "video"
                    var size = 0L
                    var duration = 0L
                    try {
                        app.contentResolver.query(uri, null, null, null, null)?.use { c ->
                            if (c.moveToFirst()) {
                                val ni = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                                val si = c.getColumnIndex(android.provider.OpenableColumns.SIZE)
                                if (ni >= 0) c.getString(ni)?.let { name = it }
                                if (si >= 0) size = c.getLong(si)
                            }
                        }
                    } catch (_: Exception) {
                        return@mapNotNull null
                    }
                    try {
                        val mmr = android.media.MediaMetadataRetriever()
                        mmr.setDataSource(app, uri)
                        duration = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                            ?.toLongOrNull() ?: 0L
                        mmr.release()
                    } catch (_: Exception) {
                    }
                    VideoItem(uri = uri.toString(), displayName = name, sizeBytes = size, durationMs = duration)
                }
            }
            if (added.isEmpty()) {
                QueueEngine.postMessage("Nao foi possivel ler os videos selecionados.")
                return@launch
            }
            _videos.value = (added + _videos.value).distinctBy { it.uri }
            _selected.value = _selected.value + added.map { it.uri }
            QueueEngine.postMessage("${added.size} video(s) adicionado(s) a selecao.")
        }
    }

    fun toggleSelect(uri: String) {
        val cur = _selected.value
        _selected.value = if (uri in cur) cur - uri else cur + uri
    }

    fun selectAll() {
        _selected.value = _videos.value.map { it.uri }.toSet()
    }

    fun clearSelection() {
        _selected.value = emptySet()
    }

    fun removeVideo(uri: String) {
        _videos.value = _videos.value.filter { it.uri != uri }
        _selected.value = _selected.value - uri
    }

    fun buildQueue() {
        val chosen = _videos.value.filter { it.uri in _selected.value }
        if (chosen.isEmpty()) {
            QueueEngine.postMessage("Selecione pelo menos um video.")
            return
        }
        val limit = _settings.value.maxPerQueue
        val limited = if (limit > 0) chosen.take(limit) else chosen
        QueueEngine.setQueue(PublishQueue.build(limited))
        if (_settings.value.autoStart) startPublishing()
    }

    fun startPublishing() {
        if (!StudioSession.isLoggedIn()) {
            QueueEngine.postMessage("Entre no YouTube primeiro (botao \"Entrar no YouTube\").")
            return
        }
        if (running.value) return
        if (queue.value.isEmpty()) {
            QueueEngine.postMessage("A fila esta vazia.")
            return
        }
        val app = getApplication<Application>()
        QueueEngine.attach(app)
        QueueEngine.start(_settings.value)
    }

    fun pause() = QueueEngine.pause()
    fun resume() = QueueEngine.resume()
    fun cancel() {
        QueueEngine.cancel()
        PublishService.stop(getApplication())
    }

    fun retryFailed() {
        if (!StudioSession.isLoggedIn()) {
            QueueEngine.postMessage("Entre no YouTube primeiro.")
            return
        }
        if (running.value) return
        val app = getApplication<Application>()
        QueueEngine.attach(app)
        QueueEngine.retryFailed(_settings.value)
    }

    fun resetQueue() {
        if (running.value) return
        QueueEngine.clear()
        _selected.value = emptySet()
    }

    fun clearMessage() = QueueEngine.clearMessage()
    fun clearHistory() = QueueEngine.clearHistory()
}
