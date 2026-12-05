package run.velixir.igpublisher

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import run.velixir.igpublisher.data.IgSession
import run.velixir.igpublisher.data.QueueItem
import run.velixir.igpublisher.data.SessionStore
import run.velixir.igpublisher.data.VideoItem
import run.velixir.igpublisher.gallery.GalleryReader
import run.velixir.igpublisher.publish.InstagramPublisher
import run.velixir.igpublisher.publish.PublishException
import run.velixir.igpublisher.publish.PublishQueue

/**
 * ── ESTADO E ORQUESTRAÇÃO ────────────────────────────────────────────────────
 *
 * O ViewModel guarda o estado da tela e roda a fila. A REGRA da fila não está
 * aqui — está em `PublishQueue`, que é pura e testada. Aqui só há o I/O: ler a
 * galeria, chamar o publicador, atualizar o estado.
 *
 * ── POR QUE A FILA RODA EM `viewModelScope` ──────────────────────────────────
 *
 * Se a usuária girar o aparelho, a Activity é recriada mas o ViewModel
 * sobrevive — então a fila NÃO é interrompida no meio de uma publicação. É o
 * que o pedido exige: "não interromper a transmissão ao entrar ou sair".
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val store = SessionStore(app)

    private val _session = MutableStateFlow<IgSession?>(store.load())
    val session: StateFlow<IgSession?> = _session.asStateFlow()

    private val _videos = MutableStateFlow<List<VideoItem>>(emptyList())
    val videos: StateFlow<List<VideoItem>> = _videos.asStateFlow()

    private val _selected = MutableStateFlow<Set<String>>(emptySet())
    val selected: StateFlow<Set<String>> = _selected.asStateFlow()

    private val _caption = MutableStateFlow("")
    val caption: StateFlow<String> = _caption.asStateFlow()

    private val _queue = MutableStateFlow<List<QueueItem>>(emptyList())
    val queue: StateFlow<List<QueueItem>> = _queue.asStateFlow()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _loadingGallery = MutableStateFlow(false)
    val loadingGallery: StateFlow<Boolean> = _loadingGallery.asStateFlow()

    // ── Sessão ──────────────────────────────────────────────────────────────

    fun onLoggedIn(session: IgSession) {
        store.save(session)
        _session.value = session
        _message.value = "Conectado como @${session.username.ifBlank { session.igUserId }}"
    }

    fun logout() {
        store.clear()
        _session.value = null
        _message.value = "Sessão encerrada."
    }

    /** Falha no login — mostra o motivo real, não um "erro" genérico. */
    fun onLoggedInError(reason: String) {
        _message.value = reason
    }

    fun clearMessage() {
        _message.value = null
    }

    // ── Galeria ─────────────────────────────────────────────────────────────

    fun loadGallery() {
        if (_loadingGallery.value) return
        _loadingGallery.value = true
        viewModelScope.launch {
            try {
                _videos.value = GalleryReader.listVideos(getApplication<Application>())
            } catch (e: Exception) {
                _message.value = "Não foi possível ler a galeria: ${e.message}"
            } finally {
                _loadingGallery.value = false
            }
        }
    }

    fun toggleSelect(uri: String) {
        val cur = _selected.value
        _selected.value = if (uri in cur) cur - uri else cur + uri
    }

    fun setCaption(text: String) {
        _caption.value = text
    }

    // ── Fila ────────────────────────────────────────────────────────────────

    /**
     * Monta a fila com os vídeos selecionados, NA ORDEM da galeria.
     *
     * A ordem importa: o pedido diz "na ordem selecionada". Usamos a ordem em
     * que os vídeos aparecem na lista (mais recentes primeiro), que é a ordem
     * que a usuária vê ao tocar.
     */
    fun buildQueue() {
        val chosen = _videos.value.filter { it.uri in _selected.value }
        if (chosen.isEmpty()) {
            _message.value = "Selecione pelo menos um vídeo."
            return
        }
        _queue.value = PublishQueue.build(chosen)
        _message.value = null
    }

    /** Publica a fila inteira, um por vez. */
    fun startPublishing() {
        val s = _session.value
        if (s == null) {
            _message.value = "Entre na sua conta do Instagram primeiro."
            return
        }
        if (_running.value) return
        if (_queue.value.isEmpty()) {
            _message.value = "A fila está vazia."
            return
        }
        val caption = _caption.value.trim()
        if (caption.isEmpty()) {
            _message.value = "Escreva a legenda que será usada em todos os posts."
            return
        }

        _running.value = true
        viewModelScope.launch {
            val publisher = InstagramPublisher(getApplication<Application>(), s)
            try {
                while (true) {
                    val idx = PublishQueue.nextPendingIndex(_queue.value)
                    if (idx < 0) break

                    val item = _queue.value[idx]
                    _queue.value = PublishQueue.markUploading(_queue.value, idx)

                    try {
                        val mediaId = publisher.publishReel(
                            videoUri = item.video.uri,
                            caption = caption,
                            onProgress = { pct ->
                                _queue.value = PublishQueue.markProgress(_queue.value, idx, pct)
                            },
                        )
                        _queue.value = PublishQueue.markPublished(_queue.value, idx, mediaId)
                    } catch (e: PublishException) {
                        // Falhou: registra o motivo e SEGUE para o próximo.
                        _queue.value = PublishQueue.markFailed(_queue.value, idx, e.message ?: "Erro")
                    } catch (e: Exception) {
                        _queue.value = PublishQueue.markFailed(
                            _queue.value,
                            idx,
                            e.message ?: "Falha inesperada",
                        )
                    }
                }
            } finally {
                _running.value = false
            }
        }
    }

    /** Devolve os que falharam para a fila e publica de novo — sem repetir os publicados. */
    fun retryFailed() {
        if (_running.value) return
        if (!PublishQueue.hasFailed(_queue.value)) {
            _message.value = "Nenhum item falhou."
            return
        }
        _queue.value = PublishQueue.retryFailed(_queue.value)
        startPublishing()
    }

    fun resetQueue() {
        if (_running.value) return
        _queue.value = emptyList()
        _selected.value = emptySet()
        _caption.value = ""
    }
}
