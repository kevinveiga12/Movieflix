package run.velixir.shortauto

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import run.velixir.shortauto.auth.GoogleAuth
import run.velixir.shortauto.data.GoogleSession
import run.velixir.shortauto.data.HistoryEntry
import run.velixir.shortauto.data.PublishSettings
import run.velixir.shortauto.data.QueueItem
import run.velixir.shortauto.data.SessionStore
import run.velixir.shortauto.data.VideoItem
import run.velixir.shortauto.gallery.GalleryReader
import run.velixir.shortauto.publish.PublishQueue
import run.velixir.shortauto.publish.PublishService
import run.velixir.shortauto.publish.QueueEngine

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val store = SessionStore(app)

    private val _session = MutableStateFlow<GoogleSession?>(store.loadSession())
    val session: StateFlow<GoogleSession?> = _session.asStateFlow()

    private val _settings = MutableStateFlow(store.loadSettings())
    val settings: StateFlow<PublishSettings> = _settings.asStateFlow()

    private val _videos = MutableStateFlow<List<VideoItem>>(emptyList())
    val videos: StateFlow<List<VideoItem>> = _videos.asStateFlow()

    private val _selected = MutableStateFlow<Set<String>>(emptySet())
    val selected: StateFlow<Set<String>> = _selected.asStateFlow()

    private val _loadingGallery = MutableStateFlow(false)
    val loadingGallery: StateFlow<Boolean> = _loadingGallery.asStateFlow()

    val queue: StateFlow<List<QueueItem>> = QueueEngine.queue
    val running: StateFlow<Boolean> = QueueEngine.running
    val paused: StateFlow<Boolean> = QueueEngine.paused
    val message: StateFlow<String?> = QueueEngine.message
    val history: StateFlow<List<HistoryEntry>> = QueueEngine.history

    init {
        QueueEngine.attach(app)
        QueueEngine.updateSettings(_settings.value)
        refreshSessionIfNeeded()
    }

    // ── Sessao ──────────────────────────────────────────────────────────────

    fun onLoggedIn(session: GoogleSession) {
        store.saveSession(session)
        _session.value = session
        QueueEngine.postMessage("Conectado ao canal: ${session.channelTitle}")
    }

    fun onLoginError(reason: String) {
        QueueEngine.postMessage(reason)
    }

    fun logout() {
        store.clearSession()
        _session.value = null
        QueueEngine.postMessage("Conta desconectada.")
    }

    fun refreshSessionIfNeeded() {
        val s = _session.value ?: return
        if (!s.isExpired()) return
        viewModelScope.launch {
            val renewed = GoogleAuth.refresh(s, GoogleAuth.clientId(_settings.value.googleClientId))
            if (renewed != null) {
                store.saveSession(renewed)
                _session.value = renewed
            }
        }
    }

    // ── Configuracoes ───────────────────────────────────────────────────────

    fun saveSettings(s: PublishSettings) {
        _settings.value = s
        store.saveSettings(s)
        QueueEngine.updateSettings(s)
    }

    // ── Galeria ─────────────────────────────────────────────────────────────

    fun loadGallery() {
        if (_loadingGallery.value) return
        _loadingGallery.value = true
        viewModelScope.launch {
            try {
                _videos.value = GalleryReader.listVideos(getApplication<Application>())
            } catch (e: Exception) {
                QueueEngine.postMessage("Nao foi possivel ler a galeria: ${e.message}")
            } finally {
                _loadingGallery.value = false
            }
        }
    }

    /** Adiciona videos escolhidos pelo seletor nativo do Android (sem limite). */
    fun addPickedVideos(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        val app = getApplication<Application>()
        viewModelScope.launch {
            val added = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    try {
                        app.contentResolver.takePersistableUriPermission(
                            uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    } catch (_: Exception) {}
                    val name: String
                    var size = 0L
                    var duration = 0L
                    try {
                        app.contentResolver.query(uri, null, null, null, null)?.use { c ->
                            if (c.moveToFirst()) {
                                val ni = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                                val si = c.getColumnIndex(android.provider.OpenableColumns.SIZE)
                                if (ni >= 0) name = c.getString(ni) ?: "video"
                                else name = uri.lastPathSegment ?: "video"
                                if (si >= 0) size = c.getLong(si)
                            } else name = uri.lastPathSegment ?: "video"
                        } ?: run { name = uri.lastPathSegment ?: "video" }
                    } catch (_: Exception) {
                        return@mapNotNull null
                    }
                    try {
                        val mmr = android.media.MediaMetadataRetriever()
                        mmr.setDataSource(app, uri)
                        duration = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                            ?.toLongOrNull() ?: 0L
                        mmr.release()
                    } catch (_: Exception) {}
                    VideoItem(uri = uri.toString(), displayName = name, sizeBytes = size, durationMs = duration)
                }
            }
            if (added.isEmpty()) {
                QueueEngine.postMessage("Nao foi possivel ler os videos selecionados.")
                return@launch
            }
            val existing = _videos.value.associateBy { it.uri }
            val merged = (added + _videos.value).distinctBy { it.uri }
            _videos.value = merged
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

    // ── Fila ────────────────────────────────────────────────────────────────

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
        val s = _session.value
        if (s == null) {
            QueueEngine.postMessage("Conecte sua conta do YouTube primeiro.")
            return
        }
        if (running.value) return
        if (queue.value.isEmpty()) {
            QueueEngine.postMessage("A fila esta vazia.")
            return
        }
        val app = getApplication<Application>()
        QueueEngine.attach(app)
        PublishService.start(app)
        QueueEngine.start(s, _settings.value)
    }

    fun pause() = QueueEngine.pause()
    fun resume() = QueueEngine.resume()
    fun cancel() {
        QueueEngine.cancel()
        PublishService.stop(getApplication())
    }

    fun retryFailed() {
        val s = _session.value
        if (s == null) {
            QueueEngine.postMessage("Conecte sua conta do YouTube primeiro.")
            return
        }
        if (running.value) return
        val app = getApplication<Application>()
        QueueEngine.attach(app)
        PublishService.start(app)
        QueueEngine.retryFailed(s, _settings.value)
    }

    fun resetQueue() {
        if (running.value) return
        QueueEngine.clear()
        _selected.value = emptySet()
    }

    fun clearMessage() = QueueEngine.clearMessage()
    fun clearHistory() = QueueEngine.clearHistory()
}
