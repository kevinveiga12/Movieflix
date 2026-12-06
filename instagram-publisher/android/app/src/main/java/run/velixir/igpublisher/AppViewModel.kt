package run.velixir.igpublisher

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import run.velixir.igpublisher.auth.AuthException
import run.velixir.igpublisher.auth.InstagramAuth
import run.velixir.igpublisher.auth.RemoteConfig
import run.velixir.igpublisher.auth.SessionCheck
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

    /**
     * Configuração do Meta vinda do SERVIDOR.
     *
     * `null` = ainda não buscada. A tela usa isso para mostrar "verificando…" em
     * vez de acusar "não configurado" antes de perguntar. Era exatamente esse o
     * defeito antigo: o app decidia que faltava configuração sem nunca ter
     * consultado ninguém.
     */
    private val _config = MutableStateFlow<RemoteConfig?>(null)
    val config: StateFlow<RemoteConfig?> = _config.asStateFlow()

    /** Erro ao buscar a configuração (servidor fora do ar, sem rede). */
    private val _configError = MutableStateFlow<String?>(null)
    val configError: StateFlow<String?> = _configError.asStateFlow()

    /** `true` enquanto a sessão salva está sendo revalidada no servidor. */
    private val _checkingSession = MutableStateFlow(false)
    val checkingSession: StateFlow<Boolean> = _checkingSession.asStateFlow()

    init {
        /*
          Busca a configuração e revalida a sessão ao abrir.

          A revalidação é o que impede a tela de mostrar "conectado" com um
          token revogado há semanas — o erro apareceria só na hora de publicar,
          no meio da fila. Aqui ele aparece antes, com a opção de reconectar.
        */
        refreshConfig()
        revalidateSession()
    }

    /**
     * Busca a configuração do Meta no servidor.
     *
     * Chamada no `init` e pelo botão "Tentar de novo" quando o servidor estava
     * fora do ar. Nunca lança: o erro vai para [_configError] e a tela mostra.
     */
    fun refreshConfig() {
        viewModelScope.launch {
            _configError.value = null
            try {
                _config.value = InstagramAuth.fetchConfig()
            } catch (e: Exception) {
                _configError.value = e.message ?: "Não foi possível carregar a configuração."
            }
        }
    }

    /**
     * Confirma no servidor se a sessão salva ainda vale.
     *
     * Três desfechos, tratados de forma diferente de propósito:
     *
     *   • válida   → atualiza nome/foto (a conta pode ter mudado de foto);
     *   • inválida → apaga a sessão e explica por quê;
     *   • erro de rede/servidor → MANTÉM a sessão. Apagar por falha de rede
     *     obrigaria a pessoa a logar de novo por causa de um Wi-Fi ruim.
     */
    fun revalidateSession() {
        val current = _session.value ?: return
        if (_checkingSession.value) return
        _checkingSession.value = true
        viewModelScope.launch {
            try {
                when (val check = InstagramAuth.verifySession(current)) {
                    is SessionCheck.Valid -> {
                        val updated = current.copy(
                            username = check.username.ifBlank { current.username },
                            profilePictureUrl = check.profilePictureUrl ?: current.profilePictureUrl,
                        )
                        store.save(updated)
                        _session.value = updated
                    }
                    is SessionCheck.Invalid -> {
                        store.clear()
                        _session.value = null
                        _message.value = check.reason
                    }
                }
            } catch (e: AuthException) {
                /*
                  Falha de rede: a sessão continua. A mensagem é informativa, não
                  um erro que exige ação — por isso não limpamos nada.
                */
                _message.value = e.message
            } finally {
                _checkingSession.value = false
            }
        }
    }

    /**
     * Renova o token longo em segundo plano.
     *
     * Chamado depois de um login bem-sucedido e quando a sessão está perto de
     * vencer. Falha silenciosa: se não der, a sessão atual continua valendo até
     * o vencimento real.
     */
    fun refreshTokenIfNeeded() {
        val current = _session.value ?: return
        val soonMs = 7L * 24 * 60 * 60 * 1000
        val expiring = current.expiresAtMs > 0 &&
            current.expiresAtMs - System.currentTimeMillis() < soonMs
        if (!expiring) return
        viewModelScope.launch {
            val renewed = InstagramAuth.refresh(current)
            if (renewed != null) {
                store.save(renewed)
                _session.value = renewed
            }
        }
    }

    // ── Sessão ──────────────────────────────────────────────────────────────

    fun onLoggedIn(session: IgSession) {
        store.save(session)
        _session.value = session
        _message.value = "Conectado como @${session.username.ifBlank { session.igUserId }}"
        /*
          Logo após conectar, tentamos estender o token para ~60 dias. O
          servidor faz a troca (é lá que o App Secret vive); se falhar, a sessão
          de curta duração continua funcionando.
        */
        refreshTokenIfNeeded()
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
