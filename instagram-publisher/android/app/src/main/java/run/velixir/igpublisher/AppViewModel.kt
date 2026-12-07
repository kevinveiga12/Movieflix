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
import run.velixir.igpublisher.data.PublishQuota
import run.velixir.igpublisher.data.QueueItem
import run.velixir.igpublisher.data.SessionStore
import run.velixir.igpublisher.data.VideoItem
import run.velixir.igpublisher.gallery.GalleryReader
import run.velixir.igpublisher.publish.PublishQueue
import run.velixir.igpublisher.publish.PublishService
import run.velixir.igpublisher.publish.QueueEngine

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

    /*
      ── FILA: ESTADO VEM DO MOTOR, NÃO DAQUI ──────────────────────────────────

      `queue`, `running`, `message` e `quota` são expostos pelo `QueueEngine`,
      que tem escopo próprio e sobrevive ao fechamento da tela. O ViewModel só
      repassa — se ele guardasse uma cópia, a tela mostraria um estado que
      divergiria do que o motor está realmente fazendo.
    */
    val queue: StateFlow<List<QueueItem>> = QueueEngine.queue
    val running: StateFlow<Boolean> = QueueEngine.running
    val message: StateFlow<String?> = QueueEngine.message
    val quota: StateFlow<PublishQuota?> = QueueEngine.quota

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

        /*
          Liga o motor da fila ao contexto do app e restaura a fila salva em
          disco. Sem isto, reabrir o app mostraria uma fila vazia mesmo com
          publicações pendentes gravadas.
        */
        QueueEngine.attach(app)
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
                        QueueEngine.postMessage(check.reason)
                    }
                }
            } catch (e: AuthException) {
                /*
                  Falha de rede: a sessão continua. A mensagem é informativa, não
                  um erro que exige ação — por isso não limpamos nada.
                */
                QueueEngine.postMessage(e.message ?: "Falha ao verificar a sessão.")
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
        QueueEngine.postMessage("Conectado como @${session.username.ifBlank { session.igUserId }}")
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
        QueueEngine.postMessage("Sessão encerrada.")
    }

    /** Falha no login — mostra o motivo real, não um "erro" genérico. */
    fun onLoggedInError(reason: String) {
        QueueEngine.postMessage(reason)
    }

    fun clearMessage() {
        QueueEngine.clearMessage()
    }

    // ── Galeria ─────────────────────────────────────────────────────────────

    fun loadGallery() {
        if (_loadingGallery.value) return
        _loadingGallery.value = true
        viewModelScope.launch {
            try {
                _videos.value = GalleryReader.listVideos(getApplication<Application>())
            } catch (e: Exception) {
                QueueEngine.postMessage("Não foi possível ler a galeria: ${e.message}")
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

    /**
     * Define a legenda de um item específico da fila.
     *
     * `null` volta a usar a legenda do lote. Sem isto, publicar 20 Reels com
     * textos diferentes exigiria montar 20 filas de um item.
     */
    fun setItemCaption(index: Int, caption: String?) {
        QueueEngine.setItemCaption(index, caption)
    }

    /**
     * Consulta a cota real antes de começar.
     *
     * Se falhar, `quota` fica `null` e a UI não mostra número nenhum — melhor
     * não mostrar do que mostrar um limite inventado.
     */
    fun refreshQuota() {
        val s = _session.value ?: return
        QueueEngine.refreshQuota(s)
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
            QueueEngine.postMessage("Selecione pelo menos um vídeo.")
            return
        }
        QueueEngine.setQueue(PublishQueue.build(chosen), _caption.value.trim())
        refreshQuota()
    }

    /**
     * Publica a fila inteira, um por vez.
     *
     * A execução é delegada ao `QueueEngine`, que tem escopo próprio, e o
     * `PublishService` mantém o processo vivo. É isto que faz a fila continuar
     * quando o administrador fecha o app ou bloqueia o celular.
     */
    fun startPublishing() {
        val s = _session.value
        if (s == null) {
            QueueEngine.postMessage("Entre na sua conta do Instagram primeiro.")
            return
        }
        if (running.value) return
        if (queue.value.isEmpty()) {
            QueueEngine.postMessage("A fila está vazia.")
            return
        }

        val app = getApplication<Application>()
        QueueEngine.attach(app)
        PublishService.start(app)
        QueueEngine.start(s, _caption.value)
    }

    /** Devolve os que falharam para a fila e publica de novo — sem repetir os publicados. */
    fun retryFailed() {
        val s = _session.value
        if (s == null) {
            QueueEngine.postMessage("Entre na sua conta do Instagram primeiro.")
            return
        }
        if (running.value) return
        if (!PublishQueue.hasFailed(queue.value)) {
            QueueEngine.postMessage("Nenhum item falhou.")
            return
        }
        val app = getApplication<Application>()
        QueueEngine.attach(app)
        PublishService.start(app)
        QueueEngine.retryFailed(s, _caption.value)
    }

    fun resetQueue() {
        if (running.value) return
        QueueEngine.clear()
        _selected.value = emptySet()
        _caption.value = ""
    }
}
